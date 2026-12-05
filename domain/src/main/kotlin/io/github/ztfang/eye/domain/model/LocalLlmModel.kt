package io.github.ztfang.eye.domain.model

/**
 * 本地答题模型目录。
 *
 * 全部是 Qwen2.5-Instruct 的 GGUF Q4_K_M 量化版，由 llama.cpp 在手机 CPU 上运行。
 * 三档都做成可选：0.5B 最省内存，1.5B 默认，3B 更聪明但需要 12GB+ 内存。
 */
enum class LocalLlmModel(
    val id: String,
    val displayName: String,
    val shortName: String,
    val fileName: String,
    val repoId: String,
    val sizeBytes: Long,
    val parameters: String,
    val recommendedRamGb: Int,
    val description: String,
    /** true = GGUF 随 APK 内置，用户选中后从 assets 复制，不耗流量；false = 需要下载。 */
    val bundled: Boolean = false,
) {
    QWEN_0_5B(
        id = "qwen2.5-0.5b",
        displayName = "Qwen2.5-0.5B Instruct",
        shortName = "轻量 0.5B",
        fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        repoId = "Qwen/Qwen2.5-0.5B-Instruct-GGUF",
        sizeBytes = 491_400_032L,
        parameters = "0.5B",
        recommendedRamGb = 4,
        description = "约 470MB，已内置在安装包里；老手机也能跑，回答短，适合只想要“有没有答案”的场景。",
        bundled = true,
    ),
    QWEN_1_5B(
        id = "qwen2.5-1.5b",
        displayName = "Qwen2.5-1.5B Instruct（默认）",
        shortName = "均衡 1.5B",
        fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        repoId = "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
        sizeBytes = 1_117_320_736L,
        parameters = "1.5B",
        recommendedRamGb = 8,
        description = "约 1.1GB，已内置在安装包里；中文理解明显更好，默认档。",
        bundled = true,
    ),
    QWEN_3B(
        id = "qwen2.5-3b",
        displayName = "Qwen2.5-3B Instruct",
        shortName = "增强 3B",
        fileName = "qwen2.5-3b-instruct-q4_k_m.gguf",
        repoId = "Qwen/Qwen2.5-3B-Instruct-GGUF",
        sizeBytes = 2_104_932_768L,
        parameters = "3B",
        recommendedRamGb = 12,
        description = "约 2.0GB，需要下载；复杂概念更稳，12GB 以上内存再选。",
        bundled = false,
    ),
    ;

    val downloadUrl: String
        get() = "https://hf-mirror.com/$repoId/resolve/main/$fileName"

    val sizeMb: Int
        get() = (sizeBytes / 1024 / 1024).toInt()

    companion object {
        val DEFAULT: LocalLlmModel = QWEN_1_5B

        fun fromId(id: String): LocalLlmModel =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
