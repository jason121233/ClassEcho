package io.github.ztfang.eye.desktop

import io.github.ztfang.eye.desktop.audio.WavFileAudioSource
import io.github.ztfang.eye.desktop.asr.DesktopAsrEngine
import io.github.ztfang.eye.desktop.asr.DesktopCloudTranscriber
import io.github.ztfang.eye.desktop.data.DesktopSessionRepository
import io.github.ztfang.eye.desktop.data.DesktopSettingsRepository
import io.github.ztfang.eye.desktop.session.ClassroomEngine
import io.github.ztfang.eye.domain.engine.translation.TranslationEngine
import io.github.ztfang.eye.domain.model.PostSessionTasks
import io.github.ztfang.eye.domain.model.SessionConfig
import io.github.ztfang.eye.domain.model.TranslationEngine as AppTranslationEngine
import io.github.ztfang.eye.domain.usecase.qa.QuestionAnswerUseCase
import io.github.ztfang.eye.domain.usecase.summary.SummarizeLectureUseCase
import io.github.ztfang.eye.domain.usecase.translation.TranslateUseCase
import io.github.ztfang.eye.engine.qa.LlmQuestionAnswerEngine
import io.github.ztfang.eye.engine.summary.LlmSummaryEngine
import io.github.ztfang.eye.engine.translation.llm.LLMClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.io.File

/**
 * 端到端自检：WAV 回放 → Silero VAD → Sherpa ASR → 字幕落库 → WAV 录音 → Markdown 导出。
 * 不需要麦克风、不需要任何 API Key。
 */
fun main() =
    runBlocking {
        val root = File("C:\\dev\\class-echo\\windows\\build\\e2e").apply { deleteRecursively(); mkdirs() }
        val settings = DesktopSettingsRepository(File(root, "settings.json"))
        val sessions = DesktopSessionRepository(File(root, "e2e.db"))
        val http = OkHttpClient()
        val llm = LLMClient(settings, http)

        val engine =
            ClassroomEngine(
                settings = settings,
                sessions = sessions,
                asr = DesktopAsrEngine(),
                qa = QuestionAnswerUseCase(LlmQuestionAnswerEngine(llm)),
                translate =
                    TranslateUseCase(
                        emptyMap<AppTranslationEngine, TranslationEngine>(),
                    ),
                summarizer = SummarizeLectureUseCase(LlmSummaryEngine(llm)),
                transcriber = DesktopCloudTranscriber(settings, http),
                audioSource = WavFileAudioSource(File("test-zh.wav"), realtime = true),
            )

        val config = SessionConfig(recordAudio = true, transcribe = true, liveTranslation = false, liveQa = false)
        val id = engine.start(config, "E2E 软件工程", null).getOrThrow()
        println("session started id=$id")

        withTimeout(30_000) {
            engine.state.first { it.partialText.isNotEmpty() || it.lines.isNotEmpty() }
        }
        println("first partial: ${engine.state.value.partialText.ifBlank { engine.state.value.lines.firstOrNull()?.sourceText }}")
        delay(4_000)
        println("lines now = ${engine.state.value.lines.size}, partial=${engine.state.value.partialText}")

        engine.finishSession(PostSessionTasks.NONE).getOrThrow()
        val session = sessions.getSession(id) ?: error("session missing")
        println("rows=${session.rowCount} duration=${session.durationMs} audio=${session.audioPath} size=${session.audioSizeBytes}")
        println("realtime text:\n${session.realtimeText}")

        check(session.realtimeText.length >= 6) { "ASR produced too little text: '${session.realtimeText}'" }
        check(session.realtimeText.contains("软件") || session.realtimeText.contains("阶段")) {
            "ASR text unexpected: ${session.realtimeText}"
        }
        check(session.audioPath != null && File(session.audioPath!!).isFile) { "recording missing" }
        check(session.audioSizeBytes > 44) { "recording empty" }

        val md = engine.exportMarkdown(id).getOrThrow()
        println("markdown=$md size=${File(md).length()}")
        check(File(md).readText().contains("E2E 软件工程"))

        println("SESSION E2E PASSED")
    }
