package io.github.ztfang.eye.desktop

import io.github.ztfang.eye.data.repository.SummaryCodec
import io.github.ztfang.eye.desktop.audio.WavRecorder
import io.github.ztfang.eye.desktop.data.DesktopSettingsRepository
import io.github.ztfang.eye.desktop.data.DesktopSessionRepository
import io.github.ztfang.eye.domain.model.KeyPoint
import io.github.ztfang.eye.domain.model.LectureSummary
import io.github.ztfang.eye.domain.model.SessionConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.math.sin

/** 开发期数据层自检：录音 WAV、SQLite、设置加密、总结编解码。 */
fun main() =
    runBlocking {
        val root = File("C:\\dev\\class-echo\\windows\\build\\devcheck").apply { deleteRecursively(); mkdirs() }
        println("== WAV recorder ==")
        val rec = WavRecorder()
        rec.start(999, File(root, "rec")).getOrThrow()
        val frames = 16_000 * 3 / 480
        repeat(frames) { f ->
            val buf = ShortArray(480) { i ->
                (sin(2 * Math.PI * 440 * (f * 480 + i) / 16000.0) * 8000).toInt().toShort()
            }
            rec.write(buf)
        }
        val result = rec.finish().getOrThrow()
        println("recording=${result.filePath} duration=${result.durationMs} size=${result.sizeBytes}")
        check(result.durationMs in 2_900..3_100) { "duration wrong: ${result.durationMs}" }
        val bytes = File(result.filePath).readBytes()
        check(String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") { "bad wav header" }
        check(bytes.size.toLong() == 44 + 16_000L * 2 * 3) { "bad wav size ${bytes.size}" }

        println("== SQLite repository ==")
        val repo = DesktopSessionRepository(File(root, "test.db"))
        val id = repo.createSession("软件工程", SessionConfig.FULL)
        repo.appendRealtimeText(id, "第一句\n第二句", 2)
        repo.addSegment(io.github.ztfang.eye.domain.model.TranscriptSegment(sessionId = id, startMs = 0, endMs = 1000, text = "第一句", refined = false))
        repo.finishSession(id, 65_000, result.filePath, result.sizeBytes, "REVIEW")
        val session = repo.getSession(id) ?: error("session lost")
        println("session=${session.courseName} rows=${session.rowCount} text=${session.realtimeText.replace("\n", " / ")}")
        check(session.realtimeText.contains("第二句"))
        val segs = repo.observeSegments(id).first()
        check(segs.size == 1 && segs.first().text == "第一句") { "segment lost" }

        println("== Settings + DPAPI ==")
        val settingsFile = File(root, "settings.json")
        val settings = DesktopSettingsRepository(settingsFile)
        settings.setOpenAiKey("sk-test-123456")
        settings.setLlmUrl("https://api.deepseek.com/v1")
        settings.setLlmModel("deepseek-chat")
        val raw = settingsFile.readText()
        println("raw contains plaintext key? ${raw.contains("sk-test-123456")}")
        check(!raw.contains("sk-test-123456")) { "API key stored in plaintext!" }
        val reloaded = DesktopSettingsRepository(settingsFile)
        val key = reloaded.openAiKey.first()
        println("decrypted key = $key")
        check(key == "sk-test-123456")

        println("== Summary codec ==")
        val summary =
            LectureSummary(
                title = "软件工程导论",
                outline = listOf("需求分析", "设计", "测试"),
                keyPoints = listOf(KeyPoint("瀑布模型强调阶段评审", "12:30")),
                formulas = listOf("E = mc^2"),
                assignments = listOf("阅读第 3 章"),
                questionsAsked = listOf("什么是软件生命周期？"),
                unclear = listOf("考试范围未说明"),
            )
        val encoded = SummaryCodec.encode(summary)
        val decoded = SummaryCodec.decode(encoded)
        check(decoded.title == summary.title && decoded.keyPoints.first().timestamp == "12:30")
        println("summary ok, json=${encoded.length} chars")

        println("ALL DEV CHECKS PASSED")
    }
