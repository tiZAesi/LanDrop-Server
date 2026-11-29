package com.tizaesi.landropserver.server

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * 站点：把一份前端产物（或任意静态资源）放到 `<共享目录>/.landrop/sites/<名字>/`，
 * 由内置服务器以 `/s/<名字>/` 直接对外提供。
 *
 * 两种来源：
 *  - 内置模板（landing / docs / playground / blank），在 App 里直接编辑
 *  - 上传 zip 源码包，解压即部署（"临时部署"：带 TTL，过期自动清理）
 */
object Sites {

    class SiteError(message: String) : Exception(message)

    private const val META = ".site.json"
    private const val MAX_ENTRIES = 4000
    private const val MAX_TOTAL = 256L * 1024 * 1024
    const val DEFAULT_TTL_MS = 2L * 60 * 60 * 1000

    @Volatile
    private var baseDir: File? = null

    fun init(shareRoot: File) {
        baseDir = File(shareRoot, ".landrop/sites")
        tmpDir(shareRoot).mkdirs()
    }

    fun base(): File {
        val dir = baseDir ?: File("/", ".landrop/sites").also { baseDir = it }
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun tmpDir(shareRoot: File): File = File(shareRoot, ".landrop/tmp")

    // ------------------------------------------------------------------ 列表

    fun list(): List<Map<String, Any?>> {
        sweep()
        val items = ArrayList<Map<String, Any?>>()
        base().listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.sortedByDescending { it.lastModified() }
            ?.forEach { dir ->
                val meta = readMeta(dir)
                val files = dir.walkTopDown().filter { it.isFile && it.name != META }.toList()
                items.add(
                    linkedMapOf(
                        "name" to dir.name,
                        "url" to "/s/" + urlEncode(dir.name) + "/",
                        "files" to files.size,
                        "bytes" to files.sumOf { it.length() },
                        "updated" to (files.maxOfOrNull { it.lastModified() } ?: dir.lastModified()),
                        "ephemeral" to (meta?.optBoolean("ephemeral") == true),
                        "expiresAt" to (meta?.optLong("expiresAt") ?: 0L)
                    )
                )
            }
        return items
    }

    fun tree(name: String): List<Map<String, Any?>> {
        val dir = requireSite(name)
        return dir.walkTopDown()
            .filter { it.isFile && it.name != META && !it.name.startsWith(".") }
            .map {
                linkedMapOf<String, Any?>(
                    "path" to it.relativeTo(dir).path.replace('\\', '/'),
                    "size" to it.length(),
                    "mtime" to it.lastModified()
                )
            }
            .sortedBy { it["path"].toString() }
            .toList()
    }

    fun read(name: String, path: String): String {
        val file = resolveFile(name, path)
        if (!file.isFile) throw SiteError("文件不存在：$path")
        if (file.length() > 512 * 1024) throw SiteError("文件超过 512KB，请用文件站查看")
        val bytes = file.readBytes()
        if (bytes.take(4096).any { it == 0.toByte() }) throw SiteError("二进制文件无法编辑")
        return String(bytes, Charsets.UTF_8)
    }

    fun save(name: String, path: String, content: String) {
        if (Prefs0.readOnly()) throw SiteError("服务器处于只读模式")
        val dir = requireSite(name)
        val file = File(dir, path.trimStart('/')).canonicalFile
        if (!file.path.startsWith(dir.canonicalPath + File.separator)) throw SiteError("非法路径")
        file.parentFile?.mkdirs()
        file.writeText(content, Charsets.UTF_8)
    }

    // ------------------------------------------------------------------ 创建

    fun create(rawName: String, template: String, ephemeral: Boolean): Map<String, Any?> {
        if (Prefs0.readOnly()) throw SiteError("服务器处于只读模式")
        val name = sanitizeName(rawName)
        val dir = File(base(), name)
        if (dir.exists()) throw SiteError("同名站点已存在：$name")
        if (!dir.mkdirs()) throw SiteError("创建目录失败，请检查共享目录权限")
        when (template.lowercase(Locale.US)) {
            "docs" -> {
                write(dir, "index.html", TEMPLATE_DOCS_HTML)
                write(dir, "style.css", TEMPLATE_DOCS_CSS)
            }
            "playground" -> {
                write(dir, "index.html", TEMPLATE_PLAY_HTML)
                write(dir, "style.css", TEMPLATE_PLAY_CSS)
                write(dir, "app.js", TEMPLATE_PLAY_JS)
            }
            "blank" -> write(dir, "index.html", "<!DOCTYPE html>\n<html lang=\"zh-CN\">\n<head><meta charset=\"utf-8\"><title>$name</title></head>\n<body>\n  <h1>$name</h1>\n</body>\n</html>\n")
            else -> {
                write(dir, "index.html", TEMPLATE_LANDING_HTML)
                write(dir, "style.css", TEMPLATE_LANDING_CSS)
            }
        }
        writeMeta(dir, ephemeral)
        return linkedMapOf(
            "ok" to true, "name" to name, "template" to template,
            "url" to "/s/" + urlEncode(name) + "/", "ephemeral" to ephemeral
        )
    }

    /** 解压 zip 并部署为站点；[name] 为空时用压缩包文件名。 */
    fun deploy(zip: File, rawName: String?, ephemeral: Boolean): Map<String, Any?> {
        if (Prefs0.readOnly()) throw SiteError("服务器处于只读模式")
        if (!zip.isFile) throw SiteError("找不到压缩包：${zip.name}")
        if (zip.length() > MAX_TOTAL) throw SiteError("压缩包超过 256MB")
        val fallbackName = zip.name.substringBeforeLast('.').ifBlank { "site" }
        val name = sanitizeName(rawName?.takeIf { it.isNotBlank() } ?: fallbackName)
        val dir = File(base(), name)
        if (dir.exists()) throw SiteError("同名站点已存在：$name")
        if (!dir.mkdirs()) throw SiteError("创建目录失败")
        var count = 0
        var total = 0L
        try {
            ZipInputStream(zip.inputStream().buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val entryName = entry.name.replace('\\', '/')
                    if (entry.isDirectory) {
                        zis.closeEntry()
                        continue
                    }
                    if (entryName.startsWith("/") || entryName.split('/').any { it == ".." }) {
                        throw SiteError("压缩包包含非法路径：$entryName")
                    }
                    count++
                    if (count > MAX_ENTRIES) throw SiteError("压缩包文件数超过 $MAX_ENTRIES")
                    val target = File(dir, entryName).canonicalFile
                    if (!target.path.startsWith(dir.canonicalPath + File.separator)) {
                        throw SiteError("压缩包包含非法路径：$entryName")
                    }
                    target.parentFile?.mkdirs()
                    target.outputStream().buffered().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = zis.read(buffer)
                            if (n <= 0) break
                            total += n
                            if (total > MAX_TOTAL) throw SiteError("解压后超过 256MB")
                            out.write(buffer, 0, n)
                        }
                    }
                    zis.closeEntry()
                }
            }
            if (count == 0) throw SiteError("压缩包是空的")
            flattenSingleRoot(dir)
            writeMeta(dir, ephemeral)
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw if (e is SiteError) e else SiteError("解压失败：${e.message}")
        }
        return linkedMapOf(
            "ok" to true, "name" to name, "files" to count, "bytes" to total,
            "url" to "/s/" + urlEncode(name) + "/", "ephemeral" to ephemeral
        )
    }

    /** 上传流直接落盘成 zip，供 HTTP 上传接口使用。 */
    fun saveZip(name: String, input: InputStream): File {
        val dir = tmpDir(Sandbox.root)
        dir.mkdirs()
        val file = File(dir, name)
        input.use { src ->
            file.outputStream().buffered().use { dst -> src.copyTo(dst, 128 * 1024) }
        }
        return file
    }

    fun delete(name: String): Map<String, Any?> {
        val dir = requireSite(name)
        if (!dir.deleteRecursively()) throw SiteError("删除失败：$name")
        return linkedMapOf("ok" to true)
    }

    // ------------------------------------------------------------------ 服务

    fun resolveStatic(name: String, relative: String): File {
        val dir = requireSite(name)
        val cleaned = relative.trimStart('/').ifEmpty { "index.html" }
        val candidate = File(dir, cleaned).canonicalFile
        if (candidate.path != dir.canonicalPath &&
            !candidate.path.startsWith(dir.canonicalPath + File.separator)
        ) {
            throw SiteError("非法路径")
        }
        return when {
            candidate.isDirectory -> File(candidate, "index.html")
            candidate.isFile -> candidate
            // 无扩展名视为前端路由，回落到 index.html
            !cleaned.substringAfterLast('/', "").contains('.') -> File(dir, "index.html")
            else -> candidate
        }
    }

    fun exists(name: String): Boolean = File(base(), name).isDirectory

    // ------------------------------------------------------------------ 清理

    /** 清掉过期的临时站点；list() 会自动调用，也可由服务端定时调用。 */
    fun sweep() {
        val now = System.currentTimeMillis()
        base().listFiles()?.forEach { dir ->
            if (!dir.isDirectory || dir.name.startsWith(".")) return@forEach
            val meta = readMeta(dir) ?: return@forEach
            if (!meta.optBoolean("ephemeral")) return@forEach
            val expiresAt = meta.optLong("expiresAt", 0L)
            if (expiresAt in 1 until now) dir.deleteRecursively()
        }
    }

    // ------------------------------------------------------------------ 内部

    private fun requireSite(name: String): File {
        val safe = sanitizeName(name)
        val dir = File(base(), safe)
        if (!dir.isDirectory) throw SiteError("站点不存在：$safe")
        return dir
    }

    private fun resolveFile(name: String, path: String): File {
        val dir = requireSite(name)
        val file = File(dir, path.trimStart('/')).canonicalFile
        if (!file.path.startsWith(dir.canonicalPath + File.separator)) throw SiteError("非法路径")
        return file
    }

    private fun write(dir: File, path: String, content: String) {
        val file = File(dir, path)
        file.parentFile?.mkdirs()
        file.writeText(content, Charsets.UTF_8)
    }

    private fun writeMeta(dir: File, ephemeral: Boolean) {
        val now = System.currentTimeMillis()
        val meta = JSONObject()
            .put("ephemeral", ephemeral)
            .put("createdAt", now)
            .put("expiresAt", if (ephemeral) now + DEFAULT_TTL_MS else 0L)
        File(dir, META).writeText(meta.toString(), Charsets.UTF_8)
    }

    private fun readMeta(dir: File): JSONObject? = try {
        val file = File(dir, META)
        if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else null
    } catch (_: Exception) {
        null
    }

    /** zip 里只有一个顶层目录时，把它的内容提上来，避免访问路径多一层。 */
    private fun flattenSingleRoot(dir: File) {
        val children = dir.listFiles()?.filter { it.name != META } ?: return
        if (children.size != 1) return
        val only = children.first()
        if (!only.isDirectory) return
        only.listFiles()?.forEach { it.renameTo(File(dir, it.name)) }
        only.delete()
    }

    private fun sanitizeName(raw: String): String {
        val name = raw.trim()
        if (name.isEmpty()) throw SiteError("名字不能为空")
        if (name.length > 48) throw SiteError("名字过长（最多 48 字）")
        if (!name.matches(Regex("^[A-Za-z0-9._\\-\\u4e00-\\u9fa5]+$"))) {
            throw SiteError("名字只能包含字母、数字、汉字、点、下划线和短横线")
        }
        if (name.startsWith(".")) throw SiteError("名字不能以点开头")
        return name
    }

    private fun urlEncode(text: String): String =
        java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    /** 只读开关来自 Prefs，但 server 包不能直接依赖 Android 的 SharedPreferences 语义错误，故用回调。 */
    object Prefs0 {
        @Volatile
        var readOnlyProvider: () -> Boolean = { false }
        fun readOnly(): Boolean = readOnlyProvider()
    }

    // ------------------------------------------------------------------ 模板

    private val TEMPLATE_LANDING_HTML = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>我的站点</title>
