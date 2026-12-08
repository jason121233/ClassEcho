package io.github.ztfang.eye.engine.qa

import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** 本地 LLM 生命周期状态，用于设置页/模型页展示。 */
sealed interface LocalLlmRuntimeState {
    data object Unsupported : LocalLlmRuntimeState

    data object Idle : LocalLlmRuntimeState

    data class Loading(
        val modelId: String,
    ) : LocalLlmRuntimeState

    data class Ready(
        val modelId: String,
    ) : LocalLlmRuntimeState

    data class Error(
        val message: String,
    ) : LocalLlmRuntimeState
}

/**
 * 本地 LLM 推理入口。
 *
 * 真正的 llama.cpp 类型全部隔离在 [LlamaCppBackend]：AAR 的 minSdk 是 28，
 * 这里先做运行时判断，API 24–27 或 32 位设备根本不会加载那个类，
 * 避免低版本设备在类校验阶段碰到 minSdk 28 的 native 依赖。
 */
@Singleton
class LocalLlmRuntime
    @Inject
    constructor() {
        private val mutex = Mutex()
        private var backend: LlamaCppBackend? = null
        private var loadedModelId: String? = null
        private var loadedPath: String? = null

        private val _state = MutableStateFlow<LocalLlmRuntimeState>(initialState())
        val state: StateFlow<LocalLlmRuntimeState> = _state.asStateFlow()

        val isSupported: Boolean
            get() =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    Build.SUPPORTED_ABIS.any { it.equals("arm64-v8a", ignoreCase = true) }

        private fun initialState(): LocalLlmRuntimeState =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                Build.SUPPORTED_ABIS.any { it.equals("arm64-v8a", ignoreCase = true) }
            ) {
                LocalLlmRuntimeState.Idle
            } else {
                LocalLlmRuntimeState.Unsupported
            }

        /**
         * 加载并生成。调用方负责传入已下载的 GGUF 绝对路径。
         * 同一时间只允许一个推理任务（课堂答题本身就是串行的）。
         */
        suspend fun generate(
            modelId: String,
            modelPath: String,
            systemPrompt: String,
            userPrompt: String,
            maxTokens: Int = 240,
            temperature: Float = 0.35f,
            repeatPenalty: Float = 1.08f,
        ): Result<String> =
            withContext(Dispatchers.Default) {
                if (!isSupported) {
                    return@withContext Result.failure(
                        UnsupportedOperationException("当前设备不支持本地模型（需要 Android 9+ 且 arm64）"),
                    )
                }
                mutex.withLock {
                    try {
                        ensureLoaded(modelId, modelPath)
                        val text =
                            backend
                                ?.chat(
                                    systemPrompt = systemPrompt,
                                    userPrompt = userPrompt,
                                    maxTokens = maxTokens,
                                    temperature = temperature,
                                    repeatPenalty = repeatPenalty,
                                )
                                ?.trim()
                                .orEmpty()
                        if (text.isBlank()) {
                            Result.failure(IllegalStateException("本地模型没有生成内容"))
                        } else {
                            Result.success(text)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "本地推理失败：${e.javaClass.simpleName}: ${e.message}", e)
                        _state.value = LocalLlmRuntimeState.Error(e.message ?: "本地推理失败")
                        Result.failure(e)
                    }
                }
            }

        /**
         * 固定长对话测速。模型加载不计入速度；测的是长上下文 prefill 之后的 decode 速率。
         * 同一时间只允许一个推理任务，避免和课堂答题抢 CPU。
         */
        suspend fun benchmark(
            modelId: String,
            modelName: String,
            modelPath: String,
        ): Result<LocalModelBenchmark> =
            withContext(Dispatchers.Default) {
                if (!isSupported) {
                    return@withContext Result.failure(
                        UnsupportedOperationException("当前设备不支持本地模型（需要 Android 9+ 且 arm64）"),
                    )
                }
                mutex.withLock {
                    try {
                        ensureLoaded(modelId, modelPath)
                        val started = SystemClock.elapsedRealtime()
                        val stats =
                            backend?.chatWithStats(
                                systemPrompt = LocalModelBenchmark.SYSTEM_PROMPT,
                                userPrompt = LocalModelBenchmark.USER_PROMPT,
                                maxTokens = LocalModelBenchmark.BENCHMARK_MAX_TOKENS,
                                temperature = 0.2f,
                                repeatPenalty = 1.05f,
                                cachePrompt = false,
                            ) ?: error("本地模型尚未加载")
                        val elapsedMs = (SystemClock.elapsedRealtime() - started).coerceAtLeast(1L)
                        if (stats.text.isBlank()) {
                            return@withLock Result.failure(IllegalStateException("本地模型没有生成内容"))
                        }
                        val completionTokens =
                            stats.completionTokens.toInt().takeIf { it > 0 }
                                ?: stats.text.length.coerceAtLeast(1)
                        val predictedMs =
                            stats.predictedMs.toLong().takeIf { it > 0 } ?: elapsedMs
                        val tokensPerSecond =
                            stats.predictedPerSecond.takeIf { it > 0.0 }
                                ?: (completionTokens * 1000.0 / predictedMs)
                        Result.success(
                            LocalModelBenchmark(
                                modelId = modelId,
                                modelName = modelName,
                                tokensPerSecond = tokensPerSecond,
                                completionTokens = completionTokens,
                                promptTokens = stats.promptTokens.toInt(),
                                predictedMs = predictedMs,
                                elapsedMs = elapsedMs,
                            ),
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "本地测速失败：${e.javaClass.simpleName}: ${e.message}", e)
                        _state.value = LocalLlmRuntimeState.Error(e.message ?: "本地测速失败")
                        Result.failure(e)
                    }
                }
            }

        private fun ensureLoaded(
            modelId: String,
            modelPath: String,
        ) {
            if (loadedModelId == modelId && loadedPath == modelPath && backend != null) return
            releaseLocked()
            _state.value = LocalLlmRuntimeState.Loading(modelId)
            Log.i(TAG, "加载本地模型：$modelId, path=$modelPath")
            val started = System.currentTimeMillis()
            val newBackend = LlamaCppBackend()
            newBackend.load(modelPath)
            backend = newBackend
            loadedModelId = modelId
            loadedPath = modelPath
            _state.value = LocalLlmRuntimeState.Ready(modelId)
            Log.i(TAG, "本地模型加载完成：$modelId, 耗时 ${System.currentTimeMillis() - started}ms")
        }

        suspend fun release() {
            withContext(Dispatchers.Default) {
                mutex.withLock { releaseLocked() }
            }
        }

        private fun releaseLocked() {
            runCatching { backend?.close() }
            backend = null
            loadedModelId = null
            loadedPath = null
            if (isSupported) _state.value = LocalLlmRuntimeState.Idle
        }

        private companion object {
            const val TAG = "LocalLlmRuntime"
        }
    }
