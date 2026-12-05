package io.github.ztfang.eye.engine.translation.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [parseClaudeSseLine] 的契约测试。
 *
 * 存在理由：v1.5.8 及之前 Claude 流式解析按**非流式**格式取 `content[0].text`，
 * 流式事件里根本没有 `content` 数组，每一行都被静默吞掉 —— Claude 用户的实时 AI 翻译
 * 与助手流式回复永远为空，且没有任何报错。这里把真实事件格式钉成不变量。
 */
class ClaudeSseParserTest {
    @Test
    fun `content_block_delta 取 delta text`() {
        val line = """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"你好"}}"""
        assertEquals(ClaudeSseLine.Text("你好"), parseClaudeSseLine(line))
    }

    @Test
    fun `data 冒号后无空格也能解析`() {
        val line = """data:{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"A"}}"""
        assertEquals(ClaudeSseLine.Text("A"), parseClaudeSseLine(line))
    }

    @Test
    fun `event 行 注释行 空行 message_start ping 全部忽略`() {
        assertEquals(ClaudeSseLine.Ignore, parseClaudeSseLine("event: content_block_delta"))
        assertEquals(ClaudeSseLine.Ignore, parseClaudeSseLine(": keep-alive"))
        assertEquals(ClaudeSseLine.Ignore, parseClaudeSseLine(""))
        assertEquals(ClaudeSseLine.Ignore, parseClaudeSseLine("   "))
        assertEquals(
            ClaudeSseLine.Ignore,
            parseClaudeSseLine("""data: {"type":"message_start","message":{"id":"msg_1","content":[]}}"""),
        )
        assertEquals(ClaudeSseLine.Ignore, parseClaudeSseLine("""data: {"type":"ping"}"""))
        assertEquals(
            ClaudeSseLine.Ignore,
            parseClaudeSseLine("""data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":""}}"""),
        )
    }

    @Test
    fun `非法 JSON 的 data 行忽略而不抛异常`() {
        assertEquals(ClaudeSseLine.Ignore, parseClaudeSseLine("data: {not json"))
    }

    @Test
    fun `DONE 结束标记被识别`() {
        assertEquals(ClaudeSseLine.Done, parseClaudeSseLine("data: [DONE]"))
    }

    @Test
    fun `error 事件转成 Failure 并带出 message`() {
        val line = """data: {"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}"""
        assertEquals(ClaudeSseLine.Failure("Overloaded"), parseClaudeSseLine(line))
    }

    @Test
    fun `error 事件缺 message 时回退整行`() {
        val line = """data: {"type":"error","error":{"type":"overloaded_error"}}"""
        val parsed = parseClaudeSseLine(line)
        assertTrue(parsed is ClaudeSseLine.Failure)
        assertEquals("""{"type":"error","error":{"type":"overloaded_error"}}""", (parsed as ClaudeSseLine.Failure).message)
    }

    @Test
    fun `一段完整的 Claude 流能拼出原文`() {
        val stream =
            listOf(
                "event: message_start",
                """data: {"type":"message_start","message":{"id":"msg_1","content":[]}}""",
                "",
                "event: content_block_start",
                """data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
                "",
                "event: content_block_delta",
                """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"软件"}}""",
                """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"工程"}}""",
                "",
                "event: content_block_stop",
                """data: {"type":"content_block_stop","index":0}""",
                "event: message_delta",
                """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":4}}""",
                "event: message_stop",
                """data: {"type":"message_stop"}""",
            )
        val text =
            stream.mapNotNull { (parseClaudeSseLine(it) as? ClaudeSseLine.Text)?.text }
                .joinToString("")
        assertEquals("软件工程", text)
    }
}
