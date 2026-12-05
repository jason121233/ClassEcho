package io.github.ztfang.eye.engine.qa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [LocalAnswerParser] 的契约测试：小模型输出格式不稳定，解析不能跟着崩。 */
class LocalAnswerParserTest {
    @Test
    fun `解析 CONF 与 ANS`() {
        val raw = "CONF:0.82\nANS: 软件生命周期包括需求、设计、编码、测试、维护五个阶段。"
        assertEquals(0.82f, LocalAnswerParser.parseConfidence(raw)!!, 0.001f)
        assertEquals(
            "软件生命周期包括需求、设计、编码、测试、维护五个阶段。",
            LocalAnswerParser.cleanAnswer(raw),
        )
    }

    @Test
    fun `百分制置信度归一化`() {
        assertEquals(0.85f, LocalAnswerParser.parseConfidence("置信度：85%")!!, 0.001f)
        assertEquals(0.80f, LocalAnswerParser.parseConfidence("CONFIDENCE: 80")!!, 0.001f)
    }

    @Test
    fun `没有标签时返回 null 并保留正文`() {
        assertNull(LocalAnswerParser.parseConfidence("直接回答：矩阵的秩是行向量组的极大线性无关组大小。"))
        assertEquals(
            "矩阵的秩是行向量组的极大线性无关组大小。",
            LocalAnswerParser.cleanAnswer("直接回答：矩阵的秩是行向量组的极大线性无关组大小。"),
        )
    }

    @Test
    fun `不确定措辞强制压低把握度`() {
        val answer = "不确定：资料里没有给出具体公式，只能猜一个。"
        val score = LocalAnswerParser.calibrateConfidence(0.95f, answer, "这个公式是什么？", 0)
        assertTrue("score=$score", score <= 0.30f)
    }

    @Test
    fun `过短答案低于阈值`() {
        val score = LocalAnswerParser.calibrateConfidence(0.9f, "不知道", "老师刚才问的是什么？", 2)
        assertTrue("score=$score", score <= 0.30f)
    }

    @Test
    fun `正常长答案可以通过默认阈值`() {
        val answer = "泰勒展开是把函数在某一点写成幂级数，余项用来估计误差。"
        val score = LocalAnswerParser.calibrateConfidence(0.82f, answer, "泰勒展开是什么？", 2)
        assertTrue("score=$score", score >= 0.55f)
    }

    @Test
    fun `清除 CONF 行与答案前缀`() {
        val raw = "CONF: 0.7\n答案：极限存在的条件是左右极限存在且相等。"
        assertEquals("极限存在的条件是左右极限存在且相等。", LocalAnswerParser.cleanAnswer(raw))
    }
}
