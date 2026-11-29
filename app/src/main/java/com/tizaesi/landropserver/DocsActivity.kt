package com.tizaesi.landropserver

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.MaterialColors
import com.tizaesi.landropserver.ui.Ui

/**
 * 内置使用文档：读 assets/docs/guide.md，用一个轻量 Markdown 渲染器显示。
 * 不引第三方库，保证离线、体积小。
 */
class DocsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val overlay = Accents.overlayFor(Prefs.accent)
        if (overlay != 0) {
            setTheme(R.style.Theme_LanDrop)
            theme.applyStyle(overlay, true)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface))
        }
        val toolbar = MaterialToolbar(this).apply {
            title = getString(R.string.docs_title)
            setTitleTextAppearance(this@DocsActivity, com.google.android.material.R.style.TextAppearance_Material3_TitleLarge)
            setNavigationIcon(R.drawable.ic_arrow_back)
            setNavigationOnClickListener { finish() }
            setBackgroundColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface))
        }
        root.addView(
            toolbar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56))
        )

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val text = TextView(this).apply {
            textSize = 14.5f
            setLineSpacing(Ui.dp(this@DocsActivity, 3).toFloat(), 1f)
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
            setPadding(Ui.dp(this@DocsActivity, 18), Ui.dp(this@DocsActivity, 10), Ui.dp(this@DocsActivity, 18), Ui.dp(this@DocsActivity, 32))
            setTextIsSelectable(true)
            gravity = Gravity.START
        }
        scroll.addView(text)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        text.text = render(loadGuide())
    }

    private fun loadGuide(): String = try {
        assets.open("docs/guide.md").bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (e: Exception) {
        getString(R.string.docs_missing)
    }

    /** 支持的语法：# / ## / ### 标题、- 列表、``` 代码块、**粗体**、`行内代码`。 */
    private fun render(markdown: String): CharSequence {
        val accent = MaterialColors.getColor(TextView(this), com.google.android.material.R.attr.colorPrimary)
        val codeBg = MaterialColors.getColor(
            TextView(this), com.google.android.material.R.attr.colorSurfaceContainerHighest
        )
        val builder = SpannableStringBuilder()
        var inCode = false
        for (rawLine in markdown.lines()) {
            val line = rawLine.trimEnd()
            if (line.startsWith("```")) {
                inCode = !inCode
                builder.append("\n")
                continue
            }
            if (inCode) {
                val start = builder.length
                builder.append("  ").append(line).append("\n")
                builder.setSpan(
                    TypefaceSpan("monospace"), start, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                builder.setSpan(
                    BackgroundColorSpan(codeBg), start, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                continue
            }
            when {
                line.startsWith("### ") -> appendHeading(builder, line.removePrefix("### "), 1.08f, accent)
                line.startsWith("## ") -> appendHeading(builder, line.removePrefix("## "), 1.22f, accent)
                line.startsWith("# ") -> appendHeading(builder, line.removePrefix("# "), 1.45f, accent)
                line.startsWith("- ") -> appendBullet(builder, line.removePrefix("- "))
                line.isBlank() -> builder.append("\n")
                else -> appendParagraph(builder, line)
            }
        }
        return builder
    }

    private fun appendHeading(out: SpannableStringBuilder, text: String, scale: Float, color: Int) {
        if (out.isNotEmpty()) out.append("\n")
        val start = out.length
        out.append(text).append("\n")
        out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        out.setSpan(RelativeSizeSpan(scale), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        out.setSpan(android.text.style.ForegroundColorSpan(color), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun appendBullet(out: SpannableStringBuilder, text: String) {
        val start = out.length
        out.append("· ").append(inline(text)).append("\n")
        out.setSpan(
            android.text.style.LeadingMarginSpan.Standard(Ui.dp(this, 8)),
            start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }

    private fun appendParagraph(out: SpannableStringBuilder, text: String) {
        out.append(inline(text)).append("\n")
    }

    /** 处理 **粗体** 与 `行内代码`。 */
    private fun inline(text: String): CharSequence {
        val builder = SpannableStringBuilder()
        var index = 0
        while (index < text.length) {
            val bold = text.indexOf("**", index)
            val code = text.indexOf('`', index)
            val next = listOf(bold, code).filter { it >= 0 }.minOrNull()
            if (next == null) {
                builder.append(text.substring(index))
                break
            }
            if (next > index) builder.append(text.substring(index, next))
            if (next == bold) {
                val end = text.indexOf("**", next + 2)
                if (end < 0) {
                    builder.append(text.substring(next))
                    break
                }
                val start = builder.length
                builder.append(text.substring(next + 2, end))
                builder.setSpan(StyleSpan(Typeface.BOLD), start, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                index = end + 2
            } else {
                val end = text.indexOf('`', next + 1)
                if (end < 0) {
                    builder.append(text.substring(next))
                    break
                }
                val start = builder.length
                builder.append(text.substring(next + 1, end))
                builder.setSpan(TypefaceSpan("monospace"), start, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                builder.setSpan(
                    android.text.style.ForegroundColorSpan(
                        ContextCompat.getColor(this, R.color.accent_teal)
                    ),
                    start, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                index = end + 1
            }
        }
        return builder
    }
}
