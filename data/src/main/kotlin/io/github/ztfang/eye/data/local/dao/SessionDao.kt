package io.github.ztfang.eye.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import io.github.ztfang.eye.data.local.entity.LectureSessionEntity
import io.github.ztfang.eye.data.local.entity.TranscriptSegmentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Query("SELECT * FROM tb_lecture_session ORDER BY startedAt DESC")
    fun observeSessions(): Flow<List<LectureSessionEntity>>

    @Query("SELECT * FROM tb_lecture_session WHERE id = :id")
    fun observeSession(id: Long): Flow<LectureSessionEntity?>

    @Query("SELECT * FROM tb_lecture_session WHERE id = :id")
    suspend fun getSession(id: Long): LectureSessionEntity?

    /** 进程被杀后遗留的“录制中”会话，用于启动时恢复分片。 */
    @Query("SELECT * FROM tb_lecture_session WHERE status = 'RECORDING'")
    suspend fun getRecordingSessions(): List<LectureSessionEntity>

    @Insert
    suspend fun insertSession(session: LectureSessionEntity): Long

    @Query("UPDATE tb_lecture_session SET status = :status WHERE id = :id")
    suspend fun updateStatus(
        id: Long,
        status: String,
    )

    @Query("UPDATE tb_lecture_session SET realtimeText = :text, rowCount = :rowCount WHERE id = :id")
    suspend fun updateRealtimeText(
        id: Long,
        text: String,
        rowCount: Int,
    )

    @Query(
        "UPDATE tb_lecture_session SET endedAt = :endedAt, durationMs = :durationMs, " +
            "audioPath = :audioPath, audioSizeBytes = :audioSizeBytes, status = :status WHERE id = :id",
    )
    suspend fun finishSession(
        id: Long,
        endedAt: Long,
        durationMs: Long,
        audioPath: String?,
        audioSizeBytes: Long,
        status: String,
    )

    @Query("UPDATE tb_lecture_session SET refinedText = :text WHERE id = :id")
    suspend fun updateRefinedText(
        id: Long,
        text: String,
    )

    @Query("UPDATE tb_lecture_session SET summaryJson = :json WHERE id = :id")
    suspend fun updateSummary(
        id: Long,
        json: String,
    )

    @Query("UPDATE tb_lecture_session SET audioPath = NULL, audioSizeBytes = 0 WHERE id = :id")
    suspend fun clearAudio(id: Long)

    @Query("DELETE FROM tb_lecture_session WHERE id = :id")
    suspend fun deleteSession(id: Long)

    @Query("UPDATE tb_lecture_session SET courseName = :courseName WHERE id = :id")
    suspend fun renameSession(
        id: Long,
        courseName: String,
    )

    @Query("DELETE FROM tb_transcript_segment WHERE sessionId = :id")
    suspend fun deleteSegments(id: Long)

    @Query("DELETE FROM tb_transcript_segment WHERE sessionId = :id AND refined = 1")
    suspend fun deleteRefinedSegments(id: Long)

    @Insert
    suspend fun insertSegment(segment: TranscriptSegmentEntity)

    @Query("SELECT * FROM tb_transcript_segment WHERE sessionId = :sessionId ORDER BY startMs ASC")
    fun observeSegments(sessionId: Long): Flow<List<TranscriptSegmentEntity>>
}
