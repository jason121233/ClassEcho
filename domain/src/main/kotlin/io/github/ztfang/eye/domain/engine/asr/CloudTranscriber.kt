package io.github.ztfang.eye.domain.engine.asr

import io.github.ztfang.eye.domain.model.CloudTranscript

/** 云端 OpenAI 兼容 /audio/transcriptions 客户端。 */
interface CloudTranscriber {
    suspend fun isConfigured(): Boolean

    /**
     * 上传整段音频，返回带时间戳的全文。
     * 内部负责 > 25 MB 的自动切片与顺序上传。
     */
    suspend fun transcribeFile(
        filePath: String,
        language: String? = null,
        onProgress: (Float) -> Unit = {},
    ): Result<CloudTranscript>
}
