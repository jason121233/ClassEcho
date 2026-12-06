package io.github.ztfang.eye.session

import android.util.Log
import io.github.ztfang.eye.domain.model.LocalLlmModel
import io.github.ztfang.eye.domain.model.ModelCatalog
import io.github.ztfang.eye.domain.model.SherpaOnnxModel
import io.github.ztfang.eye.domain.repository.LocalAiRepository
import io.github.ztfang.eye.domain.repository.SettingsRepository
import io.github.ztfang.eye.domain.usecase.model.ModelManagementUseCase
import io.github.ztfang.eye.engine.ModelPreparer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 新手引导阶段的「推荐模型」预取。
 *
 * 为什么要有它：FireRed 高精度 ASR（约 740MB）和 1.5B 本地模型（约 1.1GB）都不在
 * 精简版安装包里，而它们恰好是这套 App 体验最好的组合。等用户自己摸到
 * 「设置 → 本地模型」再挨个点下载，实际转化极低。
 *
 * 设计要点：
 * - 单例 + 自己的 CoroutineScope：引导页的 ViewModel 会在跳转后销毁，
 *   下载不能跟着一起死。
 * - 只跑一次，进度合并成一个 0..1 的百分比（FireRed 占前 45%，1.5B 占后 55%，
 *   按实际体积比例分配）。
 * - 完成后把 1.5B 设为默认答题模型；FireRed 的「默认」由开始上课页根据是否就绪决定。
 * - 断点续传依赖各自的 .part 实现，进程被杀后下次启动重跑 start() 会接着下。
 */
@Singleton
class ModelPrefetcher
    @Inject
    constructor(
        private val modelManagementUseCase: ModelManagementUseCase,
        private val modelPreparer: ModelPreparer,
        private val localAiRepository: LocalAiRepository,
        private val settingsRepository: SettingsRepository,
    ) {
        data class State(
            val running: Boolean = false,
            val progress: Float = 0f,
            val message: String = "",
            val finished: Boolean = false,
            val error: String? = null,
        )

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val _state = MutableStateFlow(State())
        val state: StateFlow<State> = _state.asStateFlow()

        @Volatile
        private var job: Job? = null

        /** 还有推荐模型没就绪？引导页据此决定要不要弹「现在下载」。 */
        fun needsPrefetch(): Boolean {
            val fireRedReady = modelPreparer.isSherpaOnnxAsrReady(SherpaOnnxModel.FIRE_RED_ASR2_CTC_INT8.modelId)
            val llmReady = localAiRepository.llmModelPath(LocalLlmModel.QWEN_1_5B.id) != null
            return !fireRedReady || !llmReady
        }

        /** 用户点了「现在下载」。重复调用安全。 */
        fun start() {
            if (job?.isActive == true) return
            job =
                scope.launch {
                    _state.value = State(running = true, message = "正在准备高精度语音识别…")
                    try {
                        prefetchFireRed()
                        prefetchLlm()
                        settingsRepository.setLocalLlmModelId(LocalLlmModel.QWEN_1_5B.id)
                        _state.value = State(running = false, progress = 1f, message = "推荐模型已就绪", finished = true)
                        Log.i(TAG, "推荐模型预取完成")
                    } catch (e: Exception) {
                        Log.w(TAG, "推荐模型预取失败：${e.message}", e)
                        _state.value =
                            _state.value.copy(
                                running = false,
                                error = e.message ?: "下载失败，可稍后在「设置 → 本地模型」重试",
                            )
                    }
                }
        }

        fun dismissError() {
            if (!_state.value.running) _state.value = _state.value.copy(error = null)
        }

        private suspend fun prefetchFireRed() {
            val model = SherpaOnnxModel.FIRE_RED_ASR2_CTC_INT8
            if (modelPreparer.isSherpaOnnxAsrReady(model.modelId)) return
            val specs = ModelCatalog.sherpaOnnxFileSpecs(model.modelId).orEmpty()
            require(specs.isNotEmpty()) { "FireRed 模型缺少下载清单" }
            val name = ModelCatalog.sherpaOnnxModelName(model.modelId)
            val dir = modelPreparer.sherpaOnnxModelDir(model.modelId).absolutePath
            modelManagementUseCase
                .downloadSherpaOnnxFiles(name, specs, dir) { p ->
                    _state.value =
                        _state.value.copy(
                            progress = p.fraction * FIRE_RED_WEIGHT,
                            message = "高精度语音识别 ${(p.fraction * 100).toInt()}%",
                        )
                }.getOrThrow()
        }

        private suspend fun prefetchLlm() {
            val model = LocalLlmModel.QWEN_1_5B
            if (localAiRepository.llmModelPath(model.id) != null) return
            val onProgress: (Float) -> Unit = { p ->
                _state.value =
                    _state.value.copy(
                        progress = FIRE_RED_WEIGHT + p * (1f - FIRE_RED_WEIGHT),
                        message = "1.5B 答题模型 ${(p * 100).toInt()}%",
                    )
            }
            if (model.bundled) {
                localAiRepository.ensureBundledModel(model, onProgress).getOrThrow()
            } else {
                localAiRepository.downloadLlmModel(model, onProgress).getOrThrow()
            }
        }

        private companion object {
            const val TAG = "ModelPrefetcher"

            /** FireRed（约 740MB）在总体积里的占比，1.5B（约 1.1GB）占其余部分 */
            const val FIRE_RED_WEIGHT = 0.45f
        }
    }
