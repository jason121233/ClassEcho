package io.github.ztfang.eye.engine.qa

import android.util.Log
import net.ladenthin.llama.LlamaModel
import net.ladenthin.llama.loader.LlamaLoader
import net.ladenthin.llama.parameters.ChatRequest
import net.ladenthin.llama.parameters.ModelParameters
import net.ladenthin.llama.value.ChatMessage

/**
 * llama.cpp 的真实调用层。
 *
 * 单独成类的原因：这个类一被加载就会解析 net.ladenthin.llama.* 与 native 库，
 * 必须只在 API 28+ / arm64 设备上由 [LocalLlmRuntime] 实例化。
 */
internal class LlamaCppBackend {
    private var model: LlamaModel? = null

    internal data class ChatResult(
        val text: String,
        val completionTokens: Long,
        val promptTokens: Long,
        val predictedPerSecond: Double,
        val predictedMs: Double,
    )

    fun load(modelPath: String) {
        LlamaLoader.initialize()
        // 课堂里 ASR 还在持续吃 CPU；本地 LLM 最多 4 线程，给流式识别留出核心，
        // 否则 1.5B 推理时字幕容易卡顿/丢帧。追求速度可在设置页换 0.5B。
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val params =
            ModelParameters()
                .setModel(modelPath)
                .setCtxSize(CONTEXT_SIZE)
                .setThreads(threads)
                .setThreadsBatch(threads)
                .setBatchSize(256)
                .setUbatchSize(128)
                .setGpuLayers(0)
                .setPredict(MAX_TOKENS)
                .setSeed(System.currentTimeMillis())
                .setChatTemplate(QWEN_CHATML)
                .disableLog()
        model = LlamaModel(params)
        Log.i(TAG, "llama.cpp 就绪：threads=$threads, ctx=$CONTEXT_SIZE")
    }

    fun chat(
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int,
        temperature: Float = 0.35f,
        repeatPenalty: Float = 1.08f,
    ): String = chatWithStats(systemPrompt, userPrompt, maxTokens, temperature, repeatPenalty).text

    /**
     * 与 [chat] 相同，但把 llama.cpp 的 usage/timings 一并带回来。
     * 测速只认 decode 阶段（predictedPerSecond），不把 prompt 处理和模型加载混进去。
     * [cachePrompt] 默认保持课堂答题的缓存行为；测速显式关闭，保证每次重新 prefill。
     */
    internal fun chatWithStats(
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int,
        temperature: Float = 0.35f,
        repeatPenalty: Float = 1.08f,
        cachePrompt: Boolean = true,
    ): ChatResult {
        val current = model ?: error("本地模型尚未加载")
        val request =
            ChatRequest
                .empty()
                .appendMessage(ChatMessage("system", systemPrompt))
                .appendMessage(ChatMessage("user", userPrompt))
                .withInferenceCustomizer { params ->
                    params
                        .withNPredict(maxTokens)
                        .withTemperature(temperature)
                        .withTopK(40)
                        .withTopP(0.9f)
                        .withRepeatPenalty(repeatPenalty)
                        .withCachePrompt(cachePrompt)
                }
        val response = current.chat(request)
        val text = response.firstContent.orEmpty()
        val usage = response.usage
        val timings = response.timings
        return ChatResult(
            text = text,
            completionTokens = usage?.completionTokens ?: 0L,
            promptTokens = usage?.promptTokens ?: 0L,
            predictedPerSecond = timings?.predictedPerSecond ?: 0.0,
            predictedMs = timings?.predictedMs ?: 0.0,
        )
    }

    fun close() {
        runCatching { model?.close() }
        model = null
    }

    private companion object {
        const val TAG = "LlamaCppBackend"

        /** 课堂问答 prompt 约 1–1.5k token，3072 留足余量；再大只会白占内存。 */
        const val CONTEXT_SIZE = 3072
        const val MAX_TOKENS = 260

        /** Qwen2.5 官方 ChatML 模板；显式指定，避免个别 GGUF 缺 metadata 时 chat() 直接失败。 */
        val QWEN_CHATML =
            """
            {% for message in messages %}{{'<|im_start|>' + message['role'] + '\n' + message['content'] + '<|im_end|>' + '\n'}}{% endfor %}{% if add_generation_prompt %}{{ '<|im_start|>assistant\n' }}{% endif %}
            """.trimIndent()
    }
}
