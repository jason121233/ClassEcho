package com.k2fsa.sherpa.onnx

import java.io.File
import java.util.jar.JarFile

/**
 * Windows 原生库加载器。
 *
 * sherpa-onnx 官方发布的 win-x64 原生库 jar 里，DLL 位于
 * `sherpa-onnx/native/win-x64/`。JNI 默认的 System.loadLibrary 只会在
 * java.library.path 里找，因此这里主动解压到用户目录，再按依赖顺序 load：
 * 先 onnxruntime.dll，后 sherpa-onnx-jni.dll。
 */
object SherpaNativeLoader {
    private const val VERSION = "2.0.3"
    private const val RES_PREFIX = "sherpa-onnx/native/win-x64/"

    @Volatile
    private var loaded = false

    @Synchronized
    fun ensureLoaded() {
        if (loaded) return
        val localAppData = System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home")
        val home = System.getenv("CLASSEHCO_HOME")?.takeIf { it.isNotBlank() } ?: File(localAppData, "ClassEcho").absolutePath
        val dir = File(home, "native/sherpa-onnx-$VERSION").apply { mkdirs() }

        val onnx = File(dir, "onnxruntime.dll")
        val jni = File(dir, "sherpa-onnx-jni.dll")
        extractIfMissing("${RES_PREFIX}onnxruntime.dll", onnx)
        extractIfMissing("${RES_PREFIX}sherpa-onnx-jni.dll", jni)

        // onnxruntime 必须先加载，sherpa-onnx-jni 依赖它
        System.load(onnx.absolutePath)
        System.load(jni.absolutePath)
        loaded = true
        println("SherpaNativeLoader: loaded native libs from ${dir.absolutePath}")
    }

    private fun extractIfMissing(resource: String, target: File) {
        val needExtract =
            !target.isFile || target.length() == 0L ||
                (target.lastModified() < jarModifiedTime())
        if (!needExtract) return
        val input =
            SherpaNativeLoader::class.java.classLoader.getResourceAsStream(resource)
                ?: error("native resource missing: $resource")
        input.use { ins ->
            target.outputStream().use { outs -> ins.copyTo(outs) }
        }
        target.setLastModified(System.currentTimeMillis())
    }

    private fun jarModifiedTime(): Long =
        try {
            val url = SherpaNativeLoader::class.java.protectionDomain.codeSource.location
            val f = File(url.toURI())
            if (f.isFile) f.lastModified() else 0L
        } catch (_: Exception) {
            0L
        }
}
