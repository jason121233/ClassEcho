package io.github.ztfang.eye.desktop.session

import io.github.ztfang.eye.data.repository.SummaryCodec
import io.github.ztfang.eye.desktop.AppPaths
import io.github.ztfang.eye.desktop.audio.AudioSource
import io.github.ztfang.eye.desktop.audio.MicAudioSource
import io.github.ztfang.eye.desktop.audio.WavRecorder
import io.github.ztfang.eye.desktop.asr.DesktopAsrEngine
import io.github.ztfang.eye.desktop.asr.SileroVad
import io.github.ztfang.eye.desktop.data.DesktopSessionRepository
import io.github.ztfang.eye.desktop.data.DesktopSettingsRepository
import io.github.ztfang.eye.desktop.model.ModelManager
import io.github.ztfang.eye.domain.engine.asr.CloudTranscriber
import io.github.ztfang.eye.domain.model.LectureSession
import io.github.ztfang.eye.domain.model.LectureSummary
import io.github.ztfang.eye.domain.model.PostSessionTasks
import io.github.ztfang.eye.domain.model.QaResult
import io.github.ztfang.eye.domain.model.SessionConfig
import io.github.ztfang.eye.domain.model.SubtitleLine
import io.github.ztfang.eye.domain.model.SubtitleType
import io.github.ztfang.eye.domain.model.TranscriptSegment
import io.github.ztfang.eye.domain.repository.SessionRepository
import io.github.ztfang.eye.domain.repository.SettingsRepository
import io.github.ztfang.eye.domain.usecase.qa.QuestionAnswerUseCase
import io.github.ztfang.eye.domain.usecase.qa.QuestionRuleFilter
import io.github.ztfang.eye.domain.usecase.summary.SummarizeLectureUseCase
import io.github.ztfang.eye.domain.usecase.translation.TranslateUseCase
import io.github.ztfang.eye.domain.model.TranslationEngine as AppTranslationEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

data class LiveState(
    val activeSessionId: Long? = null,
    val courseName: String = "",
    val startedAt: Long = 0L,
    val config: SessionConfig = SessionConfig(),
    val paused: Boolean = false,
    val lines: List<SubtitleLine> = emptyList(),
    val partialText: String = "",
    val partialTranslation: String = "",
    val answers: List<QaResult> = emptyList(),
    val detectedQuestion: String? = null,
    val thinking: Boolean = false,
    val elapsedMs: Long = 0L,
    val level: Float = 0f,
    val finishing: Boolean = false,
    val progressLabel: String? = null,
    val progress: Float? = null,
    val message: String? = null,
    val translationEnabled: Boolean = false,
) {
    val isActive: Boolean get() = activeSessionId != null
}

sealed interface ClassroomEvent {
    data class Message(val text: String) : ClassroomEvent

    data class Finished(val sessionId: Long, val exportPath: String?) : ClassroomEvent
}

/**
 * Windows 版课堂会话编排器。
 *
 * 主链路与安卓版一致：
 * AudioCapture 16k → 录音旁路(WAV) → Silero VAD 断句/静音暂停 →
 * Sherpa-ONNX 流式 ASR(partial/final) → 翻译(可关) → 提问检测(规则→LLM) → 答案。
 */
