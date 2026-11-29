package com.tizaesi.landropserver.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.tizaesi.landropserver.R

/**
 * 轻量 UI 工具：所有页面都用代码构建，避免为每个屏幕维护一份 XML。
 * 尺寸、圆角、配色跟随 Material 3 主题（含动态取色）。
 */
object Ui {

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun screen(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setPadding(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 16))
    }

    fun card(context: Context, radiusDp: Int = 24): MaterialCardView = MaterialCardView(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(context, 12) }
        radius = dp(context, radiusDp).toFloat()
        cardElevation = 0f
        setCardBackgroundColor(
            MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerLow)
        )
    }

    fun cardBody(card: MaterialCardView): LinearLayout {
        val context = card.context
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 18), dp(context, 16), dp(context, 18), dp(context, 16))
        }
        card.addView(body)
        return body
    }

    fun title(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 16f
        setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
    }

    fun body(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 13f
        setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
        setLineSpacing(dp(context, 2).toFloat(), 1f)
    }

    fun mono(context: Context, text: String, sizeSp: Float = 12.5f): TextView = TextView(context).apply {
        this.text = text
        textSize = sizeSp
        typeface = android.graphics.Typeface.MONOSPACE
        setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
        setTextIsSelectable(true)
    }

    fun sectionTitle(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 13f
        letterSpacing = 0.02f
        setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary))
        setPadding(dp(context, 4), dp(context, 18), 0, dp(context, 2))
    }

    fun button(context: Context, text: String, iconRes: Int = 0): MaterialButton =
        MaterialButton(context).apply {
            this.text = text
            textSize = 14f
            if (iconRes != 0) {
                setIconResource(iconRes)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                iconPadding = dp(context, 8)
            }
            minHeight = dp(context, 44)
            cornerRadius = dp(context, 14)
        }

    fun tonalButton(context: Context, text: String, iconRes: Int = 0): MaterialButton =
        MaterialButton(context).apply {
            this.text = text
            textSize = 14f
            setBackgroundColor(
                MaterialColors.getColor(this, com.google.android.material.R.attr.colorSecondaryContainer)
            )
            setTextColor(
                MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSecondaryContainer)
            )
            if (iconRes != 0) {
                setIconResource(iconRes)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                iconPadding = dp(context, 8)
            }
            minHeight = dp(context, 44)
            cornerRadius = dp(context, 14)
        }

    fun outlinedButton(context: Context, text: String, iconRes: Int = 0): MaterialButton =
        MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            this.text = text
            textSize = 14f
            if (iconRes != 0) {
                setIconResource(iconRes)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                iconPadding = dp(context, 8)
            }
            minHeight = dp(context, 44)
            cornerRadius = dp(context, 14)
        }

    /** 一行「图标 + 标题 + 说明 + 箭头」。 */
    fun row(
        context: Context,
        iconRes: Int,
        titleText: String,
        subtitleText: String,
        onClick: (() -> Unit)? = null
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 4), dp(context, 12), dp(context, 4), dp(context, 12))
            if (onClick != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
        }
        row.addView(ImageView(context).apply {
            setImageResource(iconRes)
            imageTintList = ContextCompat.getColorStateList(context, R.color.md_primary)
            layoutParams = LinearLayout.LayoutParams(dp(context, 22), dp(context, 22))
        })
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(context, 14), 0, dp(context, 8), 0)
        }
        texts.addView(title(context, titleText).apply { textSize = 14.5f })
        if (subtitleText.isNotEmpty()) {
            texts.addView(body(context, subtitleText).apply {
                textSize = 12.5f
                maxLines = 3
                setPadding(0, dp(context, 2), 0, 0)
            })
        }
        row.addView(texts)
        if (onClick != null) {
            row.addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = ContextCompat.getColorStateList(context, R.color.md_on_surface_variant)
                layoutParams = LinearLayout.LayoutParams(dp(context, 18), dp(context, 18))
            })
        }
        return row
    }

    fun divider(context: Context): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 1
        )
        setBackgroundColor(
            MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant)
        )
        alpha = 0.5f
    }

    fun spacer(context: Context, heightDp: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(context, heightDp))
    }

    fun scrollable(context: Context, content: View): android.widget.ScrollView =
        android.widget.ScrollView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            isFillViewport = true
            clipToPadding = false
            addView(content)
        }
}
