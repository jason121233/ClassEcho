package io.github.ztfang.eye.desktop.asr

import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

/**
 * Silero VAD 封装（sherpa-onnx 内置）。窗口 512 samples，帧 480 samples 时内部攒窗。
 * 参数与安卓版一致：阈值 0.35、最小语音 0.20s、最小静音 0.25s、最长语音 30s。
 */
class SileroVad(modelFile: File) {
    private val lock = Any()
    private val vad: Vad? =
        try {
            Vad(
                VadModelConfig(
                    sileroVadModelConfig =
                        SileroVadModelConfig(
                            model = modelFile.absolutePath,
                            threshold = 0.35f,
                            minSilenceDuration = 0.25f,
                            minSpeechDuration = 0.20f,
                            windowSize = 512,
                            maxSpeechDuration = 30.0f,
                        ),
                    sampleRate = 16000,
                    numThreads = 1,
                    provider = "cpu",
                    debug = false,
                ),
            )
        } catch (e: Throwable) {
            System.err.println("SileroVad init failed: ${e.message}")
            null
        }

    private val buffer = FloatArray(512 * 2)
    private var bufferOffset = 0
    private var normalized = FloatArray(480)
    private val window = FloatArray(512)

    @Volatile
    private var speech = false

    fun process(samples: ShortArray): Boolean {
        val v = vad ?: return true
        synchronized(lock) {
            try {
                if (normalized.size < samples.size) normalized = FloatArray(samples.size)
                for (i in samples.indices) normalized[i] = samples[i] / 32768.0f
                var offset = 0
                while (offset < samples.size) {
                    val n = minOf(512 - bufferOffset, samples.size - offset)
                    System.arraycopy(normalized, offset, buffer, bufferOffset, n)
                    bufferOffset += n
                    offset += n
                    if (bufferOffset >= 512) {
                        System.arraycopy(buffer, 0, window, 0, 512)
                        v.acceptWaveform(window)
                        speech = v.isSpeechDetected()
                        bufferOffset = 0
                    }
                }
                return speech
            } catch (e: Exception) {
                return true
            }
        }
    }

    fun release() {
        runCatching { vad?.release() }
    }
}
