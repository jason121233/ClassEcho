package io.github.ztfang.eye.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 一节课的持久化记录。configJson 保存两层开关快照，回放时按当时的配置还原。 */
@Entity(
    tableName = "tb_lecture_session",
    indices = [Index("startedAt")],
)
data class LectureSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseName: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val durationMs: Long = 0,
    val audioPath: String? = null,
    val audioSizeBytes: Long = 0,
    val realtimeText: String = "",
    val refinedText: String? = null,
    val summaryJson: String? = null,
    val configJson: String = "{}",
    val status: String = "REVIEW",
    val rowCount: Int = 0,
)

/** 带时间戳的转写段，供双轨对照与云端精修回填。 */
@Entity(
    tableName = "tb_transcript_segment",
    indices = [Index("sessionId")],
)
data class TranscriptSegmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val refined: Boolean = false,
)