<link rel="stylesheet" href="style.css">
</head>
<body>
  <main>
    <p class="eyebrow">LanDrop Server</p>
    <h1>在手机上部署的第一个页面</h1>
    <p>这个站点由手机直接提供，局域网内任何设备都能打开。编辑 <code>index.html</code> 后刷新即可生效。</p>
    <a class="btn" href="/">返回文件站</a>
  </main>
</body>
</html>
""".trimIndent()

    private val TEMPLATE_LANDING_CSS = """
:root { color-scheme: light dark; --accent: #00696D; }
body { margin: 0; font: 16px/1.7 system-ui, -apple-system, "Segoe UI", sans-serif; display: grid; place-items: center; min-height: 100vh; }
main { max-width: 38rem; padding: 0 1.5rem; }
.eyebrow { letter-spacing: .12em; text-transform: uppercase; font-size: .75rem; color: var(--accent); margin: 0 0 .5rem; }
h1 { font-size: 1.9rem; line-height: 1.25; margin: 0 0 .75rem; }
code { background: rgba(127,127,127,.15); padding: .1em .35em; border-radius: .3em; }
.btn { display: inline-block; margin-top: 1.25rem; padding: .65rem 1.2rem; border-radius: .6rem; background: var(--accent); color: #fff; text-decoration: none; }
""".trimIndent()

    private val TEMPLATE_DOCS_HTML = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>文档</title>
<link rel="stylesheet" href="style.css">
</head>
<body>
  <aside>
    <strong>文档</strong>
    <nav>
      <a href="#intro">简介</a>
      <a href="#install">安装</a>
      <a href="#usage">用法</a>
    </nav>
  </aside>
  <main>
    <h1 id="intro">简介</h1>
    <p>这是一个可直接编辑的文档站点骨架，侧栏与正文都在 <code>index.html</code> 里。</p>
    <h2 id="install">安装</h2>
    <p>把源码放进本站点目录，或直接在 App 里编辑文件。</p>
    <h2 id="usage">用法</h2>
    <p>访问 <code>/s/站点名/</code> 即可预览。</p>
  </main>
</body>
</html>
""".trimIndent()

    private val TEMPLATE_DOCS_CSS = """
:root { color-scheme: light dark; }
* { box-sizing: border-box; }
body { margin: 0; display: grid; grid-template-columns: 220px 1fr; font: 15px/1.75 system-ui, sans-serif; }
aside { padding: 1.5rem 1rem; border-right: 1px solid rgba(127,127,127,.25); position: sticky; top: 0; height: 100vh; }
aside strong { display: block; margin-bottom: 1rem; font-size: 1.1rem; }
nav a { display: block; padding: .35rem 0; color: inherit; text-decoration: none; opacity: .75; }
nav a:hover { opacity: 1; }
main { padding: 2rem clamp(1rem, 4vw, 3rem); max-width: 48rem; }
h1 { font-size: 1.7rem; margin-top: 0; }
code { background: rgba(127,127,127,.15); padding: .1em .35em; border-radius: .3em; }
@media (max-width: 640px) { body { grid-template-columns: 1fr; } aside { position: static; height: auto; border-right: 0; border-bottom: 1px solid rgba(127,127,127,.25); } }
""".trimIndent()

    private val TEMPLATE_PLAY_HTML = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Playground</title>
<link rel="stylesheet" href="style.css">
</head>
<body>
  <main>
    <h1>Playground</h1>
    <p>改 <code>app.js</code> 试试：下面这个按钮会调用一个接口。</p>
    <button id="ping">请求 /api/status</button>
    <pre id="out"></pre>
  </main>
  <script src="app.js"></script>
</body>
</html>
""".trimIndent()

    private val TEMPLATE_PLAY_CSS = """
:root { color-scheme: light dark; }
body { margin: 0; font: 16px/1.6 system-ui, sans-serif; }
main { max-width: 40rem; margin: 10vh auto; padding: 0 1.25rem; }
button { padding: .6rem 1.1rem; border-radius: .6rem; border: 1px solid currentColor; background: transparent; font: inherit; cursor: pointer; }
pre { background: rgba(127,127,127,.12); padding: .8rem; border-radius: .6rem; overflow: auto; min-height: 3rem; }
""".trimIndent()

    private val TEMPLATE_PLAY_JS = """
document.getElementById('ping').addEventListener('click', async () => {
  const out = document.getElementById('out');
  out.textContent = '请求中…';
  try {
    const res = await fetch('/api/status');
    out.textContent = JSON.stringify(await res.json(), null, 2);
  } catch (e) {
    out.textContent = '失败：' + e.message;
  }
});
""".trimIndent()
}
