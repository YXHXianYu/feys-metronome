package io.feys.metronome

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Shared flat Silver Palace numeric input dialogs (BPM & Custom Timer),
 * keeping MainActivity and translucent BpmInputActivity visually identical.
 */
object SilverPalaceDialogs {

    fun showNumberInputDialog(
        activity: Activity,
        titleCn: String,
        rangeLatin: String,
        initialText: String,
        hintText: String,
        onConfirm: (Int?) -> Unit,
        onDismissed: () -> Unit = {}
    ): Dialog {
        val dlg = Dialog(activity)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val dp16 = UiHelper.dp(activity, 16)
        val dp12 = UiHelper.dp(activity, 12)
        val dp10 = UiHelper.dp(activity, 10)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = UiHelper.flatBox("#F5091121", "#A6DFC384", UiHelper.dp(activity, 1).coerceAtLeast(1))
            setPadding(dp16, dp16, dp16, dp16)
            minimumWidth = UiHelper.dp(activity, 276)
        }

        // Header Row: Chinese title + Latin range hint
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(activity).apply {
            text = titleCn
            textSize = 14.5f
            letterSpacing = 0.08f
            setTextColor(Color.parseColor("#FFF3EFE5"))
            FontHelper.applyCn(this)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val rangeTv = TextView(activity).apply {
            text = rangeLatin
            textSize = 14f
            setTextColor(Color.parseColor("#BFDFC384"))
            FontHelper.applyLatin(this)
        }
        header.addView(titleTv)
        header.addView(rangeTv)
        root.addView(header)

        // Centered Flat Input Box
        val edit = EditText(activity).apply {
            hint = hintText
            setText(initialText)
            setSelection(0, text.length)
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_DONE
            gravity = Gravity.CENTER
            textSize = 28f
            setTextColor(Color.parseColor("#FFF3EFE5"))
            setHintTextColor(Color.parseColor("#55C8D4E4"))
            FontHelper.applyLatinHero(this)
            background = UiHelper.flatBox("#FF060C18", "#80DFC384", UiHelper.dp(activity, 1).coerceAtLeast(1))
            setPadding(dp12, dp10, dp12, dp10)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                UiHelper.dp(activity, 48)
            ).apply {
                topMargin = dp12
            }
        }
        root.addView(edit)

        // Bottom 2-Column Flat Action Row
        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                UiHelper.dp(activity, 38)
            ).apply {
                topMargin = dp12
            }
        }
        val cancelBtn = TextView(activity).apply {
            text = "取消"
            textSize = 14f
            gravity = Gravity.CENTER
            FontHelper.applyCn(this)
            UiHelper.styleTier3(activity, this)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                marginEnd = UiHelper.dp(activity, 8)
            }
        }
        val okBtn = TextView(activity).apply {
            text = "确定"
            textSize = 14f
            gravity = Gravity.CENTER
            FontHelper.applyCn(this)
            UiHelper.styleTier2(activity, this)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        actions.addView(cancelBtn)
        actions.addView(okBtn)
        root.addView(actions)

        var handled = false
        val submit = {
            if (!handled) {
                handled = true
                val v = edit.text?.toString()?.trim()?.toIntOrNull()
                dlg.dismiss()
                onConfirm(v)
                onDismissed()
            }
        }

        cancelBtn.setOnClickListener {
            if (!handled) {
                handled = true
                dlg.dismiss()
                onDismissed()
            }
        }
        okBtn.setOnClickListener { submit() }
        dlg.setOnCancelListener {
            if (!handled) {
                handled = true
                onDismissed()
            }
        }
        edit.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }

        dlg.setContentView(root)
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dlg.show()
        edit.requestFocus()
        return dlg
    }
}
