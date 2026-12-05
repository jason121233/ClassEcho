package io.github.ztfang.eye.data.local.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.ztfang.eye.data.local.dao.HistoryDao
import io.github.ztfang.eye.data.local.dao.SessionDao
import io.github.ztfang.eye.data.local.entity.HistoryRecord
import io.github.ztfang.eye.data.local.entity.LectureSessionEntity
import io.github.ztfang.eye.data.local.entity.TranscriptSegmentEntity

@Database(
    entities = [HistoryRecord::class, LectureSessionEntity::class, TranscriptSegmentEntity::class],
    version = 3,
    // 导出 schema 到 data/schemas/：将来写 Migration 时才有历史基线可比对。
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun historyDao(): HistoryDao

    abstract fun sessionDao(): SessionDao

    companion object {
        /**
         * v1 → v2：为 `tb_history.timestamp` 增加索引。
         *
         * 索引名必须与 Room 生成的保持一致（`index_<表名>_<列名>`），
         * 否则迁移后 Room 校验实际 schema 时会判定不匹配并抛异常。
         */
        val MIGRATION_1_2: Migration =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE INDEX IF NOT EXISTS index_tb_history_timestamp ON tb_history(timestamp)")
                }
            }

        /** v2 → v3：新增课堂会话与转写段两张表，不动 tb_history。 */
        val MIGRATION_2_3: Migration =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `tb_lecture_session` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`courseName` TEXT NOT NULL, " +
                            "`startedAt` INTEGER NOT NULL, " +
                            "`endedAt` INTEGER, " +
                            "`durationMs` INTEGER NOT NULL, " +
                            "`audioPath` TEXT, " +
                            "`audioSizeBytes` INTEGER NOT NULL, " +
                            "`realtimeText` TEXT NOT NULL, " +
                            "`refinedText` TEXT, " +
                            "`summaryJson` TEXT, " +
                            "`configJson` TEXT NOT NULL, " +
                            "`status` TEXT NOT NULL, " +
                            "`rowCount` INTEGER NOT NULL)",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tb_lecture_session_startedAt` ON `tb_lecture_session` (`startedAt`)")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `tb_transcript_segment` (" +
                            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`sessionId` INTEGER NOT NULL, " +
                            "`startMs` INTEGER NOT NULL, " +
                            "`endMs` INTEGER NOT NULL, " +
                            "`text` TEXT NOT NULL, " +
                            "`refined` INTEGER NOT NULL)",
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_tb_transcript_segment_sessionId` ON `tb_transcript_segment` (`sessionId`)")
                }
            }
    }
}
