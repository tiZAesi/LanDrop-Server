package com.tizaesi.landropserver.server

import com.tizaesi.landropserver.Prefs
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context
import org.mozilla.javascript.RhinoException
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.Undefined
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 代码速测执行器。
 * - `js` 走内置 Rhino（始终可用，适合快速验证后端逻辑 / 算法）
 * - `sh` / `python` / `node` 走外部解释器，解释器缺失时返回明确错误
 */
object CodeRunner {

    class Result(
        val ok: Boolean,
        val code: Int,
        val stdout: String,
        val stderr: String,
        val ms: Long,
        val engine: String,
        val note: String = ""
    ) {
        fun toMap(): Map<String, Any?> = linkedMapOf(
            "ok" to ok,
            "code" to code,
            "stdout" to stdout,
            "stderr" to stderr,
            "ms" to ms,
            "engine" to engine,
            "note" to note
        )
    }

    class UnsupportedEngine(message: String) : Exception(message)

    private val tempDir: File by lazy {
        File(System.getProperty("java.io.tmpdir") ?: "/data/local/tmp", "landrop-run").apply { mkdirs() }
    }

    fun run(
        lang: String,
        code: String,
        stdin: String = "",
        timeoutMs: Int = 30_000,
        cwd: String = Terminal.cwd
    ): Result {
        val started = System.currentTimeMillis()
        return when (lang.lowercase()) {
            "js", "javascript", "rhino" -> runJs(code, stdin, started)
            "sh", "shell", "bash" -> runExternal("sh", listOf(Terminal.shellPath(), "-c", code), stdin, timeoutMs, cwd, started)
            "python", "py", "python3" -> {
                val path = Runtimes.pathOf("python")
                    ?: throw UnsupportedEngine("未找到 python3。可在「开发 → 运行环境」里填写解释器路径，或安装 Termux 后执行 pkg install python。")
                runScriptFile("python", path, code, ".py", stdin, timeoutMs, cwd, started)
            }
            "node", "js-node" -> {
                val path = Runtimes.pathOf("node")
                    ?: throw UnsupportedEngine("未找到 node。可在「开发 → 运行环境」里填写解释器路径，或安装 Termux 后执行 pkg install nodejs。")
                runScriptFile("node", path, code, ".js", stdin, timeoutMs, cwd, started)
            }
            "html" -> Result(
                true, 0, "", "", 0, "html",
                "HTML 片段请用「项目 → 预览」查看渲染效果；这里不执行脚本。"
            )
            else -> throw UnsupportedEngine("不支持的语言：$lang")
        }
    }

    // ------------------------------------------------------------------ Rhino

    private fun runJs(code: String, stdin: String, started: Long): Result {
        val out = StringBuilder()
        val err = StringBuilder()
        val ctx = Context.enter()
        try {
            // Android 上没有可用的字节码生成路径，解释执行最稳
            ctx.optimizationLevel = -1
            try {
                ctx.languageVersion = Context.VERSION_ES6
            } catch (_: Throwable) {
            }
            val scope = ctx.initStandardObjects()

            val emit = object : BaseFunction() {
                override fun call(
                    cx: Context,
                    scope2: Scriptable,
                    thisObj: Scriptable,
                    args: Array<Any?>
                ): Any? {
                    val line = args.joinToString(" ") { jsToString(it) }
                    out.append(line).append('\n')
                    return Undefined.instance
                }
            }

            val console = ctx.newObject(scope)
            console.put("log", console, emit)
            console.put("info", console, emit)
            console.put("warn", console, emit)
            console.put("error", console, emit)
            console.put("debug", console, emit)
            scope.put("console", scope, console)
            scope.put("print", scope, emit)
            scope.put("__stdin", scope, stdin)
            scope.put("readLine", scope, object : BaseFunction() {
                override fun call(
                    cx: Context,
                    scope2: Scriptable,
                    thisObj: Scriptable,
                    args: Array<Any?>
                ): Any? {
                    val first = stdin.lineSequence().firstOrNull() ?: return null
                    return first
                }
            })

            val value = ctx.evaluateString(scope, code, "snippet.js", 1, null)
            val returned = jsToString(value)
            if (returned.isNotEmpty() && returned != "undefined") {
                out.append(returned).append('\n')
            }
            return Result(true, 0, out.toString(), "", System.currentTimeMillis() - started, "rhino")
        } catch (e: RhinoException) {
            err.append(e.details() ?: e.message ?: "脚本错误")
            err.append("\n  at ").append(e.sourceName()).append(':').append(e.lineNumber())
            return Result(false, 1, out.toString(), err.toString(), System.currentTimeMillis() - started, "rhino")
        } catch (e: Throwable) {
            err.append(e.message ?: e.javaClass.simpleName)
            return Result(false, 1, out.toString(), err.toString(), System.currentTimeMillis() - started, "rhino")
        } finally {
            Context.exit()
        }
    }

