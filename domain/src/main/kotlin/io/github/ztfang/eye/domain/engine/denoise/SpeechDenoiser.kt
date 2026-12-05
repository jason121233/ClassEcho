package io.github.ztfang.eye.domain.engine.denoise

import io.github.ztfang.eye.domain.model.DenoiseMode

/**
 * 降噪引擎。只处理 VAD 命中后的语音段，录音永远走原始流。
 * 实现不可用时必须返回 [isAvailable] = false，由 UI 置灰，不能静默假装开了。
 */
interface SpeechDenoiser {
    val isAvailable: Boolean

    suspend fun prepare(mode: DenoiseMode): Result<Unit>

    /** 输入输出均为 16 kHz 单声道 Float PCM（[-1, 1]）。 */
    fun process(samples: FloatArray): FloatArray

    fun reset()

    suspend fun release()
}
