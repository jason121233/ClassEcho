package io.github.ztfang.eye.desktop

import io.github.ztfang.eye.desktop.audio.AudioCapture
import kotlin.math.abs
import kotlin.math.sqrt

/** 麦克风自检：列设备、采 2 秒、打印峰值/RMS。用于交付前确认本机输入链路。 */
fun main() {
    val devices = AudioCapture.listDevices()
    println("mic devices (${devices.size}):")
    devices.forEach { println("  - $it") }
    val default = AudioCapture.defaultDevice()
    println("default: $default")
    check(!default.isNullOrBlank()) { "没有可用麦克风" }

    val capture = AudioCapture()
    var frames = 0
    var peak = 0
    var sumSq = 0.0
    var samples = 0
    val done = Object()
    capture.start(
        default,
        onFrame = { frame ->
            frames++
            frame.forEach { s ->
                val v = abs(s.toInt())
                if (v > peak) peak = v
                sumSq += s.toDouble() * s.toDouble()
                samples++
            }
        },
        onError = { println("capture error: $it") },
    )
    Thread.sleep(2_000)
    capture.stop()
    synchronized(done) {}
    val rms = if (samples > 0) sqrt(sumSq / samples) else 0.0
    println("frames=$frames samples=$samples peak=$peak rms=${"%.1f".format(rms)}")
    check(frames > 0) { "两秒内没有收到音频帧" }
    println("MIC CHECK PASSED")
}
