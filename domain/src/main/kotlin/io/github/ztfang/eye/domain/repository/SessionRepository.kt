package io.github.ztfang.eye.domain.repository

import io.github.ztfang.eye.domain.model.LectureSession
import io.github.ztfang.eye.domain.model.SessionConfig
import io.github.ztfang.eye.domain.model.TranscriptSegment
import kotlinx.coroutines.flow.Flow

/** 课程会话仓储：实时稿、精修稿、总结、音频路径统一从这里进出。 */
interface SessionRepository {
    fun observeSessions(): Flow<List<LectureSession>>

    fun observeSession(id: Long): Flow<LectureSession?>

    suspend fun getSession(id: Long): LectureSession?

    /** 进程被杀后遗留的“录制中”会话（启动时恢复用）。 */
    suspend fun getRecordingSessions(): List<LectureSession>

    suspend fun createSession(
        courseName: String,
        config: SessionConfig,
    ): Long

    suspend fun markStarted(id: Long)

    suspend fun updateStatus(
        id: Long,
        status: String,
    )

    suspend fun appendRealtimeText(
        id: Long,
        text: String,
        rowCount: Int,
    )

    suspend fun finishSession(
        id: Long,
        durationMs: Long,
        audioPath: String?,
        audioSizeBytes: Long,
        status: String = "REVIEW",
    )

    suspend fun saveRefinedText(
        id: Long,
        text: String,
    )

    suspend fun saveSummary(
        id: Long,
        summaryJson: String,
    )

    suspend fun deleteAudio(id: Long)

    suspend fun deleteSession(id: Long)

    /** 重命名课程（详情页“更多 → 重命名”）。 */
    suspend fun renameSession(
        id: Long,
        courseName: String,
    )

    suspend fun addSegment(segment: TranscriptSegment)

    suspend fun clearRefinedSegments(sessionId: Long)

    fun observeSegments(sessionId: Long): Flow<List<TranscriptSegment>>
}
