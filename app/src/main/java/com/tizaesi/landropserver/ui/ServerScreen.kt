package com.tizaesi.landropserver.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.tizaesi.landropserver.Prefs
import com.tizaesi.landropserver.R
import com.tizaesi.landropserver.ServerManager
import com.tizaesi.landropserver.ServerService
import java.util.concurrent.Executors

/** 服务页：启停、地址、二维码、统计、共享配置。 */
class ServerScreen(activity: AppCompatActivity) : Screen(activity) {

    private val qrExecutor = Executors.newSingleThreadExecutor()
    private lateinit var statusIcon: ImageView
    private lateinit var statusTitle: TextView
    private lateinit var statusSubtitle: TextView
    private lateinit var urlText: TextView
    private lateinit var urlBox: LinearLayout
    private lateinit var toggleButton: com.google.android.material.button.MaterialButton
    private lateinit var openButton: com.google.android.material.button.MaterialButton
    private lateinit var clientsValue: TextView
    private lateinit var requestsValue: TextView
    private lateinit var uptimeValue: TextView
    private lateinit var qrImage: ImageView
    private lateinit var rootValue: TextView
    private lateinit var passwordValue: TextView
    private lateinit var portValue: TextView
    private lateinit var readOnlySwitch: MaterialSwitch
    private lateinit var permissionCard: MaterialCardView
    private var lastQrContent: String? = null
    private var lastQrBitmap: Bitmap? = null

