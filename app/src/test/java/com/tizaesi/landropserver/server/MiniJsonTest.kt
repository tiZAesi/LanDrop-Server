package com.tizaesi.landropserver.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** MiniJson 是所有 HTTP 接口的编码层，写错会直接破坏前端与 MCP 的契约。 */
class MiniJsonTest {

    @Test
    fun `写出嵌套对象与数组`() {
        val value = linkedMapOf<String, Any?>(
            "ok" to true,
            "port" to 8080,
            "ratio" to 0.5,
            "name" to "中文\"引号\"",
            "list" to listOf(1, 2, 3),
            "nested" to mapOf("a" to null, "b" to false)
        )
        val text = MiniJson.write(value)
        assertEquals(
            "{\"ok\":true,\"port\":8080,\"ratio\":0.5,\"name\":\"中文\\\"引号\\\"\",\"list\":[1,2,3],\"nested\":{\"a\":null,\"b\":false}}",
            text
        )
    }

    @Test
    fun `解析后能原样写回`() {
        val source = "{\"tool\":\"term_exec\",\"args\":{\"cmd\":\"ls -l\",\"cwd\":\"/sdcard\"},\"n\":[1,2]}"
        @Suppress("UNCHECKED_CAST")
        val parsed = MiniJson.parse(source) as Map<String, Any?>
        assertEquals("term_exec", parsed["tool"])
        @Suppress("UNCHECKED_CAST")
        val args = parsed["args"] as Map<String, Any?>
        assertEquals("ls -l", args["cmd"])
        assertEquals(source, MiniJson.write(parsed))
    }

    @Test
    fun `解析转义与 unicode`() {
        val parsed = MiniJson.parse("{\"s\":\"a\\nb\\t\\\"c\\\"\",\"u\":\"\\u4e2d\\u6587\"}") as Map<*, *>
        assertEquals("a\nb\t\"c\"", parsed["s"])
        assertEquals("中文", parsed["u"])
    }

    @Test
    fun `非法输入抛异常`() {
        var thrown = false
        try {
            MiniJson.parse("{\"a\":}")
        } catch (e: Exception) {
            thrown = true
        }
        assertTrue(thrown)
    }
}
