package com.tizaesi.landropserver.server

import java.io.File
import java.io.IOException

/**
 * 统一路径沙箱：文件站 API、AI 工具、MCP 工具都只能访问共享根目录内的路径。
 * 根目录在服务启动时由 ServerManager 设置。
 */
object Sandbox {

    @Volatile
    var root: File = File("/")
        private set

    fun setRoot(dir: File) {
        root = try {
            dir.canonicalFile
        } catch (_: IOException) {
            dir.absoluteFile
        }
    }

    class AccessException(val status: Int, override val message: String) : Exception(message)

    fun resolve(rawPath: String?): File {
        var path = rawPath ?: "/"
        if (path.length > 4096) throw AccessException(400, "路径过长")
        path = path.replace('\\', '/')
        while (path.startsWith("/")) path = path.substring(1)
        if (path.split('/').any { it == ".." }) throw AccessException(403, "非法路径")
        val candidate = if (path.isEmpty()) root else File(root, path)
        val canonical = try {
            candidate.canonicalFile
        } catch (e: IOException) {
            throw AccessException(400, "非法路径")
        }
        val rootPath = root.path
        if (canonical.path != rootPath && !canonical.path.startsWith(rootPath + File.separator)) {
            throw AccessException(403, "非法路径")
        }
        return canonical
    }

    fun relative(file: File): String {
        if (file.path == root.path) return "/"
        val rel = file.path.removePrefix(root.path).replace('\\', '/')
        return if (rel.startsWith("/")) rel else "/$rel"
    }

    fun displayName(dir: File): String = if (dir.path == root.path) {
        if (root.name == "0" || root.name.isEmpty()) "内部存储" else root.name
    } else {
        dir.name
    }
}
