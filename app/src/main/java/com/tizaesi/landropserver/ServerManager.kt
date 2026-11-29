package com.tizaesi.landropserver

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.TypedValue
import androidx.appcompat.view.ContextThemeWrapper
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import com.tizaesi.landropserver.server.FileServer
import com.tizaesi.landropserver.server.HostHooks
import com.tizaesi.landropserver.server.ServerInfo
import java.io.File
import java.util.Locale

object ServerManager {

    const val VERSION = "2.0.0"

    @Volatile
    private var server: FileServer? = null

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    var usingFallbackRoot: Boolean = false
        private set

    @Volatile
    var fallbackRootPath: String? = null
        private set

    var onChange: (() -> Unit)? = null

    fun isRunning(): Boolean = server?.isRunning == true

    fun current(): FileServer? = server

    fun activeClients(): Int = server?.activeConnections ?: 0

    fun requestCount(): Long = server?.requestCount ?: 0

    fun uptimeSeconds(): Long {
        val s = server ?: return 0
        if (!s.isRunning) return 0
        return ((System.currentTimeMillis() - s.startedAtMillis) / 1000).coerceAtLeast(0)
    }

    fun publicUrl(): String {
        val ip = NetUtils.localIpv4() ?: "127.0.0.1"
        return "http://$ip:${Prefs.port}"
    }

    /** 供 MCP / 插件展示的完整地址。 */
    fun mcpUrl(): String = "${publicUrl()}/mcp"

    fun apiToken(): String = Prefs.apiToken

    @Synchronized
    fun start(context: Context): Boolean {
        val current = server
        if (current != null && current.isRunning) return true
        lastError = null

        var root = File(Prefs.rootPath)
        usingFallbackRoot = false
        fallbackRootPath = null
        if (!root.isDirectory || !root.canRead()) {
            val fallback = context.getExternalFilesDir(null) ?: context.filesDir
            fallback.mkdirs()
            usingFallbackRoot = true
            fallbackRootPath = fallback.absolutePath
            root = fallback
        }

        val ip = NetUtils.localIpv4() ?: "127.0.0.1"
        val url = "http://$ip:${Prefs.port}"
        val assets: (String) -> ByteArray? = { name ->
            try {
                context.assets.open(name).use { it.readBytes() }
            } catch (e: Exception) {
                null
            }
        }

        val instance = FileServer(
            port = Prefs.port,
            rootDir = root,
            password = Prefs.password.takeIf { it.isNotBlank() },
            readOnly = Prefs.readOnly,
            deviceName = deviceName(),
            publicUrl = url,
            accentColor = accentColor(context),
            darkTheme = isDark(context),
            cacheDir = context.cacheDir,
            assetLoader = assets,
            host = HostHooks(
                version = VERSION,
                deviceName = deviceName(),
                isRunning = { isRunning() },
                start = { start(context.applicationContext) },
                stop = { stop() },
                restart = { restart(context.applicationContext) },
                lastError = { lastError }
            )
        )

        return try {
            instance.start()
            server = instance
            notifyChange()
            true
        } catch (e: Exception) {
            lastError = humanError(e)
            server = null
            notifyChange()
            false
        }
    }

    @Synchronized
    fun stop() {
        server?.stop()
        server = null
        notifyChange()
    }

    @Synchronized
    fun restart(context: Context) {
        val wasRunning = isRunning()
        stop()
        if (wasRunning) start(context)
    }

    private fun notifyChange() {
        onChange?.invoke()
    }

    fun deviceName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty()
        val model = Build.MODEL.orEmpty()
        return if (model.lowercase(Locale.US).startsWith(manufacturer.lowercase(Locale.US))) {
            model
        } else {
            listOf(manufacturer, model).filter { it.isNotBlank() }.joinToString(" ")
        }.ifBlank { "Android" }
    }

    fun accentColor(context: Context): String {
        if (!Accents.isAuto()) return Accents.hex(Prefs.accent)
        val themed = ContextThemeWrapper(context, R.style.Theme_LanDrop)
        val dynamic = try {
            DynamicColors.wrapContextIfAvailable(themed)
        } catch (e: Exception) {
            themed
        }
        val color = try {
            MaterialColors.getColor(
                dynamic,
                com.google.android.material.R.attr.colorPrimary,
                0xFF6750A4.toInt()
            )
        } catch (e: Exception) {
            0xFF6750A4.toInt()
        }
        return String.format("#%06X", 0xFFFFFF and color)
    }

    fun isDark(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    fun accentColorInt(context: Context): Int = try {
        android.graphics.Color.parseColor(accentColor(context))
    } catch (e: Exception) {
        0xFF6750A4.toInt()
    }

    private fun humanError(e: Exception): String {
        val message = e.message.orEmpty()
        return when {
            message.contains("EADDRINUSE") || e is java.net.BindException ->
                "端口 ${Prefs.port} 已被占用，请在设置中更换端口"
            message.contains("EACCES") -> "没有权限监听该端口，请更换端口"
            else -> "启动失败：${message.ifBlank { e.javaClass.simpleName }}"
        }
    }
}
