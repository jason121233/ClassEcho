package io.github.ztfang.eye.engine.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranscriptCorrectionParserTest {
    @Test
    fun `解析 FIX 与全角冒号`() {
        assertEquals("梯度下降法", TranscriptCorrectionParser.parse("FIX: 梯度下降法"))
        assertEquals("牛顿第二定律", TranscriptCorrectionParser.parse("FIX：牛顿第二定律"))
        assertEquals("偏导数", TranscriptCorrectionParser.parse("修正：偏导数"))
    }

    @Test
    fun `去掉 Markdown 围栏和引号`() {
        assertEquals("链式法则", TranscriptCorrectionParser.parse("```text\nFIX: “链式法则”\n```"))
    }

    @Test
    fun `没有标记的单行也接受`() {
        assertEquals("矩阵的秩", TranscriptCorrectionParser.parse("矩阵的秩"))
    }

    @Test
    fun `解释性输出不当作字幕`() {
        assertNull(TranscriptCorrectionParser.parse("这句话的意思是矩阵的秩"))
        assertNull(TranscriptCorrectionParser.parse("FIX: 原文是矩阵的秩，修正后是矩阵的轶"))
    }

    @Test
    fun `同音字小修可以通过`() {
        assertEquals("梯度下降发", TranscriptCorrectionParser.safeCorrection("梯度下降法", "梯度下降发"))
        assertEquals("hello, world", TranscriptCorrectionParser.safeCorrection("hello world", "hello, world"))
    }

    @Test
    fun `扩写和答题内容被拒绝`() {
        assertNull(
            TranscriptCorrectionParser.safeCorrection(
                "牛顿第二定律",
                "牛顿第二定律，也就是物体加速度与合外力成正比",
            ),
        )
        assertNull(TranscriptCorrectionParser.safeCorrection("什么是导数", "答案是导数是变化率"))
    }

    @Test
    fun `相似度过低被拒绝`() {
        assertNull(TranscriptCorrectionParser.safeCorrection("矩阵的秩", "完全不同的另一个概念"))
    }
}