    private fun jsToString(value: Any?): String = when (value) {
        null -> ""
        is Undefined -> "undefined"
        is String -> value
        is Number, is Boolean -> value.toString()
        else -> jsonify(value, 0)
    }

    /** 把 Rhino 的脚本对象转成可读的 JSON 文本（递归，最多 6 层）。 */
    private fun jsonify(value: Any?, depth: Int): String {
        if (value == null) return "null"
        if (depth > 6) return "…"
        return when (value) {
            is Undefined -> "undefined"
            is String -> "\"" + value.replace("\"", "\\\"") + "\""
            is Number, is Boolean -> value.toString()
            is org.mozilla.javascript.NativeArray -> {
                val len = value.length.toInt()
                (0 until len).joinToString(", ", "[", "]") { index ->
                    val item = try {
                        value.get(index, value)
                    } catch (_: Throwable) {
                        null
                    }
                    jsonify(if (item == org.mozilla.javascript.Scriptable.NOT_FOUND) null else item, depth + 1)
                }
            }
            is org.mozilla.javascript.NativeObject -> {
                val ids = try {
                    value.ids
                } catch (_: Throwable) {
                    emptyArray<Any>()
                }
                ids.joinToString(", ", "{", "}") { id ->
                    val key = id.toString()
                    val item = try {
                        value.get(key, value)
                    } catch (_: Throwable) {
                        null
                    }
                    "\"" + key + "\":" + jsonify(if (item == org.mozilla.javascript.Scriptable.NOT_FOUND) null else item, depth + 1)
                }
            }
            else -> Context.toString(value)
        }
    }

    // --------------------------------------------------------------- 外部引擎

    private fun runScriptFile(
        engine: String,
        interpreter: String,
        code: String,
        suffix: String,
        stdin: String,
        timeoutMs: Int,
        cwd: String,
        started: Long
    ): Result {
        tempDir.mkdirs()
        val file = File(tempDir, "snippet-${UUID.randomUUID().toString().take(8)}$suffix")
        try {
            file.writeText(code, Charsets.UTF_8)
            return runExternal(
                engine, listOf(interpreter, file.absolutePath), stdin, timeoutMs, cwd, started
            )
        } finally {
            file.delete()
        }
    }

    private fun runExternal(
        engine: String,
        argv: List<String>,
        stdin: String,
        timeoutMs: Int,
        cwd: String,
        started: Long
    ): Result {
        val dir = try {
            File(cwd).takeIf { it.isDirectory } ?: File(Terminal.cwd)
        } catch (_: Exception) {
            File("/")
        }
        val process = try {
            val builder = ProcessBuilder(argv)
            builder.directory(dir)
            builder.environment().put("PATH", Terminal.searchPath())
            builder.environment().put("HOME", dir.absolutePath)
            builder.start()
        } catch (e: Exception) {
            return Result(false, -1, "", "无法启动 $engine：${e.message}", System.currentTimeMillis() - started, engine)
        }
        val out = StringBuilder()
        val err = StringBuilder()
        val p1 = pump(process.inputStream, out)
        val p2 = pump(process.errorStream, err)
        try {
            if (stdin.isNotEmpty()) {
                process.outputStream.use { it.write(stdin.toByteArray(Charsets.UTF_8)) }
            } else {
                try {
                    process.outputStream.close()
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        var timedOut = false
        try {
            if (!process.waitFor(timeoutMs.toLong(), TimeUnit.MILLISECONDS)) {
                timedOut = true
                process.destroyForcibly()
            }
        } catch (_: InterruptedException) {
        }
        p1.join(400)
        p2.join(400)
        val code = try {
            process.exitValue()
        } catch (_: Exception) {
            -1
        }
        val stderr = if (timedOut) err.toString() + "\n执行超时（${timeoutMs / 1000}s），已终止" else err.toString()
        return Result(
            !timedOut && code == 0, code, out.toString(), stderr,
            System.currentTimeMillis() - started, engine
        )
    }

    private fun pump(input: InputStream, sink: StringBuilder): Thread = Thread {
        try {
            val buf = ByteArray(8 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                synchronized(sink) {
                    if (sink.length < 512 * 1024) sink.append(String(buf, 0, n, Charsets.UTF_8))
                }
            }
        } catch (_: Exception) {
        }
    }.apply { isDaemon = true; start() }

    /** 供项目启动等场景直接拿解释器。 */
    fun interpreterPath(id: String): String? = Runtimes.pathOf(id)

    fun customInterpreterSet(id: String, path: String) {
        Prefs.setInterpreter(id, path)
    }
}
