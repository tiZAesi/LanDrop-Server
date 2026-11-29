package com.tizaesi.landropserver.ui

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.snackbar.Snackbar
import com.tizaesi.landropserver.Prefs
import com.tizaesi.landropserver.R
import com.tizaesi.landropserver.server.Terminal
import java.io.File
import java.util.concurrent.Executors

/**
 * 终端页：直接调用本进程内的 Terminal，不依赖 HTTP 服务器是否启动。
 * 输出实时追加，命令串行执行，可随时中断。
 */
class TerminalScreen(activity: AppCompatActivity) : Screen(activity) {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "landrop-terminal-ui").apply { isDaemon = true }
    }
    private lateinit var logView: TextView
    private lateinit var cwdLabel: TextView
    private lateinit var input: EditText
    private lateinit var sendButton: MaterialButton
    private lateinit var stopButton: MaterialButton
    private lateinit var scroll: ScrollView

    override fun create(): View {
        val context = activity
        Terminal.init(File(Prefs.rootPath))

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(Ui.dp(context, 12), Ui.dp(context, 4), Ui.dp(context, 12), Ui.dp(context, 8))
        }

        // 顶部：当前目录 + 操作
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        cwdLabel = Ui.mono(context, Terminal.cwd, 11.5f).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(0, 0, Ui.dp(context, 8), 0)
        }
        header.addView(cwdLabel)
        val clearButton = Ui.outlinedButton(context, context.getString(R.string.action_clear)).apply {
            textSize = 12f
            minHeight = Ui.dp(context, 34)
            setPadding(Ui.dp(context, 12), 0, Ui.dp(context, 12), 0)
            setOnClickListener {
                logView.text = ""
            }
        }
        stopButton = Ui.outlinedButton(context, context.getString(R.string.action_stop_task)).apply {
            textSize = 12f
            minHeight = Ui.dp(context, 34)
            isEnabled = false
            setPadding(Ui.dp(context, 12), 0, Ui.dp(context, 12), 0)
            setOnClickListener {
                Terminal.cancel()
                append("\n^C 已发送中断\n")
            }
        }
        val clearWrap = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = Ui.dp(context, 8) }
        header.addView(clearButton, clearWrap)
        header.addView(stopButton)
        root.addView(header)

        // 终端输出
        val terminalCard = MaterialCardView(context).apply {
            radius = Ui.dp(context, 18).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(
                com.google.android.material.color.MaterialColors.getColor(
                    this, com.google.android.material.R.attr.colorSurfaceContainerHighest
                )
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = Ui.dp(context, 8) }
        }
        scroll = ScrollView(context).apply {
            isFillViewport = true
            setPadding(Ui.dp(context, 14), Ui.dp(context, 12), Ui.dp(context, 14), Ui.dp(context, 12))
        }
        logView = Ui.mono(context, "", 12.5f).apply {
            setTextIsSelectable(true)
            setLineSpacing(Ui.dp(context, 2).toFloat(), 1f)
            setTextColor(
                com.google.android.material.color.MaterialColors.getColor(
                    this, com.google.android.material.R.attr.colorOnSurface
                )
            )
        }
        scroll.addView(logView)
        terminalCard.addView(scroll)
        root.addView(terminalCard)

        // 输入区
        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 8) }
        }
        input = EditText(context).apply {
            hint = context.getString(R.string.terminal_hint)
            textSize = 13.5f
            typeface = android.graphics.Typeface.MONOSPACE
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEND
            inputType = InputType.TYPE_CLASS_TEXT
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    runCommand(text.toString())
                    true
                } else {
                    false
                }
            }
        }
        inputRow.addView(input)
        sendButton = Ui.button(context, context.getString(R.string.action_run), R.drawable.ic_play_arrow).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = Ui.dp(context, 8) }
            setOnClickListener { runCommand(input.text?.toString().orEmpty()) }
        }
        inputRow.addView(sendButton)
        root.addView(inputRow)

        val notice = Ui.body(context, context.getString(R.string.terminal_notice)).apply {
            textSize = 11.5f
            setPadding(0, Ui.dp(context, 6), 0, 0)
        }
        root.addView(notice)

        append("LanDrop Server · 内置终端\n")
        append("shell: ${Terminal.shellPath()}\n")
        append("输入 help 查看可用命令；每条命令独立进程，cd 会改变后续命令的目录。\n\n")
        return root
    }

    private fun runCommand(raw: String) {
        val cmd = raw.trim()
        if (cmd.isEmpty()) return
        input.setText("")
        append("❯ $cmd\n")
        sendButton.isEnabled = false
        stopButton.isEnabled = true
        executor.execute {
            val result = Terminal.exec(cmd, null, 120_000) { isErr, text ->
                activity.runOnUiThread { append(text) }
            }
            activity.runOnUiThread {
                if (result.code != 0 && result.stderr.isBlank() && !result.timedOut) {
                    append("[退出码 ${result.code}]\n")
                }
                if (result.timedOut) append("[已超时终止]\n")
                append("\n")
                cwdLabel.text = Terminal.cwd
                sendButton.isEnabled = true
                stopButton.isEnabled = false
            }
        }
    }

    private fun append(text: String) {
        if (text.isEmpty()) return
        logView.append(text)
        // 控制日志长度，避免长时间使用占用过多内存
        val current = logView.text?.toString().orEmpty()
        if (current.length > 120_000) {
            logView.text = current.takeLast(80_000)
        }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    override fun refresh() {
        if (::cwdLabel.isInitialized) cwdLabel.text = Terminal.cwd
    }

    override fun onDestroy() {
        executor.shutdownNow()
    }
}
