package io.github.ztfang.eye.desktop

import java.io.File

/**
 * 桌面版统一的数据目录。
 *
 * 默认 %LOCALAPPDATA%\ClassEcho，可用环境变量 CLASSEHCO_HOME 覆盖（便携版/调试用）。
 * 与安卓版一致：录音、模型、导出、数据库都放在本地，不上传。
 */
object AppPaths {
    val home: File by lazy {
        val override = System.getenv("CLASSEHCO_HOME")
        val dir =
            if (!override.isNullOrBlank()) {
                File(override)
            } else {
                val local = System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home")
                File(local, "ClassEcho")
            }
        dir.apply { mkdirs() }
    }

    val models: File by lazy { File(home, "models").apply { mkdirs() } }
    val sherpaModels: File by lazy { File(models, "sherpa-onnx").apply { mkdirs() } }
    val recordings: File by lazy { File(home, "recordings").apply { mkdirs() } }
    val exports: File by lazy { File(home, "exports").apply { mkdirs() } }
    val native: File by lazy { File(home, "native").apply { mkdirs() } }
    val logs: File by lazy { File(home, "logs").apply { mkdirs() } }

    val settingsFile: File get() = File(home, "settings.json")
    val databaseFile: File get() = File(home, "classecho.db")

    /** 开发期回退：直接读安卓工程内置模型，避免复制 800MB。 */
    private val devAssets: File by lazy { File("C:\\dev\\class-echo\\app\\src\\main\\assets") }

    /** 安装目录：jpackage 启动时由 JVM 注入，用于读取随包分发的 models/。 */
    private val appDir: File? by lazy {
        val path = System.getProperty("jpackage.app-path") ?: return@lazy null
        runCatching { File(path).parentFile }.getOrNull()
    }

    fun bundledModelDir(modelId: String): File {
        val installed = File(sherpaModels, modelId)
        if (installed.isDirectory) return installed
        appDir?.let { dir ->
            val packaged = File(dir, "models/sherpa-onnx/$modelId")
            if (packaged.isDirectory) return packaged
        }
        val dev = File(devAssets, "bundled-models/$modelId")
        return if (dev.isDirectory) dev else installed
    }

    fun sileroVadModel(): File {
        val installed = File(models, "silero_vad.onnx")
        if (installed.isFile) return installed
        appDir?.let { dir ->
            val packaged = File(dir, "models/silero_vad.onnx")
            if (packaged.isFile) return packaged
        }
        val dev = File(devAssets, "silero_vad.onnx")
        return if (dev.isFile) dev else installed
    }
}
