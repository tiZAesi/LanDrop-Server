package com.tizaesi.landropserver.server

import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** A parsed HTTP/1.1 request. Body (if any) is left untouched in the socket stream. */
class HttpRequest(
    val method: String,
    val rawTarget: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val version: String
) {
    val contentLength: Long
        get() = headers["content-length"]?.trim()?.toLongOrNull() ?: 0L

    fun header(name: String): String? = headers[name.lowercase(Locale.US)]

    fun query(name: String, def: String = ""): String = query[name] ?: def

    fun cookie(name: String): String? {
        val raw = headers["cookie"] ?: return null
        for (part in raw.split(';')) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            if (part.substring(0, idx).trim() == name) return part.substring(idx + 1).trim()
        }
        return null
    }

    val isHead: Boolean get() = method == "HEAD"
}

object HttpParser {

    class BadRequest(message: String) : Exception(message)

    /** Reads a single CRLF terminated line; returns null on clean EOF. */
    fun readLine(input: InputStream, max: Int = 8192): String? {
        val sb = StringBuilder(96)
        var read = 0
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                val s = sb.toString()
                return if (s.endsWith("\r")) s.dropLast(1) else s
            }
            if (read++ > max) throw BadRequest("Header line too long")
            sb.append(b.toChar())
        }
    }

    fun read(input: BufferedInputStream): HttpRequest? {
        val requestLine = readLine(input) ?: return null
        if (requestLine.isBlank()) return read(input)
        val parts = requestLine.split(' ')
        if (parts.size < 2) throw BadRequest("Malformed request line")
        val method = parts[0].uppercase(Locale.US)
        val target = parts[1]
        val version = parts.getOrElse(2) { "HTTP/1.1" }

        val headers = LinkedHashMap<String, String>()
        var total = 0
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            total += line.length
            if (total > 32768) throw BadRequest("Headers too large")
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val key = line.substring(0, idx).trim().lowercase(Locale.US)
            val value = line.substring(idx + 1).trim()
            headers[key] = if (headers.containsKey(key)) headers[key] + ", " + value else value
        }

        val qIdx = target.indexOf('?')
        val rawPath = if (qIdx >= 0) target.substring(0, qIdx) else target
        val rawQuery = if (qIdx >= 0) target.substring(qIdx + 1) else ""
        val query = LinkedHashMap<String, String>()
        if (rawQuery.isNotEmpty()) {
            for (pair in rawQuery.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                val k = if (eq >= 0) pair.substring(0, eq) else pair
                val v = if (eq >= 0) pair.substring(eq + 1) else ""
                query[decode(k)] = decode(v)
            }
        }

        return HttpRequest(method, target, decode(rawPath), query, headers, version)
    }

    fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (e: Exception) {
        value
    }
}

object HttpWriter {

    private const val CRLF = "\r\n"

    fun statusText(code: Int): String = when (code) {
        200 -> "OK"
        201 -> "Created"
        204 -> "No Content"
        206 -> "Partial Content"
        301 -> "Moved Permanently"
        304 -> "Not Modified"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        409 -> "Conflict"
        411 -> "Length Required"
        413 -> "Payload Too Large"
        415 -> "Unsupported Media Type"
        416 -> "Range Not Satisfiable"
        429 -> "Too Many Requests"
        500 -> "Internal Server Error"
        507 -> "Insufficient Storage"
        else -> "OK"
    }

    fun writeHead(
        out: OutputStream,
        code: Int,
        headers: List<Pair<String, String>>,
        keepAlive: Boolean
    ) {
        val sb = StringBuilder(256)
        sb.append("HTTP/1.1 ").append(code).append(' ').append(statusText(code)).append(CRLF)
        sb.append("Server: LanDrop/1.0").append(CRLF)
        sb.append("Date: ").append(java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC)
            .format(java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)).append(CRLF)
        sb.append("Connection: ").append(if (keepAlive) "keep-alive" else "close").append(CRLF)
        for ((k, v) in headers) {
            sb.append(k).append(": ").append(v).append(CRLF)
        }
        sb.append(CRLF)
        out.write(sb.toString().toByteArray(StandardCharsets.UTF_8))
    }

    fun send(
        out: OutputStream,
        code: Int,
        contentType: String,
        body: ByteArray,
        extra: List<Pair<String, String>> = emptyList(),
        keepAlive: Boolean = true,
        headOnly: Boolean = false
    ) {
        val headers = ArrayList<Pair<String, String>>(extra.size + 3)
        if (contentType.isNotEmpty()) headers.add("Content-Type" to contentType)
        headers.add("Content-Length" to body.size.toString())
        headers.add("X-Content-Type-Options" to "nosniff")
        headers.addAll(extra)
        writeHead(out, code, headers, keepAlive)
        if (!headOnly) out.write(body)
        out.flush()
    }
}

