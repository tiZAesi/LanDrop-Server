package com.tizaesi.landropserver.server

import org.junit.Assert.assertEquals
import org.junit.Test

/** RFC 6455 1.3 节的官方示例向量，握手算错则所有网页终端都连不上。 */
class WebSocketHandshakeTest {

    @Test
    fun `RFC6455 示例 key 的 accept 值`() {
        assertEquals(
            "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=",
            WebSocket.acceptKey("dGhlIHNhbXBsZSBub25jZQ==")
        )
    }

    @Test
    fun `不同 key 得到不同的 accept`() {
        val a = WebSocket.acceptKey("AAAAAAAAAAAAAAAAAAAAAA==")
        val b = WebSocket.acceptKey("BBBBBBBBBBBBBBBBBBBBBB==")
        assertEquals(28, a.length)
        assert(a != b)
    }
}
