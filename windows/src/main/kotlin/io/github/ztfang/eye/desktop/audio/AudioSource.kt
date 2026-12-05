package io.github.ztfang.eye.desktop.audio

import java.io.File
import javax.sound.sampled.AudioSystem

/** 音频输入抽象：麦克风 / WAV 回放（端到端自检用）。 */
interface AudioSource {
    var paused: Boolean

    fun start(deviceName: String?, onFrame: (ShortArray) -> Unit, onError: (Throwable) -> Unit)

    fun stop()
}

class MicAudioSource : AudioSource {
    private val capture = AudioCapture()

    override var paused: Boolean
        get() = capture.paused
        set(value) {
            capture.paused = value
        }

    override fun start(deviceName: String?, onFrame: (ShortArray) -> Unit, onError: (Throwable) -> Unit) {
        capture.start(deviceName, onFrame, onError)
    }

    override fun stop() {
        capture.stop()
    }
}

/**
 * 把一个 16k 单声道 WAV 按 30ms 实时喂给会话引擎，用于无麦克风环境下的链路自检。
 * 文件播完后额外补 1 秒静音，让流式识别正常收口。
 */
class WavFileAudioSource(
    private val file: File,
    private val realtime: Boolean = true,
) : AudioSource {
    @Volatile
    override var paused: Boolean = false

    @Volatile
    private var running = false

    private var thread: Thread? = null

    override fun start(deviceName: String?, onFrame: (ShortArray) -> Unit, onError: (Throwable) -> Unit) {
        running = true
        val t =
            Thread {
                try {
                    val ais = AudioSystem.getAudioInputStream(file)
                    val bytes = ais.readBytes()
                    val samples = ShortArray(bytes.size / 2)
                    for (i in samples.indices) {
                        samples[i] = ((bytes[i * 2].toInt() and 0xff) or (bytes[i * 2 + 1].toInt() shl 8)).toShort()
                    }
                    var offset = 0
                    while (running && offset < samples.size) {
                        if (paused) {
                            Thread.sleep(20)
                            continue
                        }
                        val n = minOf(480, samples.size - offset)
                        onFrame(samples.copyOfRange(offset, offset + n))
                        offset += n
                        if (realtime) Thread.sleep(30)
                    }
                    // 末尾补静音，触发 endpoint
                    repeat(40) {
                        if (running) {
                            onFrame(ShortArray(480))
                            if (realtime) Thread.sleep(30)
                        }
                    }
                } catch (e: Throwable) {
                    if (running) onError(e)
                }
            }
        t.name = "ClassEcho-WavFileSource"
        t.isDaemon = true
        thread = t
        t.start()
    }

    override fun stop() {
        running = false
        runCatching { thread?.join(1000) }
        thread = null
    }
}
