package io.github.ztfang.eye.desktop.data

import io.github.ztfang.eye.data.repository.SessionConfigCodec
import io.github.ztfang.eye.domain.model.LectureSession
import io.github.ztfang.eye.domain.model.SessionConfig
import io.github.ztfang.eye.domain.model.SessionStatus
import io.github.ztfang.eye.domain.model.TranscriptSegment
import io.github.ztfang.eye.domain.repository.SessionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet

/**
 * SQLite 版课程仓储，对应安卓版的 Room。
 *
 * 表结构与实体字段保持一致；文本每次收口一行就落库，进程意外退出最多丢最后一行。
 */
class DesktopSessionRepository(
    databaseFile: File,
) : SessionRepository {
    private val lock = Any()
    private val conn: Connection

    private val sessions = MutableStateFlow<List<LectureSession>>(emptyList())
    private val segments = MutableStateFlow<Map<Long, List<TranscriptSegment>>>(emptyMap())

    init {
        databaseFile.parentFile?.mkdirs()
        Class.forName("org.sqlite.JDBC")
        conn = DriverManager.getConnection("jdbc:sqlite:${databaseFile.absolutePath}")
        conn.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=WAL")
            st.execute("PRAGMA synchronous=NORMAL")
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS sessions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    course_name TEXT NOT NULL,
                    started_at INTEGER NOT NULL,
                    ended_at INTEGER,
                    duration_ms INTEGER NOT NULL DEFAULT 0,
                    audio_path TEXT,
                    audio_size_bytes INTEGER NOT NULL DEFAULT 0,
                    realtime_text TEXT NOT NULL DEFAULT '',
                    refined_text TEXT,
                    summary_json TEXT,
                    config_json TEXT NOT NULL,
                    status TEXT NOT NULL,
                    row_count INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent(),
            )
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS segments (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    session_id INTEGER NOT NULL,
                    start_ms INTEGER NOT NULL DEFAULT 0,
                    end_ms INTEGER NOT NULL DEFAULT 0,
                    text TEXT NOT NULL,
                    refined INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent(),
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_segments_session ON segments(session_id)")
        }
        refreshSessions()
    }

    // ---------------- 查询 ----------------

    private fun <T> query(sql: String, block: (ResultSet) -> T): T =
        synchronized(lock) {
            conn.createStatement().use { st ->
                st.executeQuery(sql).use { rs -> block(rs) }
            }
        }

    private fun readSessions(where: String = ""): List<LectureSession> =
        query("SELECT * FROM sessions $where ORDER BY started_at DESC") { rs ->
            buildList {
                while (rs.next()) add(rs.toSession())
            }
        }

    private fun ResultSet.toSession(): LectureSession {
        val status =
            runCatching { SessionStatus.valueOf(getString("status")) }.getOrDefault(SessionStatus.REVIEW)
        return LectureSession(
            id = getLong("id"),
            courseName = getString("course_name"),
            startedAt = getLong("started_at"),
            endedAt = getLongOrNull("ended_at"),
            durationMs = getLong("duration_ms"),
            audioPath = getString("audio_path"),
            audioSizeBytes = getLong("audio_size_bytes"),
            realtimeText = getString("realtime_text") ?: "",
            refinedText = getString("refined_text"),
            summaryJson = getString("summary_json"),
            config = SessionConfigCodec.decode(getString("config_json")),
            status = status,
            rowCount = getInt("row_count"),
        )
    }

    private fun ResultSet.getLongOrNull(column: String): Long? {
        val v = getLong(column)
        return if (wasNull()) null else v
    }

    private fun refreshSessions() {
        sessions.value = readSessions()
    }

    override fun observeSessions(): Flow<List<LectureSession>> = sessions

    override fun observeSession(id: Long): Flow<LectureSession?> = sessions.map { list -> list.find { it.id == id } }

    override suspend fun getSession(id: Long): LectureSession? = synchronized(lock) { readSessions("WHERE id=$id").firstOrNull() }

    override suspend fun getRecordingSessions(): List<LectureSession> =
        synchronized(lock) { readSessions("WHERE status='RECORDING'") }

    // ---------------- 写入 ----------------

    private fun exec(sql: String, vararg args: Any?) {
        synchronized(lock) {
            conn.prepareStatement(sql).use { ps ->
                args.forEachIndexed { i, v -> ps.setObject(i + 1, v) }
                ps.executeUpdate()
            }
        }
    }

    override suspend fun createSession(courseName: String, config: SessionConfig): Long {
        synchronized(lock) {
            conn.prepareStatement(
                """
                INSERT INTO sessions(course_name, started_at, duration_ms, audio_size_bytes,
                    realtime_text, config_json, status, row_count)
                VALUES (?, ?, 0, 0, '', ?, 'RECORDING', 0)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, courseName)
                ps.setLong(2, System.currentTimeMillis())
                ps.setString(3, SessionConfigCodec.encode(config))
                ps.executeUpdate()
            }
            val id =
                conn.createStatement().use { st ->
                    st.executeQuery("SELECT last_insert_rowid()").use { rs -> rs.next(); rs.getLong(1) }
                }
            refreshSessions()
            return id
        }
    }

    override suspend fun markStarted(id: Long) = exec("UPDATE sessions SET status='RECORDING' WHERE id=?", id)

    override suspend fun updateStatus(id: Long, status: String) {
        exec("UPDATE sessions SET status=? WHERE id=?", status, id)
        refreshSessions()
    }

    override suspend fun appendRealtimeText(id: Long, text: String, rowCount: Int) {
        exec("UPDATE sessions SET realtime_text=?, row_count=? WHERE id=?", text, rowCount, id)
        sessions.update { list -> list.map { if (it.id == id) it.copy(realtimeText = text, rowCount = rowCount) else it } }
    }

    override suspend fun finishSession(
        id: Long,
        durationMs: Long,
        audioPath: String?,
        audioSizeBytes: Long,
        status: String,
    ) {
        exec(
            "UPDATE sessions SET ended_at=?, duration_ms=?, audio_path=?, audio_size_bytes=?, status=? WHERE id=?",
            System.currentTimeMillis(),
            durationMs,
            audioPath,
            audioSizeBytes,
            status,
            id,
        )
        refreshSessions()
    }

    override suspend fun saveRefinedText(id: Long, text: String) {
        exec("UPDATE sessions SET refined_text=? WHERE id=?", text, id)
        sessions.update { list -> list.map { if (it.id == id) it.copy(refinedText = text) else it } }
    }

    override suspend fun saveSummary(id: Long, summaryJson: String) {
        exec("UPDATE sessions SET summary_json=? WHERE id=?", summaryJson, id)
        sessions.update { list -> list.map { if (it.id == id) it.copy(summaryJson = summaryJson) else it } }
    }

    override suspend fun deleteAudio(id: Long) {
        exec("UPDATE sessions SET audio_path=NULL, audio_size_bytes=0 WHERE id=?", id)
        sessions.update { list -> list.map { if (it.id == id) it.copy(audioPath = null, audioSizeBytes = 0) else it } }
    }

    override suspend fun deleteSession(id: Long) {
        exec("DELETE FROM segments WHERE session_id=?", id)
        exec("DELETE FROM sessions WHERE id=?", id)
        refreshSessions()
    }

    override suspend fun renameSession(id: Long, courseName: String) {
        exec("UPDATE sessions SET course_name=? WHERE id=?", courseName, id)
        sessions.update { list -> list.map { if (it.id == id) it.copy(courseName = courseName) else it } }
    }

    override suspend fun addSegment(segment: TranscriptSegment) {
        exec(
            "INSERT INTO segments(session_id, start_ms, end_ms, text, refined) VALUES (?,?,?,?,?)",
            segment.sessionId,
            segment.startMs,
            segment.endMs,
            segment.text,
            if (segment.refined) 1 else 0,
        )
        loadSegments(segment.sessionId)
    }

    override suspend fun clearRefinedSegments(sessionId: Long) {
        exec("DELETE FROM segments WHERE session_id=? AND refined=1", sessionId)
        loadSegments(sessionId)
    }

    private fun loadSegments(sessionId: Long) {
        val list =
            query("SELECT * FROM segments WHERE session_id=$sessionId ORDER BY start_ms ASC") { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            TranscriptSegment(
                                sessionId = rs.getLong("session_id"),
                                startMs = rs.getLong("start_ms"),
                                endMs = rs.getLong("end_ms"),
                                text = rs.getString("text"),
                                refined = rs.getInt("refined") != 0,
                            ),
                        )
                    }
                }
            }
        segments.update { it + (sessionId to list) }
    }

    override fun observeSegments(sessionId: Long): Flow<List<TranscriptSegment>> {
        if (segments.value[sessionId] == null) loadSegments(sessionId)
        return segments.map { it[sessionId].orEmpty() }
    }
}
