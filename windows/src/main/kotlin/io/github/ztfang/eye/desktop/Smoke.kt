package io.github.ztfang.eye.desktop

import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import javax.sound.sampled.AudioSystem

/** 开发期冒烟测试：验证 Windows 原生库、X-ASR 模型、Silero VAD 是否可用。 */
fun main() {
    val modelId = "sherpa-onnx-x-asr-960ms-streaming-zipformer-transducer-zh-en-punct-int8-2026-06-05"
    val dir = AppPaths.bundledModelDir(modelId)
    println("model dir = ${dir.absolutePath} exists=${dir.isDirectory}")
    require(dir.isDirectory) { "model not found" }

    val config =
        OnlineRecognizerConfig(
            modelConfig =
                OnlineModelConfig(
                    transducer =
                        OnlineTransducerModelConfig(
                            encoder = File(dir, "encoder.int8.onnx").absolutePath,
                            decoder = File(dir, "decoder.onnx").absolutePath,
                            joiner = File(dir, "joiner.int8.onnx").absolutePath,
                        ),
                    tokens = File(dir, "tokens.txt").absolutePath,
                    numThreads = 2,
                    modelType = "zipformer2",
                    provider = "cpu",
                    debug = false,
                ),
            enableEndpoint = true,
            decodingMethod = "greedy_search",
            endpointConfig =
                EndpointConfig(
                    rule1 = EndpointRule(false, 2.5f, 0f),
                    rule2 = EndpointRule(true, 1.8f, 0f),
                    rule3 = EndpointRule(false, 0f, 30f),
                ),
        )

    val t0 = System.currentTimeMillis()
    val recognizer = OnlineRecognizer(config)
    println("recognizer loaded in ${System.currentTimeMillis() - t0} ms")

    val stream = recognizer.createStream()
    val wav = File("test-zh.wav")
    val ais = AudioSystem.getAudioInputStream(wav)
    println("wav format = ${ais.format}")
    val bytes = ais.readBytes()
    val shorts = ShortArray(bytes.size / 2) { i ->
        ((bytes[i * 2].toInt() and 0xff) or (bytes[i * 2 + 1].toInt() shl 8)).toShort()
    }

    var last = ""
    var i = 0
    while (i < shorts.size) {
        val n = minOf(480, shorts.size - i)
        val frame = shorts.copyOfRange(i, i + n)
        val f = FloatArray(n) { frame[it] / 32768.0f }
        stream.acceptWaveform(f, 16000)
        while (recognizer.isReady(stream)) recognizer.decode(stream)
        val text = recognizer.getResult(stream).text.trim()
        if (text.isNotEmpty() && text != last) {
            println("partial: $text")
            last = text
        }
        if (recognizer.isEndpoint(stream)) {
            println("FINAL: $text")
            recognizer.reset(stream)
            last = ""
        }
        i += n
    }
    // flush
    stream.acceptWaveform(FloatArray(8000), 16000)
    while (recognizer.isReady(stream)) recognizer.decode(stream)
    println("TAIL: ${recognizer.getResult(stream).text.trim()}")
    recognizer.release()
    println("asr ok")

    // VAD 冒烟
    val vadFile = AppPaths.sileroVadModel()
    println("vad model = ${vadFile.absolutePath} exists=${vadFile.isFile}")
    if (vadFile.isFile) {
        val vad =
            Vad(
                VadModelConfig(
                    sileroVadModelConfig =
                        SileroVadModelConfig(
                            model = vadFile.absolutePath,
                            threshold = 0.5f,
                            minSilenceDuration = 0.25f,
                            minSpeechDuration = 0.25f,
                            windowSize = 512,
                        ),
                    sampleRate = 16000,
                    numThreads = 1,
                    provider = "cpu",
                ),
            )
        var speechFrames = 0
        var j = 0
        while (j + 512 <= shorts.size) {
            val f = FloatArray(512) { shorts[j + it] / 32768.0f }
            vad.acceptWaveform(f)
            if (vad.isSpeechDetected()) speechFrames++
            j += 512
        }
        println("vad speech frames = $speechFrames / ${j / 512}")
        vad.release()
        println("vad ok")
    }
}
