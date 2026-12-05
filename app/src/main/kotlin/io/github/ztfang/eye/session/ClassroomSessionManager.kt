package io.github.ztfang.eye.session

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ztfang.eye.data.recording.M4aMerger
import io.github.ztfang.eye.data.recording.MediaCodecRecorder
import io.github.ztfang.eye.data.repository.SummaryCodec
import io.github.ztfang.eye.domain.engine.asr.CloudTranscriber
import io.github.ztfang.eye.domain.model.LectureSession
import io.github.ztfang.eye.domain.model.LectureSummary
import io.github.ztfang.eye.domain.model.PostSessionTasks
import io.github.ztfang.eye.domain.model.QaResult
import io.github.ztfang.eye.domain.model.SessionConfig
import io.github.ztfang.eye.domain.model.TranscriptSegment
import io.github.ztfang.eye.domain.repository.SessionRepository
import io.github.ztfang.eye.domain.usecase.qa.QuestionAnswerUseCase
import io.github.ztfang.eye.domain.usecase.qa.QuestionRuleFilter
import io.github.ztfang.eye.domain.usecase.summary.SummarizeLectureUseCase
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** 课堂会话编排器：把 SubtitleManager、录音、答题、云端精修、总结串成一条生命周期。 */
@Singleton
class ClassroomSessionManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val sessionRepository: SessionRepository,
        private val recorder: MediaCodecRecorder,
        private val cloudTranscriber: CloudTranscriber,
        private val summarizeLecture: SummarizeLectureUseCase,
        private val questionAnswer: QuestionAnswerUseCase,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        init {
            // 进程被杀后，把遗留的“录制中”会话从分片恢复出来，避免记录永远停在“录制中”。
            scope.launch { recoverInterruptedSessions() }
        }

        private val _config = MutableStateFlow(SessionConfig())
        val config: StateFlow<SessionConfig> = _config.asStateFlow()

        private val _activeSessionId = MutableStateFlow<Long?>(null)
        val activeSessionId: StateFlow<Long?> = _activeSessionId.asStateFlow()

        private val _sessionStartedAt = MutableStateFlow<Long?>(null)
        val sessionStartedAt: StateFlow<Long?> = _sessionStartedAt.asStateFlow()

        private val _courseName = MutableStateFlow("")
        val courseName: StateFlow<String> = _courseName.asStateFlow()

        private val _answer = MutableStateFlow<QaResult?>(null)
        val answer: StateFlow<QaResult?> = _answer.asStateFlow()

        /** 本节课的问答记录，最新一条在最前，底部区域可上下滚动查看旧答案。 */
        private val _answerHistory = MutableStateFlow<List<QaResult>>(emptyList())
        val answerHistory: StateFlow<List<QaResult>> = _answerHistory.asStateFlow()

        /**
         * 本地规则识别出的“疑似提问”。
         *
         * 它和 [_answer] 分开：即使 LLM 未配置、超时或判定失败，全屏课堂也能先把
         * 老师刚问的那句话显示出来，用户能明确看到“识别到了问题，只是答案没生成”。
         */
        private val _detectedQuestion = MutableStateFlow<String?>(null)
        val detectedQuestion: StateFlow<String?> = _detectedQuestion.asStateFlow()

        /** 当前请求尚未结束时到达的最新提问，串行补答，不丢问题。 */
        private var pendingQuestion: String? = null
        private var pendingContext: List<String> = emptyList()

        /**
         * 从上一问开始的课堂上下文。
         *
         * 只保留 final 行，避免 partial 反复改写污染上下文；一旦识别出新问题，
         * 就把当前问题作为下一问上下文的起点。
         */
        private val qaContextLock = Any()
        private val qaContextRows = ArrayDeque<String>()
        private var partialContextQuestion: String? = null
        private var partialContext: List<String> = emptyList()

        /**
         * 未等到 ASR final 的提问兜底。
         *
         * 老师只说一句就停住时，识别引擎可能一直停留在 partial 行，不会发 final。
         * 这里对 partial 做 900ms 静默防抖：同一句稳定下来就提前答题。
         */
        private var partialQaJob: Job? = null
        private var lastPartialQuestion: String? = null
        private var lastPartialQuestionAt = 0L

        private val _qaThinking = MutableStateFlow(false)
        val qaThinking: StateFlow<Boolean> = _qaThinking.asStateFlow()

        private val _isPaused = MutableStateFlow(false)
        val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

        private val _progress = MutableStateFlow<SessionProgress?>(null)
        val progress: StateFlow<SessionProgress?> = _progress.asStateFlow()

        private val _events = MutableSharedFlow<ClassroomEvent>(extraBufferCapacity = 32)
        val events: SharedFlow<ClassroomEvent> = _events.asSharedFlow()

        private val textLock = Any()
        private val textBuffer = StringBuilder()
        private var rowCount = 0
        private var currentCourseName = ""
        private var startedAt = 0L
        private var lastSavedText = ""
        private var qaErrorNotified = false
        private var pausedAt = 0L
        private var totalPausedMs = 0L

        fun isActive(): Boolean = _activeSessionId.value != null

        /** 本节课已进行的有效时长（不含暂停时间）。 */
        fun elapsedMs(now: Long = System.currentTimeMillis()): Long {
            val start = _sessionStartedAt.value ?: return 0L
            val currentPause = if (_isPaused.value && pausedAt > 0L) (now - pausedAt).coerceAtLeast(0L) else 0L
            return (now - start - totalPausedMs - currentPause).coerceAtLeast(0L)
        }

        /** 暂停课堂：录音、ASR、翻译、答题都由 UI 与状态门闩共同停下。 */
        fun pauseSession() {
            if (!isActive() || _isPaused.value) return
            pausedAt = System.currentTimeMillis()
            _isPaused.value = true
            pendingQuestion = null
            pendingContext = emptyList()
            partialQaJob?.cancel()
            partialQaJob = null
            lastPartialQuestion = null
            _qaThinking.value = false
        }

        /** 继续课堂：恢复有效计时，音频与识别由页面重新拉起。 */
        fun resumeSession() {
            if (!isActive() || !_isPaused.value) return
            if (pausedAt > 0L) {
                totalPausedMs += (System.currentTimeMillis() - pausedAt).coerceAtLeast(0L)
            }
            pausedAt = 0L
            _isPaused.value = false
        }

        suspend fun startSession(
            config: SessionConfig,
            courseName: String,
        ): Result<Long> =
            withContext(Dispatchers.IO) {
                if (isActive()) return@withContext Result.failure(IllegalStateException("已有一节课正在进行"))
                if (!config.hasAnyProcessing) {
                    return@withContext Result.failure(IllegalArgumentException("至少开启录音、转录、翻译或答题中的一项"))
                }
                if (!config.transcribe && (config.liveTranslation || config.liveQa)) {
                    return@withContext Result.failure(IllegalArgumentException("翻译/答题依赖实时转录，请先打开实时转录"))
                }
                try {
                    val id = sessionRepository.createSession(courseName.ifBlank { "未命名课程" }, config)
                    _config.value = config
                    this@ClassroomSessionManager.currentCourseName = courseName.ifBlank { "未命名课程" }
                    _courseName.value = this@ClassroomSessionManager.currentCourseName
                    startedAt = System.currentTimeMillis()
                    pausedAt = 0L
                    totalPausedMs = 0L
                    _isPaused.value = false
                    synchronized(textLock) {
                        textBuffer.setLength(0)
                        rowCount = 0
                    }
                    lastSavedText = ""
                    _answer.value = null
                    _detectedQuestion.value = null
                    _answerHistory.value = emptyList()
                    pendingQuestion = null
                    pendingContext = emptyList()
                    partialQaJob?.cancel()
                    partialQaJob = null
                    lastPartialQuestion = null
                    clearQaContext()
                    _qaThinking.value = false
                    qaErrorNotified = false
                    _activeSessionId.value = id
                    _sessionStartedAt.value = startedAt

                    if (config.recordAudio) {
                        val bitRate = if (config.highQualityAudio) 128_000 else 64_000
                        recorder.start(id, 16_000, bitRate).onFailure {
                            _activeSessionId.value = null
                            sessionRepository.updateStatus(id, "FAILED")
                            return@withContext Result.failure(it)
                        }
                    }
                    Result.success(id)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

        /** 由 SubtitleManager 的音频循环每帧调用；非阻塞。暂停时直接丢弃，保证录音不写入。 */
        fun feedAudio(frame: ShortArray) {
            if (!isActive() || _isPaused.value) return
            if (!_config.value.recordAudio) return
            recorder.write(frame)
        }

        /**
         * 把非提问的 final 行累积进上下文。
         *
         * 识别到新问题时，[qaContextRows] 中以那一问为起点；之后老师补充的定义、
         * 例子、推导都会留在这里，供下一问消解“它/这个/刚才说的”等指代。
         */
        private fun appendQaContext(text: String) {
            val row = text.trim().take(MAX_CONTEXT_ROW_CHARS)
            if (row.isBlank()) return
            synchronized(qaContextLock) {
                if (qaContextRows.lastOrNull() == row) return
                qaContextRows.addLast(row)
                while (qaContextRows.size > MAX_QA_CONTEXT_ROWS) qaContextRows.removeFirst()
                while (qaContextRows.size > 1 &&
                    qaContextRows.sumOf { it.length } > MAX_QA_CONTEXT_CHARS
                ) {
                    qaContextRows.removeFirst()
                }
            }
        }

        /** partial 已稳定成提问：先取「上一问之后」的上下文，再把当前问句设为新起点。 */
        private fun contextForPartialQuestion(question: String): List<String> =
            synchronized(qaContextLock) {
                val previousQuestion = partialContextQuestion
                val context =
                    if (previousQuestion != null &&
                        partialContext.isNotEmpty() &&
                        QuestionRuleFilter.similar(
                            QuestionRuleFilter.normalize(previousQuestion),
                            QuestionRuleFilter.normalize(question),
                        )
                    ) {
                        // 同一句 partial 又长了一点（例如补上问号）：保留第一次取到的上下文，
                        // 不要因为缓冲已 reset 而把上下文清空。
                        partialContext
                    } else {
                        snapshotContextLocked(question)
                    }
                resetContextLocked(question)
                partialContextQuestion = question
                partialContext = context
                context
            }

        /** final 到达：partial 已经取过上下文时直接复用，避免当前问句被自己挤掉。 */
        private fun contextForFinalQuestion(question: String): List<String> =
            synchronized(qaContextLock) {
                val partialQuestion = partialContextQuestion
                val context =
                    if (partialQuestion != null &&
                        QuestionRuleFilter.similar(
                            QuestionRuleFilter.normalize(partialQuestion),
                            QuestionRuleFilter.normalize(question),
                        )
                    ) {
                        partialContext
                    } else {
                        snapshotContextLocked(question)
                    }
                resetContextLocked(question)
                partialContextQuestion = null
                partialContext = emptyList()
                context
            }

        private fun snapshotContextLocked(question: String): List<String> {
            val normalized = QuestionRuleFilter.normalize(question)
            return qaContextRows
                .filterNot {
                    QuestionRuleFilter.similar(QuestionRuleFilter.normalize(it), normalized)
                }
                .toList()
        }

        private fun resetContextLocked(question: String) {
            qaContextRows.clear()
            qaContextRows.addLast(question.trim().take(MAX_CONTEXT_ROW_CHARS))
        }

        private fun clearQaContext() {
            synchronized(qaContextLock) {
                qaContextRows.clear()
                partialContextQuestion = null
                partialContext = emptyList()
            }
        }

        /** 由 SubtitleManager.emitRow 在收口出一整句时调用。 */
        fun onFinalRow(text: String) {
            val id = _activeSessionId.value ?: return
            if (_isPaused.value) return
            // final 已到，取消同一句的 partial 兜底，避免 partial/final 各答一次。
            partialQaJob?.cancel()
            partialQaJob = null
            lastPartialQuestion = null
            if (!_config.value.transcribe) return
            val clean = text.trim()
            if (clean.isBlank()) return
            val snapshot: String
            val rows: Int
            synchronized(textLock) {
                if (textBuffer.isNotEmpty()) textBuffer.append('\n')
                textBuffer.append(clean)
                rowCount++
                snapshot = textBuffer.toString()
                rows = rowCount
            }
            if (snapshot != lastSavedText) {
                lastSavedText = snapshot
                scope.launch {
                    runCatching { sessionRepository.appendRealtimeText(id, snapshot, rows) }
                }
            }

            if (_config.value.liveQa) {
                // 先用本地规则把问题亮出来，不依赖 LLM 是否配置成功。
                if (QuestionRuleFilter.classify(clean).isQuestion) {
                    // 只更新“疑似提问”，不撤上一问答案：新答案到达前，底部继续显示
                    // 上一个已回答的问题，避免出现空窗或“问题 A + 答案 B”错配。
                    _detectedQuestion.value = clean
                    Log.d(TAG, "detected question: $clean")
                    requestAnswer(clean, contextForFinalQuestion(clean))
                } else {
                    appendQaContext(clean)
                }
            }
        }

        /**
         * 串行生成答案。
         *
         * ASR 常把“先问大家一句”和真正的疑问句切成两行 final；如果上一问的 LLM
         * 还在返回，旧实现会直接丢掉后一行，表现就是“字幕有、答案没有”。
         * 这里把最新一条排队，等当前请求结束后补答。
         */
        private fun requestAnswer(
            question: String,
            context: List<String> = emptyList(),
        ) {
            if (_isPaused.value) return
            if (_qaThinking.value) {
                pendingQuestion = question
                pendingContext = context
                Log.d(TAG, "queue question while answering: $question context=${context.size}")
                return
            }
            _qaThinking.value = true
            scope.launch {
                try {
                    val result = questionAnswer.onFinal(question, context)
                    // 暂停期间返回的旧答案不再上屏，避免“暂停了还在答题”。
                    if (result != null && !_isPaused.value) {
                        if (pendingQuestion == null) {
                            _detectedQuestion.value = result.question.ifBlank { question }
                        }
                        _answer.value = result
                        val existing = _answerHistory.value
                        val normalized = result.question.trim()
                        _answerHistory.value =
                            (listOf(result) + existing.filterNot { it.question.trim() == normalized })
                                .take(MAX_QA_HISTORY)
                        Log.d(TAG, "answer ready confidence=${result.confidence} chars=${result.answer.length}")
                    } else {
                        Log.d(TAG, "no answer for: $question context=${context.size}")
                        // LLM 判定这不是提问（或该句被去重/节流）。若此前还没有答案，
                        // 撤掉“识别到提问”卡片，避免把“请问一下大家”这类过渡语
                        // 误显示成“本题没有生成答案”。有排队问题时保留它。
                        if (_answer.value == null) {
                            _detectedQuestion.value = pendingQuestion
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "question answering failed", e)
                    // 答题失败绝不影响字幕与录音；同一节课只提示一次，避免刷屏。
                    if (!qaErrorNotified) {
                        qaErrorNotified = true
                        _events.tryEmit(
                            ClassroomEvent.Message("答题不可用：${e.message ?: "请检查 API 设置"}"),
                        )
                    }
                } finally {
                    _qaThinking.value = false
                    val next = pendingQuestion
                    val nextContext = pendingContext
                    pendingQuestion = null
                    pendingContext = emptyList()
                    if (next != null && next != question && !_isPaused.value) {
                        Log.d(TAG, "answer queued question: $next context=${nextContext.size}")
                        requestAnswer(next, nextContext)
                    }
                }
            }
        }

        /**
         * 由 [SubtitleManager.updateSourceText] 的 partial 热路径调用。
         *
         * 不写入实时稿、不触发翻译，只在“这句话已经像完整提问且稳定 900ms”时
         * 提前发起答题，解决 ASR 迟迟不给 final、底部一直等不到答案的问题。
         */
        fun onPartialRow(text: String) {
            if (!isActive() || _isPaused.value) return
            if (!_config.value.liveQa) return
            val clean = text.trim()
            if (clean.length < 6) return
            if (!QuestionRuleFilter.classify(clean).isQuestion) return

            val now = System.currentTimeMillis()
            if (clean == lastPartialQuestion && now - lastPartialQuestionAt < 8_000L) return
            lastPartialQuestion = clean
            lastPartialQuestionAt = now
            partialQaJob?.cancel()
            partialQaJob =
                scope.launch {
                    delay(PARTIAL_QA_DEBOUNCE_MS)
                    if (!isActive() || _isPaused.value || !_config.value.liveQa) return@launch
                    _detectedQuestion.value = clean
                    val context = contextForPartialQuestion(clean)
                    Log.d(TAG, "partial question: $clean context=${context.size}")
                    requestAnswer(clean, context)
                }
        }

        fun clearAnswer() {
            _answer.value = null
            _detectedQuestion.value = null
            _answerHistory.value = emptyList()
            pendingQuestion = null
            pendingContext = emptyList()
            partialQaJob?.cancel()
            partialQaJob = null
            lastPartialQuestion = null
            clearQaContext()
        }

        /** 供 UI 调用：收尾任务跑在 Manager 自己的 IO scope，页面销毁不会取消上传/总结。 */
        fun finishAsync(tasks: PostSessionTasks) {
            scope.launch { finishSession(tasks) }
        }

        fun retranscribeAsync(sessionId: Long) {
            scope.launch { retranscribe(sessionId) }
        }

        fun summarizeAsync(sessionId: Long) {
            scope.launch { regenerateSummary(sessionId) }
        }

        fun exportAsync(sessionId: Long) {
            scope.launch { exportMarkdown(sessionId) }
        }

        suspend fun finishSession(tasks: PostSessionTasks): Result<Long> =
            withContext(Dispatchers.IO) {
                val id = _activeSessionId.value
                    ?: return@withContext Result.failure(IllegalStateException("当前没有进行中的课堂"))
                val endedAt = System.currentTimeMillis()
                if (_isPaused.value && pausedAt > 0L) {
                    totalPausedMs += (endedAt - pausedAt).coerceAtLeast(0L)
                    pausedAt = 0L
                }
                val duration = (endedAt - startedAt - totalPausedMs).coerceAtLeast(0)
                _isPaused.value = false
                pendingQuestion = null
                pendingContext = emptyList()
                partialQaJob?.cancel()
                partialQaJob = null
                clearQaContext()
                _qaThinking.value = false
                val snapshot: String
                val rows: Int
                synchronized(textLock) {
                    snapshot = textBuffer.toString()
                    rows = rowCount
                }
                runCatching { sessionRepository.appendRealtimeText(id, snapshot, rows) }

                var audioPath: String? = null
                var audioSize = 0L
                if (_config.value.recordAudio) {
                    val recording = recorder.finish()
                    recording.onSuccess {
                        audioPath = it.filePath
                        audioSize = it.sizeBytes
                    }
                    recording.onFailure {
                        _events.tryEmit(ClassroomEvent.Message("录音保存失败：${it.message ?: "未知错误"}"))
                    }
                }
                sessionRepository.finishSession(id, duration, audioPath, audioSize, "REVIEW")
                _activeSessionId.value = null
                _sessionStartedAt.value = null
                totalPausedMs = 0L
                pausedAt = 0L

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
                        exportMarkdown(id).onSuccess { exportPath = it }
                    }
                    if (tasks.deleteAudio && audioPath != null) {
                        audioPath?.let { runCatching { File(it).delete() } }
                        sessionRepository.deleteAudio(id)
                    }
                    _events.tryEmit(ClassroomEvent.Finished(id, exportPath))
                    Result.success(id)
                } catch (e: Exception) {
                    _events.tryEmit(ClassroomEvent.Message("收尾任务失败：${e.message}"))
                    Result.success(id)
                } finally {
                    _progress.value = null
                }
            }

        /** 对已有录音重新做整段识别，结果写回精修稿。 */
        suspend fun retranscribe(sessionId: Long): Result<Unit> =
            withContext(Dispatchers.IO) {
                try {
                    val session = sessionRepository.getSession(sessionId)
                        ?: return@withContext Result.failure(IllegalArgumentException("会话不存在"))
                    val path = session.audioPath
                        ?: return@withContext Result.failure(IllegalStateException("这节课没有保留录音"))
                    if (!cloudTranscriber.isConfigured()) {
                        val msg = "尚未配置云端识别，请到 设置 → API 设置 填写 Base URL 与 Key"
                        _events.tryEmit(ClassroomEvent.Message(msg))
                        return@withContext Result.failure(IllegalStateException(msg))
                    }
                    _progress.value = SessionProgress("正在上传录音", 0.02f)
                    val result =
                        cloudTranscriber.transcribeFile(path, language = null) { fraction ->
                            _progress.value = SessionProgress("正在云端识别", 0.02f + fraction * 0.9f)
                        }
                    val transcript = result.getOrElse {
                        _progress.value = null
                        _events.tryEmit(ClassroomEvent.Message("云端识别失败：${it.message}"))
                        return@withContext Result.failure(it)
                    }
                    sessionRepository.saveRefinedText(sessionId, transcript.text)
                    sessionRepository.clearRefinedSegments(sessionId)
                    transcript.segments.forEach {
                        sessionRepository.addSegment(it.copy(sessionId = sessionId, refined = true))
                    }
                    _progress.value = null
                    _events.tryEmit(
                        ClassroomEvent.Message(
                            "精修完成：${transcript.text.length} 字，预估费用 ¥${"%.2f".format(transcript.costEstimateYuan)}",
                        ),
                    )
                    Result.success(Unit)
                } catch (e: Exception) {
                    _progress.value = null
                    Result.failure(e)
                }
            }

        /** 生成 / 重新生成课程总结。优先用精修稿，没有就用实时稿。 */
        suspend fun regenerateSummary(sessionId: Long): Result<LectureSummary> =
            withContext(Dispatchers.IO) {
                try {
                    val session = sessionRepository.getSession(sessionId)
                        ?: return@withContext Result.failure(IllegalArgumentException("会话不存在"))
                    val text =
                        session.refinedText?.takeIf { it.isNotBlank() }
                            ?: session.realtimeText.takeIf { it.isNotBlank() }
                            ?: return@withContext Result.failure(IllegalStateException("这节课没有可总结的文字"))
                    if (!summarizeLecture.isReady()) {
                        val msg = "尚未配置大模型，无法生成总结"
                        _events.tryEmit(ClassroomEvent.Message(msg))
                        return@withContext Result.failure(IllegalStateException(msg))
                    }
                    _progress.value = SessionProgress("正在生成总结", 0.02f)
                    val summary =
                        summarizeLecture.summarize(text) { fraction ->
                            _progress.value = SessionProgress("正在生成总结", 0.02f + fraction * 0.9f)
                        }.getOrElse {
                            _progress.value = null
                            _events.tryEmit(ClassroomEvent.Message("总结失败：${it.message}"))
                            return@withContext Result.failure(it)
                        }
                    sessionRepository.saveSummary(sessionId, SummaryCodec.encode(summary))
                    _progress.value = null
                    _events.tryEmit(ClassroomEvent.Message("课程总结已生成"))
                    Result.success(summary)
                } catch (e: Exception) {
                    _progress.value = null
                    Result.failure(e)
                }
            }

        suspend fun exportMarkdown(sessionId: Long): Result<String> =
            withContext(Dispatchers.IO) {
                try {
                    val session = sessionRepository.getSession(sessionId)
                        ?: return@withContext Result.failure(IllegalArgumentException("会话不存在"))
                    val summary = SummaryCodec.decode(session.summaryJson)
                    val dir = (context.getExternalFilesDir("exports") ?: File(context.filesDir, "exports"))
                        .apply { mkdirs() }
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date(session.startedAt))
                    val file = File(dir, "课堂_${session.courseName.take(20)}_$stamp.md")
                    file.writeText(buildMarkdown(session, summary))
                    _events.tryEmit(ClassroomEvent.Message("已导出：${file.absolutePath}"))
                    Result.success(file.absolutePath)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

        suspend fun deleteAudio(sessionId: Long): Result<Unit> =
            withContext(Dispatchers.IO) {
                try {
                    val session = sessionRepository.getSession(sessionId)
                    session?.audioPath?.let { runCatching { File(it).delete() } }
                    sessionRepository.deleteAudio(sessionId)
                    Result.success(Unit)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

        suspend fun deleteSession(sessionId: Long): Result<Unit> =
            withContext(Dispatchers.IO) {
                try {
                    val session = sessionRepository.getSession(sessionId)
                    session?.audioPath?.let { runCatching { File(it).delete() } }
                    sessionRepository.deleteSession(sessionId)
                    Result.success(Unit)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

        fun observeSessions() = sessionRepository.observeSessions()

        fun observeSession(id: Long) = sessionRepository.observeSession(id)

        fun observeSegments(id: Long) = sessionRepository.observeSegments(id)

        /**
         * 进程被杀恢复：扫出 status=RECORDING 的会话，合并已完成分片，标记为 REVIEW。
         * 分片可能不完整（最后一片），合并失败时退回最后一片，至少保留能听的部分。
         */
        private suspend fun recoverInterruptedSessions() {
            val stale = runCatching { sessionRepository.getRecordingSessions() }.getOrNull().orEmpty()
            stale.forEach { session ->
                if (session.id == _activeSessionId.value) return@forEach
                try {
                    val dir = File(context.filesDir, "recordings/${session.id}")
                    val shards =
                        dir.listFiles { f -> f.isFile && f.name.startsWith("shard_") && f.extension == "m4a" }
                            .orEmpty()
                            .sortedBy { it.name }
                    if (shards.isEmpty()) {
                        sessionRepository.updateStatus(session.id, "FAILED")
                        return@forEach
                    }
                    val merged = File(dir, "lecture.m4a")
                    val mergedOk = M4aMerger.merge(shards, merged)
                    val audio = if (mergedOk && merged.exists() && merged.length() > 0) merged else shards.last()
                    sessionRepository.finishSession(
                        session.id,
                        estimateDurationMs(audio),
                        audio.absolutePath,
                        audio.length(),
                        "REVIEW",
                    )
                } catch (_: Exception) {
                    runCatching { sessionRepository.updateStatus(session.id, "FAILED") }
                }
            }
        }

        private fun estimateDurationMs(file: File): Long {
            val retriever = android.media.MediaMetadataRetriever()
            return try {
                retriever.setDataSource(file.absolutePath)
                retriever
                    .extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
            } catch (_: Exception) {
                0L
            } finally {
                runCatching { retriever.release() }
            }
        }

        private fun buildMarkdown(
            session: LectureSession,
            summary: LectureSummary,
        ): String =
            buildString {
                appendLine("# ${session.courseName}")
                appendLine()
                appendLine("- 开始时间：${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(session.startedAt))}")
                appendLine("- 时长：${formatDuration(session.durationMs)}")
                appendLine("- 实时稿：${session.rowCount} 句，${session.realtimeText.length} 字")
                val refined = session.refinedText
                if (refined != null) appendLine("- 精修稿：${refined.length} 字")
                if (session.audioPath != null) appendLine("- 录音：${session.audioPath}（${formatSize(session.audioSizeBytes)}）")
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
            val totalSeconds = ms / 1000
            val h = totalSeconds / 3600
            val m = totalSeconds % 3600 / 60
            val s = totalSeconds % 60
            return if (h > 0) "%d 小时 %02d 分".format(h, m) else "%d 分 %02d 秒".format(m, s)
        }

        private fun formatSize(bytes: Long): String =
            when {
                bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
                bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
                else -> "$bytes B"
            }

        companion object {
            private const val TAG = "ClassEchoQA"
            private const val PARTIAL_QA_DEBOUNCE_MS = 900L
            private const val MAX_QA_HISTORY = 40
            private const val MAX_QA_CONTEXT_ROWS = 14
            private const val MAX_QA_CONTEXT_CHARS = 1_800
            private const val MAX_CONTEXT_ROW_CHARS = 500
        }
    }

data class SessionProgress(
    val label: String,
    val fraction: Float,
)

sealed interface ClassroomEvent {
    data class Message(val text: String) : ClassroomEvent

    data class Finished(
        val sessionId: Long,
        val exportPath: String?,
    ) : ClassroomEvent
}
