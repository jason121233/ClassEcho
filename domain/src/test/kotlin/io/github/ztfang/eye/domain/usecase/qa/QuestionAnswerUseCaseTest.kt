package io.github.ztfang.eye.domain.usecase.qa

import io.github.ztfang.eye.domain.engine.qa.QuestionAnswerEngine
import io.github.ztfang.eye.domain.model.QaResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * [QuestionAnswerUseCase] 的三条契约：
 *
 * 1. **引擎异常必须上抛**，不能吞成 null。旧实现 `engine.analyze(...).getOrElse { return null }`
 *    把网络/超时/Key 无效与「模型判定这不是提问」混为一谈，UI 上「识别到提问」卡片闪一下就
 *    消失，用户完全不知道是没网还是没识别到。
 * 2. **同一问题 15s 内不重复作答**（防止 partial / final 各答一次重复扣费）。
 * 3. **非提问直接返回 null**，不产生任何 LLM 调用。
 */
class QuestionAnswerUseCaseTest {
    private class FakeEngine(
        private val result: () -> Result<QaResult>,
    ) : QuestionAnswerEngine {
        var calls = 0
            private set

        override fun isReady(): Boolean = true

        override suspend fun analyze(
            context: List<String>,
            utterance: String,
            localThreshold: Float?,
        ): Result<QaResult> {
            calls++
            return result()
        }

        override suspend fun release() = Unit
    }

    private fun answer(question: String) =
        QaResult(isQuestion = true, confidence = 0.9f, question = question, answer = "答案")

    @Test
    fun `引擎异常向上抛出而不是返回 null`() {
        val engine = FakeEngine { Result.failure(IOException("timeout")) }
        val useCase = QuestionAnswerUseCase(engine)

        val thrown =
            runCatching {
                runBlocking { useCase.onFinal("软件工程的定义是什么？") }
            }.exceptionOrNull()

        assertTrue("异常应原样上抛，实际=$thrown", thrown is IOException)
        assertEquals("timeout", thrown?.message)
        assertEquals(1, engine.calls)
    }

    @Test
    fun `模型判定不是提问时返回 null 且不算异常`() {
        val engine = FakeEngine {
            Result.success(QaResult(isQuestion = false, confidence = 0.1f, question = "", answer = ""))
        }
        val useCase = QuestionAnswerUseCase(engine)

        // L1 规则高召回（含「大家看」即命中），一定会把这句话送去 LLM；
        // 这里验证 LLM 判定为非提问时安静返回 null，不抛异常、不产生答案。
        val result = runBlocking { useCase.onFinal("大家看这张图的左边部分。") }

        assertNull(result)
        assertEquals(1, engine.calls)
    }

    @Test
    fun `同一问题 15 秒内只作答一次`() {
        val engine = FakeEngine { Result.success(answer("什么是封装？")) }
        val useCase = QuestionAnswerUseCase(engine)
        val now = 1_700_000_000_000L

        val first = runBlocking { useCase.onFinal("什么是封装？", nowMs = now) }
        val second = runBlocking { useCase.onFinal("什么是封装？", nowMs = now + 3_000L) }

        assertEquals("答案", first?.answer)
        assertNull("15s 内重复提问不应再次调用引擎", second)
        assertEquals(1, engine.calls)
    }

    @Test
    fun `超过去重窗口后同一问题可以再答`() {
        val engine = FakeEngine { Result.success(answer("什么是封装？")) }
        val useCase = QuestionAnswerUseCase(engine)
        val now = 1_700_000_000_000L

        runBlocking { useCase.onFinal("什么是封装？", nowMs = now) }
        val again = runBlocking { useCase.onFinal("什么是封装？", nowMs = now + 16_000L) }

        assertEquals("答案", again?.answer)
        assertEquals(2, engine.calls)
    }

    @Test
    fun `低置信度结果按不是提问处理`() {
        val engine = FakeEngine {
            Result.success(QaResult(isQuestion = true, confidence = 0.2f, question = "随便吧？", answer = "…"))
        }
        val useCase = QuestionAnswerUseCase(engine)

        assertNull(runBlocking { useCase.onFinal("大家听得到吗？") })
    }
}
