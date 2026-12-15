package io.github.ztfang.eye.session

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ztfang.eye.data.recording.M4aMerger
import io.github.ztfang.eye.data.recording.MediaCodecRecorder
import io.github.ztfang.eye.data.repository.SummaryCodec
import io.github.ztfang.eye.domain.engine.asr.CloudTranscriber
import io.github.ztfang.eye.domain.engine.qa.LectureKnowledgeBase
import io.github.ztfang.eye.domain.model.AiBackend
import io.github.ztfang.eye.domain.model.LectureSession
import io.github.ztfang.eye.domain.model.LectureSummary
import io.github.ztfang.eye.domain.model.LocalLlmModel
import io.github.ztfang.eye.domain.model.PostSessionTasks
import io.github.ztfang.eye.domain.model.QaResult
import io.github.ztfang.eye.domain.model.SessionConfig
import io.github.ztfang.eye.domain.model.SummaryBackend
import io.github.ztfang.eye.domain.model.TranscriptSegment
import io.github.ztfang.eye.domain.repository.LocalAiRepository
import io.github.ztfang.eye.domain.repository.SessionRepository
import io.github.ztfang.eye.domain.repository.SettingsRepository
import io.github.ztfang.eye.domain.usecase.qa.QuestionAnswerUseCase
import io.github.ztfang.eye.domain.usecase.qa.QuestionRuleFilter
import io.github.ztfang.eye.domain.usecase.summary.SummarizeLectureUseCase
import io.github.ztfang.eye.engine.summary.LocalSummaryEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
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
        private val localSummaryEngine: LocalSummaryEngine,
        private val questionAnswer: QuestionAnswerUseCase,
        private val knowledgeBase: LectureKnowledgeBase,
        private val settingsRepository: SettingsRepository,
        private val localAiRepository: LocalAiRepository,
        private val llmClient: io.github.ztfang.eye.engine.translation.llm.LLMClient,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** AI 三档来源（全本地 / 混合 / 全 API）；课堂内切换即时生效，答题与实时总结都读它。 */
        val aiBackend: StateFlow<AiBackend> =
            settingsRepository.aiBackend.stateIn(scope, SharingStarted.Eagerly, AiBackend.CLOUD)

        fun setAiBackend(backend: AiBackend) {
            scope.launch { settingsRepository.setAiBackend(backend) }
        }

        /**
         * 课堂里拍照搜题：图片压到 1280px/JPEG 后直接走多模态大模型，
         * 顺带把最近一段课堂转写塞进 user 消息，答案能贴合这节课的讲法。
         */
        suspend fun solvePhoto(bytes: ByteArray): Result<String> =
            withContext(Dispatchers.IO) {
                runCatching {
                    if (!settingsRepository.isLlmConfigReady.first()) {
                        error("尚未配置大模型，请到「设置 → API 设置」填写")
                    }
                    val bitmap =
                        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            ?: error("图片解码失败")
                    val scaled = scaleDown(bitmap, 1280)
                    val out = java.io.ByteArrayOutputStream()
                    scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)
                    if (scaled !== bitmap) scaled.recycle()
                    bitmap.recycle()
                    val base64 =
                        android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
                    val recent =
                        synchronized(qaContextLock) {
                            val all = qaContextRows.joinToString("\n")
                            if (all.length > 1_600) all.takeLast(1_600) else all
                        }
                    val user =
                        buildString {
                            if (recent.isNotBlank()) {
                                appendLine("【这节课最近的讲解】")
                                appendLine(recent)
                                appendLine()
                            }
                            append("请解答图片里的题目：先指出题面，再给解题步骤和最终答案。公式用 LaTeX，中文作答。")
                        }
                    llmClient.visionChat(
                        messages =
                            listOf(
                                "system" to "你是课堂拍照搜题助手。若图片里不是题目，就直接说明看到了什么，不要编题。",
                                "user" to user,
                            ),
                        imageBase64 = base64,
                        mimeType = "image/jpeg",
                        maxTokens = 2_048,
                    )
                }
            }

        /** 手动文字提问：不经过 ASR，直接把问题连同最近课堂内容交给大模型。 */
        suspend fun askText(question: String): Result<String> =
            withContext(Dispatchers.IO) {
                runCatching {
                    if (question.isBlank()) error("问题不能为空")
                    if (!settingsRepository.isLlmConfigReady.first()) {
                        error("尚未配置大模型，请到「设置 → API 设置」填写")
                    }
                    val recent =
                        synchronized(qaContextLock) {
                            val all = qaContextRows.joinToString("\n")
                            if (all.length > 1_600) all.takeLast(1_600) else all
                        }
                    val user =
                        buildString {
                            if (recent.isNotBlank()) {
                                appendLine("【这节课最近的讲解】")
                                appendLine(recent)
                                appendLine()
                            }
                            appendLine("我的问题：${question.trim()}")
                            append("请直接回答，中文，必要时给公式、步骤和例子。")
                        }
                    llmClient.chat(
                        messages =
                            listOf(
                                "system" to "你是课堂助教。回答要贴合这节课正在讲的内容，不要泛泛而谈。",
                                "user" to user,
                            ),
                        maxTokens = 1_600,
                    )
                }
            }

        private fun scaleDown(
            source: android.graphics.Bitmap,
            maxSide: Int,
        ): android.graphics.Bitmap {
            val longest = maxOf(source.width, source.height)
            if (longest <= maxSide) return source
            val ratio = maxSide.toFloat() / longest
            return android.graphics.Bitmap.createScaledBitmap(
                source,
                (source.width * ratio).toInt().coerceAtLeast(1),
                (source.height * ratio).toInt().coerceAtLeast(1),
                true,
            )
        }

        init {
            // 进程被杀后，把遗留的“录制中”会话从分片恢复出来，避免记录永远停在“录制中”。
            scope.launch { recoverInterruptedSessions() }
            // 内置本地模型：安装包里已经带着 GGUF，但 llama.cpp 需要真实文件路径，
            // 所以首次启动在后台把它释放到 filesDir。不等待、不阻塞首帧；用户第一次
            // 用本地总结时通常已经就绪，结束弹窗与详情页会如实显示“已就绪 / 准备中”。
            prepareBundledModelInBackground()
        }

        /**
         * 本地总结的真实可用状态，供结束弹窗 / 详情页展示。
         *
         * 旧版弹窗只写“本地模型”，不区分“安装包内置已释放”“正在释放”“所选 3B 未下载，
         * 会回退到内置 1.5B”这三种情况，用户点下去要么等一分钟不知道在干什么，要么直接失败。
         */
        enum class LocalModelReadiness {
            /** 模型文件已在 filesDir，可直接加载。 */
            READY,

            /** 正在从安装包释放（首次启动或刚切换模型）。 */
            PREPARING,

            /** 安装包内置但尚未释放；下一次使用会先释放（约 1.1GB，数十秒）。 */
            NEEDS_PREPARE,

            /** 设备不支持或没有任何可用模型。 */
            UNAVAILABLE,
        }

        data class LocalModelStatus(
            val model: LocalLlmModel,
            /** 实际会被 LocalSummaryEngine 使用的模型（所选模型不可用时回退）。 */
            val effectiveModel: LocalLlmModel,
            val readiness: LocalModelReadiness,
            /** 释放进度 0..1，仅 [LocalModelReadiness.PREPARING] 时有意义。 */
            val progress: Float,
        )

        private val localModelStatusRaw =
            combine(
                settingsRepository.localLlmModelId,
                localAiRepository.observeLlmModels(),
            ) { selectedId, states ->
                resolveLocalModelStatus(LocalLlmModel.fromId(selectedId), states)
            }
        val localModelStatus: StateFlow<LocalModelStatus> =
            localModelStatusRaw.stateIn(
                scope,
                SharingStarted.Eagerly,
                LocalModelStatus(
                    LocalLlmModel.DEFAULT,
                    LocalLlmModel.DEFAULT,
                    LocalModelReadiness.NEEDS_PREPARE,
                    0f,
                ),
            )

        private fun resolveLocalModelStatus(
            selected: LocalLlmModel,
            states: Map<String, io.github.ztfang.eye.domain.repository.LocalAssetState>,
        ): LocalModelStatus {
            if (!localSummaryEngine.isReady()) {
                return LocalModelStatus(selected, selected, LocalModelReadiness.UNAVAILABLE, 0f)
            }
            // 与 LocalSummaryEngine.resolveModel 同一顺序：所选 → 默认 1.5B → 0.5B
            val candidates = listOf(selected, LocalLlmModel.DEFAULT, LocalLlmModel.QWEN_0_5B).distinctBy { it.id }
            for (model in candidates) {
                val state = states[model.id]
                if (state?.installed == true) {
                    return LocalModelStatus(selected, model, LocalModelReadiness.READY, 1f)
                }
                if (state?.downloading == true) {
                    return LocalModelStatus(selected, model, LocalModelReadiness.PREPARING, state.progress)
                }
                if (model.bundled) {
                    return LocalModelStatus(selected, model, LocalModelReadiness.NEEDS_PREPARE, 0f)
                }
            }
            return LocalModelStatus(selected, selected, LocalModelReadiness.UNAVAILABLE, 0f)
        }

        /** 后台释放所选的内置模型；已就绪时立即返回，不占 IO。 */
        private fun prepareBundledModelInBackground() {
            scope.launch {
                runCatching {
                    val id = settingsRepository.localLlmModelId.first()
                    val model = LocalLlmModel.fromId(id)
                    if (!model.bundled) return@launch
                    if (localAiRepository.llmModelPath(id) != null) return@launch
                    // 用户主动删过内置模型 → 尊重这个决定，只在真正要用时再释放
                    if (localAiRepository.isBundledModelDismissed(id)) {
                        Log.i(TAG, "[BUNDLED_LLM] ${model.id} 已被用户删除，跳过后台释放")
                        return@launch
                    }
                    if (!localSummaryEngine.isReady()) return@launch
                    Log.i(TAG, "[BUNDLED_LLM] 后台释放内置模型 ${model.id}（${model.sizeMb}MB）")
                    localAiRepository.ensureBundledModel(model).onFailure {
                        Log.w(TAG, "[BUNDLED_LLM] 后台释放失败：${it.message}")
                    }
                }
            }
        }

        /** 用户在弹窗里选了“本地总结”时立即开始释放，结束课堂前的几秒钟正好用上。 */
        fun prepareLocalModelNow() {
            val status = localModelStatus.value
            if (status.readiness == LocalModelReadiness.NEEDS_PREPARE) {
                scope.launch {
                    runCatching { localAiRepository.ensureBundledModel(status.effectiveModel) }
                }
            }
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

        /** 识别到该问题时的课堂上下文快照；手动答题按钮可能隔很久才按，不能用按下时的上下文。 */
        @Volatile
        private var detectedQuestionContext: List<String> = emptyList()

        /**
         * 回答模式：true=自动（识别到提问立即请求 AI，现有行为）；false=手动（只识别问题，
         * 用户点按钮才请求）。仅本次课堂有效，开始新课堂时恢复自动。
         */
        private val _autoAnswer = MutableStateFlow(true)
        val autoAnswer: StateFlow<Boolean> = _autoAnswer.asStateFlow()

        /** 当前请求尚未结束时到达的最新提问，串行补答，不丢问题。所有读写都在 [qaSubmitLock] 内完成。 */
        private var pendingQuestion: String? = null
        private var pendingContext: List<String> = emptyList()

        /**
         * 答题提交锁：保护 [_qaThinking] 的「检查→置位」与 [pendingQuestion]/[pendingContext] 的读写。
         *
         * 旧实现是无锁的普通 var：final 行在主线程、partial 防抖在 IO 线程，两条路径可能同时
         * 看到 `_qaThinking=false` 并各自发起一次 LLM 调用（同一问答两次、扣两次费），
         * 或在 finally 弹出排队问题时与新的写入互相覆盖丢问题。
         */
        private val qaSubmitLock = Any()

        /** 是否有 LLM 请求真的在飞（暂停会把 [_qaThinking] 清掉，不能用它判断并发）。 */
        private var qaRequestInFlight = false

        /**
         * 「等下一句再回判」缓存的提问。
         *
         * 老师的问句收口后先不答：等下一句开始（第一个 partial 或下一条 final）才去答，
         * 给「是不是说给你们听的」留一个判断窗口，也避免老师自问自答时插嘴。
         * 若下一句一直不来（老师等你们回答），[ANSWER_DEFER_TIMEOUT_MS] 后兜底作答。
         */
        private var deferredQuestion: String? = null
        private var deferredContext: List<String> = emptyList()
        private var deferredJob: Job? = null

        /**
         * 实时总结：每生成一次就追加一段 Markdown 大纲。
         *
         * 只把「上次总结之后的新内容」喂给模型，旧内容已经在上一段里了，
         * 这样长课也不会把上下文越滚越大，本地 1.5B 也扛得住。
         */
        private val _liveSummary = MutableStateFlow<List<String>>(emptyList())
        val liveSummary: StateFlow<List<String>> = _liveSummary.asStateFlow()

        private val liveSummaryLock = Any()
        private val liveSummaryPending = StringBuilder()
        private var liveSummaryLastAt = 0L
        private var liveSummaryJob: Job? = null
        private var liveSummaryWatchdog: Job? = null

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

        /**
         * 实时稿落库的串行化。
         *
         * 旧实现每收一句就 `scope.launch { appendRealtimeText(...) }`：多个协程在 IO 线程池上
         * 并发起跑，执行顺序无保证，短句可能比长句先写，最后一次写入反而是旧快照
         * （表现为详情页少最后几句）。这里改成「只保留最新快照 + 单消费者串行写」，
         * 收尾时再同步 flush 一次最终文本。
         */
        private val realtimeSaveLock = Any()
        private var pendingRealtimeSnapshot: Pair<String, Int>? = null
        private var realtimeSaverJob: Job? = null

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
            synchronized(qaSubmitLock) {
                pendingQuestion = null
                pendingContext = emptyList()
            }
            partialQaJob?.cancel()
            partialQaJob = null
            lastPartialQuestion = null
            // 请求还在飞时保留 thinking，等 finally 清；否则暂停后立刻点手动按钮会并发发两次。
            if (!qaRequestInFlight) _qaThinking.value = false
        }

        /** 继续课堂：恢复有效计时，音频与识别由页面重新拉起。 */
        fun resumeSession() {
            if (!isActive() || !_isPaused.value) return
            if (pausedAt > 0L) {
                totalPausedMs += (System.currentTimeMillis() - pausedAt).coerceAtLeast(0L)
            }
            pausedAt = 0L
            _isPaused.value = false
            // 暂停期间从手动切回自动、或切回自动后又暂停：恢复时把还没答的上一问补上。
            answerPendingIfAuto()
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
                    // 翻译后端是“随课堂选择”的：开始页选了什么就写回全局设置，
                    // SubtitleManager 的 translationEngine collector 会立即切换引擎。
                    settingsRepository.setTranslationEngine(config.translationEngine)
                    // 新课堂：清空上一节课的实时稿分块，但保留内置条目/导入讲义/扩展包。
                    knowledgeBase.startSession()
                    val id = sessionRepository.createSession(courseName.ifBlank { "未命名课程" }, config)
                    // 录音分片先落地，再把会话标记为「进行中」。
                    // 旧实现先置 _activeSessionId 再 start 录音：start 是挂起函数，主线程可能已经
                    // 收到那个中间值并把全屏课堂页拉起来，随后 start 失败把 id 清空，页面却留在
                    // 一个不存在的课堂上；同时 _sessionStartedAt 也残留为非空。
                    if (config.recordAudio) {
                        val bitRate = if (config.highQualityAudio) 128_000 else 64_000
                        val started = recorder.start(id, 16_000, bitRate)
                        if (started.isFailure) {
                            runCatching { recorder.abort() }
                            sessionRepository.updateStatus(id, "FAILED")
                            return@withContext Result.failure(started.exceptionOrNull() ?: IllegalStateException("录音启动失败"))
                        }
                    }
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
                    detectedQuestionContext = emptyList()
                    _autoAnswer.value = true
                    _answerHistory.value = emptyList()
                    _liveSummary.value = emptyList()
                    synchronized(liveSummaryLock) { liveSummaryPending.setLength(0) }
                    liveSummaryLastAt = System.currentTimeMillis()
                    liveSummaryJob?.cancel()
                    liveSummaryJob = null
                    liveSummaryWatchdog?.cancel()
                    liveSummaryWatchdog = null
                    synchronized(qaSubmitLock) {
                        pendingQuestion = null
                        pendingContext = emptyList()
                    }
                    partialQaJob?.cancel()
                    partialQaJob = null
                    lastPartialQuestion = null
                    clearQaContext()
                    _qaThinking.value = false
                    qaErrorNotified = false
                    _activeSessionId.value = id
                    _sessionStartedAt.value = startedAt
                    Result.success(id)
                } catch (e: Exception) {
                    _activeSessionId.value = null
                    _sessionStartedAt.value = null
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
                // 云端补答需要更长、更完整的上下文；本地引擎只取最后 6 行，
                // 所以把「前文概要」放在列表最前面——本地会自然丢掉，云端能读到。
                buildList {
                    val outline = _liveSummary.value.lastOrNull()?.trim().orEmpty()
                    if (outline.isNotBlank()) {
                        add("【前文概要】" + outline.replace('\n', ' ').take(900))
                    }
                    addAll(context)
                }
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
            // 暂停/结束流程里 stopAudioProcessing 会把暂停前已上屏的半句补成 final 行；
            // 这些内容是暂停前说的，必须进实时稿，只是不再触发答题。
            val paused = _isPaused.value
            // final 已到，取消同一句的 partial 兜底，避免 partial/final 各答一次。
            partialQaJob?.cancel()
            partialQaJob = null
            lastPartialQuestion = null
            if (!_config.value.transcribe) return
            val clean = text.trim()
            if (clean.isBlank()) return
            // 下一句开始记录，说明上一句的「提问窗口」结束了：这时才回判上一句是否要答。
            flushDeferredAnswer()
            // 本堂课全文进入本地知识库：后面的提问可以用到更早讲过的定义/公式，
            // 而不只是最近 5 行上下文。
            knowledgeBase.appendTranscript(clean)
            // 实时总结：先攒进待总结缓冲，满足双阈值且模型空闲时在后台压成大纲
            appendLiveSummaryRow(clean)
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
                scheduleRealtimeSave(id, snapshot, rows)
            }

            if (paused || !_config.value.liveQa) return
            // 先用本地规则把问题亮出来，不依赖 LLM 是否配置成功。
            // 自动模式用更严的门槛：每一次误报都是一次真实的 LLM 调用（云端计费、本地占 CPU），
            // 环境噪声和“对不对 / 听懂了吗”这类口头禅不应触发答题；手动模式仍用宽松规则，
            // 只负责把候选问题亮出来，由用户决定要不要答。
            if (isQuestionForCurrentMode(clean)) {
                // 只更新“疑似提问”，不撤上一问答案：新答案到达前，底部继续显示
                // 上一个已回答的问题，避免出现空窗或“问题 A + 答案 B”错配。
                val context = contextForFinalQuestion(clean)
                detectedQuestionContext = context
                _detectedQuestion.value = clean
                Log.d(TAG, "detected question: $clean")
                // 手动模式下只识别、不请求；等用户点底部按钮再答。
                if (_autoAnswer.value) deferAnswer(clean, context)
            } else {
                appendQaContext(clean)
            }
        }

        /** 自动模式走严格门槛（见 [QuestionRuleFilter.isAutoAnswerable]），手动模式走宽松规则。 */
        private fun isQuestionForCurrentMode(clean: String): Boolean =
            if (_autoAnswer.value) {
                QuestionRuleFilter.isAutoAnswerable(clean)
            } else {
                QuestionRuleFilter.classify(clean).isQuestion
            }

        /** 单消费者写实时稿：同一时刻只有一次 Room 写入，快照永远按时间顺序落库。 */
        private fun scheduleRealtimeSave(
            id: Long,
            snapshot: String,
            rows: Int,
        ) {
            synchronized(realtimeSaveLock) {
                pendingRealtimeSnapshot = snapshot to rows
                if (realtimeSaverJob?.isActive == true) return
                realtimeSaverJob =
                    scope.launch {
                        while (true) {
                            val next =
                                synchronized(realtimeSaveLock) {
                                    val value = pendingRealtimeSnapshot
                                    pendingRealtimeSnapshot = null
                                    value
                                } ?: break
                            runCatching { sessionRepository.appendRealtimeText(id, next.first, next.second) }
                        }
                    }
            }
        }

        /** 收尾时把最终快照写进去，并等待在途写入结束，避免旧快照覆盖新文本。 */
        private suspend fun flushRealtimeText(
            id: Long,
            snapshot: String,
            rows: Int,
        ) {
            val job =
                synchronized(realtimeSaveLock) {
                    pendingRealtimeSnapshot = null
                    realtimeSaverJob.also { realtimeSaverJob = null }
                }
            job?.cancelAndJoin()
            runCatching { sessionRepository.appendRealtimeText(id, snapshot, rows) }
        }

        /**
         * 串行生成答案。
         *
         * ASR 常把“先问大家一句”和真正的疑问句切成两行 final；如果上一问的 LLM
         * 还在返回，旧实现会直接丢掉后一行，表现就是“字幕有、答案没有”。
         * 这里把最新一条排队，等当前请求结束后补答。
         *
         * 「检查 _qaThinking → 占位 → 登记排队」必须在 [qaSubmitLock] 内原子完成：
         * final 行来自主线程、partial 防抖来自 IO 线程，无锁时两条路径可能同时看到
         * `_qaThinking=false` 各发一次请求（同一问答两次），或 finally 弹出排队问题时
         * 与新的写入互相覆盖丢问题。
         */
        private fun requestAnswer(
            question: String,
            context: List<String> = emptyList(),
            manual: Boolean = false,
        ) {
            if (_isPaused.value) return
            synchronized(qaSubmitLock) {
                // 手动模式下自动路径（final/partial）可能刚好在切换前跑进来，这里再拦一次。
                if (!manual && !_autoAnswer.value) return
                if (_qaThinking.value || qaRequestInFlight) {
                    // 手动按钮只答“上一问”，不排队：按钮按下时已有请求在跑，直接忽略。
                    if (manual) return
                    pendingQuestion = question
                    pendingContext = context
                    Log.d(TAG, "queue question while answering: $question context=${context.size}")
                    return
                }
                _qaThinking.value = true
                qaRequestInFlight = true
            }
            scope.launch {
                try {
                    val result = questionAnswer.onFinal(
                    question,
                    context,
                    confidenceThreshold = _config.value.qaConfidenceThreshold,
                )
                    // 暂停期间返回的旧答案不再上屏，避免“暂停了还在答题”。
                    if (result != null && !_isPaused.value) {
                        synchronized(qaSubmitLock) {
                            // 只在这条答案仍对应当前“上一问”时才回写；手动答题期间老师
                            // 又问了新问题（detectedQuestion 已换成 B）时不能覆盖 B。
                            val current = _detectedQuestion.value?.trim().orEmpty()
                            val stillCurrent =
                                current.isEmpty() ||
                                    QuestionRuleFilter.similar(
                                        QuestionRuleFilter.normalize(current),
                                        QuestionRuleFilter.normalize(question),
                                    )
                            if (pendingQuestion == null && stillCurrent) {
                                _detectedQuestion.value = result.question.ifBlank { question }
                            }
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
                        // 手动按钮是用户明确要答案：保留问题卡片，并提示这次没生成，
                        // 否则按钮会连点却毫无反馈。
                        if (manual) {
                            val current = _detectedQuestion.value?.trim().orEmpty()
                            if (current.isEmpty() ||
                                QuestionRuleFilter.similar(
                                    QuestionRuleFilter.normalize(current),
                                    QuestionRuleFilter.normalize(question),
                                )
                            ) {
                                _detectedQuestion.value = question
                                _events.tryEmit(
                                    io.github.ztfang.eye.session.ClassroomEvent.Message(
                                        "AI 没有生成答案，请检查 API 设置后再试",
                                    ),
                                )
                            }
                        } else if (_answer.value == null) {
                            // LLM 判定这不是提问（或该句被去重/节流）。若此前还没有答案，
                            // 撤掉“识别到提问”卡片，避免把“请问一下大家”这类过渡语
                            // 误显示成“本题没有生成答案”。有排队问题时保留它。
                            // 注意：引擎异常（网络/配置）不走这里而是进 catch，卡片保留并提示一次。
                            _detectedQuestion.value = synchronized(qaSubmitLock) { pendingQuestion }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "question answering failed", e)
                    // 答题失败绝不影响字幕与录音；自动模式同一节课只提示一次，避免刷屏；
                    // 手动模式每次按下都要有反馈。
                    if (manual || !qaErrorNotified) {
                        qaErrorNotified = true
                        _events.tryEmit(
                            ClassroomEvent.Message("答题不可用：${e.message ?: "请检查 API 设置"}"),
                        )
                    }
                } finally {
                    var next: String? = null
                    var nextContext: List<String> = emptyList()
                    synchronized(qaSubmitLock) {
                        qaRequestInFlight = false
                        _qaThinking.value = false
                        next = pendingQuestion
                        nextContext = pendingContext
                        pendingQuestion = null
                        pendingContext = emptyList()
                    }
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
            // 新的一句开始上屏：上一句如果是提问，现在可以答了
            flushDeferredAnswer(clean)
            if (!isQuestionForCurrentMode(clean)) return

            val now = System.currentTimeMillis()
            if (clean == lastPartialQuestion && now - lastPartialQuestionAt < 8_000L) return
            lastPartialQuestion = clean
            lastPartialQuestionAt = now
            partialQaJob?.cancel()
            partialQaJob =
                scope.launch {
                    delay(PARTIAL_QA_DEBOUNCE_MS)
                    if (!isActive() || _isPaused.value || !_config.value.liveQa) return@launch
                    val context = contextForPartialQuestion(clean)
                    detectedQuestionContext = context
                    _detectedQuestion.value = clean
                    Log.d(TAG, "partial question: $clean context=${context.size}")
                    if (_autoAnswer.value) deferAnswer(clean, context)
                }
        }

        /**
         * 把已判定的提问挂起，等下一句开始再答。
         *
         * 与「识别到就立刻答」相比，多了一个句间窗口：老师自问自答、或只是口头禅式的
         * 「对不对」时，下一句马上接上，这一问就直接作废，不会抢话。
         */
        private fun deferAnswer(question: String, context: List<String>) {
            deferredQuestion = question
            deferredContext = context
            deferredJob?.cancel()
            deferredJob =
                scope.launch {
                    delay(ANSWER_DEFER_TIMEOUT_MS)
                    flushDeferredAnswer()
                }
        }

        /**
         * 兑现挂起的提问。
         *
         * [newText] 是刚上屏的新句：如果它其实就是同一句（老师还在说这一问），不能算
         * 「下一句开始了」，直接跳过；传 null 表示超时兜底，无条件兑现。
         */
        private fun flushDeferredAnswer(newText: String? = null) {
            val question = deferredQuestion ?: return
            if (newText != null) {
                val a = QuestionRuleFilter.normalize(question)
                val b = QuestionRuleFilter.normalize(newText)
                val sameSentence =
                    a == b || QuestionRuleFilter.similar(a, b) ||
                        (a.length >= 6 && b.length >= 6 && a.take(6) == b.take(6))
                if (sameSentence) return
            }
            if (!isActive() || _isPaused.value || !_config.value.liveQa || !_autoAnswer.value) {
                deferredQuestion = null
                deferredContext = emptyList()
                deferredJob?.cancel()
                deferredJob = null
                return
            }
            // 上一问还在答：保留，等这次请求结束时的排队逻辑接走
            if (_qaThinking.value || qaRequestInFlight) return
            val context = deferredContext
            deferredQuestion = null
            deferredContext = emptyList()
            deferredJob?.cancel()
            deferredJob = null
            Log.d(TAG, "deferred answer fired: $question")
            requestAnswer(question, context)
        }

        /**
         * 实时总结：攒稿 + 触发。
         *
         * 双阈值——距上次 ≥2 分钟且新增 ≥500 字才生成；另有 5 分钟保底检查，
         * 攒够 200 字就强插一次，避免老师讲得慢时整节课都没有总结。
         * 只在 LLM 空闲时跑，答题永远优先，绝不和答题抢同一个本地模型。
         */
        private fun appendLiveSummaryRow(row: String) {
            if (!_config.value.showSummary) return
            synchronized(liveSummaryLock) {
                if (liveSummaryPending.isNotEmpty()) liveSummaryPending.append('\n')
                liveSummaryPending.append(row)
            }
            startLiveSummaryWatchdog()
            maybeGenerateLiveSummary()
        }

        private fun startLiveSummaryWatchdog() {
            if (liveSummaryWatchdog?.isActive == true) return
            liveSummaryWatchdog =
                scope.launch {
                    while (isActive()) {
                        delay(LIVE_SUMMARY_CHECK_MS)
                        maybeGenerateLiveSummary(hard = true)
                    }
                }
        }

        private fun maybeGenerateLiveSummary(hard: Boolean = false) {
            if (!isActive() || _isPaused.value || !_config.value.showSummary) return
            if (liveSummaryJob?.isActive == true) return
            // 答题优先：有请求在飞就等下一轮，不抢同一个模型
            if (_qaThinking.value || qaRequestInFlight) return
            val chars = synchronized(liveSummaryLock) { liveSummaryPending.length }
            if (chars < LIVE_SUMMARY_HARD_MIN_CHARS) return
            val idleMs = System.currentTimeMillis() - liveSummaryLastAt
            val due =
                (idleMs >= LIVE_SUMMARY_INTERVAL_MS && chars >= LIVE_SUMMARY_MIN_CHARS) ||
                    (hard && idleMs >= LIVE_SUMMARY_CHECK_MS && chars >= LIVE_SUMMARY_HARD_MIN_CHARS)
            if (!due) return
            val chunk =
                synchronized(liveSummaryLock) {
                    val text = liveSummaryPending.toString().trim()
                    liveSummaryPending.setLength(0)
                    text
                }
            if (chunk.isBlank()) return
            val previous = _liveSummary.value.lastOrNull().orEmpty()
            // 三档来源决定总结走哪：全本地只许机上跑，全 API 只许云端，混合才本地优先再上云。
            val mode = aiBackend.value
            val localReady = localSummaryEngine.isReady()
            liveSummaryJob =
                scope.launch {
                    val result =
                        if (mode == AiBackend.CLOUD) {
                            if (summarizeLecture.isCloudReady()) {
                                summarizeLecture.complete(
                                    LIVE_SUMMARY_SYSTEM,
                                    buildLiveSummaryPrompt(previous, chunk),
                                )
                            } else {
                                Result.failure(IllegalStateException("全 API 模式但未配置大模型"))
                            }
                        } else if (localReady) {
                            localSummaryEngine.complete(
                                LIVE_SUMMARY_SYSTEM,
                                buildLiveSummaryPrompt(previous, chunk),
                            )
                        } else if (mode == AiBackend.HYBRID && summarizeLecture.isCloudReady()) {
                            summarizeLecture.complete(
                                LIVE_SUMMARY_SYSTEM,
                                buildLiveSummaryPrompt(previous, chunk),
                            )
                        } else {
                            Result.failure(IllegalStateException("没有可用的总结模型"))
                        }
                    result
                        .onSuccess { raw ->
                            val clean = sanitizeLiveSummaryBlock(raw, _liveSummary.value)
                            if (clean != null) {
                                _liveSummary.value = _liveSummary.value + clean
                                liveSummaryLastAt = System.currentTimeMillis()
                                appendLiveSummaryToFile(clean)
                            }
                        }.onFailure {
                            // 失败静默：把内容放回缓冲，下一轮再试，不打扰上课
                            synchronized(liveSummaryLock) {
                                if (liveSummaryPending.isEmpty()) {
                                    liveSummaryPending.append(chunk)
                                } else {
                                    liveSummaryPending.append('\n').append(chunk)
                                }
                            }
                        }
                }
        }

        private fun buildLiveSummaryPrompt(
            previous: String,
            chunk: String,
        ): String =
            buildString {
                if (previous.isNotBlank()) {
                    append("上一段大纲（只用于衔接，不要重复）：\n")
                    append(previous.take(500))
                    append("\n\n")
                }
                append("这是老师刚刚讲的新内容：\n")
                append(chunk.take(4000))
                append("\n\n只输出这段对应的 3-6 条 Markdown 无序列表，每行以“- ”开头，")
                append("保留公式、数字、定义、作业；不要标题、不要开场白、不要复述全文。")
            }

        /**
         * 清洗实时总结块。
         *
         * 本地 1.5B 常带回“好的，以下是本段要点”这类开场白、``` 代码围栏、
         * 或者把上一段原样再抄一遍。旧实现直接 `raw.trim()` 就上屏，用户看到
         * 的就是一段段前言和重复条目。这里只保留真正的列表项，并与前文去重。
         */
        private fun sanitizeLiveSummaryBlock(
            raw: String,
            previousBlocks: List<String>,
        ): String? {
            var text = raw.trim()
            if (text.startsWith("```")) {
                text = text.removePrefix("```markdown").removePrefix("```md").removePrefix("```")
                val end = text.lastIndexOf("```")
                if (end >= 0) text = text.substring(0, end)
            }
            text = text.trim()
            if (text.isBlank()) return null

            val previousLines =
                previousBlocks
                    .flatMap { it.lines() }
                    .map { it.replace(Regex("""\s+"""), "").trim() }
                    .filter { it.length >= 6 }
                    .toSet()

            val bullets = mutableListOf<String>()
            text.lines().forEach { line ->
                val trimmed = line.trim()
                if (trimmed.isBlank() || trimmed.startsWith("#")) return@forEach
                val isBullet =
                    trimmed.startsWith("- ") || trimmed.startsWith("* ") ||
                        trimmed.startsWith("• ") || trimmed.startsWith("· ")
                if (!isBullet) return@forEach
                val item = io.github.ztfang.eye.domain.model.SummarySanitizer.cleanItem(trimmed) ?: return@forEach
                val normalized = item.replace(Regex("""\s+"""), "")
                if (normalized.length < 4) return@forEach
                if (previousLines.any { it == normalized || (it.length >= 8 && normalized.contains(it)) }) {
                    return@forEach
                }
                if (bullets.any { it.replace(Regex("""\s+"""), "") == normalized }) return@forEach
                bullets += item
            }
            if (bullets.isNotEmpty()) {
                return bullets.take(8).joinToString("\n") { "- $it" }
            }
            // 模型没按列表输出：整段压缩成一条，至少不要把前言和围栏原样糊上去
            val fallback =
                io.github.ztfang.eye.domain.model.SummarySanitizer.cleanItem(text)
                    ?: return null
            return "- $fallback"
        }

        /** 增量写盘：一节课一个 md，每次只在末尾追加一段，旧内容不重写。 */
        private fun appendLiveSummaryToFile(block: String) {
            val id = _activeSessionId.value ?: return
            val course = currentCourseName
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val dir = java.io.File(context.filesDir, "live-summary").apply { mkdirs() }
                    val file = java.io.File(dir, "session-$id.md")
                    if (!file.exists()) {
                        file.writeText("# $course · 课堂实时总结\n\n")
                    }
                    file.appendText("$block\n\n")
                }
            }
        }

        fun clearAnswer() {
            _answer.value = null
            _detectedQuestion.value = null
            detectedQuestionContext = emptyList()
            _answerHistory.value = emptyList()
            synchronized(qaSubmitLock) {
                pendingQuestion = null
                pendingContext = emptyList()
            }
            partialQaJob?.cancel()
            partialQaJob = null
            lastPartialQuestion = null
            deferredQuestion = null
            deferredContext = emptyList()
            deferredJob?.cancel()
            deferredJob = null
            clearQaContext()
        }

        /**
         * 切换自动/手动回答。
         *
         * 自动→手动：丢弃已排队但还没开始的自动提问，正在生成的那一条允许完成。
         * 手动→自动：如果当前有一个还没回答的“上一问”，立刻补答，避免切回自动后
         * 要等老师再问一句才恢复。
         */
        fun setAutoAnswer(enabled: Boolean) {
            if (_autoAnswer.value == enabled) return
            _autoAnswer.value = enabled
            if (!enabled) {
                synchronized(qaSubmitLock) {
                    pendingQuestion = null
                    pendingContext = emptyList()
                }
                return
            }
            answerPendingIfAuto()
        }

        /**
         * 课堂进行中就地把配置改掉，立即生效（显示开关、输入方式、置信度门槛）。
         *
         * 只改 [SessionConfig] 里那些运行时可变的字段；asrModel / 录音质量这类
         * 需要重开引擎的项，仍由开始页决定，不在课堂中途改。
         */
        fun updateConfig(transform: (SessionConfig) -> SessionConfig) {
            val old = _config.value
            val next = transform(old)
            if (next != old) _config.value = next
        }

        /** 自动模式下，把「已识别但还没答」的上一问补答；已答过的不重复扣费。 */
        private fun answerPendingIfAuto() {
            if (!_autoAnswer.value || _isPaused.value || !_config.value.liveQa) return
            if (_qaThinking.value || qaRequestInFlight) return
            val question = _detectedQuestion.value?.trim().orEmpty()
            if (question.isEmpty()) return
            val normalized = QuestionRuleFilter.normalize(question)
            if (_answerHistory.value.any {
                    QuestionRuleFilter.similar(QuestionRuleFilter.normalize(it.question), normalized)
                }
            ) {
                return
            }
            requestAnswer(question, detectedQuestionContext)
        }

        /** 手动模式：用户按下按钮，才用识别到的上一问去请求 AI。 */
        fun answerLatestQuestion() {
            if (!isActive() || _isPaused.value || !_config.value.liveQa) return
            if (_qaThinking.value) return
            val question = _detectedQuestion.value?.trim().orEmpty()
            if (question.isEmpty()) return
            Log.d(TAG, "manual answer requested: $question context=${detectedQuestionContext.size}")
            requestAnswer(question, detectedQuestionContext, manual = true)
        }

        /** 供 UI 调用：收尾任务跑在 Manager 自己的 IO scope，页面销毁不会取消上传/总结。 */
        fun finishAsync(tasks: PostSessionTasks) {
            scope.launch {
                runCatching { finishSession(tasks) }
                    .onFailure { _events.tryEmit(ClassroomEvent.Message("结束课堂失败：${it.message ?: "未知错误"}")) }
            }
        }

        fun retranscribeAsync(sessionId: Long) {
            scope.launch { retranscribe(sessionId) }
        }

        fun summarizeAsync(
            sessionId: Long,
            backend: SummaryBackend = SummaryBackend.CLOUD,
        ) {
            scope.launch { regenerateSummary(sessionId, backend) }
        }

        fun exportAsync(sessionId: Long) {
            // 以前导出失败完全不吭声（只把 Result 丢掉），用户点了没反应也不知道为什么。
            // 现在失败也发一条提示，成功提示由 exportMarkdown 内部发出。
            scope.launch {
                exportMarkdown(sessionId)
                    .onFailure { _events.tryEmit(ClassroomEvent.Message("导出失败：${it.message ?: "未知错误"}")) }
            }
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
                synchronized(qaSubmitLock) {
                    pendingQuestion = null
                    pendingContext = emptyList()
                }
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
                flushRealtimeText(id, snapshot, rows)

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
                // 数据库写失败不能让整个收尾流程抛出未捕获异常（Manager scope 没有
                // CoroutineExceptionHandler，直接抛会崩掉进程）；提示后继续把内存状态复位。
                runCatching { sessionRepository.finishSession(id, duration, audioPath, audioSize, "REVIEW") }
                    .onFailure { _events.tryEmit(ClassroomEvent.Message("保存课堂记录失败：${it.message ?: "未知错误"}")) }
                _activeSessionId.value = null
                _sessionStartedAt.value = null
                totalPausedMs = 0L
                pausedAt = 0L
                // 本地模型占 1–2GB 内存，课堂结束后异步卸载；但本地总结马上要用同一个
                // LocalLlmRuntime，先 release 会立刻触发一次 1.1GB 重新加载。等总结跑完再卸。
                val keepLocalRuntimeForSummary =
                    tasks.generateSummary && tasks.summaryBackend == SummaryBackend.LOCAL
                if (!keepLocalRuntimeForSummary) {
                    scope.launch { runCatching { questionAnswer.release() } }
                }

                var exportPath: String? = null
                try {
                    if (tasks.cloudReTranscribe) {
                        if (audioPath == null) {
                            _events.tryEmit(ClassroomEvent.Message("没有录音文件，跳过云端精修"))
                        } else {
                            retranscribe(id)
                        }
                    }
                    if (tasks.generateSummary) {
                        regenerateSummary(id, tasks.summaryBackend)
                    }
                    if (tasks.exportMarkdown) {
                        // 导出失败以前被静默吞掉（课程名含 / : 等非法字符时文件写不出来），
                        // 用户以为已经导出。现在明确提示，课堂本身仍然正常结束。
                        exportMarkdown(id)
                            .onSuccess { exportPath = it }
                            .onFailure { _events.tryEmit(ClassroomEvent.Message("导出 Markdown 失败：${it.message ?: "未知错误"}")) }
                    }
                    val audioToDelete = audioPath
                    if (tasks.deleteAudio && audioToDelete != null) {
                        runCatching { File(audioToDelete).delete() }
                        sessionRepository.deleteAudio(id)
                    }
                    Result.success(id)
                } catch (e: Exception) {
                    _events.tryEmit(ClassroomEvent.Message("收尾任务失败：${e.message}"))
                    Result.success(id)
                } finally {
                    // Finished 必须在 finally 里发：旧实现放在 try 末尾，一旦转写/总结抛异常
                    // 就再也发不出去，全屏课堂的“正在结束”遮罩会永远停在屏幕上，返回键也被吞掉。
                    _events.tryEmit(ClassroomEvent.Finished(id, exportPath))
                    if (keepLocalRuntimeForSummary) {
                        scope.launch { runCatching { questionAnswer.release() } }
                    }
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
        suspend fun regenerateSummary(
            sessionId: Long,
            backend: SummaryBackend = SummaryBackend.CLOUD,
        ): Result<LectureSummary> =
            withContext(Dispatchers.IO) {
                val useLocal = backend == SummaryBackend.LOCAL
                try {
                    val session = sessionRepository.getSession(sessionId)
                        ?: return@withContext Result.failure(IllegalArgumentException("会话不存在"))
                    val text =
                        session.refinedText?.takeIf { it.isNotBlank() }
                            ?: session.realtimeText.takeIf { it.isNotBlank() }
                            ?: return@withContext Result.failure(IllegalStateException("这节课没有可总结的文字"))
                    if (useLocal) {
                        if (!localSummaryEngine.isReady()) {
                            // isReady 只代表设备支持；本地模型没下载时这里以前也说“设备不支持”，
                            // 把“去设置下载 1.1GB 模型”这一条真正可行的出路藏掉了。
                            val msg = "本地总结暂不可用：请到「设置 → 本地模型」下载模型，或改用云端总结"
                            _events.tryEmit(ClassroomEvent.Message(msg))
                            return@withContext Result.failure(IllegalStateException(msg))
                        }
                    } else {
                        if (!summarizeLecture.isReady()) {
                            val msg = "尚未配置大模型，无法生成总结"
                            _events.tryEmit(ClassroomEvent.Message(msg))
                            return@withContext Result.failure(IllegalStateException(msg))
                        }
                        // SummarizeLectureUseCase.isReady() 恒为 true；真正的门闩是 API Key / URL。
                        // 没配大模型时直接给出可操作的提示，而不是把请求发出去收回 401 再报“总结失败”。
                        if (!settingsRepository.isLlmConfigReady.first()) {
                            val msg = "尚未配置大模型，无法生成总结（设置 → API 设置）"
                            _events.tryEmit(ClassroomEvent.Message(msg))
                            return@withContext Result.failure(IllegalStateException(msg))
                        }
                    }
                    val label =
                        when {
                            !useLocal -> "正在生成总结"
                            // 模型还在从安装包释放时如实说明，不要让用户盯着“生成总结”等一分钟
                            localModelStatus.value.readiness == LocalModelReadiness.READY ->
                                "正在本地生成总结（离线，不上传）"
                            else -> "正在释放内置模型，随后本地生成总结"
                        }
                    _progress.value = SessionProgress(label, 0.02f)
                    val summary =
                        (
                            if (useLocal) {
                                summarizeLecture.summarize(
                                    selected = localSummaryEngine,
                                    transcript = text,
                                    chunkSize = SummarizeLectureUseCase.LOCAL_CHUNK_SIZE,
                                    reduceBatchSize = SummarizeLectureUseCase.LOCAL_REDUCE_BATCH,
                                ) { fraction ->
                                    _progress.value = SessionProgress(label, 0.02f + fraction * 0.9f)
                                }
                            } else {
                                summarizeLecture.summarize(text) { fraction ->
                                    _progress.value = SessionProgress(label, 0.02f + fraction * 0.9f)
                                }
                            }
                        ).getOrElse {
                            _progress.value = null
                            _events.tryEmit(ClassroomEvent.Message("总结失败：${it.message}"))
                            return@withContext Result.failure(it)
                        }
                    sessionRepository.saveSummary(sessionId, SummaryCodec.encode(summary))
                    _progress.value = null
                    _events.tryEmit(
                        ClassroomEvent.Message(if (useLocal) "课程总结已生成（本地，未上传）" else "课程总结已生成"),
                    )
                    Result.success(summary)
                } catch (e: Exception) {
                    _progress.value = null
                    Result.failure(e)
                } finally {
                    // 详情页手动点「本地总结」时没有课堂收尾流程替它卸模型：1.2GB 的本地模型
                    // 会一直常驻后台（实测 PSS 2.2GB），直到下次课堂结束才释放。用完即卸。
                    if (useLocal && _activeSessionId.value == null) {
                        scope.launch { runCatching { questionAnswer.release() } }
                    }
                }
            }

        suspend fun exportMarkdown(sessionId: Long): Result<String> =
            withContext(Dispatchers.IO) {
                try {
                    val session = sessionRepository.getSession(sessionId)
                        ?: return@withContext Result.failure(IllegalArgumentException("会话不存在"))
                    val summary = SummaryCodec.decode(session.summaryJson)
                    // 目录名必须与 res/xml/file_paths.xml 里的 <external-files-path path="Exports/"> 完全一致：
                    // 以前写成小写 exports，FileProvider 匹配不到，分享时会直接抛 IllegalArgumentException。
                    val dir = (context.getExternalFilesDir("Exports") ?: File(context.filesDir, "Exports"))
                        .apply { mkdirs() }
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date(session.startedAt))
                    // 课程名是用户随手输入的，可能含 / \ : * ? " < > | 等文件名非法字符，
                    // 直接拼接会在 writeText 时抛 IOException，导致“导出成功却找不到文件”。
                    val safeCourse = session.courseName.replace(UNSAFE_FILENAME_CHARS, "_").trim().ifBlank { "未命名课程" }
                    val file = File(dir, "课堂_${safeCourse.take(20)}_$stamp.md")
                    file.writeText(buildMarkdown(session, summary))
                    // 课堂里攒下的实时总结单独落在一个 md 里，导出时并进同一份，课后打开就是完整笔记
                    val liveFile = File(File(context.filesDir, "live-summary"), "session-$sessionId.md")
                    if (liveFile.exists()) {
                        val live = runCatching { liveFile.readText() }.getOrDefault("")
                        if (live.isNotBlank()) {
                            file.appendText("\n\n---\n\n## 课堂实时总结\n\n" + live.substringAfter("\n\n", live).trim() + "\n")
                        }
                    }
                    // 只提示文件名：/storage/emulated/0/Android/data/... 这种路径
                    // Android 11+ 的文件管理器根本进不去，给用户看也没用。
                    _events.tryEmit(ClassroomEvent.Message("已导出：${file.name}"))
                    Result.success(file.absolutePath)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

        /**
         * 导出这节课的录音为可分享的 m4a。
         *
         * 源文件在 files/recordings/<id>/lecture.m4a，文件名对用户没有意义，
         * 这里复制一份到 Exports/ 并改成「课堂_课程名_日期_录音.m4a」，再交给分享面板。
         * 复制而不是直接分享原文件：一是文件名可读，二是用户可放心删除课程而不影响已导出的音频。
         */
        suspend fun exportAudio(sessionId: Long): Result<String> =
            withContext(Dispatchers.IO) {
                try {
                    val session = sessionRepository.getSession(sessionId)
                        ?: return@withContext Result.failure(IllegalArgumentException("会话不存在"))
                    // 老数据的 audioPath 可能已被「删除录音」清空，但磁盘上还有合并文件或分片时仍可救回。
                    val source =
                        listOfNotNull(
                            session.audioPath?.let(::File),
                            File(context.filesDir, "recordings/$sessionId/lecture.m4a"),
                        ).firstOrNull { it.isFile && it.length() > 0L }
                            ?: return@withContext Result.failure(IllegalStateException("这节课没有可导出的录音"))
                    val dir = (context.getExternalFilesDir("Exports") ?: File(context.filesDir, "Exports"))
                        .apply { mkdirs() }
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date(session.startedAt))
                    val safeCourse = session.courseName.replace(UNSAFE_FILENAME_CHARS, "_").trim().ifBlank { "未命名课程" }
                    val target = File(dir, "课堂_${safeCourse.take(20)}_${stamp}_录音.m4a")
                    source.copyTo(target, overwrite = true)
                    if (target.length() <= 0L) {
                        runCatching { target.delete() }
                        return@withContext Result.failure(IllegalStateException("录音文件为空，可能没有录到声音"))
                    }
                    _events.tryEmit(ClassroomEvent.Message("已导出录音：${target.name}"))
                    Result.success(target.absolutePath)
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

        /** 重命名课程。空名回落为“未命名课程”；进行中的课堂同时更新标题栏。 */
        suspend fun renameSession(
            sessionId: Long,
            newName: String,
        ): Result<Unit> =
            withContext(Dispatchers.IO) {
                runCatching {
                    val name = newName.trim().ifBlank { "未命名课程" }.take(40)
                    sessionRepository.renameSession(sessionId, name)
                    if (_activeSessionId.value == sessionId) {
                        _courseName.value = name
                        currentCourseName = name
                    }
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
                    // 合并失败时 MediaMuxer 可能留下一个 0 字节/不完整的 lecture.m4a，
                    // 不清掉会在下次恢复或播放时被当成有效音频。
                    if (!mergedOk || !merged.exists() || merged.length() == 0L) {
                        runCatching { merged.delete() }
                    }
                    val audio = if (mergedOk && merged.exists() && merged.length() > 0) merged else shards.last()
                    // MediaMetadataRetriever 偶尔读不出合并文件的时长（返回 0），
                    // 旧实现直接把 0 写库，首页就会出现「0 秒 · 17 句」这种自相矛盾的记录。
                    // 读不出来时按“开始时间到现在”兜底，最多按 6 小时截断，避免隔天启动算出离谱值。
                    val measured = estimateDurationMs(audio)
                    val duration =
                        if (measured > 1000L) {
                            measured
                        } else {
                            (System.currentTimeMillis() - session.startedAt).coerceIn(0L, 6 * 60 * 60 * 1000L)
                        }
                    sessionRepository.finishSession(
                        session.id,
                        duration,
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
                // 录音只写文件名和大小：以前写 audioPath 会把
                // /data/user/0/io.github.ztfang.eye/... 这种设备内部路径导进 Markdown，
                // 拿到文件的人（PC、其他 App）根本打不开，也算内部路径泄露。
                session.audioPath?.let { path ->
                    appendLine("- 录音：${File(path).name}（${formatSize(session.audioSizeBytes)}）")
                }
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

            /** 提问挂起多久还没等到下一句，就兜底作答（老师在等你们回答时不能一直不答）。 */
            private const val ANSWER_DEFER_TIMEOUT_MS = 8_000L

            /** 实时总结：距上次满 2 分钟且新增满 500 字，生成一段。 */
            private const val LIVE_SUMMARY_INTERVAL_MS = 120_000L
            private const val LIVE_SUMMARY_MIN_CHARS = 500

            /** 保底：每 5 分钟检查一次，攒够 200 字就强插一段。 */
            private const val LIVE_SUMMARY_CHECK_MS = 300_000L
            private const val LIVE_SUMMARY_HARD_MIN_CHARS = 200

            private const val LIVE_SUMMARY_SYSTEM =
                "你是课堂实时笔记助手。只根据给到的原文提炼要点，禁止补充、禁止推测；输出 Markdown 无序列表。"
            private const val MAX_QA_HISTORY = 40
            /** 上下文给到云端够用的一整段（约 2-3 千 token）；本地引擎自己会再裁到 6 行。 */
            private const val MAX_QA_CONTEXT_ROWS = 26
            private const val MAX_QA_CONTEXT_CHARS = 3_600
            private const val MAX_CONTEXT_ROW_CHARS = 500

            /** Windows/Linux/macOS 文件名都不允许的字符，导出课程名前统一替换成下划线。 */
            private val UNSAFE_FILENAME_CHARS = Regex("""[\\/:*?"<>|\x00-\x1F]""")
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