    override fun create(): View {
        val context = activity
        val content = Ui.screen(context).apply { setPadding(Ui.dp(context, 16), 0, Ui.dp(context, 16), 0) }

        // ---------------------------------------------------------- 状态卡片
        val statusCard = Ui.card(context, 28)
        val statusBody = Ui.cardBody(statusCard)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_power_settings_new)
            layoutParams = LinearLayout.LayoutParams(Ui.dp(context, 40), Ui.dp(context, 40))
            imageTintList = ContextCompat.getColorStateList(context, R.color.md_primary)
        }
        header.addView(statusIcon)
        val titles = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(Ui.dp(context, 14), 0, 0, 0)
        }
        statusTitle = Ui.title(context, context.getString(R.string.status_stopped)).apply { textSize = 20f }
        statusSubtitle = Ui.body(context, context.getString(R.string.status_stopped_desc))
        titles.addView(statusTitle)
        titles.addView(statusSubtitle)
        header.addView(titles)
        statusBody.addView(header)

        urlBox = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 14), Ui.dp(context, 10), Ui.dp(context, 14), Ui.dp(context, 10))
            background = ContextCompat.getDrawable(context, R.drawable.bg_url_box)
            isClickable = true
            setOnClickListener { copyUrl() }
        }
        urlText = Ui.mono(context, context.getString(R.string.url_placeholder), 14f).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        urlBox.addView(urlText)
        val copyIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_content_copy)
            imageTintList = ContextCompat.getColorStateList(context, R.color.md_primary)
            layoutParams = LinearLayout.LayoutParams(Ui.dp(context, 20), Ui.dp(context, 20))
        }
        urlBox.addView(copyIcon)
        statusBody.addView(urlBox, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, 16) })

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 14) }
        }
        toggleButton = Ui.button(context, context.getString(R.string.action_start), R.drawable.ic_power_settings_new).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { toggleServer() }
        }
        openButton = Ui.outlinedButton(context, context.getString(R.string.action_open), R.drawable.ic_open_in_browser).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(context, 10)
            }
            setOnClickListener { openBrowser(ServerManager.publicUrl()) }
        }
        buttons.addView(toggleButton)
        buttons.addView(openButton)
        statusBody.addView(buttons)
        content.addView(statusCard)

        // ---------------------------------------------------------- 统计卡片
        val statsCard = Ui.card(context)
        val statsBody = Ui.cardBody(statsCard)
        val statsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        clientsValue = stat(statsRow, context.getString(R.string.stats_clients))
        requestsValue = stat(statsRow, context.getString(R.string.stats_requests))
        uptimeValue = stat(statsRow, context.getString(R.string.stats_uptime))
        statsBody.addView(statsRow)
        content.addView(statsCard)

        // ---------------------------------------------------------- 二维码
        val qrCard = Ui.card(context)
        val qrBody = Ui.cardBody(qrCard)
        val qrRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val qrFrame = android.widget.FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(Ui.dp(context, 104), Ui.dp(context, 104))
            setBackgroundResource(R.drawable.bg_qr)
            setPadding(Ui.dp(context, 6), Ui.dp(context, 6), Ui.dp(context, 6), Ui.dp(context, 6))
        }
        qrImage = ImageView(context).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setImageResource(R.drawable.ic_qr_code)
            scaleType = ImageView.ScaleType.FIT_CENTER
            imageTintList = ContextCompat.getColorStateList(context, R.color.md_on_surface_variant)
        }
        qrFrame.addView(qrImage)
        qrRow.addView(qrFrame)
        val qrTexts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(Ui.dp(context, 16), 0, 0, 0)
        }
        qrTexts.addView(Ui.title(context, context.getString(R.string.qr_title)).apply { textSize = 15f })
        qrTexts.addView(Ui.body(context, context.getString(R.string.qr_desc)).apply {
            setPadding(0, Ui.dp(context, 4), 0, 0)
        })
        qrRow.addView(qrTexts)
        qrBody.addView(qrRow)
        content.addView(qrCard)

        // ---------------------------------------------------------- 共享配置
        val configCard = Ui.card(context)
        val configBody = Ui.cardBody(configCard)
        configBody.setPadding(0, Ui.dp(context, 4), 0, Ui.dp(context, 4))
        rootValue = TextView(context)
        passwordValue = TextView(context)
        portValue = TextView(context)

        val rootRow = Ui.row(context, R.drawable.ic_folder, context.getString(R.string.share_dir), " ") {
            editShareDir()
        }
        configBody.addView(rootRow)
        rootValue = rootRow.getChildAt(1).let { (it as LinearLayout).getChildAt(1) as TextView }

        configBody.addView(Ui.divider(context))
        val passwordRow = Ui.row(context, R.drawable.ic_lock, context.getString(R.string.share_password), " ") {
            editPassword()
        }
        configBody.addView(passwordRow)
        passwordValue = passwordRow.getChildAt(1).let { (it as LinearLayout).getChildAt(1) as TextView }

        configBody.addView(Ui.divider(context))
        val portRow = Ui.row(context, R.drawable.ic_speed, context.getString(R.string.share_port), " ") {
            editPort()
        }
        configBody.addView(portRow)
        portValue = portRow.getChildAt(1).let { (it as LinearLayout).getChildAt(1) as TextView }

        configBody.addView(Ui.divider(context))
        val readOnlyRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 4), Ui.dp(context, 8), Ui.dp(context, 4), Ui.dp(context, 8))
        }
        val roTexts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        roTexts.addView(Ui.title(context, context.getString(R.string.read_only)).apply { textSize = 14.5f })
        roTexts.addView(Ui.body(context, context.getString(R.string.read_only_desc)).apply { textSize = 12.5f })
        readOnlyRow.addView(roTexts)
        readOnlySwitch = MaterialSwitch(context).apply {
            isChecked = Prefs.readOnly
            setOnCheckedChangeListener { _, checked ->
                Prefs.readOnly = checked
                if (ServerManager.isRunning()) {
                    ServerManager.restart(activity)
                    ServerService.start(activity)
                }
                activity.runOnUiThread { refresh() }
            }
        }
        readOnlyRow.addView(readOnlySwitch)
        configBody.addView(readOnlyRow)
        content.addView(configCard)

        // ---------------------------------------------------------- 权限提示
        permissionCard = Ui.card(context).apply { visibility = View.GONE }
        val permBody = Ui.cardBody(permissionCard)
        permBody.addView(Ui.title(context, context.getString(R.string.permission_title)).apply { textSize = 14.5f })
        permBody.addView(Ui.body(context, context.getString(R.string.permission_desc)).apply {
            setPadding(0, Ui.dp(context, 6), 0, 0)
        })
        val grant = Ui.tonalButton(context, context.getString(R.string.action_grant)).apply {
            setOnClickListener { requestStorageAccess() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 10) }
        }
        permBody.addView(grant)
        content.addView(permissionCard)

        content.addView(Ui.spacer(context, 8))
        content.addView(Ui.body(context, context.getString(R.string.tips_body)).apply {
            textSize = 12f
            setPadding(Ui.dp(context, 4), Ui.dp(context, 8), Ui.dp(context, 4), Ui.dp(context, 24))
        })

        return Ui.scrollable(context, content)
    }

    private fun stat(parent: LinearLayout, label: String): TextView {
        val context = activity
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val value = TextView(context).apply {
            text = "—"
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary))
        }
        val caption = Ui.body(context, label).apply { textSize = 12f; gravity = Gravity.CENTER }
        column.addView(value)
        column.addView(caption)
        parent.addView(column)
        return value
    }

    override fun refresh() {
        val context = activity
        val running = ServerManager.isRunning()
        statusTitle.setText(if (running) R.string.status_running else R.string.status_stopped)
        statusSubtitle.setText(if (running) R.string.status_running_desc else R.string.status_stopped_desc)
        statusIcon.setImageResource(
            if (running) R.drawable.ic_wifi_tethering else R.drawable.ic_power_settings_new
        )
        urlText.text = if (running) ServerManager.publicUrl() else context.getString(R.string.url_placeholder)
        toggleButton.setText(if (running) R.string.action_stop else R.string.action_start)
        toggleButton.setIconResource(
            if (running) R.drawable.ic_stop_circle else R.drawable.ic_power_settings_new
        )
        openButton.isEnabled = running
        urlBox.alpha = if (running) 1f else 0.5f
        clientsValue.text = if (running) ServerManager.activeClients().toString() else "—"
        requestsValue.text = if (running) formatCount(ServerManager.requestCount()) else "—"
        uptimeValue.text = if (running) formatUptime(ServerManager.uptimeSeconds()) else "—"

        rootValue.text = if (ServerManager.usingFallbackRoot) {
            context.getString(R.string.fallback_root)
        } else {
            Prefs.rootPath
        }
        passwordValue.setText(if (Prefs.password.isNotBlank()) R.string.password_set else R.string.password_none)
        portValue.text = Prefs.port.toString()
        if (readOnlySwitch.isChecked != Prefs.readOnly) {
            readOnlySwitch.setOnCheckedChangeListener(null)
            readOnlySwitch.isChecked = Prefs.readOnly
            readOnlySwitch.setOnCheckedChangeListener { _, checked ->
                Prefs.readOnly = checked
                if (ServerManager.isRunning()) {
                    ServerManager.restart(activity)
                    ServerService.start(activity)
                }
            }
        }
        permissionCard.visibility = if (hasStorageAccess()) View.GONE else View.VISIBLE
        if (running) {
            updateQr(ServerManager.publicUrl())
        } else {
            lastQrContent = null
            lastQrBitmap = null
            qrImage.setImageResource(R.drawable.ic_qr_code)
            qrImage.imageTintList = ContextCompat.getColorStateList(context, R.color.md_on_surface_variant)
        }
    }

    private fun updateQr(url: String) {
        if (url == lastQrContent && lastQrBitmap != null) {
            qrImage.setImageBitmap(lastQrBitmap)
            qrImage.imageTintList = null
            return
        }
        lastQrContent = url
        val size = Ui.dp(activity, 96).coerceAtLeast(220)
        qrExecutor.execute {
            val bitmap = generateQr(url, size)
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (lastQrContent == url) {
                    lastQrBitmap = bitmap
                    qrImage.setImageBitmap(bitmap)
                    qrImage.imageTintList = null
                }
            }
        }
    }

    private fun generateQr(content: String, size: Int): Bitmap {
        val hints = HashMap<EncodeHintType, Any>()
        hints[EncodeHintType.MARGIN] = 1
        hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (x in 0 until size) {
            for (y in 0 until size) {
                bitmap.setPixel(x, y, if (matrix[x, y]) Color.rgb(22, 29, 29) else Color.WHITE)
            }
        }
        return bitmap
    }

    private fun toggleServer() {
        if (ServerManager.isRunning()) {
            ServerManager.stop()
            activity.stopService(Intent(activity, ServerService::class.java))
            refresh()
            return
        }
        if (!hasStorageAccess()) requestStorageAccess()
        statusTitle.setText(R.string.status_starting)
        statusSubtitle.setText(R.string.status_running_desc)
        val dialog = showStartingDialog()
        ServerService.start(activity)
        // 至少展示 1.5 秒，避免一闪而过；真实结果以 ServerManager 状态为准
        activity.window.decorView.postDelayed({
            refresh()
            dialog.dismiss()
            if (!ServerManager.isRunning()) {
                Snackbar.make(
                    activity.window.decorView,
                    ServerManager.lastError ?: "启动失败",
                    Snackbar.LENGTH_LONG
                ).show()
            }
        }, 1500)
    }

    /** 启动服务器时的模拟加载动画（1.5 秒）。 */
    private fun showStartingDialog(): androidx.appcompat.app.AlertDialog {
        val context = activity
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(Ui.dp(context, 24), Ui.dp(context, 28), Ui.dp(context, 24), Ui.dp(context, 22))
        }
        box.addView(
            com.google.android.material.progressindicator.CircularProgressIndicator(context).apply {
                isIndeterminate = true
                trackThickness = Ui.dp(context, 4)
                indicatorSize = Ui.dp(context, 48)
            }
        )
        box.addView(Ui.title(context, context.getString(R.string.server_starting)).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(context, 18), 0, 0)
        })
        box.addView(Ui.body(context, context.getString(R.string.server_starting_hint)).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(context, 6), 0, 0)
        })
        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
            .setView(box)
            .setCancelable(false)
            .create()
        dialog.show()
        return dialog
    }

    private fun copyUrl() {
        if (!ServerManager.isRunning()) return
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("LanDrop", ServerManager.publicUrl()))
        Snackbar.make(activity.window.decorView, R.string.copied, Snackbar.LENGTH_SHORT).show()
    }

    private fun openBrowser(url: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Snackbar.make(activity.window.decorView, R.string.open_failed, Snackbar.LENGTH_LONG).show()
        }
    }

    private fun editPort() {
        Dialogs.input(
            activity,
            activity.getString(R.string.dialog_port_title),
            activity.getString(R.string.dialog_port_hint),
            Prefs.port.toString(),
            numeric = true
        ) { value ->
            val port = value.trim().toIntOrNull()
            if (port == null || port !in 1024..65535) {
                Snackbar.make(activity.window.decorView, R.string.port_invalid, Snackbar.LENGTH_LONG).show()
                return@input
            }
            Prefs.port = port
            if (ServerManager.isRunning()) {
                ServerManager.restart(activity)
                ServerService.start(activity)
            }
            refresh()
        }
    }

    private fun editPassword() {
        Dialogs.input(
            activity,
            activity.getString(R.string.dialog_password_title),
            activity.getString(R.string.dialog_password_hint),
            Prefs.password,
            description = activity.getString(R.string.dialog_password_desc)
        ) { value ->
            Prefs.password = value.trim()
            if (ServerManager.isRunning()) {
                ServerManager.restart(activity)
                ServerService.start(activity)
            }
            refresh()
        }
    }

    private fun editShareDir() {
        val options = listOf(
            activity.getString(R.string.root_internal) + "（/storage/emulated/0）",
            activity.getString(R.string.root_app),
            activity.getString(R.string.root_custom)
        )
        Dialogs.choose(activity, activity.getString(R.string.dialog_root_title), options) { index ->
            when (index) {
                0 -> applyRoot(Environment.getExternalStorageDirectory().absolutePath)
                1 -> applyRoot((activity.getExternalFilesDir(null) ?: activity.filesDir).absolutePath)
                else -> Dialogs.input(
                    activity,
                    activity.getString(R.string.root_custom),
                    activity.getString(R.string.root_custom_hint),
                    Prefs.rootPath
                ) { path -> applyRoot(path.trim()) }
            }
        }
    }

    private fun applyRoot(path: String) {
        val dir = java.io.File(path)
        if (!dir.isDirectory || !dir.canRead()) {
            Snackbar.make(activity.window.decorView, R.string.root_invalid, Snackbar.LENGTH_LONG).show()
            return
        }
        Prefs.rootPath = path
        if (ServerManager.isRunning()) {
            ServerManager.restart(activity)
            ServerService.start(activity)
        }
        refresh()
    }

    private fun hasStorageAccess(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(
            activity, Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + activity.packageName)
                    )
                )
            } catch (_: Exception) {
                try {
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (_: Exception) {
                    Snackbar.make(
                        activity.window.decorView, R.string.storage_permission_needed, Snackbar.LENGTH_LONG
                    ).show()
                }
            }
        } else {
            activity.requestPermissions(
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1001
            )
        }
    }

    private fun formatCount(value: Long): String =
        if (value >= 10000) String.format("%.1fw", value / 10000.0) else value.toString()

    private fun formatUptime(seconds: Long): String {
        if (seconds <= 0) return "—"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return when {
            h > 0 -> "${h}时${m}分"
            m > 0 -> "${m}分${s}秒"
            else -> "${s}秒"
        }
    }

    override fun onDestroy() {
        qrExecutor.shutdownNow()
    }
}
