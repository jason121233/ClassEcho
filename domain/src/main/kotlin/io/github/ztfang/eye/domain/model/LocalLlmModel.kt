package io.github.ztfang.eye.domain.model

/**
 * 运行时内置模型登记表。
 *
 * 同一个 enum 目录要同时服务两种 APK：
 * - 全量版：0.5B + 1.5B 都打进安装包；
 * - 精简版：只打 0.5B，1.5B / 3B 走下载。
 *
 * 因此 [LocalLlmModel.bundled] 不能再写成编译期常量：Application 启动时用
 * `assets.list("bundled-llm")` 探一次真实内置清单，写进这里。这样“内置/下载”
 * 的判断永远和安装包里实际存在的文件一致，不会出现“UI 说已内置、点开却报缺资产”。
 *
 * 未初始化时退回各档位声明的默认值（供单元测试与工具脚本使用）。
 */
object BundledLlmRegistry {
    @Volatile
    private var bundledFileNames: Set<String>? = null

    /** @param fileNames 安装包 assets/bundled-llm/ 下真实存在的文件名 */
    fun initialize(fileNames: Collection<String>) {
        bundledFileNames = fileNames.toSet()
    }

    fun isInitialized(): Boolean = bundledFileNames != null

    fun resolve(
        fileName: String,
        fallback: Boolean,
    ): Boolean = bundledFileNames?.contains(fileName) ?: fallback
}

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
    /** 全量版 APK 里是否默认内置；实际取值由 [BundledLlmRegistry] 按安装包内容覆盖。 */
    val bundledByDefault: Boolean = false,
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
        description = "约 470MB，全量版随安装包内置；老手机也能跑，回答短，适合只想要“有没有答案”的场景。",
        bundledByDefault = true,
    ),
    QWEN_1_5B(
        id = "qwen2.5-1.5b",
        displayName = "Qwen2.5-1.5B Instruct",
        shortName = "均衡 1.5B",
        fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        repoId = "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
        sizeBytes = 1_117_320_736L,
        parameters = "1.5B",
        recommendedRamGb = 8,
        description = "约 1.1GB，全量版随安装包内置，精简版需下载；中文理解明显更好，默认档。",
        bundledByDefault = true,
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
        bundledByDefault = false,
    ),
    ;

    /** true = 该 GGUF 真的在这个安装包里，选中后从 assets 复制，不耗流量；false = 需要下载。 */
    val bundled: Boolean
        get() = BundledLlmRegistry.resolve(fileName, bundledByDefault)

    val downloadUrl: String
        get() = "https://hf-mirror.com/$repoId/resolve/main/$fileName"

    val sizeMb: Int
        get() = (sizeBytes / 1024 / 1024).toInt()

    companion object {
        /**
         * 默认档位：优先 1.5B；如果这个安装包没内置 1.5B（精简版），
         * 就落到实际内置的最强档，避免用户第一次就被要求下载 1.1GB。
         */
        val DEFAULT: LocalLlmModel
            get() {
                if (QWEN_1_5B.bundled) return QWEN_1_5B
                return entries.filter { it.bundled }.maxByOrNull { it.sizeBytes } ?: QWEN_1_5B
            }

        fun fromId(id: String): LocalLlmModel = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
