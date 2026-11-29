package com.tizaesi.landropserver.server

import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

/**
 * 接口调试台：代替 Postman 的最小实现，直接在手机上调后端。
 * 只允许 http/https；响应体上限 1MB，避免把内存打满。
 */
object ApiTester {

    private const val MAX_BODY = 1024 * 1024
    private val historyQueue = ArrayDeque<Map<String, Any?>>()
    private val seq = AtomicLong(0)

    class Response(
        val ok: Boolean,
        val status: Int,
        val statusText: String,
        val ms: Long,
        val size: Long,
        val headers: Map<String, String>,
        val body: String,
        val truncated: Boolean,
        val error: String?
    ) {
        fun toMap(): Map<String, Any?> = linkedMapOf(
            "ok" to ok,
            "status" to status,
            "statusText" to statusText,
            "ms" to ms,
            "size" to size,
            "headers" to headers,
            "body" to body,
            "truncated" to truncated,
            "error" to error
        )
    }

    fun request(
        method: String,
        rawUrl: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Int = 20_000
    ): Response {
        val started = System.currentTimeMillis()
        val verb = method.uppercase().ifBlank { "GET" }
        val url = try {
            URL(rawUrl)
        } catch (e: Exception) {
            return Response(false, 0, "", 0, 0, emptyMap(), "", false, "URL 不合法：${e.message}")
        }
        if (url.protocol != "http" && url.protocol != "https") {
            return Response(false, 0, "", 0, 0, emptyMap(), "", false, "只支持 http / https")
        }
        var connection: HttpURLConnection? = null
        return try {
            connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = verb
            connection.connectTimeout = minOf(timeoutMs, 60_000)
            connection.readTimeout = minOf(timeoutMs, 60_000)
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "LanDrop-ApiTester/2.0")
            for ((k, v) in headers) {
                if (k.isBlank()) continue
                connection.setRequestProperty(k.trim(), v)
            }
            if (body != null && verb != "GET" && verb != "HEAD") {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val text = connection.responseMessage ?: HttpWriter.statusText(status)
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            val bytes = stream?.let { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(32 * 1024)
                var total = 0L
                BufferedInputStream(input).use { bis ->
                    while (true) {
                        val n = bis.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total <= MAX_BODY) out.write(buf, 0, n)
                        else break
                    }
                }
                out.toByteArray() to total
            } ?: (ByteArray(0) to 0L)
            val headerMap = LinkedHashMap<String, String>()
            connection.headerFields?.forEach { (name, values) ->
                if (name != null && values != null) headerMap[name] = values.joinToString(", ")
            }
            Response(
                true, status, text, System.currentTimeMillis() - started,
                bytes.second, headerMap,
                String(bytes.first, Charsets.UTF_8),
                bytes.second > MAX_BODY, null
            ).also { record(verb, rawUrl, it) }
        } catch (e: Exception) {
            Response(
                false, 0, "", System.currentTimeMillis() - started, 0, emptyMap(), "", false,
                "请求失败：${e.message ?: e.javaClass.simpleName}"
            ).also { record(verb, rawUrl, it) }
        } finally {
            try {
                connection?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun record(method: String, url: String, response: Response) {
        val item = linkedMapOf<String, Any?>(
            "id" to seq.incrementAndGet(),
            "method" to method,
            "url" to url,
            "status" to response.status,
            "ms" to response.ms,
            "at" to System.currentTimeMillis(),
            "ok" to response.ok
        )
        synchronized(historyQueue) {
            historyQueue.addFirst(item)
            while (historyQueue.size > 50) historyQueue.removeLast()
        }
    }

    fun history(): List<Map<String, Any?>> = synchronized(historyQueue) { historyQueue.toList() }

    fun clearHistory() {
        synchronized(historyQueue) { historyQueue.clear() }
    }
}
