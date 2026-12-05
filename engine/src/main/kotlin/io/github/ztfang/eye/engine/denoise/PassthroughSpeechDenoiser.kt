package io.github.ztfang.eye.engine.denoise

import io.github.ztfang.eye.domain.engine.denoise.SpeechDenoiser
import io.github.ztfang.eye.domain.model.DenoiseMode
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 降噪占位实现。
 *
 * 当前 vendored 的 sherpa-onnx Kotlin 绑定只包含 ASR / VAD，不含 OnlineSpeechDenoiser，
 * 因此 GTCRN / DPDFNet2 两个档位先明确标记为「不可用」，UI 置灰。
 * 绝不假装开了降噪——那会让用户以为识别变好，实际只是心理作用。
 *
 * 接入真实模型时只需替换本类：保持 [SpeechDenoiser] 接口不变，
 * 在 [prepare] 中加载 engine/src/main/assets 下的 .onnx 即可。
 */
@Singleton
class PassthroughSpeechDenoiser
    @Inject
    constructor() : SpeechDenoiser {
        override val isAvailable: Boolean = false

        override suspend fun prepare(mode: DenoiseMode): Result<Unit> =
            if (mode == DenoiseMode.OFF) {
                Result.success(Unit)
            } else {
                Result.failure(UnsupportedOperationException("当前版本未集成 $mode 降噪模型"))
            }

        override fun process(samples: FloatArray): FloatArray = samples

        override fun reset() = Unit

        override suspend fun release() = Unit
    }