/** Wraps an output stream and encodes it as HTTP/1.1 chunked transfer encoding. */
class ChunkedOutputStream(private val out: OutputStream) : OutputStream() {

    private val buffer = ByteArray(32 * 1024)
    private var count = 0
    private var finished = false

    override fun write(b: Int) {
        buffer[count++] = b.toByte()
        if (count == buffer.size) flushChunk()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        var o = off
        var remaining = len
        while (remaining > 0) {
            if (count == buffer.size) flushChunk()
            val n = minOf(remaining, buffer.size - count)
            System.arraycopy(b, o, buffer, count, n)
            count += n
            o += n
            remaining -= n
        }
    }

    private fun flushChunk() {
        if (count == 0 || finished) return
        out.write(Integer.toHexString(count).toByteArray(StandardCharsets.US_ASCII))
        out.write(CRLF)
        out.write(buffer, 0, count)
        out.write(CRLF)
        count = 0
    }

    fun finish() {
        if (finished) return
        flushChunk()
        out.write("0\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
        out.flush()
        finished = true
    }

    override fun flush() {
        flushChunk()
        out.flush()
    }

    override fun close() {
        finish()
    }

    companion object {
        private val CRLF = "\r\n".toByteArray(StandardCharsets.US_ASCII)
    }
}

object Mime {

    private val types = mapOf(
        "html" to "text/html; charset=utf-8",
        "htm" to "text/html; charset=utf-8",
        "css" to "text/css; charset=utf-8",
        "js" to "text/javascript; charset=utf-8",
        "webmanifest" to "application/manifest+json; charset=utf-8",
        "mjs" to "text/javascript; charset=utf-8",
        "json" to "application/json; charset=utf-8",
        "txt" to "text/plain; charset=utf-8",
        "md" to "text/plain; charset=utf-8",
        "log" to "text/plain; charset=utf-8",
        "csv" to "text/csv; charset=utf-8",
        "xml" to "text/xml; charset=utf-8",
        "svg" to "image/svg+xml",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "bmp" to "image/bmp",
        "ico" to "image/x-icon",
        "heic" to "image/heic",
        "heif" to "image/heif",
        "avif" to "image/avif",
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "aac" to "audio/aac",
        "wav" to "audio/wav",
        "ogg" to "audio/ogg",
        "flac" to "audio/flac",
        "opus" to "audio/opus",
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "webm" to "video/webm",
        "mkv" to "video/x-matroska",
        "mov" to "video/quicktime",
        "avi" to "video/x-msvideo",
        "3gp" to "video/3gpp",
        "ts" to "video/mp2t",
        "pdf" to "application/pdf",
        "zip" to "application/zip",
        "rar" to "application/vnd.rar",
        "7z" to "application/x-7z-compressed",
        "tar" to "application/x-tar",
        "gz" to "application/gzip",
        "apk" to "application/vnd.android.package-archive",
        "xapk" to "application/vnd.android.package-archive",
        "epub" to "application/epub+zip",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "ttf" to "font/ttf",
        "otf" to "font/otf",
        "woff" to "font/woff",
        "woff2" to "font/woff2",
        "kt" to "text/plain; charset=utf-8",
        "java" to "text/plain; charset=utf-8",
        "py" to "text/plain; charset=utf-8",
        "sh" to "text/plain; charset=utf-8"
    )

    fun of(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return types[ext] ?: "application/octet-stream"
    }

    /** Coarse category used by the web UI to pick an icon / preview mode. */
    fun kind(name: String, isDir: Boolean): String {
        if (isDir) return "folder"
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "png", "jpg", "jpeg", "gif", "webp", "bmp", "ico", "heic", "heif", "avif", "svg" -> "image"
            "mp4", "m4v", "webm", "mkv", "mov", "avi", "3gp", "ts", "flv", "wmv" -> "video"
            "mp3", "m4a", "aac", "wav", "ogg", "flac", "opus", "amr", "mid" -> "audio"
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso" -> "archive"
            "apk", "xapk", "apks", "aab" -> "apk"
            "pdf" -> "pdf"
            "doc", "docx", "rtf", "odt", "pages" -> "doc"
            "xls", "xlsx", "csv", "ods", "numbers" -> "sheet"
            "ppt", "pptx", "odp", "key" -> "slide"
            "txt", "md", "log", "ini", "cfg", "conf", "properties", "xml", "json", "yml", "yaml" -> "text"
            "kt", "java", "py", "js", "ts", "c", "cpp", "h", "cs", "go", "rs", "sh", "html", "css", "php", "rb", "swift" -> "code"
            "epub", "mobi", "azw3" -> "book"
            "ttf", "otf", "woff", "woff2" -> "font"
            else -> "other"
        }
    }

    fun isTextual(name: String): Boolean = kind(name, false) in setOf("text", "code", "sheet")
}
