package io.github.ztfang.eye.domain.usecase.summary

import io.github.ztfang.eye.domain.engine.summary.SummaryEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SummarizeLectureUseCaseTest {
    private class FakeLocalEngine(
        private val raw: String,
    ) : SummaryEngine {
        override val isLocal: Boolean = true

        override fun isReady(): Boolean = true

        override suspend fun complete(
            systemPrompt: String,
            userContent: String,
        ): Result<String> = Result.success(raw)
    }

    private val transcript =
        "同学们好，今天我们讲需求分析。需求分析是软件工程的第一步，也是最重要的一步。" +
            "需求没搞清楚，后面设计和编码都会返工。需求分为功能需求和非功能需求。" +
            "功能需求描述系统要做什么，非功能需求描述系统要做得怎么样。" +
            "做需求分析时，要先和用户沟通，再画用例图，最后写需求规格说明书。" +
            "需求规格说明书要和用户确认，不能自己拍脑袋决定。" +
            "课后作业是完成第三章习题，下节课交。"

    @Test
    fun `local summary without outline falls back to transcript extract`() =
        runBlocking {
            val raw =
                """{"title":"课程总结","outline":[],"keyPoints":["他通过了考试","雅思口语还有人考吗"],"formulas":["没有出现"]}"""
            val summary =
                SummarizeLectureUseCase(FakeLocalEngine(raw))
                    .summarize(transcript)
                    .getOrThrow()

            assertEquals("课程要点（原文摘录）", summary.title)
            assertTrue(summary.outline.size >= 2)
            assertTrue(summary.outline.any { it.contains("需求分析") })
            assertTrue(summary.unclear.any { it.contains("原文摘录") })
        }
}
