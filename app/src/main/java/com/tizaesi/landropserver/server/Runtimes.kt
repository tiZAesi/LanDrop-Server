package com.tizaesi.landropserver.server

import com.tizaesi.landropserver.Prefs
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 运行环境探测：Android 自带 toybox 工具集，Node/Python/Git 需要用户自行安装
 * （Termux、静态二进制放到 `~/.landrop/bin` 等）。这里只负责「找到并验证」，
 * 找不到时给出可执行的提示，不假装支持。
 */
object Runtimes {

    class Item(
        val id: String,
        val label: String,
        val found: Boolean,
        val path: String,
        val version: String,
        val hint: String,
        val builtin: Boolean = false
    ) {
        fun toMap(): Map<String, Any?> = linkedMapOf(
            "id" to id,
            "label" to label,
            "found" to found,
            "path" to path,
            "version" to version,
            "hint" to hint,
            "builtin" to builtin
        )
    }

    private class Spec(
        val id: String,
        val label: String,
        val versionArgs: List<String>,
        val candidates: List<String>,
        val hint: String,
        val builtin: Boolean = false
    )

    private val specs = listOf(
        Spec(
            "sh", "Shell（toybox）", listOf("--version"),
            listOf("/system/bin/sh", "/vendor/bin/sh", "/bin/sh"),
            "系统自带"
        ),
        Spec(
            "js", "内置 JavaScript 引擎", emptyList(), emptyList(),
            "应用内置 Rhino，无需安装", builtin = true
        ),
        Spec(
            "node", "Node.js", listOf("-v"),
            listOf(
                "/data/data/com.termux/files/usr/bin/node",
                "/system/bin/node",
                "/usr/local/bin/node"
            ),
            "安装 Termux 后执行 pkg install nodejs；或把静态 node 放到 ~/.landrop/bin/node"
        ),
        Spec(
            "python", "Python 3", listOf("--version"),
            listOf(
                "/data/data/com.termux/files/usr/bin/python3",
                "/system/bin/python3",
                "/usr/bin/python3",
                "/usr/local/bin/python3"
            ),
            "Termux 中执行 pkg install python；或把静态 python 放到 ~/.landrop/bin/python3"
        ),
        Spec(
            "git", "Git", listOf("--version"),
            listOf(
                "/data/data/com.termux/files/usr/bin/git",
                "/system/bin/git",
                "/usr/bin/git"
            ),
            "Termux 中执行 pkg install git"
        ),
        Spec(
            "busybox", "BusyBox", listOf("--help"),
            listOf("/system/xbin/busybox", "/system/bin/busybox", "/data/data/com.termux/files/usr/bin/busybox"),
            "多数 Android 已内置 toybox，如需完整 GNU 工具可安装 Termux"
        )
    )

    @Volatile
    private var cache: List<Item>? = null

    @Volatile
    private var cacheAt: Long = 0

    fun probe(force: Boolean = false): List<Item> {
        val cached = cache
        if (!force && cached != null && System.currentTimeMillis() - cacheAt < 30_000) return cached
        val result = ArrayList<Item>(specs.size)
        for (spec in specs) {
            if (spec.builtin) {
                result.add(Item(spec.id, spec.label, true, "内置", jsVersion(), spec.hint, builtin = true))
                continue
            }
            val custom = Prefs.interpreter(spec.id)
            val ordered = if (custom != null) listOf(custom) + spec.candidates else spec.candidates
            var hit: File? = null
            for (path in ordered) {
                val file = File(path)
                if (file.exists() && file.canExecute()) {
                    hit = file
                    break
                }
            }
            // 兜底：在 PATH 里找
            if (hit == null) {
                hit = which(spec.id)
            }
            if (hit == null) {
                result.add(Item(spec.id, spec.label, false, "", "", spec.hint, builtin = false))
            } else {
                val version = readVersion(hit, spec.versionArgs)
                result.add(Item(spec.id, spec.label, true, hit.absolutePath, version, spec.hint, builtin = false))
            }
        }
        cache = result
        cacheAt = System.currentTimeMillis()
        return result
    }

    fun pathOf(id: String): String? {
        Prefs.interpreter(id)?.let { p ->
            val f = File(p)
            if (f.exists() && f.canExecute()) return f.absolutePath
        }
        return probe().firstOrNull { it.id == id && it.found && !it.builtin }?.path
    }

    private fun which(name: String): File? {
        val dirs = listOf("/system/bin", "/system/xbin", "/vendor/bin") + Terminal.extraBinDirs()
        for (dir in dirs) {
            val f = File(dir, name)
            if (f.exists() && f.canExecute()) return f
        }
        return null
    }

    private fun readVersion(file: File, args: List<String>): String {
        if (args.isEmpty()) return ""
        return try {
            val builder = ProcessBuilder(listOf(file.absolutePath) + args)
            builder.redirectErrorStream(true)
            builder.environment().put("PATH", Terminal.searchPath())
            val process = builder.start()
            val finished = process.waitFor(3, TimeUnit.SECONDS)
            if (!finished) {
                process.destroy()
                return ""
            }
            val text = process.inputStream.bufferedReader().use { it.readText() }
            text.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(120) ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    fun jsVersion(): String = try {
        val cls = Class.forName("org.mozilla.javascript.Context")
        cls.getMethod("getImplementationVersion").invoke(null) as? String ?: "Rhino"
    } catch (_: Throwable) {
        "Rhino"
    }
}
