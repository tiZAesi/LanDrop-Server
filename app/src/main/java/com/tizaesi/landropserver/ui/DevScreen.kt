package com.tizaesi.landropserver.ui

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.tizaesi.landropserver.MainActivity
import com.tizaesi.landropserver.R
import com.tizaesi.landropserver.server.ApiTester
import com.tizaesi.landropserver.server.CodeRunner
import com.tizaesi.landropserver.server.Projects
import com.tizaesi.landropserver.server.Runtimes
import com.tizaesi.landropserver.server.Sites
import com.tizaesi.landropserver.server.Terminal
import com.tizaesi.landropserver.server.MiniJson
import java.util.concurrent.Executors

/**
 * 开发页：运行环境探测、代码速测、接口调试台、项目。
 * 全部直接调用服务端对象，不需要先启动 HTTP 服务。
 */
class DevScreen(activity: AppCompatActivity) : Screen(activity) {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "landrop-dev-ui").apply { isDaemon = true }
    }
    private lateinit var runtimeContainer: LinearLayout
    private lateinit var codeInput: EditText
    private lateinit var codeOutput: TextView
    private lateinit var langSpinner: Spinner
    private lateinit var runButton: com.google.android.material.button.MaterialButton
    private lateinit var methodSpinner: Spinner
    private lateinit var urlInput: EditText
    private lateinit var headerInput: EditText
    private lateinit var bodyInput: EditText
    private lateinit var responseView: TextView
    private lateinit var projectContainer: LinearLayout
    private lateinit var siteContainer: LinearLayout

    private val langs = listOf("js" to "JavaScript（内置）", "sh" to "Shell", "python" to "Python", "node" to "Node.js")
    private val methods = listOf("GET", "POST", "PUT", "DELETE", "HEAD")

    override fun create(): View {
        val context = activity
        val content = Ui.screen(context).apply { setPadding(Ui.dp(context, 16), 0, Ui.dp(context, 16), 0) }

        // ------------------------------------------------------- 运行环境
        content.addView(Ui.sectionTitle(context, context.getString(R.string.dev_runtimes)))
        val runtimeCard = Ui.card(context)
        val runtimeBody = Ui.cardBody(runtimeCard)
        runtimeBody.addView(Ui.body(context, context.getString(R.string.dev_runtimes_desc)))
        runtimeContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(context, 6), 0, 0)
        }
        runtimeBody.addView(runtimeContainer)
        val probeButton = Ui.tonalButton(context, context.getString(R.string.dev_probe)).apply {
            setOnClickListener { loadRuntimes(true) }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 8) }
        }
        runtimeBody.addView(probeButton)
        content.addView(runtimeCard)

        // ------------------------------------------------------- 代码速测
        content.addView(Ui.sectionTitle(context, context.getString(R.string.dev_runner)))
        val runnerCard = Ui.card(context)
        val runnerBody = Ui.cardBody(runnerCard)
        runnerBody.addView(Ui.body(context, context.getString(R.string.dev_runner_desc)))
        langSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, langs.map { it.second })
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 6) }
        }
        runnerBody.addView(langSpinner)
        codeInput = EditText(context).apply {
            hint = "// 在这里写代码"
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 6
            maxLines = 14
            gravity = Gravity.TOP
            setText("console.log('hello from LanDrop');\n")
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 6) }
        }
        runnerBody.addView(codeInput)
        val runnerActions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 6) }
        }
        runButton = Ui.button(context, context.getString(R.string.action_run), R.drawable.ic_play_arrow).apply {
            setOnClickListener { runCode() }
        }
        runnerActions.addView(runButton)
        val clearCode = Ui.outlinedButton(context, context.getString(R.string.action_clear)).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = Ui.dp(context, 8) }
            setOnClickListener { codeOutput.text = "" }
        }
        runnerActions.addView(clearCode)
        runnerBody.addView(runnerActions)
        codeOutput = outputBox(context)
        runnerBody.addView(codeOutput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, 8) })
        content.addView(runnerCard)

        // ------------------------------------------------------- 接口调试
        content.addView(Ui.sectionTitle(context, context.getString(R.string.dev_api)))
        val apiCard = Ui.card(context)
        val apiBody = Ui.cardBody(apiCard)
        apiBody.addView(Ui.body(context, context.getString(R.string.dev_api_desc)))
        val urlRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 6) }
        }
        methodSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, methods)
            layoutParams = LinearLayout.LayoutParams(Ui.dp(context, 100), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        urlRow.addView(methodSpinner)
        urlInput = EditText(context).apply {
            hint = "http://127.0.0.1:8080/api/status"
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            setSingleLine(true)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = Ui.dp(context, 6) }
        }
        urlRow.addView(urlInput)
        apiBody.addView(urlRow)
        headerInput = EditText(context).apply {
            hint = "请求头（每行 Key: Value）"
            textSize = 12.5f
            typeface = android.graphics.Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
            maxLines = 5
        }
        apiBody.addView(headerInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, 6) })
        bodyInput = EditText(context).apply {
            hint = "请求体（GET 可留空）"
            textSize = 12.5f
            typeface = android.graphics.Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
            maxLines = 6
        }
        apiBody.addView(bodyInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, 6) })
        val sendRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 6) }
        }
        sendRow.addView(Ui.button(context, context.getString(R.string.action_send), R.drawable.ic_send).apply {
            setOnClickListener { sendRequest() }
        })
        sendRow.addView(Ui.outlinedButton(context, context.getString(R.string.action_clear)).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = Ui.dp(context, 8) }
            setOnClickListener { responseView.text = "" }
        })
        apiBody.addView(sendRow)
        responseView = outputBox(context)
        apiBody.addView(responseView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, 8) })
        content.addView(apiCard)

        // ------------------------------------------------------- 项目
        content.addView(Ui.sectionTitle(context, context.getString(R.string.dev_projects)))
        val projectCard = Ui.card(context)
        val projectBody = Ui.cardBody(projectCard)
        projectBody.addView(Ui.body(context, context.getString(R.string.dev_projects_desc)))
        projectContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(context, 6), 0, 0)
        }
        projectBody.addView(projectContainer)
        projectBody.addView(Ui.tonalButton(context, context.getString(R.string.dev_new_project), R.drawable.ic_add).apply {
            setOnClickListener { createProjectDialog() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 8) }
        })
        content.addView(projectCard)

        // ------------------------------------------------------- 站点（静态托管 / 临时部署）
        content.addView(Ui.sectionTitle(context, context.getString(R.string.dev_sites)))
        val siteCard = Ui.card(context)
        val siteBody = Ui.cardBody(siteCard)
        siteBody.addView(Ui.body(context, context.getString(R.string.dev_sites_desc)))
        siteContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(context, 6), 0, 0)
        }
        siteBody.addView(siteContainer)
        val siteActions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 8) }
        }
        siteActions.addView(Ui.tonalButton(context, context.getString(R.string.dev_new_site), R.drawable.ic_add).apply {
            setOnClickListener { createSiteDialog() }
        })
        siteActions.addView(Ui.outlinedButton(context, context.getString(R.string.dev_upload_site), R.drawable.ic_folder).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = Ui.dp(context, 8) }
            setOnClickListener { uploadSite() }
        })
        siteBody.addView(siteActions)
        content.addView(siteCard)
        content.addView(Ui.spacer(context, 16))

        return Ui.scrollable(context, content)
    }

    private fun outputBox(context: android.content.Context): TextView =
        Ui.mono(context, "", 12f).apply {
            setBackgroundColor(
                MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHighest)
            )
            setPadding(Ui.dp(context, 10), Ui.dp(context, 8), Ui.dp(context, 10), Ui.dp(context, 8))
            setTextIsSelectable(true)
            visibility = View.GONE
        }

    override fun refresh() {
        loadRuntimes(false)
        loadProjects()
        loadSites()
    }

    // ------------------------------------------------------------ 运行环境

    private fun loadRuntimes(force: Boolean) {
        executor.execute {
            val items = Runtimes.probe(force)
            activity.runOnUiThread {
                if (!::runtimeContainer.isInitialized) return@runOnUiThread
                runtimeContainer.removeAllViews()
                items.forEach { item ->
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, Ui.dp(activity, 6), 0, Ui.dp(activity, 6))
                    }
                    val texts = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val status = if (item.found) {
                        if (item.version.isNotBlank()) item.version else "可用"
                    } else {
                        activity.getString(R.string.dev_no_runtime)
                    }
                    texts.addView(Ui.title(activity, item.label).apply { textSize = 14f })
                    texts.addView(
                        Ui.body(activity, status).apply {
                            textSize = 12f
                            if (!item.found) {
                                text = item.hint
                                maxLines = 3
                            }
                        }
                    )
                    if (item.found && item.path.isNotBlank() && !item.builtin) {
                        texts.addView(Ui.body(activity, item.path).apply { textSize = 11f; maxLines = 1 })
                    }
                    row.addView(texts)
                    if (!item.found) {
                        val register = Ui.outlinedButton(activity, activity.getString(R.string.dev_register_path)).apply {
                            textSize = 11.5f
                            minHeight = Ui.dp(activity, 32)
                            setPadding(Ui.dp(activity, 10), 0, Ui.dp(activity, 10), 0)
                            setOnClickListener { registerInterpreter(item.id, item.label) }
                        }
                        row.addView(register)
                    } else {
                        row.addView(TextView(activity).apply {
                            text = "✓"
                            textSize = 15f
                            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary))
                        })
                    }
                    runtimeContainer.addView(row)
                }
            }
        }
    }

    private fun registerInterpreter(id: String, label: String) {
        Dialogs.input(
            activity,
            label + " 解释器路径",
            "/data/data/com.termux/files/usr/bin/$id",
            com.tizaesi.landropserver.Prefs.interpreter(id) ?: ""
        ) { path ->
            executor.execute {
                com.tizaesi.landropserver.Prefs.setInterpreter(id, path.trim().ifEmpty { null })
                val items = Runtimes.probe(true)
                activity.runOnUiThread {
                    loadRuntimes(false)
                    val found = items.firstOrNull { it.id == id }?.found == true
                    Snackbar.make(
                        activity.window.decorView,
                        if (found) "已识别 $label" else "未找到可执行文件，请检查路径",
                        Snackbar.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    // -------------------------------------------------------------- 代码速测

    private fun runCode() {
        val lang = langs[langSpinner.selectedItemPosition.coerceIn(0, langs.lastIndex)].first
        val code = codeInput.text?.toString().orEmpty()
        if (code.isBlank()) {
            Snackbar.make(activity.window.decorView, "代码不能为空", Snackbar.LENGTH_SHORT).show()
            return
        }
        runButton.isEnabled = false
        showOutput(codeOutput, "执行中…")
        executor.execute {
            val result = try {
                CodeRunner.run(lang, code, "", 30_000)
            } catch (e: CodeRunner.UnsupportedEngine) {
                null
            } catch (e: Exception) {
                null
            }
            activity.runOnUiThread {
                runButton.isEnabled = true
                if (result == null) {
                    showOutput(codeOutput, "无法执行：缺少对应运行时。\n可在上方「运行环境」里安装或登记解释器路径。")
                    return@runOnUiThread
                }
                val builder = StringBuilder()
                if (result.stdout.isNotBlank()) builder.append(result.stdout)
                if (result.stderr.isNotBlank()) {
                    if (builder.isNotEmpty()) builder.append("\n")
                    builder.append("[stderr]\n").append(result.stderr)
                }
                if (builder.isEmpty()) builder.append("(无输出)")
                builder.append("\n— ${result.engine} · ${result.ms}ms · 退出码 ${result.code}")
                showOutput(codeOutput, builder.toString())
            }
        }
    }

    // -------------------------------------------------------------- 接口调试

    private fun sendRequest() {
        val method = methods[methodSpinner.selectedItemPosition.coerceIn(0, methods.lastIndex)]
        val url = urlInput.text?.toString()?.trim().orEmpty()
        if (url.isEmpty()) {
            Snackbar.make(activity.window.decorView, "请填写 URL", Snackbar.LENGTH_SHORT).show()
            return
        }
        val headers = HashMap<String, String>()
        headerInput.text?.toString()?.lineSequence()?.forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) headers[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
        }
        val body = bodyInput.text?.toString()?.takeIf { it.isNotBlank() }
        showOutput(responseView, "请求中…")
        executor.execute {
            val response = ApiTester.request(method, url, headers, body)
            activity.runOnUiThread {
                if (!response.ok) {
                    showOutput(responseView, response.error ?: "请求失败")
                    return@runOnUiThread
                }
                val builder = StringBuilder()
                builder.append("HTTP ${response.status} ${response.statusText}\n")
                builder.append("耗时 ${response.ms}ms · ${response.size} 字节\n")
                response.headers.entries.take(12).forEach { (k, v) ->
                    builder.append("$k: ${v.take(160)}\n")
                }
                builder.append("\n")
                val bodyText = response.body
                builder.append(prettyJson(bodyText).take(20_000))
                if (response.truncated) builder.append("\n…（已截断）")
                showOutput(responseView, builder.toString())
            }
        }
    }

    private fun prettyJson(text: String): String = try {
        org.json.JSONObject(text).toString(2)
    } catch (_: Exception) {
        try {
            org.json.JSONArray(text).toString(2)
        } catch (_: Exception) {
            text
        }
    }

    private fun showOutput(view: TextView, text: String) {
        view.visibility = View.VISIBLE
        view.text = text
    }

    // ---------------------------------------------------------------- 项目

    private fun loadProjects() {
        executor.execute {
            val list = try {
                Projects.list()
            } catch (e: Exception) {
                emptyList<Map<String, Any?>>()
            }
            activity.runOnUiThread {
                if (!::projectContainer.isInitialized) return@runOnUiThread
                projectContainer.removeAllViews()
                if (list.isEmpty()) {
                    projectContainer.addView(Ui.body(activity, "还没有项目。新建一个静态站点或 Node/Python 服务试试。"))
                    return@runOnUiThread
                }
                list.forEach { item ->
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(0, Ui.dp(activity, 8), 0, Ui.dp(activity, 8))
                    }
                    val name = item["name"]?.toString().orEmpty()
                    val kind = item["kind"]?.toString().orEmpty()
                    val running = item["running"] == true
                    val head = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    head.addView(Ui.title(activity, name).apply {
                        textSize = 14f
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    head.addView(Ui.body(activity, "$kind · ${item["files"]} 个文件").apply {
                        textSize = 11.5f
                    })
                    row.addView(head)
                    val actions = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, Ui.dp(activity, 4), 0, 0)
                    }
                    if (kind == "static" || kind == "api") {
                        actions.addView(smallButton("预览") {
                            openUrl(com.tizaesi.landropserver.ServerManager.publicUrl() + "/p/$name/")
                        })
                    } else {
                        actions.addView(smallButton(if (running) "停止" else "启动") {
                            toggleProject(name, running)
                        })
                    }
                    if (running) {
                        actions.addView(smallButton("打开") {
                            openUrl(item["url"]?.toString().orEmpty())
                        })
                    }
                    actions.addView(smallButton(activity.getString(R.string.action_delete)) {
                        Dialogs.confirm(activity, "删除项目", "将删除 $name 及其全部文件，无法恢复。") {
                            executor.execute {
                                try {
                                    Projects.delete(name)
                                } catch (_: Exception) {
                                }
                                activity.runOnUiThread { loadProjects() }
                            }
                        }
                    })
                    row.addView(actions)
                    projectContainer.addView(row)
                }
            }
        }
    }

    private fun smallButton(text: String, onClick: () -> Unit) =
        Ui.outlinedButton(activity, text).apply {
            textSize = 12f
            minHeight = Ui.dp(activity, 32)
            setPadding(Ui.dp(activity, 12), 0, Ui.dp(activity, 12), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = Ui.dp(activity, 8) }
            setOnClickListener { onClick() }
        }

    private fun toggleProject(name: String, running: Boolean) {
        executor.execute {
            val message: String = try {
                if (running) {
                    Projects.stop(name)
                    "已停止 $name"
                } else {
                    val result = Projects.start(name)
                    "已启动：" + result["url"].toString()
                }
            } catch (e: Exception) {
                e.message ?: "操作失败"
            }
            activity.runOnUiThread {
                Snackbar.make(activity.window.decorView, message, Snackbar.LENGTH_LONG).show()
                loadProjects()
            }
        }
    }

    private fun createProjectDialog() {
        val context = activity
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(context, 24), Ui.dp(context, 8), Ui.dp(context, 24), 0)
        }
        val nameInput = EditText(context).apply {
            hint = context.getString(R.string.dev_project_name)
            setSingleLine(true)
            textSize = 15f
        }
        layout.addView(nameInput)
        val kindSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, listOf("静态站点", "Node.js 服务", "Python 服务", "内置 JS 接口"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 8) }
        }
        layout.addView(kindSpinner)
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.dev_new_project))
            .setView(layout)
            .setPositiveButton(context.getString(R.string.action_create), null)
            .setNegativeButton(context.getString(R.string.action_cancel), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = nameInput.text?.toString()?.trim().orEmpty()
                val kind = when (kindSpinner.selectedItemPosition) {
                    1 -> "node"
                    2 -> "python"
                    3 -> "api"
                    else -> "static"
                }
                if (name.isEmpty()) {
                    nameInput.error = "请输入项目名"
                    return@setOnClickListener
                }
                executor.execute {
                    val error = try {
                        Projects.create(name, kind)
                        null
                    } catch (e: Exception) {
                        e.message
                    }
                    activity.runOnUiThread {
                        if (error == null) {
                            dialog.dismiss()
                            loadProjects()
                        } else {
                            Snackbar.make(activity.window.decorView, error, Snackbar.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    // ---------------------------------------------------------------- 站点

    private fun loadSites() {
        executor.execute {
            val sites = try {
                Sites.list()
            } catch (e: Exception) {
                emptyList<Map<String, Any?>>()
            }
            activity.runOnUiThread {
                if (!::siteContainer.isInitialized) return@runOnUiThread
                siteContainer.removeAllViews()
                if (sites.isEmpty()) {
                    siteContainer.addView(Ui.body(activity, activity.getString(R.string.dev_no_sites)))
                    return@runOnUiThread
                }
                sites.forEach { site ->
                    val name = site["name"]?.toString().orEmpty()
                    val ephemeral = site["ephemeral"] == true
                    val expiresAt = (site["expiresAt"] as? Number)?.toLong() ?: 0L
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(0, Ui.dp(activity, 8), 0, Ui.dp(activity, 8))
                    }
                    val head = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    head.addView(Ui.title(activity, name).apply {
                        textSize = 14f
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    val meta = if (ephemeral) {
                        val left = ((expiresAt - System.currentTimeMillis()) / 60000).coerceAtLeast(0)
                        activity.getString(R.string.dev_site_expires, "${left} 分钟")
                    } else {
                        activity.getString(R.string.dev_site_permanent)
                    }
                    head.addView(Ui.body(activity, meta).apply { textSize = 11.5f })
                    row.addView(head)
                    row.addView(Ui.body(activity, "${site["files"]} 个文件 · ${fmtBytes((site["bytes"] as? Number)?.toLong() ?: 0L)}").apply { textSize = 11f })

                    val actions = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, Ui.dp(activity, 4), 0, 0)
                    }
                    actions.addView(smallButton(activity.getString(R.string.dev_site_preview)) {
                        openUrl(com.tizaesi.landropserver.ServerManager.publicUrl() + "/s/" + urlEncode(name) + "/")
                    })
                    actions.addView(smallButton("编辑") { editSite(name) })
                    actions.addView(smallButton(activity.getString(R.string.action_delete)) {
                        Dialogs.confirm(activity, "删除站点", "将删除 $name 及其全部文件，无法恢复。") {
                            executor.execute {
                                try {
                                    Sites.delete(name)
                                } catch (_: Exception) {
                                }
                                activity.runOnUiThread { loadSites() }
                            }
                        }
                    })
                    row.addView(actions)
                    siteContainer.addView(row)
                }
            }
        }
    }

    private fun createSiteDialog() {
        val context = activity
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(context, 24), Ui.dp(context, 8), Ui.dp(context, 24), 0)
        }
        val nameInput = EditText(context).apply {
            hint = context.getString(R.string.dev_site_name)
            setSingleLine(true)
            textSize = 15f
        }
        layout.addView(nameInput)
        val templates = listOf("landing" to "单页介绍", "docs" to "文档站", "playground" to "Playground", "blank" to "空白页")
        val templateSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, templates.map { it.second })
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 8) }
        }
        layout.addView(templateSpinner)
        val ephemeralSwitch = MaterialSwitch(context).apply {
            text = context.getString(R.string.dev_site_ephemeral)
            isChecked = false
        }
        layout.addView(ephemeralSwitch, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, 8) })

        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.dev_new_site))
            .setView(layout)
            .setPositiveButton(context.getString(R.string.action_create), null)
            .setNegativeButton(context.getString(R.string.action_cancel), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = nameInput.text?.toString()?.trim().orEmpty()
                if (name.isEmpty()) {
                    nameInput.error = "请输入站点名"
                    return@setOnClickListener
                }
                val template = templates[templateSpinner.selectedItemPosition].first
                executor.execute {
                    val error = try {
                        Sites.create(name, template, ephemeralSwitch.isChecked)
                        null
                    } catch (e: Exception) {
                        e.message
                    }
                    activity.runOnUiThread {
                        if (error == null) {
                            dialog.dismiss()
                            loadSites()
                            Snackbar.make(
                                activity.window.decorView,
                                "已创建：/s/$name/", Snackbar.LENGTH_LONG
                            ).show()
                        } else {
                            Snackbar.make(activity.window.decorView, error, Snackbar.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    /** 选一个 zip 源码包，解压部署成站点。 */
    private fun uploadSite() {
        val activityRef = activity
        if (activityRef !is MainActivity) {
            Snackbar.make(activityRef.window.decorView, "当前页面不支持文件选择", Snackbar.LENGTH_SHORT).show()
            return
        }
        activityRef.pickZip { uri -> onZipPicked(activityRef, uri) }
    }

    private fun onZipPicked(owner: MainActivity, uri: android.net.Uri) {
        var display = "site.zip"
        try {
            owner.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) display = cursor.getString(index) ?: display
            }
        } catch (_: Exception) {
        }
        val defaultName = display.substringBeforeLast('.').ifBlank { "site" }

        val layout = LinearLayout(owner).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(owner, 24), Ui.dp(owner, 8), Ui.dp(owner, 24), 0)
        }
        val nameInput = EditText(owner).apply {
            hint = owner.getString(R.string.dev_site_name)
            setText(defaultName)
            setSingleLine(true)
            textSize = 15f
        }
        layout.addView(nameInput)
        val ephemeralSwitch = MaterialSwitch(owner).apply {
            text = owner.getString(R.string.dev_site_ephemeral)
            isChecked = true
        }
        layout.addView(ephemeralSwitch)

        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(owner)
            .setTitle(owner.getString(R.string.dev_upload_site))
            .setMessage(display)
            .setView(layout)
            .setPositiveButton("部署", null)
            .setNegativeButton(owner.getString(R.string.action_cancel), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = nameInput.text?.toString()?.trim().orEmpty()
                if (name.isEmpty()) {
                    nameInput.error = "请输入站点名"
                    return@setOnClickListener
                }
                dialog.dismiss()
                executor.execute {
                    val tmp = File(owner.cacheDir, "site-upload-${System.currentTimeMillis()}.zip")
                    val message = try {
                        owner.contentResolver.openInputStream(uri)?.use { input ->
                            tmp.outputStream().use { output -> input.copyTo(output, 128 * 1024) }
                        } ?: throw IllegalStateException("无法读取所选文件")
                        val result = Sites.deploy(tmp, name, ephemeralSwitch.isChecked)
                        "已部署：" + result["url"]
                    } catch (e: Exception) {
                        "部署失败：" + (e.message ?: e.javaClass.simpleName)
                    } finally {
                        tmp.delete()
                    }
                    activity.runOnUiThread {
                        Snackbar.make(activity.window.decorView, message, Snackbar.LENGTH_LONG).show()
                        loadSites()
                    }
                }
            }
        }
        dialog.show()
    }

    /** 直接编辑站点内的文本文件。 */
    private fun editSite(name: String) {
        executor.execute {
            val files = try {
                Sites.tree(name)
            } catch (e: Exception) {
                emptyList<Map<String, Any?>>()
            }
            activity.runOnUiThread {
                if (files.isEmpty()) {
                    Snackbar.make(activity.window.decorView, "站点内没有可编辑文件", Snackbar.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                Dialogs.choose(activity, "编辑 $name", files.map { it["path"].toString() }) { index ->
                    val path = files[index]["path"].toString()
                    executor.execute {
                        val content = try {
                            Sites.read(name, path)
                        } catch (e: Exception) {
                            null
                        }
                        activity.runOnUiThread {
                            if (content == null) {
                                Snackbar.make(activity.window.decorView, "读取失败", Snackbar.LENGTH_SHORT).show()
                                return@runOnUiThread
                            }
                            val editor = EditText(activity).apply {
                                setText(content)
                                textSize = 12.5f
                                typeface = android.graphics.Typeface.MONOSPACE
                                minLines = 12
                                maxLines = 20
                                gravity = Gravity.TOP
                                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                            }
                            val wrap = android.widget.ScrollView(activity).apply { addView(editor) }
                            com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                                .setTitle(path)
                                .setView(wrap)
                                .setPositiveButton(activity.getString(R.string.action_save)) { _, _ ->
                                    executor.execute {
                                        val error = try {
                                            Sites.save(name, path, editor.text.toString())
                                            null
                                        } catch (e: Exception) {
                                            e.message
                                        }
                                        activity.runOnUiThread {
                                            Snackbar.make(
                                                activity.window.decorView,
                                                error ?: "已保存",
                                                Snackbar.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                                .setNegativeButton(activity.getString(R.string.action_cancel), null)
                                .show()
                        }
                    }
                }
            }
        }
    }

    private fun fmtBytes(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> String.format("%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private fun urlEncode(text: String): String =
        java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    private fun openUrl(url: String) {
        if (url.isBlank()) return
        try {
            activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        } catch (_: Exception) {
            Snackbar.make(activity.window.decorView, R.string.open_failed, Snackbar.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
    }
}
