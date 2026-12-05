package io.github.ztfang.eye.data.repository

import io.github.ztfang.eye.data.local.dao.SessionDao
import io.github.ztfang.eye.data.local.entity.LectureSessionEntity
import io.github.ztfang.eye.data.local.entity.TranscriptSegmentEntity
import io.github.ztfang.eye.domain.model.LectureSession
import io.github.ztfang.eye.domain.model.SessionConfig
import io.github.ztfang.eye.domain.model.SessionStatus
import io.github.ztfang.eye.domain.model.TranscriptSegment
import io.github.ztfang.eye.domain.repository.SessionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionRepositoryImpl
    @Inject
    constructor(
        private val dao: SessionDao,
    ) : SessionRepository {
        override fun observeSessions(): Flow<List<LectureSession>> =
            dao.observeSessions().map { list -> list.map { it.toDomain() } }

        override fun observeSession(id: Long): Flow<LectureSession?> =
            dao.observeSession(id).map { it?.toDomain() }

        override suspend fun getSession(id: Long): LectureSession? = dao.getSession(id)?.toDomain()

        override suspend fun getRecordingSessions(): List<LectureSession> =
            dao.getRecordingSessions().map { it.toDomain() }

        override suspend fun createSession(
            courseName: String,
            config: SessionConfig,
        ): Long =
            dao.insertSession(
                LectureSessionEntity(
                    courseName = courseName,
                    startedAt = System.currentTimeMillis(),
                    configJson = SessionConfigCodec.encode(config),
                    status = SessionStatus.RECORDING.name,
                ),
            )

        override suspend fun markStarted(id: Long) = dao.updateStatus(id, SessionStatus.RECORDING.name)

        override suspend fun updateStatus(
            id: Long,
            status: String,
        ) = dao.updateStatus(id, status)

        override suspend fun appendRealtimeText(
            id: Long,
            text: String,
            rowCount: Int,
        ) = dao.updateRealtimeText(id, text, rowCount)

        override suspend fun finishSession(
            id: Long,
            durationMs: Long,
            audioPath: String?,
            audioSizeBytes: Long,
            status: String,
        ) = dao.finishSession(id, System.currentTimeMillis(), durationMs, audioPath, audioSizeBytes, status)

        override suspend fun saveRefinedText(
            id: Long,
            text: String,
        ) = dao.updateRefinedText(id, text)

        override suspend fun saveSummary(
            id: Long,
            summaryJson: String,
        ) = dao.updateSummary(id, summaryJson)

        override suspend fun deleteAudio(id: Long) = dao.clearAudio(id)

        override suspend fun deleteSession(id: Long) {
            dao.deleteSegments(id)
            dao.deleteSession(id)
        }

        override suspend fun renameSession(
            id: Long,
            courseName: String,
        ) = dao.renameSession(id, courseName)

        override suspend fun addSegment(segment: TranscriptSegment) {
            dao.insertSegment(
                TranscriptSegmentEntity(
                    sessionId = segment.sessionId,
                    startMs = segment.startMs,
                    endMs = segment.endMs,
                    text = segment.text,
                    refined = segment.refined,
                ),
            )
        }

        override suspend fun clearRefinedSegments(sessionId: Long) = dao.deleteRefinedSegments(sessionId)

        override fun observeSegments(sessionId: Long): Flow<List<TranscriptSegment>> =
            dao.observeSegments(sessionId).map { list ->
                list.map {
                    TranscriptSegment(
                        sessionId = it.sessionId,
                        startMs = it.startMs,
                        endMs = it.endMs,
                        text = it.text,
                        refined = it.refined,
                    )
                }
            }

        private fun LectureSessionEntity.toDomain(): LectureSession =
            LectureSession(
                id = id,
                courseName = courseName,
                startedAt = startedAt,
                endedAt = endedAt,
                durationMs = durationMs,
                audioPath = audioPath,
                audioSizeBytes = audioSizeBytes,
                realtimeText = realtimeText,
                refinedText = refinedText,
                summaryJson = summaryJson,
                config = SessionConfigCodec.decode(configJson),
                status =
                    runCatching { SessionStatus.valueOf(status) }
                        .getOrDefault(SessionStatus.REVIEW),
                rowCount = rowCount,
            )
    }
