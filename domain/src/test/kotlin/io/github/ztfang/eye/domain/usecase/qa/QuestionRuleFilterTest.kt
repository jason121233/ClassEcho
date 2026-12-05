package io.github.ztfang.eye.domain.usecase.qa

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionRuleFilterTest {
    @Test
    fun `question mark and chinese interrogatives are questions`() {
        assertTrue(QuestionRuleFilter.classify("这个公式怎么推导？").isQuestion)
        assertTrue(QuestionRuleFilter.classify("为什么这里要除以二").isQuestion)
        assertTrue(QuestionRuleFilter.classify("大家听懂了吗").isQuestion)
    }

    @Test
    fun `english interrogatives are questions`() {
        assertTrue(QuestionRuleFilter.classify("What is the derivative of x squared").isQuestion)
        assertTrue(QuestionRuleFilter.classify("Can you explain this step").isQuestion)
    }

    @Test
    fun `plain statements are not questions`() {
        assertFalse(QuestionRuleFilter.classify("我们来看这个公式的推导过程").isQuestion)
        assertFalse(QuestionRuleFilter.classify("今天讲第三章第一节").isQuestion)
    }

    @Test
    fun `similar deduplicates punctuation and filler words`() {
        val a = QuestionRuleFilter.normalize("这个公式怎么推导？")
        val b = QuestionRuleFilter.normalize("这个公式怎么推导啊")
        assertTrue(QuestionRuleFilter.similar(a, b))
    }
}
