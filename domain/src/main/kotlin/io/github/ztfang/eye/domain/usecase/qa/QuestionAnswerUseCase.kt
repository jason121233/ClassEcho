package io.github.ztfang.eye.domain.usecase.qa

import io.github.ztfang.eye.domain.engine.qa.QuestionAnswerEngine
import io.github.ztfang.eye.domain.model.QaResult
import io.github.ztfang.eye.domain.model.QaSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 提问判定三层漏斗（v1.3 §5.3）。
 *
 * L1 规则（零成本）→ L2 本地分类（预留）→ L3 LLM 判定并作答。
 *
 * 防刷：
 * - 同一问题 15 s 内不重复答；
 * - 不设两次作答最小间隔；
 * - 正在处理时新句子排队，由会话管理器串行补答；
 * - 优先使用「上一问之后」的课堂上下文，避免「这个」「它」指代丢失。
 */
@Singleton
class QuestionAnswerUseCase
    @Inject
    constructor(
        private val engine: QuestionAnswerEngine,
    ) {
        private val mutex = Mutex()
        private val recentFinals = ArrayDeque<String>()
        private val recentQuestions = LinkedHashMap<String, Long>()
        private var lastAnswerAt = 0L

        fun isReady(): Boolean = engine.isReady()

        /**
         * @param context 调用方提供的课堂上下文（通常从上一问开始）；为 null 时退回最近 final。
         * @return null 表示不是提问、被节流或正在处理；否则为判定与答案。
         * @throws Exception 引擎调用失败（网络、超时、Key 无效等）时向上抛出，调用方据此提示用户。
         *   以前这里把失败吞成 null，和「LLM 判定不是提问」无法区分，表现为“识别到提问”
         *   卡片闪一下就消失，用户不知道是没网还是没识别到。
         */
        suspend fun onFinal(
            utterance: String,
            context: List<String>? = null,
            nowMs: Long = System.currentTimeMillis(),
            confidenceThreshold: Float = MIN_CONFIDENCE,
        ): QaResult? {
            val clean = utterance.trim()
            if (clean.length < MIN_LENGTH) return null

            val rule = QuestionRuleFilter.classify(clean)
            // 优先使用调用方裁剪过的「上一问之后」上下文；旧调用仍可用最近 final 兜底。
            val promptContext = context ?: recentFinals.toList()
            rememberFinal(clean)
            if (!rule.isQuestion) return null

            if (!mutex.tryLock()) return null
            try {
                if (nowMs - lastAnswerAt < MIN_INTERVAL_MS) return null
                val normalized = QuestionRuleFilter.normalize(clean)
                recentQuestions.entries.removeAll { nowMs - it.value > QUESTION_DEDUP_MS }
                if (recentQuestions.keys.any { QuestionRuleFilter.similar(it, normalized) }) return null

                val started = System.currentTimeMillis()
                val result = engine.analyze(
                    context = promptContext,
                    utterance = clean,
                    localThreshold = confidenceThreshold,
                ).getOrThrow()
                if (!result.isQuestion) return null
                // 置信度门槛由课堂设置里的滑杆决定：低于门槛就当这一句不是提问，
                // 宁可不答，也不要在没听清的时候瞎答。
                if (result.confidence < confidenceThreshold) return null

                lastAnswerAt = nowMs
                recentQuestions[normalized] = nowMs
                return result.copy(elapsedMs = System.currentTimeMillis() - started, ruleHit = rule.hit)
            } finally {
                mutex.unlock()
            }
        }

        private fun rememberFinal(text: String) {
            recentFinals.addLast(text)
            while (recentFinals.size > MAX_CONTEXT) recentFinals.removeFirst()
        }

        suspend fun release() = engine.release()

        companion object {
            private const val MIN_LENGTH = 6
            private const val MAX_CONTEXT = 5
            private const val MIN_INTERVAL_MS = 0L
            private const val QUESTION_DEDUP_MS = 15_000L
            private const val MIN_CONFIDENCE = 0.4f
        }
    }
