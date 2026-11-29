package com.tizaesi.landropserver.server

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

/**
 * 最小可用的 RFC 6455 服务端实现：只做文本帧、ping/pong、close。
 * 由 Http 服务器在收到 Upgrade 请求后接管 socket；本类不负责 accept。
 */
class WebSocket(
    private val socket: Socket,
    private val input: InputStream,
    private val out: OutputStream
) {

    companion object {
        private const val GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

        fun acceptKey(key: String): String {
            val sha1 = MessageDigest.getInstance("SHA-1")
            val digest = sha1.digest((key + GUID).toByteArray(StandardCharsets.US_ASCII))
            return Base64.getEncoder().encodeToString(digest)
        }
    }

    private val writeLock = Any()

    @Volatile
    var closed: Boolean = false
        private set

    private var closeCode = 1000

    /** 完成握手：只写状态行与必需的头。 */
    fun handshake(key: String) {
        val response = buildString {
            append("HTTP/1.1 101 Switching Protocols\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Accept: ").append(acceptKey(key)).append("\r\n")
            append("\r\n")
        }
        synchronized(writeLock) {
            out.write(response.toByteArray(StandardCharsets.US_ASCII))
            out.flush()
        }
    }

    fun sendText(text: String) {
        if (closed) return
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        // 大消息分片发送，避免单帧过大
        var offset = 0
        val chunk = 32 * 1024
        if (bytes.size <= chunk) {
            writeFrame(0x1, bytes, 0, bytes.size, fin = true)
            return
        }
        var first = true
        while (offset < bytes.size) {
            val len = minOf(chunk, bytes.size - offset)
            val last = offset + len >= bytes.size
            val opcode = if (first) 0x1 else 0x0
            writeFrame(opcode, bytes, offset, len, fin = last)
            offset += len
            first = false
        }
    }

    fun ping() {
        if (closed) return
        writeFrame(0x9, ByteArray(0), 0, 0, fin = true)
    }

    fun close(code: Int = 1000, reason: String = "") {
        if (closed) return
        closed = true
        closeCode = code
        val payload = ByteArray(2 + reason.toByteArray(StandardCharsets.UTF_8).size.coerceAtMost(120))
        payload[0] = ((code shr 8) and 0xFF).toByte()
        payload[1] = (code and 0xFF).toByte()
        val reasonBytes = reason.toByteArray(StandardCharsets.UTF_8)
        val n = minOf(reasonBytes.size, payload.size - 2)
        System.arraycopy(reasonBytes, 0, payload, 2, n)
        try {
            writeFrame(0x8, payload, 0, 2 + n, fin = true)
        } catch (_: Exception) {
        }
        try {
            socket.close()
        } catch (_: Exception) {
        }
    }

    private fun writeFrame(opcode: Int, data: ByteArray, offset: Int, length: Int, fin: Boolean) {
        synchronized(writeLock) {
            if (closed && opcode != 0x8) return
            val header = ByteArray(10)
            var p = 0
            header[p++] = ((if (fin) 0x80 else 0x00) or (opcode and 0x0F)).toByte()
            when {
                length < 126 -> header[p++] = length.toByte()
                length <= 0xFFFF -> {
                    header[p++] = 126.toByte()
                    header[p++] = ((length shr 8) and 0xFF).toByte()
                    header[p++] = (length and 0xFF).toByte()
                }
                else -> {
                    header[p++] = 127.toByte()
                    var v = length.toLong()
                    for (i in 7 downTo 0) {
                        header[p + i] = (v and 0xFF).toByte()
                        v = v shr 8
                    }
                    p += 8
                }
            }
            out.write(header, 0, p)
            if (length > 0) out.write(data, offset, length)
            out.flush()
        }
    }

    /**
     * 阻塞读取一条完整消息（自动合并分片）。返回 null 表示连接已结束。
     * 读取超时会抛出 SocketTimeoutException，由调用方决定是否发送心跳。
     */
    fun readMessage(timeoutMillis: Int = 90_000): String? {
        val buffer = java.io.ByteArrayOutputStream()
        var opcodeSeen = 0
        while (!closed) {
            try {
                socket.soTimeout = timeoutMillis
            } catch (_: Exception) {
            }
            val head = ByteArray(2)
            if (!readFully(head, 2)) return null
            val b0 = head[0].toInt() and 0xFF
            val b1 = head[1].toInt() and 0xFF
            val fin = (b0 and 0x80) != 0
            var opcode = b0 and 0x0F
            val masked = (b1 and 0x80) != 0
            var length = (b1 and 0x7F).toLong()
            if (length == 126L) {
                val ext = ByteArray(2)
                if (!readFully(ext, 2)) return null
                length = (((ext[0].toInt() and 0xFF) shl 8) or (ext[1].toInt() and 0xFF)).toLong()
            } else if (length == 127L) {
                val ext = ByteArray(8)
                if (!readFully(ext, 8)) return null
                length = 0
                for (byte in ext) length = (length shl 8) or (byte.toInt() and 0xFF).toLong()
            }
            if (length > 8L * 1024 * 1024) {
                close(1009, "消息过大")
                return null
            }
            val maskKey = if (masked) ByteArray(4).also { if (!readFully(it, 4)) return null } else null
            val payload = ByteArray(length.toInt())
            if (length > 0 && !readFully(payload, length.toInt())) return null
            if (maskKey != null) {
                for (i in payload.indices) payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
            }
            when (opcode) {
                0x8 -> {
                    close(1000, "")
                    return null
                }
                0x9 -> writeFrame(0xA, payload, 0, payload.size, fin = true)
                0xA -> { /* pong：忽略 */ }
                0x1, 0x2 -> {
                    if (opcodeSeen == 0) opcodeSeen = opcode
                    buffer.write(payload)
                    if (fin) return String(buffer.toByteArray(), StandardCharsets.UTF_8)
                }
                0x0 -> {
                    buffer.write(payload)
                    if (fin) return String(buffer.toByteArray(), StandardCharsets.UTF_8)
                }
                else -> { /* 未知 opcode：丢弃 */ }
            }
        }
        return null
    }

    private fun readFully(buffer: ByteArray, length: Int): Boolean {
        var read = 0
        while (read < length) {
            val n = input.read(buffer, read, length - read)
            if (n <= 0) return false
            read += n
        }
        return true
    }
}
