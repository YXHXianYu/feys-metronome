package io.feys.metronome

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.abs

class FloatingOverlayManager(
    private val context: Context,
    private val store: MetronomeStore
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var pillRoot: LinearLayout? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var pillLed: View? = null
    private var pillBpmText: TextView? = null
    private var pillTimerText: TextView? = null
    private var pillPlayBtn: TextView? = null

    private var cardRoot: View? = null
    private var cardParams: WindowManager.LayoutParams? = null
    private val cardSubChips = mutableListOf<Pair<Subdivision, TextView>>()

    private var expanded = false
    private var dockRight = store.isOverlayDockRight()
    private var pinned = store.isOverlayPinned()
    private var lastState: MetronomeState = MetronomeController.currentState(context)
    private var suppressSeekSync = false

    fun isShowing(): Boolean = pillRoot != null || cardRoot != null

    fun show() {
        if (!Settings.canDrawOverlays(context)) return
        if (pillRoot == null) {
            createPill()
        }
        renderState(MetronomeController.currentState(context))
    }

    fun hide() {
        collapseCard(showPillAfter = false)
        pillRoot?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        pillRoot = null
        pillParams = null
        pillLed = null
        pillBpmText = null
        pillTimerText = null
        pillPlayBtn = null
    }

    fun onConfigurationChanged() {
        val sw = screenW()
        val sh = screenH()
        pillRoot?.let { pv ->
            pillParams?.let { pp ->
                val pillW = pp.width
                val pillH = pp.height
                pp.x = if (dockRight) (sw - pillW).coerceAtLeast(0) else 0
                pp.y = (sh * store.overlayYRatio()).toInt()
                    .coerceIn(dp(24), (sh - pillH - dp(24)).coerceAtLeast(dp(24)))
                try {
                    wm.updateViewLayout(pv, pp)
                } catch (_: Exception) {
                }
            }
        }
        cardRoot?.let { cv ->
            cardParams?.let { cp ->
                cp.x = dp(6)
                cp.y = cp.y.coerceIn(dp(20), (sh - dp(240)).coerceAtLeast(dp(20)))
                try {
                    wm.updateViewLayout(cv, cp)
                } catch (_: Exception) {
                }
            }
        }
    }

    fun renderState(state: MetronomeState) {
        lastState = state
        updatePillUi(state)
        updateCardUi(state)
    }

    private fun dp(v: Int): Int = UiHelper.dp(context, v)
    private fun screenW(): Int = context.resources.displayMetrics.widthPixels
    private fun screenH(): Int = context.resources.displayMetrics.heightPixels

    private fun applyPillSideStyle(v: View) {
        if (dockRight) {
            v.setBackgroundResource(R.drawable.bg_edge_pill)
            v.setPadding(dp(4), dp(6), dp(2), dp(5))
        } else {
            v.setBackgroundResource(R.drawable.bg_edge_pill_left)
            v.setPadding(dp(2), dp(6), dp(4), dp(5))
        }
    }

    private fun createPill() {
        val pillW = dp(38)
        val pillH = dp(96)
        val sw = screenW()
        val sh = screenH()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        applyPillSideStyle(root)

        val topZone = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val led = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                bottomMargin = dp(4)
            }
            background = UiHelper.circleBg(Color.parseColor("#559AA3B2"))
        }
        val bpmTv = TextView(context).apply {
            text = "${lastState.bpm}"
            textSize = 11f
            setTextColor(Color.parseColor("#FFE6E8EC"))
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
        }
        val timerTv = TextView(context).apply {
            text = ""
            textSize = 8.5f
            setTextColor(Color.parseColor("#FFF5A623"))
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        topZone.addView(led)
        topZone.addView(bpmTv)
        topZone.addView(timerTv)

        val divider = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(1)).apply {
                topMargin = dp(2)
                bottomMargin = dp(2)
            }
            setBackgroundColor(Color.parseColor("#26FFFFFF"))
        }

        val playTv = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(26)
            )
            gravity = Gravity.CENTER
            text = "▶"
            textSize = 11f
            setTextColor(Color.parseColor("#FF3FB950"))
        }

        root.addView(topZone)
        root.addView(divider)
        root.addView(playTv)

        if (Build.VERSION.SDK_INT >= 29) {
            root.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                if (view.width > 0 && view.height > 0) {
                    view.systemGestureExclusionRects = listOf(Rect(0, 0, view.width, view.height))
                }
            }
        }

        val savedY = (sh * store.overlayYRatio()).toInt()
            .coerceIn(dp(24), (sh - pillH - dp(24)).coerceAtLeast(dp(24)))
        val params = WindowManager.LayoutParams(
            pillW,
            pillH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.START or Gravity.TOP
            x = if (dockRight) (sw - pillW).coerceAtLeast(0) else 0
            y = savedY
        }

        attachPillDragAndTap(topZone, root, params) { expandCard() }
        attachPillDragAndTap(playTv, root, params) { MetronomeController.togglePlay(context) }

        pillRoot = root
        pillParams = params
        pillLed = led
        pillBpmText = bpmTv
        pillTimerText = timerTv
        pillPlayBtn = playTv
        wm.addView(root, params)
    }

    private fun attachPillDragAndTap(
        touchTarget: View,
        pillContainer: View,
        params: WindowManager.LayoutParams,
        onTap: () -> Unit
    ) {
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragged = false

        touchTarget.setOnTouchListener { _, ev ->
            val curSw = screenW()
            val curSh = screenH()
            val pillW = params.width
            val pillH = params.height
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startX = params.x
                    startY = params.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downRawX).toInt()
                    val dy = (ev.rawY - downRawY).toInt()
                    if (!dragged && (abs(dx) > dp(8) || abs(dy) > dp(8))) {
                        dragged = true
                        pillContainer.alpha = 0.78f
                    }
                    if (dragged) {
                        params.x = (startX + dx).coerceIn(0, (curSw - pillW).coerceAtLeast(0))
                        params.y = (startY + dy).coerceIn(dp(24), (curSh - pillH - dp(24)).coerceAtLeast(dp(24)))
                        try {
                            wm.updateViewLayout(pillContainer, params)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pillContainer.alpha = 1f
                    if (dragged) {
                        val centerX = params.x + pillW / 2
                        dockRight = centerX >= curSw / 2
                        params.x = if (dockRight) (curSw - pillW).coerceAtLeast(0) else 0
                        applyPillSideStyle(pillContainer)
                        try {
                            wm.updateViewLayout(pillContainer, params)
                        } catch (_: Exception) {
                        }
                        store.setOverlayDockRight(dockRight)
                        if (curSh > 0) {
                            store.setOverlayYRatio(params.y.toFloat() / curSh.toFloat())
                        }
                    } else if (ev.actionMasked == MotionEvent.ACTION_UP) {
                        onTap()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun updatePillUi(state: MetronomeState) {
        val bpmTv = pillBpmText ?: return
        bpmTv.text = "${state.bpm}"

        val timerTv = pillTimerText
        if (timerTv != null) {
            if (state.timerDurationSec > 0) {
                timerTv.visibility = View.VISIBLE
                val rem = if (state.isPlaying) state.timerRemainingSec else state.timerRemainingSec
                timerTv.text = formatTimerShort(rem)
            } else {
                timerTv.visibility = View.GONE
            }
        }

        val playTv = pillPlayBtn
        if (playTv != null) {
            playTv.text = if (state.isPlaying) "❚❚" else "▶"
            playTv.setTextColor(
                Color.parseColor(if (state.isPlaying) "#FFF5A623" else "#FF3FB950")
            )
        }

        val led = pillLed
        if (led != null) {
            val ledColor = when {
                !state.isPlaying -> Color.parseColor("#449AA3B2")
                state.currentBeatLevel == BeatLevel.MUTE -> Color.parseColor("#229AA3B2")
                state.currentSubIndex == 0 && state.currentBeatLevel == BeatLevel.ACCENT ->
                    Color.parseColor("#FFF5A623")
                state.currentSubIndex == 0 -> Color.parseColor("#FF3FB950")
                else -> Color.parseColor("#883FB950")
            }
            led.background = UiHelper.circleBg(ledColor)
        }
    }

    private fun expandCard() {
        if (expanded) return
        expanded = true
        pillRoot?.visibility = View.GONE

        val card = LayoutInflater.from(context).inflate(R.layout.overlay_metronome_card, null)
        val dragHeader = card.findViewById<TextView>(R.id.overlay_drag_header)
        val pinBtn = card.findViewById<TextView>(R.id.btn_overlay_pin)
        val collapseBtn = card.findViewById<TextView>(R.id.btn_overlay_collapse)

        collapseBtn.text = if (dockRight) "›" else "‹"
        updatePinStyle(pinBtn)

        val btnM5 = card.findViewById<TextView>(R.id.btn_ov_m5)
        val btnM1 = card.findViewById<TextView>(R.id.btn_ov_m1)
        val btnP1 = card.findViewById<TextView>(R.id.btn_ov_p1)
        val btnP5 = card.findViewById<TextView>(R.id.btn_ov_p5)
        val btnTap = card.findViewById<TextView>(R.id.btn_ov_tap)
        val btnTimer = card.findViewById<TextView>(R.id.btn_ov_timer)
        val btnPlay = card.findViewById<TextView>(R.id.btn_ov_play)
        val subRow = card.findViewById<LinearLayout>(R.id.row_ov_sub_chips)
        val seekBpm = card.findViewById<SeekBar>(R.id.seek_ov_bpm)
        val seekVol = card.findViewById<SeekBar>(R.id.seek_ov_volume)

        listOf(btnM5, btnM1, btnP1, btnP5, btnTimer).forEach {
            UiHelper.styleButton(context, it, "#16FFFFFF", "#22FFFFFF", 7)
        }
        UiHelper.styleButton(context, btnTap, "#26F5A623", "#66F5A623", 7)

        subRow.removeAllViews()
        cardSubChips.clear()
        for ((idx, sub) in Subdivision.entries.withIndex()) {
            val chip = TextView(context).apply {
                text = sub.label
                textSize = 11f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, dp(26), 1f).apply {
                    if (idx > 0) marginStart = dp(4)
                }
                setOnClickListener { MetronomeController.setSubdivision(context, sub) }
            }
            subRow.addView(chip)
            cardSubChips.add(sub to chip)
        }

        btnM5.setOnClickListener { MetronomeController.adjustBpm(context, -5) }
        btnM1.setOnClickListener { MetronomeController.adjustBpm(context, -1) }
        btnP1.setOnClickListener { MetronomeController.adjustBpm(context, 1) }
        btnP5.setOnClickListener { MetronomeController.adjustBpm(context, 5) }
        btnTap.setOnClickListener { MetronomeController.tapTempo(context) }
        btnPlay.setOnClickListener { MetronomeController.togglePlay(context) }
        btnTimer.setOnClickListener { MetronomeController.cycleQuickTimer(context) }
        btnTimer.setOnLongClickListener {
            MetronomeController.resetTimer(context)
            true
        }

        seekBpm.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && !suppressSeekSync) {
                    MetronomeController.setBpm(context, progress + 30)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        seekVol.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && !suppressSeekSync) {
                    MetronomeController.setVolume(context, progress / 100f)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        pinBtn.setOnClickListener {
            pinned = !pinned
            store.setOverlayPinned(pinned)
            updatePinStyle(pinBtn)
        }
        collapseBtn.setOnClickListener { collapseCard(showPillAfter = true) }

        val curSh = screenH()
        val params = WindowManager.LayoutParams(
            dp(256),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = (if (dockRight) Gravity.END else Gravity.START) or Gravity.TOP
            x = dp(6)
            y = (pillParams?.y ?: (curSh * store.overlayYRatio()).toInt())
                .coerceIn(dp(20), (curSh - dp(260)).coerceAtLeast(dp(24)))
        }

        // Drag header vertically to reposition; single tap opens MainActivity
        var stripDownY = 0f
        var stripStartY = 0
        var stripDragged = false
        dragHeader.setOnTouchListener { _, ev ->
            val shNow = screenH()
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stripDownY = ev.rawY
                    stripStartY = params.y
                    stripDragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (ev.rawY - stripDownY).toInt()
                    if (!stripDragged && abs(dy) > dp(8)) {
                        stripDragged = true
                    }
                    if (stripDragged) {
                        params.y = (stripStartY + dy).coerceIn(dp(20), (shNow - dp(180)).coerceAtLeast(dp(24)))
                        try {
                            wm.updateViewLayout(card, params)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (stripDragged) {
                        pillParams?.let { pp ->
                            pp.y = params.y.coerceIn(dp(24), (shNow - pp.height - dp(24)).coerceAtLeast(dp(24)))
                            pillRoot?.let { pv ->
                                try {
                                    wm.updateViewLayout(pv, pp)
                                } catch (_: Exception) {
                                }
                            }
                            if (shNow > 0) {
                                store.setOverlayYRatio(pp.y.toFloat() / shNow.toFloat())
                            }
                        }
                    } else {
                        if (!pinned) collapseCard(showPillAfter = true)
                        context.startActivity(Intent(context, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        })
                    }
                    true
                }
                else -> false
            }
        }

        card.setOnTouchListener { _, ev ->
            if (ev.action == MotionEvent.ACTION_OUTSIDE && !pinned) {
                collapseCard(showPillAfter = true)
                true
            } else {
                false
            }
        }

        cardRoot = card
        cardParams = params
        wm.addView(card, params)
        updateCardUi(lastState)
    }

    private fun updatePinStyle(pinBtn: TextView) {
        if (pinned) {
            pinBtn.background = UiHelper.roundedBg("#33F5A623", UiHelper.dpF(context, 6), "#88F5A623", dp(1))
            pinBtn.alpha = 1f
        } else {
            pinBtn.background = null
            pinBtn.alpha = 0.45f
        }
    }

    private fun updateCardUi(state: MetronomeState) {
        val card = cardRoot ?: return
        val beatContainer = card.findViewById<LinearLayout>(R.id.overlay_beat_dots)
        UiHelper.renderBeatDots(context, beatContainer, state, dotSizeDp = 24, gapDp = 6) { idx ->
            MetronomeController.cycleBeatLevel(context, idx)
        }

        card.findViewById<TextView>(R.id.txt_ov_bpm).text = "${state.bpm}"

        val seekBpm = card.findViewById<SeekBar>(R.id.seek_ov_bpm)
        val seekVol = card.findViewById<SeekBar>(R.id.seek_ov_volume)
        suppressSeekSync = true
        val bpmProg = (state.bpm - 30).coerceIn(0, 170)
        if (seekBpm.progress != bpmProg) seekBpm.progress = bpmProg
        val volProg = (state.volume * 100f).toInt().coerceIn(0, 100)
        if (seekVol.progress != volProg) seekVol.progress = volProg
        suppressSeekSync = false

        val btnPlay = card.findViewById<TextView>(R.id.btn_ov_play)
        if (state.isPlaying) {
            btnPlay.text = "❚❚ 暂停"
            UiHelper.styleButton(context, btnPlay, "#CCDA4A47", "#FFF25F5C", 8)
        } else {
            btnPlay.text = "▶ 播放"
            UiHelper.styleButton(context, btnPlay, "#CC2EA043", "#FF3FB950", 8)
        }

        val btnTimer = card.findViewById<TextView>(R.id.btn_ov_timer)
        if (state.timerDurationSec > 0) {
            btnTimer.text = "⏱ ${formatCountdown(state.timerRemainingSec)}"
            UiHelper.styleButton(context, btnTimer, "#28F5A623", "#77F5A623", 7)
        } else {
            btnTimer.text = "⏱ ∞"
            UiHelper.styleButton(context, btnTimer, "#16FFFFFF", "#22FFFFFF", 7)
        }

        for ((sub, chip) in cardSubChips) {
            UiHelper.styleChip(context, chip, sub == state.subdivision)
        }

        // Render compact presets row
        val presetsRow = card.findViewById<LinearLayout>(R.id.row_ov_presets)
        val presetTag = state.presets.joinToString("|") { "${it.id}:${it.bpm}:${it.timerSeconds}" }
        if (presetsRow.tag != presetTag) {
            presetsRow.tag = presetTag
            presetsRow.removeAllViews()
            for ((idx, preset) in state.presets.withIndex()) {
                val chip = TextView(context).apply {
                    text = "${preset.name} ${preset.bpm}"
                    textSize = 10.5f
                    setTextColor(Color.parseColor("#DDE6E8EC"))
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(2), dp(8), dp(2))
                    background = UiHelper.roundedBg("#18FFFFFF", UiHelper.dpF(context, 6), "#22FFFFFF", dp(1))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        dp(24)
                    ).apply {
                        if (idx > 0) marginStart = dp(5)
                    }
                    setOnClickListener { MetronomeController.applyPreset(context, preset) }
                }
                presetsRow.addView(chip)
            }
        }
    }

    private fun collapseCard(showPillAfter: Boolean) {
        if (!expanded) return
        expanded = false
        cardRoot?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        cardRoot = null
        cardParams = null
        cardSubChips.clear()
        if (showPillAfter) {
            pillRoot?.visibility = View.VISIBLE
            updatePillUi(lastState)
        }
    }
}
