package io.github.ztfang.eye.desktop.audio

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.Mixer
import javax.sound.sampled.TargetDataLine

/**
 * Windows 麦克风采集（javax.sound.sampled / WASAPI 后端）。
 *
 * 格式与安卓版一致：16 kHz、单声道、PCM16，每帧 480 samples（30ms）。
 * 使用 2 秒的线缓冲，避免 GC 或 UI 卡顿造成丢帧。
 */
class AudioCapture {
    private var line: TargetDataLine? = null
    private var thread: Thread? = null

    @Volatile
    private var running = false

    @Volatile
    var paused: Boolean = false

    private val format = AudioFormat(16_000f, 16, 1, true, false)

    data class Device(val name: String, val mixer: Mixer)

    companion object {
        const val FRAME_SAMPLES = 480

        fun listDevices(): List<String> {
            val result = mutableListOf<String>()
            AudioSystem.getMixerInfo().forEach { info ->
                val mixer = runCatching { AudioSystem.getMixer(info) }.getOrNull() ?: return@forEach
                val lineInfo = DataLine.Info(TargetDataLine::class.java, AudioFormat(16_000f, 16, 1, true, false))
                if (mixer.isLineSupported(lineInfo)) {
                    val name = info.name ?: ""
                    if (name.isNotBlank() && !result.contains(name)) result += name
                }
            }
            return result
        }

        /** 默认设备：优先系统默认混音器的输入线，否则取第一个可用设备。 */
        fun defaultDevice(): String? {
            val devices = listDevices()
            return devices.firstOrNull { it.contains("默认") || it.contains("Default", ignoreCase = true) }
                ?: devices.firstOrNull()
        }
    }

    @Synchronized
    fun start(deviceName: String?, onFrame: (ShortArray) -> Unit, onError: (Throwable) -> Unit) {
        stop()
        val candidates =
            AudioSystem.getMixerInfo()
                .mapNotNull { runCatching { AudioSystem.getMixer(it) }.getOrNull() }
                .filter { m -> m.isLineSupported(DataLine.Info(TargetDataLine::class.java, format)) }
        if (candidates.isEmpty()) throw LineUnavailableException("找不到可用的麦克风输入设备")
        // 设备名可能因系统更新变化：优先精确匹配，匹配不到就回退到第一个可用输入，避免直接开不了课
        val mixer =
            candidates.firstOrNull { m -> !deviceName.isNullOrBlank() && m.mixerInfo.name == deviceName }
                ?: candidates.first()

        val info = DataLine.Info(TargetDataLine::class.java, format)
        val newLine = mixer.getLine(info) as TargetDataLine
        // 2 秒缓冲：16k * 2 bytes * 2s = 64000 bytes
        newLine.open(format, 64_000)
        newLine.start()
        line = newLine
        running = true
        val t =
            Thread {
                val bytes = ByteArray(FRAME_SAMPLES * 2)
                while (running) {
                    try {
                        val n = newLine.read(bytes, 0, bytes.size)
                        if (n <= 0) continue
                        if (paused) continue
                        val samples = ShortArray(n / 2)
                        for (i in samples.indices) {
                            samples[i] =
                                ((bytes[i * 2].toInt() and 0xff) or (bytes[i * 2 + 1].toInt() shl 8)).toShort()
                        }
                        onFrame(samples)
                    } catch (e: Throwable) {
                        if (running) onError(e)
                        break
                    }
                }
            }
        t.name = "ClassEcho-AudioCapture"
        t.isDaemon = true
        t.priority = Thread.MAX_PRIORITY
        thread = t
        t.start()
    }

    @Synchronized
    fun stop() {
        running = false
        paused = false
        runCatching { line?.stop() }
        runCatching { line?.close() }
        line = null
        thread?.let { runCatching { it.join(800) } }
        thread = null
    }

    val isRunning: Boolean get() = running
}
