package io.github.ztfang.eye.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SummarySanitizerTest {
    @Test
    fun `cleans json point objects`() {
        val raw = """{"point":"顾客是顾客真正需要的人。","timestamp":""}"""
        assertEquals("顾客是顾客真正需要的人。", SummarySanitizer.cleanItem(raw))
    }

    @Test
    fun `cleans markdown bullet and bold point label`() {
        assertEquals("顾客是顾客真正需要的人。", SummarySanitizer.cleanItem("- **point** 顾客是顾客真正需要的人。"))
        assertEquals("需求分析", SummarySanitizer.cleanItem("• **需求分析**"))
    }

    @Test
    fun `drops prompt echo`() {
        assertNull(SummarySanitizer.cleanItem("结论/定义/定理：顾客、客服、项目leader"))
        assertNull(SummarySanitizer.cleanItem("{}"))
        assertNull(SummarySanitizer.cleanItem("timestamp"))
    }

    @Test
    fun `drops leaked json key lines`() {
        assertNull(SummarySanitizer.cleanItem("\"outline\": ["))
        assertNull(SummarySanitizer.cleanItem("keyPoints: ["))
        assertEquals("结论是需求决定价值。", SummarySanitizer.cleanItem("结论：结论是需求决定价值。"))
    }

    @Test
    fun `keeps decimal numbers intact`() {
        assertEquals("1.5B 模型约有 15 亿参数。", SummarySanitizer.cleanItem("1.5B 模型约有 15 亿参数。"))
        assertEquals("3.14 是圆周率。", SummarySanitizer.cleanItem("3.14 是圆周率。"))
        assertEquals("-1.5V 是低电平。", SummarySanitizer.cleanItem("-1.5V 是低电平。"))
        assertEquals("需求分析", SummarySanitizer.cleanItem("1. 需求分析"))
    }

    @Test
    fun `drops empty placeholder values`() {
        assertNull(SummarySanitizer.cleanItem("没有出现"))
        assertNull(SummarySanitizer.cleanItem("未提及"))
        assertNull(SummarySanitizer.cleanItem("None"))
    }

    @Test
    fun `dedupes small model degeneration`() {
        val items =
            listOf(
                "他不仅通过了考试，还通过了所有科目。",
                "他不仅通过了考试，还通过了所有的科目和课程。",
                "老师布置了第三章习题。",
            )
        val cleaned = SummarySanitizer.cleanList(items)
        assertEquals(2, cleaned.size)
        assertTrue(cleaned.any { it.contains("第三章") })
    }
}
