package io.feys.metronome

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText

/**
 * Lightweight translucent dialog host so tapping the BPM number inside the non-focusable
 * floating overlay pops up a numeric keyboard directly over the current app without leaving it.
 */
class BpmInputActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MetronomeController.ensureInitialized(this)
        val curBpm = MetronomeController.currentState(this).bpm

        val edit = EditText(this).apply {
            hint = "30 - 200"
            setText("$curBpm")
            setSelection(0, text.length)
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_DONE
            setTextColor(Color.parseColor("#FFE6E8EC"))
            setHintTextColor(Color.parseColor("#669AA3B2"))
            val p = UiHelper.dp(this@BpmInputActivity, 16)
            setPadding(p, p, p, p)
        }

        val applyAndClose = {
            val v = edit.text?.toString()?.trim()?.toIntOrNull()
            if (v != null) {
                MetronomeController.setBpm(this, v)
            }
            finish()
        }

        val dlg = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("输入 BPM (30 - 200)")
            .setView(edit)
            .setPositiveButton("确定") { _, _ -> applyAndClose() }
            .setNegativeButton("取消") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .create()

        edit.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                dlg.dismiss()
                applyAndClose()
                true
            } else {
                false
            }
        }

        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dlg.show()
        edit.requestFocus()
    }
}
