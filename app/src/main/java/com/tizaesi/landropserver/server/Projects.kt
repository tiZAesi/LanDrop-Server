package com.tizaesi.landropserver.server

import com.tizaesi.landropserver.Prefs
import org.json.JSONObject
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap

/**
 * 简易项目：每个项目是共享目录下 `.landrop/projects/<name>/` 的一个文件夹。
 * - static：纯前端，由内置服务器以 /p/<name>/ 提供预览
 * - node / python：用外部解释器起一个后端进程，端口从 8200 起分配
 * - api：handler.js 由内置 Rhino 执行，不需要任何外部运行时
 */
object Projects {

    class ProjectError(message: String) : Exception(message)

    private class Running(
        val process: Process?,
        val port: Int,
        val startedAt: Long,
        val kind: String
    )

    @Volatile
    private var baseDir: File? = null

    private val runningMap = ConcurrentHashMap<String, Running>()

    fun init(shareRoot: File) {
        baseDir = File(shareRoot, ".landrop/projects")
    }

    fun base(): File {
        val dir = baseDir ?: File("/", ".landrop/projects").also { baseDir = it }
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun list(): List<Map<String, Any?>> {
        val dir = base()
        val items = ArrayList<Map<String, Any?>>()
        dir.listFiles()?.sortedBy { it.name.lowercase() }?.forEach { folder ->
            if (!folder.isDirectory || folder.name.startsWith(".")) return@forEach
            val kind = detectKind(folder)
            val files = folder.walkTopDown().count { it.isFile }
            val updated = folder.walkTopDown().filter { it.isFile }.maxOfOrNull { it.lastModified() }
                ?: folder.lastModified()
            val run = runningMap[folder.name]
            items.add(
                linkedMapOf(
                    "name" to folder.name,
                    "kind" to kind,
                    "files" to files,
                    "updated" to updated,
                    "port" to (run?.port ?: 0),
                    "running" to (run != null && ProcessUtil.isAlive(run.process)),
                    "url" to if (run != null && ProcessUtil.isAlive(run.process)) "http://${ServerInfo.ip()}:${run.port}" else ""
                )
            )
        }
        return items
    }

    private fun detectKind(folder: File): String = when {
        File(folder, "server.js").isFile -> "node"
        File(folder, "app.py").isFile -> "python"
        File(folder, "handler.js").isFile -> "api"
        else -> "static"
    }

    fun create(rawName: String, kind: String): Map<String, Any?> {
        val name = sanitizeName(rawName)
        val folder = File(base(), name)
        if (folder.exists()) throw ProjectError("项目已存在：$name")
        if (!folder.mkdirs()) throw ProjectError("无法创建目录，请检查共享目录权限")
        when (kind.lowercase()) {
            "node" -> {
                write(folder, "server.js", NODE_TEMPLATE)
                write(folder, "public/index.html", STATIC_INDEX)
                write(folder, "README.md", "# $name\n\nnode 项目：`start` 后访问 `http://设备IP:端口/api/hello`。\n")
            }
            "python" -> {
                write(folder, "app.py", PYTHON_TEMPLATE)
                write(folder, "public/index.html", STATIC_INDEX)
                write(folder, "README.md", "# $name\n\npython 项目：`start` 后访问 `http://设备IP:端口/api/hello`。\n")
            }
            "api" -> {
                write(folder, "handler.js", API_TEMPLATE)
                write(folder, "README.md", "# $name\n\n内置 JS API：请求 `/p/$name/__api/<任意路径>` 时执行 handler.js 的 `handle(req)`。\n")
            }
            else -> {
                write(folder, "index.html", STATIC_INDEX)
                write(folder, "style.css", STATIC_CSS)
                write(folder, "app.js", STATIC_JS)
                write(folder, "README.md", "# $name\n\n静态站点：`/p/$name/` 直接预览。\n")
            }
        }
        return linkedMapOf("ok" to true, "name" to name, "kind" to kind)
    }

    private fun write(folder: File, path: String, content: String) {
        val file = File(folder, path)
        file.parentFile?.mkdirs()
        file.writeText(content, Charsets.UTF_8)
    }

    fun tree(name: String): List<Map<String, Any?>> {
        val folder = requireProject(name)
        return folder.walkTopDown()
            .filter { it.isFile && !it.name.startsWith(".") }
            .map {
                linkedMapOf<String, Any?>(
                    "path" to it.relativeTo(folder).path.replace('\\', '/'),
                    "size" to it.length(),
                    "mtime" to it.lastModified()
                )
            }
            .sortedBy { it["path"].toString() }
            .toList()
    }

    fun delete(name: String) {
        val folder = requireProject(name)
        stop(name)
        if (!folder.deleteRecursively()) throw ProjectError("删除失败：$name")
    }

    fun requireProject(name: String): File {
        val safe = sanitizeName(name)
        val folder = File(base(), safe)
        if (!folder.isDirectory) throw ProjectError("项目不存在：$safe")
        return folder
    }

    /** 静态预览：把 /p/<name>/<relative> 映射为文件，禁止越界。 */
    fun resolveStatic(name: String, relative: String): File {
        val folder = requireProject(name)
        val cleaned = relative.trimStart('/').ifEmpty { "index.html" }
        val candidate = File(folder, cleaned).canonicalFile
        val rootPath = folder.canonicalPath
        if (candidate.path != rootPath && !candidate.path.startsWith(rootPath + File.separator)) {
            throw ProjectError("非法路径")
        }
        return if (candidate.isDirectory) File(candidate, "index.html") else candidate
    }

    fun start(name: String): Map<String, Any?> {
        val folder = requireProject(name)
        val kind = detectKind(folder)
        if (kind == "static" || kind == "api") {
            val port = Prefs.port
            return linkedMapOf(
                "ok" to true, "kind" to kind, "port" to port,
                "url" to "http://${ServerInfo.ip()}:$port/p/${urlEncode(name)}/",
                "note" to "静态/内置 API 项目由内置服务器直接提供，无需单独进程"
            )
        }
        if (ProcessUtil.isAlive(runningMap[name]?.process)) {
            val run = runningMap[name]!!
            return linkedMapOf(
                "ok" to true, "port" to run.port, "pid" to ProcessUtil.pidOf(run.process),
                "url" to "http://${ServerInfo.ip()}:${run.port}", "note" to "已在运行"
            )
        }
        val interpreter = if (kind == "node") Runtimes.pathOf("node") else Runtimes.pathOf("python")
        if (interpreter == null) {
            throw ProjectError(
                if (kind == "node") "未找到 node，请先安装 Termux 并 pkg install nodejs，或在运行环境中登记解释器路径"
                else "未找到 python3，请先安装 Termux 并 pkg install python，或在运行环境中登记解释器路径"
            )
        }
        val port = freePort()
        val entry = if (kind == "node") "server.js" else "app.py"
        val process = try {
            val builder = ProcessBuilder(interpreter, entry)
            builder.directory(folder)
            builder.redirectErrorStream(true)
            builder.environment().put("PORT", port.toString())
            builder.environment().put("HOME", folder.absolutePath)
            builder.environment().put("PATH", Terminal.searchPath())
            builder.start()
        } catch (e: Exception) {
            throw ProjectError("启动失败：${e.message}")
        }
        // 给进程一点时间；立刻退出的通常是一启动就报错
        Thread.sleep(700)
        if (!ProcessUtil.isAlive(process)) {
            val output = try {
                process.inputStream.bufferedReader().use { it.readText() }.takeLast(1200)
            } catch (_: Exception) {
                ""
            }
            throw ProjectError("进程启动后立即退出：\n$output")
        }
        runningMap[name] = Running(process, port, System.currentTimeMillis(), kind)
        // 回收 zmobies
        Thread {
            try {
                process.waitFor()
            } catch (_: Exception) {
            }
            runningMap.remove(name)
        }.apply { isDaemon = true; start() }
        return linkedMapOf(
            "ok" to true, "kind" to kind, "port" to port,
            "pid" to ProcessUtil.pidOf(process),
            "url" to "http://${ServerInfo.ip()}:$port"
        )
    }

    fun stop(name: String): Map<String, Any?> {
        val run = runningMap.remove(sanitizeName(name))
        if (run == null) return linkedMapOf("ok" to true, "stopped" to false)
        ProcessUtil.destroyTree(run.process)
        return linkedMapOf("ok" to true, "stopped" to true)
    }

    fun status(): List<Map<String, Any?>> = runningMap.entries.map { (name, run) ->
        linkedMapOf<String, Any?>(
            "name" to name,
            "kind" to run.kind,
            "port" to run.port,
            "pid" to ProcessUtil.pidOf(run.process),
            "alive" to ProcessUtil.isAlive(run.process),
            "uptimeSec" to (System.currentTimeMillis() - run.startedAt) / 1000,
            "url" to "http://${ServerInfo.ip()}:${run.port}"
        )
    }

    fun stopAll() {
        runningMap.keys.toList().forEach { stop(it) }
    }

    /** 内置 JS API：在 Rhino 里执行 handler.js 的 handle(req)。 */
    fun handleApi(name: String, requestJson: String): String {
        val folder = requireProject(name)
        val handler = File(folder, "handler.js")
        if (!handler.isFile) throw ProjectError("缺少 handler.js")
        val script = handler.readText(Charsets.UTF_8)
        val ctx = org.mozilla.javascript.Context.enter()
        return try {
            ctx.optimizationLevel = -1
            try {
                ctx.languageVersion = org.mozilla.javascript.Context.VERSION_ES6
            } catch (_: Throwable) {
            }
            val scope = ctx.initStandardObjects()
            val consoleLog = object : org.mozilla.javascript.BaseFunction() {
                override fun call(
                    cx: org.mozilla.javascript.Context,
                    s: org.mozilla.javascript.Scriptable,
                    t: org.mozilla.javascript.Scriptable,
                    args: Array<Any?>
                ): Any? = org.mozilla.javascript.Undefined.instance
            }
            val console = ctx.newObject(scope)
            console.put("log", console, consoleLog)
            scope.put("console", scope, console)
            ctx.evaluateString(scope, script, "handler.js", 1, null)
            val wrapper = """
                (function(){
                  var req = JSON.parse(__req);
                  if (typeof handle !== 'function') { return JSON.stringify({status:500, body:{error:'handler.js 需要定义 function handle(req)'}}); }
                  var res = handle(req);
                  return (typeof res === 'string') ? res : JSON.stringify(res);
                })()
            """.trimIndent()
            scope.put("__req", scope, requestJson)
            val value = ctx.evaluateString(scope, wrapper, "invoke.js", 1, null)
            org.mozilla.javascript.Context.toString(value)
        } finally {
            org.mozilla.javascript.Context.exit()
        }
    }

    private fun freePort(): Int {
        for (port in 8200..8299) {
            if (runningMap.values.any { it.port == port }) continue
            try {
                ServerSocket(port).use { return port }
            } catch (_: Exception) {
            }
        }
        throw ProjectError("没有可用端口（8200-8299 已占满）")
    }

    private fun sanitizeName(raw: String): String {
        val name = raw.trim()
        if (name.isEmpty()) throw ProjectError("项目名不能为空")
        if (name.length > 60) throw ProjectError("项目名过长")
        if (!name.matches(Regex("^[A-Za-z0-9._\\-\\u4e00-\\u9fa5]+$"))) {
            throw ProjectError("项目名只能包含字母、数字、汉字、点、下划线和短横线")
        }
        return name
    }

    private fun urlEncode(text: String): String =
        java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    // ------------------------------------------------------------- 脚手架内容

    private val STATIC_INDEX = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>LanDrop 项目</title>
<link rel="stylesheet" href="style.css">
</head>
<body>
  <main>
    <h1>你好，LanDrop</h1>
    <p>这个页面由手机上的 LanDrop Server 直接提供，局域网内任何设备都能打开。</p>
    <button id="ping">测试接口</button>
    <pre id="out"></pre>
  </main>
  <script src="app.js"></script>
</body>
</html>
""".trimIndent()

    private val STATIC_CSS = """
:root { color-scheme: light dark; }
body { margin: 0; font: 16px/1.6 system-ui, -apple-system, "Segoe UI", sans-serif; }
main { max-width: 40rem; margin: 12vh auto; padding: 0 1.25rem; }
h1 { font-size: 1.75rem; margin: 0 0 .5rem; }
button { padding: .6rem 1.1rem; border-radius: .6rem; border: 1px solid currentColor; background: transparent; font: inherit; cursor: pointer; }
pre { background: rgba(127,127,127,.12); padding: .75rem; border-radius: .6rem; overflow: auto; }
""".trimIndent()

    private val STATIC_JS = """
document.getElementById('ping').addEventListener('click', async () => {
  const out = document.getElementById('out');
  out.textContent = '请求中…';
  try {
    const res = await fetch('/api/status');
    out.textContent = JSON.stringify(await res.json(), null, 2);
  } catch (e) {
    out.textContent = '请求失败：' + e.message;
  }
});
""".trimIndent()

    private val NODE_TEMPLATE = """
// 由 LanDrop Server 启动：PORT 环境变量已注入
const http = require('http');

const server = http.createServer((req, res) => {
  if (req.url === '/api/hello') {
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
    res.end(JSON.stringify({ ok: true, at: new Date().toISOString(), ua: req.headers['user-agent'] || '' }));
    return;
  }
  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
  res.end(`<!DOCTYPE html><meta charset="utf-8"><title>Node</title>
  <h1>Node 服务已运行</h1><p>端口 ${'$'}{process.env.PORT}</p><p><a href="/api/hello">/api/hello</a></p>`);
});

const port = Number(process.env.PORT || 8080);
server.listen(port, '0.0.0.0', () => console.log('listening on ' + port));
""".trimIndent()

    private val PYTHON_TEMPLATE = """
# 由 LanDrop Server 启动：PORT 环境变量已注入
import json, os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == "/api/hello":
            body = json.dumps({"ok": True}).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        body = "<h1>Python 服务已运行</h1>".encode()
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, fmt, *args):
        pass

port = int(os.environ.get("PORT", "8080"))
ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
""".trimIndent()

    private val API_TEMPLATE = """
// 内置 JS API：无需任何外部运行时，由 App 内 Rhino 执行
// 请求 /p/<项目名>/__api/<任意路径> 时调用下面的 handle(req)
function handle(req) {
  if (req.path === '/hello') {
    return { status: 200, body: { ok: true, method: req.method, at: new Date().toISOString() } };
  }
  return { status: 200, body: { ok: true, echo: req } };
}
""".trimIndent()
}

/** 服务器自身的网络信息（避免各模块重复实现）。 */
object ServerInfo {
    @Volatile
    private var cachedIp: String? = null

    fun ip(): String = cachedIp ?: com.tizaesi.landropserver.NetUtils.localIpv4().also { cachedIp = it } ?: "127.0.0.1"

    fun invalidate() {
        cachedIp = null
    }

    fun jsonObject(map: Map<*, *>): String = JSONObject(map as Map<*, *>).toString()
}