class ClassroomEngine(
    private val settings: SettingsRepository,
    private val sessions: SessionRepository,
    private val asr: DesktopAsrEngine,
    private val qa: QuestionAnswerUseCase,
    private val translate: TranslateUseCase,
    private val summarizer: SummarizeLectureUseCase,
    private val transcriber: CloudTranscriber,
    private val audioSource: AudioSource = MicAudioSource(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<ClassroomEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<ClassroomEvent> = _events.asSharedFlow()

    private val recorder = WavRecorder()
    private var vad: SileroVad? = null

    private var startedAt = 0L
    private var pausedAt = 0L
    private var totalPausedMs = 0L
    private var tickerJob: Job? = null
    private var asrJobs: MutableList<Job> = mutableListOf()

    private val textBuffer = StringBuilder()
    private var rowCount = 0
    private var lastSavedText = ""

    private var translationEngine: AppTranslationEngine = AppTranslationEngine.AI
    private var sourceLang = "en"
    private var targetLang = "zh"
    private var partialTranslationJob: Job? = null
    private var lastTranslatedPartialLength = 0

    // VAD / ASR 门闩
    private var silenceMs = 0L
    private var asrPaused = false
    private val preRoll = ArrayDeque<ShortArray>()
    private var frameCount = 0L
    private var lastDecodeAt = 0L

    // 问答
    private val qaSubmitLock = Any()
    private var qaThinking = false
    private var pendingQuestion: String? = null
    private var pendingContext: List<String> = emptyList()
    private var partialQaJob: Job? = null
    private var lastPartialQuestion: String? = null
    private var lastPartialQuestionAt = 0L

    private val qaContextLock = Any()
    private val qaContextRows = ArrayDeque<String>()
    private var qaContextQuestion: String? = null
    private var qaContextSnapshot: List<String> = emptyList()

    init {
        scope.launch { recoverInterruptedSessions() }
    }

    // ------------------------------------------------------------------ 会话生命周期

    suspend fun start(
        config: SessionConfig,
        courseName: String,
        deviceName: String?,
    ): Result<Long> =
        withContext(Dispatchers.IO) {
            if (_state.value.isActive) return@withContext Result.failure(IllegalStateException("已有一节课正在进行"))
            if (!config.hasAnyProcessing) return@withContext Result.failure(IllegalArgumentException("至少开启录音、转录、翻译或答题中的一项"))
            if (!config.transcribe && (config.liveTranslation || config.liveQa)) {
                return@withContext Result.failure(IllegalArgumentException("翻译/答题依赖实时转录，请先打开实时转录"))
            }

            try {
                val name = courseName.ifBlank { "未命名课程" }
                val id = sessions.createSession(name, config)

                if (config.transcribe) {
                    val modelId = ModelManager.modelIdForAsr(config.asrModel)
                    val ready = ModelManager.ensureModel(modelId) { _, _ -> }
                    if (ready.isFailure) {
                        sessions.deleteSession(id)
                        return@withContext Result.failure(
                            IllegalStateException("本地识别模型未就绪：${ready.exceptionOrNull()?.message}", ready.exceptionOrNull()),
                        )
                    }
                    asr.init(ready.getOrThrow().absolutePath).onFailure {
                        sessions.deleteSession(id)
                        return@withContext Result.failure(IllegalStateException("识别模型加载失败：${it.message}", it))
                    }
                }

                if (config.recordAudio) {
                    val started = recorder.start(id, AppPaths.recordings)
                    if (started.isFailure) {
                        sessions.updateStatus(id, "FAILED")
                        return@withContext Result.failure(started.exceptionOrNull() ?: IllegalStateException("录音启动失败"))
                    }
                }

                translationEngine = settings.translationEngine.first()
                sourceLang = settings.sourceLanguage.first()
                targetLang = settings.targetLanguage.first()

                startedAt = System.currentTimeMillis()
                pausedAt = 0L
                totalPausedMs = 0L
                textBuffer.setLength(0)
                rowCount = 0
                lastSavedText = ""
                silenceMs = 0L
                asrPaused = false
                preRoll.clear()
                frameCount = 0
                lastDecodeAt = 0
                partialTranslationJob?.cancel()
                lastTranslatedPartialLength = 0
                synchronized(qaSubmitLock) {
                    qaThinking = false
                    pendingQuestion = null
                    pendingContext = emptyList()
                }
                partialQaJob?.cancel()
                lastPartialQuestion = null
                clearQaContext()

                if (config.transcribe) {
                    val vadFile = ModelManager.ensureVad()
                    vad?.release()
                    vad = vadFile.getOrNull()?.let { SileroVad(it) }
                    setupAsrListeners()
                }

                _state.value =
                    LiveState(
                        activeSessionId = id,
                        courseName = name,
                        startedAt = startedAt,
                        config = config,
                        translationEnabled = config.liveTranslation,
                    )

                tickerJob?.cancel()
                tickerJob = scope.launch {
                    while (true) {
                        updateElapsed()
                        delay(1_000)
                    }
                }

                if (config.transcribe || config.recordAudio) {
                    try {
                        audioSource.start(
                            deviceName = deviceName,
                            onFrame = ::onAudioFrame,
                            onError = { e ->
                                _state.update { it.copy(message = "音频采集中断：${e.message}") }
                            },
                        )
                    } catch (e: Exception) {
                        audioSource.stop()
                        runCatching { recorder.abort() }
                        runCatching { sessions.updateStatus(id, "FAILED") }
                        _state.value = LiveState()
                        return@withContext Result.failure(
                            IllegalStateException("麦克风不可用：${e.message ?: "请检查 Windows 麦克风权限"}", e),
                        )
                    }
                }
                Result.success(id)
            } catch (e: Exception) {
                runCatching { recorder.abort() }
                _state.value = LiveState()
                Result.failure(e)
            }
        }

    private fun setupAsrListeners() {
        asrJobs.forEach { it.cancel() }
        asrJobs = mutableListOf()
        asrJobs +=
            scope.launch {
                asr.partialResultFlow.collect { onPartial(it) }
            }
        asrJobs +=
            scope.launch {
                asr.finalResultFlow.collect { onFinal(it) }
            }
    }

    fun pause() {
        if (!_state.value.isActive || _state.value.paused) return
        pausedAt = System.currentTimeMillis()
        audioSource.paused = true
        _state.update { it.copy(paused = true) }
        synchronized(qaSubmitLock) {
            pendingQuestion = null
            pendingContext = emptyList()
        }
        partialQaJob?.cancel()
        partialQaJob = null
        lastPartialQuestion = null
        _state.update { it.copy(thinking = false) }
    }

    fun resume() {
        if (!_state.value.isActive || !_state.value.paused) return
        if (pausedAt > 0L) totalPausedMs += (System.currentTimeMillis() - pausedAt).coerceAtLeast(0L)
        pausedAt = 0L
        audioSource.paused = false
        _state.update { it.copy(paused = false) }
    }

    private fun updateElapsed() {
        val start = startedAt
        if (start == 0L) return
        val now = System.currentTimeMillis()
        val currentPause = if (_state.value.paused && pausedAt > 0L) (now - pausedAt).coerceAtLeast(0L) else 0L
        _state.update { it.copy(elapsedMs = (now - start - totalPausedMs - currentPause).coerceAtLeast(0L)) }
    }

    // ------------------------------------------------------------------ 音频主循环

    private fun onAudioFrame(frame: ShortArray) {
        val s = _state.value
        if (!s.isActive || s.paused) return

        frameCount++
        // 电平表
        var sum = 0.0
        for (v in frame) sum += v.toDouble() * v
        val rms = kotlin.math.sqrt(sum / frame.size).toFloat() / 32768f
        if (frameCount % 3 == 0L) _state.update { it.copy(level = (rms * 6f).coerceIn(0f, 1f)) }

        if (s.config.recordAudio) recorder.write(frame)

        if (!s.config.transcribe) return

        // pre-roll：保留最近 1.5 秒，VAD 从静音恢复时回填，避免丢句首
        preRoll.addLast(frame)
        while (preRoll.size > 50) preRoll.removeFirst()

        val speech = vad?.process(frame) ?: true
        if (speech) {
            silenceMs = 0L
            if (asrPaused) {
                asrPaused = false
                // 回填预卷（不含当前帧，当前帧随后单独送）
                preRoll.forEach { asr.feedAudio(it) }
            }
        } else {
            silenceMs += 30
            if (silenceMs >= 30_000 && !asrPaused) {
                asrPaused = true
            }
        }

        if (!asrPaused) {
            asr.feedAudio(frame)
            val now = System.currentTimeMillis()
            if (now - lastDecodeAt >= 90) {
                lastDecodeAt = now
                asr.decodeAndGetResult()
            }
        }
    }

    private fun onPartial(text: String) {
        val s = _state.value
        if (!s.isActive || s.paused) return
        _state.update { it.copy(partialText = text) }

        if (s.config.liveTranslation) maybeTranslatePartial(text)
        if (s.config.liveQa) onPartialQuestion(text)
    }

    private fun onFinal(text: String) {
        val s = _state.value
        if (!s.isActive) return
        val clean = text.trim()
        if (clean.isBlank()) return
        if (!s.config.transcribe) return

        // 收口一行
        if (textBuffer.isNotEmpty()) textBuffer.append('\n')
        textBuffer.append(clean)
        rowCount++
        val snapshot = textBuffer.toString()
        val rows = rowCount
        val sessionId = s.activeSessionId ?: return

        if (snapshot != lastSavedText) {
            lastSavedText = snapshot
            scope.launch { runCatching { sessions.appendRealtimeText(sessionId, snapshot, rows) } }
        }

        val line = SubtitleLine(sourceText = clean, subtitleType = SubtitleType.FINAL)
        _state.update { st ->
            st.copy(
                lines = (st.lines + line).takeLast(400),
                partialText = "",
                partialTranslation = "",
            )
        }
        partialTranslationJob?.cancel()
        lastTranslatedPartialLength = 0

        // 翻译
        if (s.config.liveTranslation) {
            scope.launch {
                val result = translate.execute(clean, sourceLang, targetLang, translationEngine)
                result.getOrNull()?.let { tr ->
                    _state.update { st ->
                        st.copy(
                            lines =
                                st.lines.map { l ->
                                    if (l.sourceText == clean && l.subtitleType == SubtitleType.FINAL && l.translatedText.isEmpty()) {
                                        l.copy(translatedText = tr.translatedText)
                                    } else {
                                        l
                                    }
                                },
                        )
                    }
                }
            }
        }

        // 问答
        if (s.config.liveQa && !_state.value.paused) {
            val rule = QuestionRuleFilter.classify(clean)
            if (rule.isQuestion) {
                _state.update { it.copy(detectedQuestion = clean) }
                requestAnswer(clean, contextForFinal(clean))
            } else {
                appendQaContext(clean)
            }
        }
    }

    private fun maybeTranslatePartial(text: String) {
        val step = if (sourceLang.startsWith("zh")) 12 else 24
        if (text.length - lastTranslatedPartialLength < step) return
        if (text.length < 6) return
        lastTranslatedPartialLength = text.length
        partialTranslationJob?.cancel()
        partialTranslationJob = scope.launch {
            val result = translate.execute(text, sourceLang, targetLang, translationEngine)
            result.getOrNull()?.let { tr ->
                _state.update { it.copy(partialTranslation = tr.translatedText) }
            }
        }
    }

    // ------------------------------------------------------------------ 问答

    private fun appendQaContext(text: String) {
        val row = text.trim().take(500)
        if (row.isBlank()) return
        synchronized(qaContextLock) {
            if (qaContextRows.lastOrNull() == row) return
            qaContextRows.addLast(row)
            while (qaContextRows.size > 14) qaContextRows.removeFirst()
            while (qaContextRows.size > 1 && qaContextRows.sumOf { it.length } > 1800) qaContextRows.removeFirst()
        }
    }

    private fun contextForFinal(question: String): List<String> =
        synchronized(qaContextLock) {
            val prev = qaContextQuestion
            val context =
                if (prev != null &&
                    qaContextSnapshot.isNotEmpty() &&
                    QuestionRuleFilter.similar(QuestionRuleFilter.normalize(prev), QuestionRuleFilter.normalize(question))
                ) {
                    qaContextSnapshot
                } else {
                    qaContextRows.filterNot {
                        QuestionRuleFilter.similar(QuestionRuleFilter.normalize(it), QuestionRuleFilter.normalize(question))
                    }.toList()
                }
            qaContextRows.clear()
            qaContextRows.addLast(question.trim().take(500))
            qaContextQuestion = null
            qaContextSnapshot = emptyList()
            context
        }

    private fun contextForPartial(question: String): List<String> =
        synchronized(qaContextLock) {
            val prev = qaContextQuestion
            val context =
                if (prev != null &&
                    qaContextSnapshot.isNotEmpty() &&
                    QuestionRuleFilter.similar(QuestionRuleFilter.normalize(prev), QuestionRuleFilter.normalize(question))
                ) {
                    qaContextSnapshot
                } else {
                    qaContextRows.filterNot {
                        QuestionRuleFilter.similar(QuestionRuleFilter.normalize(it), QuestionRuleFilter.normalize(question))
                    }.toList()
                }
            qaContextRows.clear()
            qaContextRows.addLast(question.trim().take(500))
            qaContextQuestion = question
            qaContextSnapshot = context
            context
        }

    private fun clearQaContext() {
        synchronized(qaContextLock) {
            qaContextRows.clear()
            qaContextQuestion = null
            qaContextSnapshot = emptyList()
        }
    }

    private fun onPartialQuestion(text: String) {
        val clean = text.trim()
        if (clean.length < 6) return
        if (!QuestionRuleFilter.classify(clean).isQuestion) return
        val now = System.currentTimeMillis()
        if (clean == lastPartialQuestion && now - lastPartialQuestionAt < 8_000) return
        lastPartialQuestion = clean
        lastPartialQuestionAt = now
        partialQaJob?.cancel()
        partialQaJob = scope.launch {
            delay(900)
            val s = _state.value
            if (!s.isActive || s.paused || !s.config.liveQa) return@launch
            _state.update { it.copy(detectedQuestion = clean) }
            requestAnswer(clean, contextForPartial(clean))
        }
    }

    private fun requestAnswer(question: String, context: List<String>) {
        if (_state.value.paused) return
        synchronized(qaSubmitLock) {
            if (qaThinking) {
                pendingQuestion = question
                pendingContext = context
                return
            }
            qaThinking = true
        }
        _state.update { it.copy(thinking = true) }
        scope.launch {
            try {
                val result = qa.onFinal(question, context)
                if (result != null && !_state.value.paused) {
                    _state.update { st ->
                        st.copy(
                            detectedQuestion = result.question.ifBlank { question },
                            answers = (listOf(result) + st.answers.filterNot { it.question.trim() == result.question.trim() })
                                .take(40),
                        )
                    }
                } else if (_state.value.answers.isEmpty()) {
                    _state.update { it.copy(detectedQuestion = synchronized(qaSubmitLock) { pendingQuestion }) }
                }
            } catch (e: Exception) {
                _events.tryEmit(ClassroomEvent.Message("答题不可用：${e.message ?: "请检查 API 设置"}"))
            } finally {
                var next: String? = null
                var nextContext: List<String> = emptyList()
                synchronized(qaSubmitLock) {
                    qaThinking = false
                    next = pendingQuestion
                    nextContext = pendingContext
                    pendingQuestion = null
                    pendingContext = emptyList()
                }
                _state.update { it.copy(thinking = false) }
                if (next != null && next != question && !_state.value.paused) {
                    requestAnswer(next!!, nextContext)
                }
            }
        }
    }

    // ------------------------------------------------------------------ 结束与课后

    fun finishAsync(tasks: PostSessionTasks) {
        scope.launch {
            runCatching { finishSession(tasks) }
                .onFailure { _events.tryEmit(ClassroomEvent.Message("结束课堂失败：${it.message ?: "未知错误"}")) }
        }
    }

    suspend fun finishSession(tasks: PostSessionTasks): Result<Long> =
        withContext(Dispatchers.IO) {
            val s = _state.value
            val id = s.activeSessionId ?: return@withContext Result.failure(IllegalStateException("当前没有进行中的课堂"))
            _state.update { it.copy(finishing = true, progressLabel = "正在收尾", progress = 0.01f) }

            val endedAt = System.currentTimeMillis()
            if (_state.value.paused && pausedAt > 0L) {
                totalPausedMs += (endedAt - pausedAt).coerceAtLeast(0L)
                pausedAt = 0L
            }
            val duration = (endedAt - startedAt - totalPausedMs).coerceAtLeast(0)

            // 收尾前补 2.7 秒静音，把最后半句逼成 endpoint，避免尾句只剩 partial
            if (s.config.transcribe && asr.isReady()) {
                repeat(90) { asr.feedAudio(ShortArray(480)) }
                repeat(9) {
                    delay(150)
                    asr.decodeAndGetResult()
                }
                delay(200)
            }

            audioSource.stop()
            audioSource.paused = false

            // 把未确认的半句补成 final，避免最后一句丢失
            val tail = _state.value.partialText.trim()
            if (s.config.transcribe && tail.isNotBlank()) {
                runCatching { onFinal(tail) }
            }

            asrJobs.forEach { it.cancel() }
            asrJobs = mutableListOf()
            tickerJob?.cancel()
            tickerJob = null
            partialQaJob?.cancel()
            vad?.release()
            vad = null

            var audioPath: String? = null
            var audioSize = 0L
            if (s.config.recordAudio) {
                val rec = recorder.finish()
                rec.onSuccess {
                    audioPath = it.filePath
                    audioSize = it.sizeBytes
                }
                rec.onFailure { _events.tryEmit(ClassroomEvent.Message("录音保存失败：${it.message ?: "未知错误"}")) }
            }

            val snapshot = textBuffer.toString()
            val rows = rowCount
            runCatching { sessions.appendRealtimeText(id, snapshot, rows) }
            runCatching { sessions.finishSession(id, duration, audioPath, audioSize, "REVIEW") }
                .onFailure { _events.tryEmit(ClassroomEvent.Message("保存课堂记录失败：${it.message ?: "未知错误"}")) }

            startedAt = 0L
            totalPausedMs = 0L
            _state.value =
                LiveState(
                    courseName = s.courseName,
                    finishing = true,
                    progressLabel = "正在整理课堂",
                    progress = 0.02f,
                )

            try {
                if (tasks.cloudReTranscribe) {
                    if (audioPath == null) {
                        _events.tryEmit(ClassroomEvent.Message("没有录音文件，跳过云端精修"))
                    } else {
                        retranscribe(id)
                    }
                }
                if (tasks.generateSummary) {
                    regenerateSummary(id)
                }
                var exportPath: String? = null
                if (tasks.exportMarkdown) {
                    exportMarkdown(id)
                        .onSuccess { exportPath = it }
                        .onFailure { _events.tryEmit(ClassroomEvent.Message("导出 Markdown 失败：${it.message ?: "未知错误"}")) }
                }
                if (tasks.deleteAudio && audioPath != null) {
                    audioPath?.let { runCatching { File(it).delete() } }
                    sessions.deleteAudio(id)
                }
                _events.tryEmit(ClassroomEvent.Finished(id, exportPath))
                Result.success(id)
            } catch (e: Exception) {
                _events.tryEmit(ClassroomEvent.Message("收尾任务失败：${e.message}"))
                _events.tryEmit(ClassroomEvent.Finished(id, null))
                Result.success(id)
            } finally {
                _state.update { it.copy(finishing = false, progressLabel = null, progress = null) }
            }
        }

    suspend fun retranscribe(sessionId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val session = sessions.getSession(sessionId) ?: return@withContext Result.failure(IllegalArgumentException("会话不存在"))
                val path = session.audioPath ?: return@withContext Result.failure(IllegalStateException("这节课没有保留录音"))
                if (!transcriber.isConfigured()) {
                    val msg = "尚未配置云端识别，请到 设置 → API 设置 填写 Base URL 与 Key"
                    _events.tryEmit(ClassroomEvent.Message(msg))
                    return@withContext Result.failure(IllegalStateException(msg))
                }
                _state.update { it.copy(progressLabel = "正在上传录音", progress = 0.02f) }
                val result =
                    transcriber.transcribeFile(path, language = null) { fraction ->
                        _state.update { st -> st.copy(progressLabel = "正在云端识别", progress = 0.02f + fraction * 0.9f) }
                    }
                val transcript = result.getOrElse {
                    _state.update { st -> st.copy(progressLabel = null, progress = null) }
                    _events.tryEmit(ClassroomEvent.Message("云端识别失败：${it.message}"))
                    return@withContext Result.failure(it)
                }
                sessions.saveRefinedText(sessionId, transcript.text)
                sessions.clearRefinedSegments(sessionId)
                transcript.segments.forEach { sessions.addSegment(it.copy(sessionId = sessionId, refined = true)) }
                _state.update { it.copy(progressLabel = null, progress = null) }
                _events.tryEmit(
                    ClassroomEvent.Message(
                        "精修完成：${transcript.text.length} 字，预估费用 ¥${"%.2f".format(transcript.costEstimateYuan)}",
                    ),
                )
                Result.success(Unit)
            } catch (e: Exception) {
                _state.update { it.copy(progressLabel = null, progress = null) }
                Result.failure(e)
            }
        }

    suspend fun regenerateSummary(sessionId: Long): Result<LectureSummary> =
        withContext(Dispatchers.IO) {
            try {
                val session = sessions.getSession(sessionId) ?: return@withContext Result.failure(IllegalArgumentException("会话不存在"))
                val text =
                    session.refinedText?.takeIf { it.isNotBlank() }
                        ?: session.realtimeText.takeIf { it.isNotBlank() }
                        ?: return@withContext Result.failure(IllegalStateException("这节课没有可总结的文字"))
                if (!settings.isLlmConfigReady.first()) {
                    val msg = "尚未配置大模型，无法生成总结（设置 → API 设置）"
                    _events.tryEmit(ClassroomEvent.Message(msg))
                    return@withContext Result.failure(IllegalStateException(msg))
                }
                _state.update { it.copy(progressLabel = "正在生成总结", progress = 0.02f) }
                val summary =
                    summarizer.summarize(text) { fraction ->
                        _state.update { st -> st.copy(progressLabel = "正在生成总结", progress = 0.02f + fraction * 0.9f) }
                    }.getOrElse {
                        _state.update { st -> st.copy(progressLabel = null, progress = null) }
                        _events.tryEmit(ClassroomEvent.Message("总结失败：${it.message}"))
                        return@withContext Result.failure(it)
                    }
                sessions.saveSummary(sessionId, SummaryCodec.encode(summary))
                _state.update { it.copy(progressLabel = null, progress = null) }
                _events.tryEmit(ClassroomEvent.Message("课程总结已生成"))
                Result.success(summary)
            } catch (e: Exception) {
                _state.update { it.copy(progressLabel = null, progress = null) }
                Result.failure(e)
            }
        }

    suspend fun exportMarkdown(sessionId: Long): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val session = sessions.getSession(sessionId) ?: return@withContext Result.failure(IllegalArgumentException("会话不存在"))
                val summary = SummaryCodec.decode(session.summaryJson)
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date(session.startedAt))
                val safe = session.courseName.replace(Regex("""[\\/:*?"<>|\x00-\x1F]"""), "_").trim().ifBlank { "未命名课程" }
                val file = File(AppPaths.exports, "课堂_${safe.take(20)}_$stamp.md")
                file.writeText(buildMarkdown(session, summary), Charsets.UTF_8)
                _events.tryEmit(ClassroomEvent.Message("已导出：${file.absolutePath}"))
                Result.success(file.absolutePath)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun deleteAudio(sessionId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val session = sessions.getSession(sessionId)
                session?.audioPath?.let { runCatching { File(it).delete() } }
                sessions.deleteAudio(sessionId)
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun deleteSession(sessionId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val session = sessions.getSession(sessionId)
                session?.audioPath?.let { p ->
                    runCatching { File(p).delete() }
                    runCatching { File(p).parentFile?.deleteRecursively() }
                }
                sessions.deleteSession(sessionId)
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun observeSessions() = sessions.observeSessions()

    fun observeSession(id: Long) = sessions.observeSession(id)

    fun observeSegments(id: Long) = sessions.observeSegments(id)

    private fun buildMarkdown(session: LectureSession, summary: LectureSummary): String =
        buildString {
            appendLine("# ${session.courseName}")
            appendLine()
            appendLine("- 开始时间：${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(session.startedAt))}")
            appendLine("- 时长：${formatDuration(session.durationMs)}")
            appendLine("- 实时稿：${session.rowCount} 句，${session.realtimeText.length} 字")
            session.refinedText?.let { appendLine("- 精修稿：${it.length} 字") }
            session.audioPath?.let { appendLine("- 录音：$it（${formatSize(session.audioSizeBytes)}）") }
            appendLine()
            if (!summary.isEmpty()) {
                appendLine("## 课程总结")
                appendLine()
                if (summary.title.isNotBlank()) appendLine("**${summary.title}**")
                appendLine()
                if (summary.outline.isNotEmpty()) {
                    appendLine("### 大纲")
                    summary.outline.forEach { appendLine("- $it") }
                    appendLine()
                }
                if (summary.keyPoints.isNotEmpty()) {
                    appendLine("### 关键结论")
                    summary.keyPoints.forEach { appendLine("- ${it.timestamp} ${it.point}".trim()) }
                    appendLine()
                }
                if (summary.formulas.isNotEmpty()) {
                    appendLine("### 公式")
                    summary.formulas.forEach { appendLine("- $it") }
                    appendLine()
                }
                if (summary.assignments.isNotEmpty()) {
                    appendLine("### 作业 / 考试范围")
                    summary.assignments.forEach { appendLine("- $it") }
                    appendLine()
                }
                if (summary.questionsAsked.isNotEmpty()) {
                    appendLine("### 老师提问")
                    summary.questionsAsked.forEach { appendLine("- $it") }
                    appendLine()
                }
                if (summary.unclear.isNotEmpty()) {
                    appendLine("### 未确认内容")
                    summary.unclear.forEach { appendLine("- $it") }
                    appendLine()
                }
            }
            appendLine("## ${if (session.refinedText != null) "精修稿" else "实时稿"}")
            appendLine()
            appendLine(session.refinedText ?: session.realtimeText)
        }

    private fun formatDuration(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return if (h > 0) "%d 小时 %02d 分".format(h, m) else "%d 分 %02d 秒".format(m, s)
    }

    private fun formatSize(bytes: Long): String =
        when {
            bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
            bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
            else -> "$bytes B"
        }

    private suspend fun recoverInterruptedSessions() {
        val stale = runCatching { sessions.getRecordingSessions() }.getOrNull().orEmpty()
        stale.forEach { session ->
            val dir = File(AppPaths.recordings, session.id.toString())
            val merged = WavRecorder.mergeShards(dir)
            if (merged == null) {
                runCatching { sessions.updateStatus(session.id, "FAILED") }
            } else {
                runCatching {
                    sessions.finishSession(session.id, merged.durationMs, merged.filePath, merged.sizeBytes, "REVIEW")
                }
            }
        }
    }
}

