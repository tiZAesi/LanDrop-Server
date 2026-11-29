package com.tizaesi.landropserver.ui

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import com.tizaesi.landropserver.Prefs
import com.tizaesi.landropserver.R
import com.tizaesi.landropserver.server.AiClient
import com.tizaesi.landropserver.server.AiConfig
import com.tizaesi.landropserver.server.AiPresets
import java.util.concurrent.Executors

/**
 * AI 页：内置助手对话。默认 DeepSeek，可切换到任意 OpenAI 兼容服务。
 * 助手可以调用服务端工具（读写文件、执行命令、发请求），调用过程在气泡里可见。
 */
class AiScreen(activity: AppCompatActivity) : Screen(activity) {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "landrop-ai-ui").apply { isDaemon = true }
    }
    private lateinit var messageContainer: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendButton: MaterialButton
    private lateinit var stopButton: MaterialButton
    private lateinit var modelLabel: TextView
    private val history = ArrayList<Pair<String, String>>()
    private var streaming = false
    private var currentBubble: TextView? = null
    private var thinkingView: TextView? = null

    override fun create(): View {
        val context = activity
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(Ui.dp(context, 12), Ui.dp(context, 4), Ui.dp(context, 12), Ui.dp(context, 8))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        modelLabel = Ui.mono(context, "", 11.5f).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
        }
        header.addView(modelLabel)
        header.addView(Ui.outlinedButton(context, context.getString(R.string.ai_configure)).apply {
            textSize = 12f
            minHeight = Ui.dp(context, 34)
            setPadding(Ui.dp(context, 12), 0, Ui.dp(context, 12), 0)
            setOnClickListener { showConfigDialog() }
        })
        header.addView(Ui.outlinedButton(context, context.getString(R.string.ai_clear_chat)).apply {
            textSize = 12f
            minHeight = Ui.dp(context, 34)
            setPadding(Ui.dp(context, 12), 0, Ui.dp(context, 12), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = Ui.dp(context, 8) }
            setOnClickListener {
                history.clear()
                messageContainer.removeAllViews()
                if (!AiConfig.load().configured) addEmptyState()
            }
        })
        root.addView(header)

        scroll = ScrollView(context).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = Ui.dp(context, 6) }
        }
        messageContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(context, 4), 0, Ui.dp(context, 8))
        }
        scroll.addView(messageContainer)
        root.addView(scroll)

        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 6) }
        }
        input = EditText(context).apply {
            hint = context.getString(R.string.ai_hint)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 1
            maxLines = 4
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        inputRow.addView(input)
        sendButton = Ui.button(context, context.getString(R.string.action_send), R.drawable.ic_send).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = Ui.dp(context, 8) }
            setOnClickListener { sendMessage() }
        }
        inputRow.addView(sendButton)
        stopButton = Ui.outlinedButton(context, context.getString(R.string.action_stop_task)).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = Ui.dp(context, 8) }
            setOnClickListener {
                AiClient.cancel()
                appendSystem("已请求停止")
            }
        }
        inputRow.addView(stopButton)
        root.addView(inputRow)

        return root
    }

    override fun refresh() {
        val config = AiConfig.load()
        modelLabel.text = config.provider + " · " + config.model
        if (messageContainer.childCount == 0) {
            if (config.configured) {
                addIntroCard()
            } else {
                addEmptyState()
            }
        }
    }

    // ---------------------------------------------------------------- 消息

    private fun addEmptyState() {
        val context = activity
        val card = Ui.card(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 8) }
        }
        val body = Ui.cardBody(card)
        body.addView(Ui.title(context, context.getString(R.string.ai_need_key)).apply { textSize = 15f })
        body.addView(Ui.body(context, context.getString(R.string.ai_need_key_desc)).apply {
            setPadding(0, Ui.dp(context, 6), 0, 0)
        })
        body.addView(Ui.tonalButton(context, context.getString(R.string.ai_configure)).apply {
            setOnClickListener { showConfigDialog() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 10) }
        })
        messageContainer.addView(card)
    }

    private fun addIntroCard() {
        val context = activity
        val card = Ui.card(context)
        val body = Ui.cardBody(card)
        body.addView(Ui.title(context, "可以直接让它动手").apply { textSize = 15f })
        body.addView(Ui.body(context, "例如：\n· 看看 Download 目录里最大的 10 个文件\n· 写一个返回 JSON 的 Node 接口并启动\n· 帮我把截图按日期分文件夹").apply {
            setPadding(0, Ui.dp(context, 6), 0, 0)
        })
        messageContainer.addView(card)
    }

    private fun bubble(text: String, fromUser: Boolean): TextView {
        val context = activity
        val card = MaterialCardView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = Ui.dp(context, 8)
                if (fromUser) marginStart = Ui.dp(context, 48) else marginEnd = Ui.dp(context, 24)
            }
            radius = Ui.dp(context, 18).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(
                MaterialColors.getColor(
                    this,
                    if (fromUser) com.google.android.material.R.attr.colorPrimaryContainer
                    else com.google.android.material.R.attr.colorSurfaceContainerHigh
                )
            )
        }
        val textView = Ui.mono(context, text, 13.5f).apply {
            typeface = android.graphics.Typeface.DEFAULT
            setTextColor(
                MaterialColors.getColor(
                    this,
                    if (fromUser) com.google.android.material.R.attr.colorOnPrimaryContainer
                    else com.google.android.material.R.attr.colorOnSurface
                )
            )
            setPadding(Ui.dp(context, 14), Ui.dp(context, 10), Ui.dp(context, 14), Ui.dp(context, 10))
            setLineSpacing(Ui.dp(context, 3).toFloat(), 1f)
        }
        card.addView(textView)
        val wrapper = LinearLayout(context).apply {
            orientation = if (fromUser) LinearLayout.HORIZONTAL else LinearLayout.HORIZONTAL
            gravity = if (fromUser) Gravity.END else Gravity.START
        }
        wrapper.addView(card)
        messageContainer.addView(wrapper)
        scrollToBottom()
        return textView
    }

    private fun addToolCard(name: String, args: String): TextView {
        val context = activity
        val card = Ui.card(context, 14).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 6) }
        }
        val body = Ui.cardBody(card)
        body.setPadding(Ui.dp(context, 12), Ui.dp(context, 8), Ui.dp(context, 12), Ui.dp(context, 8))
        val text = Ui.mono(context, "⚙ $name  $args", 11.5f).apply {
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary))
        }
        body.addView(text)
        messageContainer.addView(card)
        scrollToBottom()
        return text
    }

    private fun appendSystem(text: String): TextView {
        val context = activity
        val view = Ui.body(context, text).apply {
            textSize = 11.5f
            setPadding(Ui.dp(context, 6), Ui.dp(context, 6), 0, 0)
        }
        messageContainer.addView(view)
        scrollToBottom()
        return view
    }

    /** 首个真实事件到达时，撤掉「思考中」占位。 */
    private fun clearThinking() {
        val view = thinkingView ?: return
        messageContainer.removeView(view)
        thinkingView = null
    }

    private fun scrollToBottom() {
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    // ---------------------------------------------------------------- 对话

    private fun sendMessage() {
        if (streaming) return
        val text = input.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        val config = AiConfig.load()
        if (!config.configured) {
            Snackbar.make(activity.window.decorView, R.string.ai_need_key, Snackbar.LENGTH_LONG).show()
            showConfigDialog()
            return
        }
        input.setText("")
        bubble(text, fromUser = true)
        history.add("user" to text)
        val assistant = bubble("", fromUser = false)
        currentBubble = assistant
        streaming = true
        sendButton.isEnabled = false
        stopButton.visibility = View.VISIBLE
        thinkingView = appendSystem(activity.getString(R.string.ai_thinking))

        val messages = history.toList().map { mapOf("role" to it.first, "content" to it.second) }
        executor.execute {
            AiClient.chat(messages, null, true) { event ->
                activity.runOnUiThread { handleEvent(event, assistant) }
            }
            activity.runOnUiThread {
                streaming = false
                sendButton.isEnabled = true
                stopButton.visibility = View.GONE
                val reply = assistant.text?.toString().orEmpty()
                if (reply.isNotBlank()) history.add("assistant" to reply)
            }
        }
    }

    private fun handleEvent(event: Map<String, Any?>, bubbleView: TextView) {
        clearThinking()
        when (event["type"]) {
            "delta" -> {
                val text = event["content"]?.toString().orEmpty()
                if (text.isNotEmpty()) bubbleView.append(text)
            }
            "reasoning" -> { /* 思考过程暂不展示，避免干扰 */ }
            "tool_start" -> {
                val name = event["name"]?.toString().orEmpty()
                val args = event["args"]?.toString().orEmpty()
                addToolCard(name, args.take(120))
            }
            "tool_end" -> {
                val name = event["name"]?.toString().orEmpty()
                val ok = event["ok"] != false
                addToolCard(if (ok) "✓ $name 完成" else "✗ $name 失败", event["result"]?.toString().orEmpty().take(160))
            }
            "usage" -> {
                appendSystem(
                    "用量：输入 ${event["promptTokens"]} · 输出 ${event["completionTokens"]} tokens"
                )
            }
            "error" -> appendSystem("⚠ " + event["message"].toString())
            "done" -> Unit
        }
        scrollToBottom()
    }

    // ---------------------------------------------------------------- 配置

    private fun showConfigDialog() {
        val context = activity
        val config = AiConfig.load()
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(context, 20), Ui.dp(context, 8), Ui.dp(context, 20), 0)
        }
        val providerSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, AiPresets.providers.map { it.label })
            val index = AiPresets.providers.indexOfFirst { it.id == config.provider }
            setSelection(if (index >= 0) index else 0)
        }
        layout.addView(Ui.body(context, context.getString(R.string.ai_provider)).apply { textSize = 11.5f })
        layout.addView(providerSpinner)

        val baseUrlInput = EditText(context).apply {
            hint = context.getString(R.string.ai_base_url)
            setText(config.baseUrl)
            textSize = 13f
            setSingleLine(true)
        }
        layout.addView(baseUrlInput)
        val modelInput = EditText(context).apply {
            hint = context.getString(R.string.ai_model)
            setText(config.model)
            textSize = 13f
            setSingleLine(true)
        }
        layout.addView(modelInput)
        val keyInput = EditText(context).apply {
            hint = context.getString(R.string.ai_api_key) + "（留空表示不修改）"
            setText("")
            textSize = 13f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        layout.addView(keyInput)
        val systemInput = EditText(context).apply {
            hint = context.getString(R.string.ai_system_prompt)
            setText(config.systemPrompt)
            textSize = 12.5f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
            maxLines = 8
        }
        layout.addView(systemInput)
        val toolsSwitch = MaterialSwitch(context).apply {
            text = context.getString(R.string.ai_tools)
            isChecked = config.toolsEnabled
        }
        layout.addView(toolsSwitch)

        providerSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val preset = AiPresets.providers[position]
                if (preset.baseUrl.isNotBlank()) baseUrlInput.setText(preset.baseUrl)
                if (preset.model.isNotBlank()) modelInput.setText(preset.model)
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.ai_configure))
            .setView(Ui.scrollable(context, layout))
            .setPositiveButton(context.getString(R.string.action_save)) { _, _ ->
                val presetIndex = providerSpinner.selectedItemPosition
                val payload = mapOf<String, Any?>(
                    "provider" to AiPresets.providers[presetIndex].id,
                    "baseUrl" to baseUrlInput.text.toString().trim(),
                    "model" to modelInput.text.toString().trim(),
                    "apiKey" to keyInput.text.toString().trim(),
                    "toolsEnabled" to toolsSwitch.isChecked,
                    "systemPrompt" to systemInput.text.toString()
                )
                AiConfig.save(payload)
                refresh()
                Snackbar.make(activity.window.decorView, "已保存", Snackbar.LENGTH_SHORT).show()
            }
            .setNegativeButton(context.getString(R.string.action_cancel), null)
            .show()
    }

    override fun onDestroy() {
        AiClient.cancel()
        executor.shutdownNow()
    }
}
