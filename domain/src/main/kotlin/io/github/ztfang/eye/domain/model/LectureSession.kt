package io.github.ztfang.eye.domain.model

/** 会话状态机：与工程书 §4.5 对应。 */
enum class SessionStatus {
    RECORDING,
    FINALIZING,
    REVIEW,
    FAILED,
}

/**
 * 一节课 = 一个 Session。音频、实时文本、精修文本、总结都挂在它下面。
 */
data class LectureSession(
    val id: Long,
    val courseName: String,
    val startedAt: Long,
    val endedAt: Long?,
    val durationMs: Long,
    val audioPath: String?,
    val audioSizeBytes: Long,
    val realtimeText: String,
    val refinedText: String?,
    val summaryJson: String?,
    val config: SessionConfig,
    val status: SessionStatus = SessionStatus.REVIEW,
    /** 实时稿里收口出的句子数量。 */
    val rowCount: Int = 0,
)

/** 双轨文本中的一段，带时间戳。 */
data class TranscriptSegment(
    val sessionId: Long = 0L,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val refined: Boolean = false,
)

/** 录音结束后的产物。 */
data class RecordingResult(
    val filePath: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val sampleRate: Int,
    val shardPaths: List<String> = emptyList(),
)

/** 云端整段识别的产物。 */
data class CloudTranscript(
    val text: String,
    val segments: List<TranscriptSegment>,
    val provider: String,
    val costEstimateYuan: Double = 0.0,
)
