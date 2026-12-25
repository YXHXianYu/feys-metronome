package io.feys.metronome

import android.app.Activity
import android.os.Bundle

/**
 * Lightweight translucent dialog host so tapping the BPM number inside the non-focusable
 * floating overlay pops up a Silver Palace numeric dialog directly over the current app.
 */
class BpmInputActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MetronomeController.ensureInitialized(this)
        val curBpm = MetronomeController.currentState(this).bpm

        SilverPalaceDialogs.showNumberInputDialog(
            activity = this,
            titleCn = "输入速度",
            rangeLatin = "30 – 200 BPM",
            initialText = "$curBpm",
            hintText = "120",
            onConfirm = { v ->
                if (v != null) {
                    MetronomeController.setBpm(this, v)
                }
            },
            onDismissed = { finish() }
        )
    }
}
