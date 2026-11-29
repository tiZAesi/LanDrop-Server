package com.tizaesi.landropserver.ui

import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** 统一的对话框：输入、确认、单选。全部使用 Material 3 样式，避免各页面重复实现。 */
object Dialogs {

    fun input(
        activity: AppCompatActivity,
        title: String,
        hint: String = "",
        initial: String = "",
        numeric: Boolean = false,
        multiline: Boolean = false,
        description: String? = null,
        onSave: (String) -> Unit
    ) {
        val layout = FrameLayout(activity).apply {
            setPadding(Ui.dp(activity, 24), Ui.dp(activity, 8), Ui.dp(activity, 24), 0)
        }
        val edit = EditText(activity).apply {
            this.hint = hint
            setText(initial)
            textSize = 15f
            inputType = when {
                numeric -> InputType.TYPE_CLASS_NUMBER
                multiline -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                else -> InputType.TYPE_CLASS_TEXT
            }
            if (multiline) {
                minLines = 4
                setSingleLine(false)
            } else {
                setSingleLine(true)
            }
            typeface = android.graphics.Typeface.MONOSPACE
        }
        layout.addView(edit)
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setView(layout)
            .setPositiveButton(com.tizaesi.landropserver.R.string.action_save) { _, _ -> onSave(edit.text?.toString().orEmpty()) }
            .setNegativeButton(com.tizaesi.landropserver.R.string.action_cancel, null)
        if (description != null) builder.setMessage(description)
        builder.show()
    }

    fun confirm(
        activity: AppCompatActivity,
        title: String,
        message: String,
        positive: String = "确定",
        onOk: () -> Unit
    ) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(positive) { _, _ -> onOk() }
            .setNegativeButton(com.tizaesi.landropserver.R.string.action_cancel, null)
            .show()
    }

    fun choose(
        activity: AppCompatActivity,
        title: String,
        items: List<String>,
        onPick: (Int) -> Unit
    ) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setItems(items.toTypedArray()) { _, index -> onPick(index) }
            .setNegativeButton(com.tizaesi.landropserver.R.string.action_cancel, null)
            .show()
    }

    fun info(activity: AppCompatActivity, title: String, message: String) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(com.tizaesi.landropserver.R.string.action_close, null)
            .show()
    }
}
