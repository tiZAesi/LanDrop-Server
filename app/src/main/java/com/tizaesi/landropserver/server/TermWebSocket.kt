package com.tizaesi.landropserver.server

import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Executors

/**
 * `/ws/term` 的 WebSocket 会话：一条连接对应一个终端会话。
 * 命令在单线程池里串行执行，保证 cwd 语义正确；读取循环始终可响应 cancel。
 */
object TermWebSocket {

    fun serve(
        server: FileServer,
        socket: Socket,
        input: InputStream,
        out: OutputStream,
        request: HttpRequest
    ) {
        if (request.path != "/ws/term") {
            reject(out, 404, "未知的 WebSocket 路径")
            return
        }
        val key = request.header("sec-websocket-key")
        if (key.isNullOrBlank()) {
            reject(out, 400, "缺少 Sec-WebSocket-Key")
            return
        }
        if (!server.isAuthedPublic(request)) {
            reject(out, 401, "需要登录或 API 令牌")
            return
        }
        Terminal.init(server.rootDirPublic)
        val ws = WebSocket(socket, input, out)
        ws.handshake(key)
        ws.sendText(
            MiniJson.write(
                mapOf(
                    "t" to "ready",
                    "shell" to Terminal.shellPath(),
                    "cwd" to Terminal.cwd
                )
            )
        )
        val worker = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "landrop-term-ws").apply { isDaemon = true }
        }
        try {
            while (!ws.closed) {
                val message = try {
                    ws.readMessage(45_000)
                } catch (e: SocketTimeoutException) {
                    ws.ping()
                    continue
                } catch (e: Exception) {
                    break
                } ?: break
                val json = try {
                    MiniJson.parse(message) as? Map<*, *>
                } catch (e: Exception) {
                    null
                } ?: continue
                when (json["t"]?.toString()) {
                    "exec" -> {
                        val cmd = json["d"]?.toString().orEmpty()
                        if (cmd.isBlank()) continue
                        val cwd = json["cwd"]?.toString()?.takeIf { it.isNotBlank() }
                        val timeout = (json["timeout"] as? Number)?.toInt() ?: 300_000
                        worker.execute {
                            val result = Terminal.exec(cmd, cwd, timeout) { isErr, text ->
                                ws.sendText(
                                    MiniJson.write(
                                        mapOf("t" to if (isErr) "err" else "out", "d" to text)
                                    )
                                )
                            }
                            ws.sendText(
                                MiniJson.write(
                                    mapOf(
                                        "t" to "exit",
                                        "c" to result.code,
                                        "ms" to result.ms,
                                        "cwd" to result.cwd,
                                        "timedOut" to result.timedOut,
                                        "truncated" to result.truncated
                                    )
                                )
                            )
                        }
                    }
                    "cd" -> {
                        val path = json["d"]?.toString().orEmpty()
                        val response = try {
                            mapOf("t" to "cwd", "d" to Terminal.setCwd(path))
                        } catch (e: Exception) {
                            mapOf("t" to "err", "d" to ((e.message ?: "切换失败") + "\n"))
                        }
                        ws.sendText(MiniJson.write(response))
                    }
                    "cancel" -> {
                        Terminal.cancel()
                    }
                    "ping" -> ws.sendText(MiniJson.write(mapOf("t" to "pong")))
                    "clear" -> { /* 前端自己清屏 */ }
                }
            }
        } finally {
            worker.shutdownNow()
            ws.close(1000, "bye")
        }
    }

    private fun reject(out: OutputStream, code: Int, message: String) {
        val body = MiniJson.write(mapOf("error" to message)).toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code ${HttpWriter.statusText(code)}\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        try {
            out.write(head.toByteArray(Charsets.US_ASCII))
            out.write(body)
            out.flush()
        } catch (_: Exception) {
        }
    }
}
