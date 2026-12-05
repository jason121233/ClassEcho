package io.github.ztfang.eye.domain.recording

import io.github.ztfang.eye.domain.model.RecordingResult

/**
 * 课堂录音写入器。
 *
 * 约束：
 * - [write] 必须非阻塞，队列溢出丢最旧帧并计数（丢录音是严重错误，要告警）。
 * - 不能使用 MediaRecorder（独占麦克风），必须由同一个 AudioRecord 扇出。
 * - 分片写入，进程被杀后保留已完成分片。
 */
interface RecordingWriter {
    suspend fun start(
        sessionId: Long,
        sampleRate: Int,
        bitRate: Int = 64_000,
    ): Result<Unit>

    fun write(frame: ShortArray)

    suspend fun finish(): Result<RecordingResult>

    /** 异常中断时保留已完成分片。 */
    suspend fun abort()

    /** 已丢弃帧数量，用于 UI 告警。 */
    fun droppedFrames(): Long

    /** 已经写入的 PCM 帧数，用于估算时长。 */
    fun writtenSamples(): Long
}
