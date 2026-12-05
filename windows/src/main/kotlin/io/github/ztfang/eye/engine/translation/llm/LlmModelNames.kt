package io.github.ztfang.eye.engine.translation.llm

/**
 * 把 API 返回的模型 id 转成可读全称。
 *
 * 只做展示，不改变实际请求使用的 id。例如：
 *  - deepseek-v4-flash      -> DeepSeek V4 Flash
 *  - deepseek-v4-pro        -> DeepSeek V4 Pro
 *  - deepseek-flash         -> DeepSeek V4.1 Flash（DeepSeek 当前别名）
 *  - anthropic/claude-sonnet-4-6 -> Anthropic / Claude Sonnet 4.6
 *  - meta-llama/llama-3.3-70b-instruct:free -> Meta Llama / Llama 3.3 70B Instruct（免费）
 */
object LlmModelNames {
    private val brandNames =
        mapOf(
            "deepseek" to "DeepSeek",
            "gpt" to "GPT",
            "openai" to "OpenAI",
            "anthropic" to "Anthropic",
            "google" to "Google",
            "meta-llama" to "Meta Llama",
            "meta" to "Meta",
            "qwen" to "Qwen",
            "z-ai" to "Z.ai",
            "zhipu" to "智谱",
            "glm" to "GLM",
            "mistralai" to "Mistral AI",
            "mistral" to "Mistral",
            "moonshotai" to "Moonshot AI",
            "moonshot" to "Moonshot",
            "x-ai" to "xAI",
            "grok" to "Grok",
            "nvidia" to "NVIDIA",
            "microsoft" to "Microsoft",
            "cohere" to "Cohere",
            "ai21" to "AI21",
            "amazon" to "Amazon",
            "baidu" to "Baidu",
            "minimax" to "MiniMax",
            "mimo" to "MiMo",
            "siliconflow" to "SiliconFlow",
        )

    private val upperTokens =
        setOf(
            "gpt",
            "glm",
            "llm",
            "ai",
            "api",
            "vl",
            "moe",
            "tts",
            "asr",
            "ocr",
            "nano",
            "max",
            "pro",
            "flash",
            "turbo",
            "mini",
            "small",
            "large",
            "base",
            "instruct",
            "chat",
            "coder",
            "reasoner",
            "thinking",
            "preview",
            "latest",
            "free",
            "online",
            "vision",
        )

    fun displayName(modelId: String): String {
        val raw = modelId.trim()
        if (raw.isBlank()) return raw
        // DeepSeek 官方模型 id 和展示名不是简单大小写关系：deepseek-flash 是 V4.1 Flash 的别名。
        val deepSeekAlias =
            when (raw.lowercase()) {
                "deepseek-flash" -> "DeepSeek V4.1 Flash"
                "deepseek-v4-flash" -> "DeepSeek V4 Flash"
                "deepseek-v4-pro" -> "DeepSeek V4 Pro"
                else -> null
            }
        if (deepSeekAlias != null) return deepSeekAlias

        val isFree = raw.endsWith(":free", ignoreCase = true)
        val cleaned = raw.removeSuffix(":free")
        val segments = cleaned.split('/')
        val pretty =
            segments.joinToString(" / ") { segment ->
                prettySegment(segment)
            }
        return if (isFree) "$pretty（免费）" else pretty
    }

    private fun prettySegment(segment: String): String {
        if (segment.isBlank()) return segment
        // 保留日期快照的可读性：gpt-4o-mini-transcribe-2025-12-15
        return segment
            .split('-', '_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { token ->
                val lower = token.lowercase()
                when {
                    brandNames.containsKey(lower) -> brandNames.getValue(lower)
                    token.matches(Regex("v\\d+(\\.\\d+)?")) -> token.uppercase()
                    token.matches(Regex("\\d+b")) -> token.uppercase()
                    token.matches(Regex("\\d+(\\.\\d+)?")) -> token
                    token.all { it.isDigit() } -> token
                    lower in upperTokens -> token.replaceFirstChar { it.uppercase() }
                    token.length <= 4 && token.any { it.isDigit() } -> token.uppercase()
                    else -> token.replaceFirstChar { it.uppercase() }
                }
            }
    }
}
