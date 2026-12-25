package io.feys.metronome

import android.annotation.SuppressLint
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class FloatingOverlayManager(
    private val context: Context,
    private val store: MetronomeStore,
    private val onCloseApp: () -> Unit
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var pillRoot: LinearLayout? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var pillLed: DiamondPipView? = null
    private var pillBpmText: TextView? = null
    private var pillTimerText: TextView? = null
    private var pillPlayBtn: TextView? = null

    private var cardRoot: View? = null
    private var cardParams: WindowManager.LayoutParams? = null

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
                cp.y = cp.y.coerceIn(dp(20), (sh - dp(180)).coerceAtLeast(dp(20)))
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
            v.setPadding(dp(3), dp(6), dp(2), dp(5))
        } else {
            v.setBackgroundResource(R.drawable.bg_edge_pill_left)
            v.setPadding(dp(2), dp(6), dp(3), dp(5))
        }
    }

    private fun createPill() {
        val pillW = dp(30)
        val pillH = dp(82)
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

        val led = DiamondPipView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(11), dp(11)).apply {
                bottomMargin = dp(3)
            }
            bind(BeatLevel.ACCENT, isMainHit = false, isSubHit = false)
        }
        val bpmTv = TextView(context).apply {
            text = "${lastState.bpm}"
            textSize = 11.5f
            includeFontPadding = false
            setTextColor(Color.parseColor("#FFF3EFE5"))
            gravity = Gravity.CENTER
            FontHelper.applyLatin(this)
        }
        val timerTv = TextView(context).apply {
            text = ""
            textSize = 8.5f
            includeFontPadding = false
            setTextColor(Color.parseColor("#FFDFC384"))
            gravity = Gravity.CENTER
            FontHelper.applyLatin(this)
            visibility = View.GONE
        }
        topZone.addView(led)
        topZone.addView(bpmTv)
        topZone.addView(timerTv)

        val divider = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(16), dp(1).coerceAtLeast(1)).apply {
                topMargin = dp(2)
                bottomMargin = dp(2)
            }
            setBackgroundColor(Color.parseColor("#59DFC384"))
        }

        val playTv = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(22)
            )
            gravity = Gravity.CENTER
            text = "▶"
            textSize = 9.5f
            setTextColor(Color.parseColor("#FFDFC384"))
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

    @SuppressLint("ClickableViewAccessibility")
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
                        pillContainer.alpha = 0.9f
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
                    pillContainer.alpha = if (lastState.isPlaying) 1f else 0.62f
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
        bpmTv.setTextColor(Color.parseColor(if (state.isPlaying) "#FFF3EFE5" else "#FFC8D4E4"))
        pillRoot?.alpha = if (state.isPlaying) 1f else 0.62f

        val timerTv = pillTimerText
        if (timerTv != null) {
            if (state.timerDurationSec > 0) {
                timerTv.visibility = View.VISIBLE
                timerTv.text = formatTimerShort(state.timerRemainingSec)
            } else {
                timerTv.visibility = View.GONE
            }
        }

        val playTv = pillPlayBtn
        if (playTv != null) {
            playTv.text = if (state.isPlaying) "❚❚" else "▶"
            playTv.setTextColor(
                Color.parseColor(if (state.isPlaying) "#FFF5E4B8" else "#FFDFC384")
            )
        }

        pillLed?.let { led ->
            val hasPulse = state.currentBeatIndex >= 0
            val lvl = if (hasPulse) state.currentBeatLevel else BeatLevel.ACCENT
            val mainHit = hasPulse && state.currentSubIndex == 0 && lvl != BeatLevel.MUTE
            val subHit = hasPulse && state.currentSubIndex > 0 && lvl != BeatLevel.MUTE
            led.bind(lvl, isMainHit = mainHit, isSubHit = subHit)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun expandCard() {
        if (expanded) return
        expanded = true
        pillRoot?.visibility = View.GONE

        val card = LayoutInflater.from(context).inflate(R.layout.overlay_metronome_card, null)
        val dragHeader = card.findViewById<TextView>(R.id.overlay_drag_header)
        val pinBtn = card.findViewById<ImageView>(R.id.btn_overlay_pin)
        val collapseBtn = card.findViewById<TextView>(R.id.btn_overlay_collapse)
        val closeBtn = card.findViewById<TextView>(R.id.btn_overlay_close)

        val btnM1 = card.findViewById<TextView>(R.id.btn_ov_m1)
        val btnP1 = card.findViewById<TextView>(R.id.btn_ov_p1)
        val txtBpm = card.findViewById<TextView>(R.id.txt_ov_bpm)
        val btnTap = card.findViewById<TextView>(R.id.btn_ov_tap)
        val btnTimer = card.findViewById<TextView>(R.id.btn_ov_timer)
        val btnPlay = card.findViewById<TextView>(R.id.btn_ov_play)
        val seekBpm = card.findViewById<FlatDiamondSeekBar>(R.id.seek_ov_bpm)

        // Apply Silver Palace typography
        FontHelper.applyLatin(dragHeader)
        FontHelper.applyLatinHero(txtBpm)
        listOf(btnM1, btnP1, btnTap, btnTimer).forEach { FontHelper.applyLatin(it) }
        FontHelper.applyCn(btnPlay)

        // Flat 3-tier styles
        listOf(btnM1, btnP1, btnTap, btnTimer).forEach { UiHelper.styleTier3(context, it) }
        UiHelper.styleTier2(context, btnPlay)

        collapseBtn.text = if (dockRight) "›" else "‹"
        updatePinStyle(pinBtn)
        closeBtn.setOnClickListener { onCloseApp() }

        btnM1.setOnClickListener { MetronomeController.adjustBpm(context, -1) }
        btnP1.setOnClickListener { MetronomeController.adjustBpm(context, 1) }
        txtBpm.setOnClickListener {
            context.startActivity(Intent(context, BpmInputActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            })
        }
        btnTap.setOnClickListener { MetronomeController.tapTempo(context) }
        btnPlay.setOnClickListener { MetronomeController.togglePlay(context) }
        btnTimer.setOnClickListener { MetronomeController.cycleQuickTimer(context) }
        btnTimer.setOnLongClickListener {
            MetronomeController.resetTimer(context)
            true
        }

        seekBpm.compact = true
        seekBpm.minValue = 30
        seekBpm.maxValue = 200
        seekBpm.onValueChanged = { v, fromUser ->
            if (fromUser && !suppressSeekSync) {
                MetronomeController.setBpm(context, v)
            }
        }

        pinBtn.setOnClickListener {
            pinned = !pinned
            store.setOverlayPinned(pinned)
            updatePinStyle(pinBtn)
        }
        collapseBtn.setOnClickListener { collapseCard(showPillAfter = true) }

        val curSh = screenH()
        val params = WindowManager.LayoutParams(
            dp(188),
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
                .coerceIn(dp(20), (curSh - dp(190)).coerceAtLeast(dp(24)))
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
                        params.y = (stripStartY + dy).coerceIn(dp(20), (shNow - dp(160)).coerceAtLeast(dp(24)))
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

    private fun updatePinStyle(pinBtn: ImageView) {
        if (pinned) {
            pinBtn.rotation = 45f
            pinBtn.setColorFilter(Color.parseColor("#FFDFC384"))
            pinBtn.alpha = 1f
        } else {
            pinBtn.rotation = 0f
            pinBtn.setColorFilter(Color.parseColor("#FFC8D4E4"))
            pinBtn.alpha = 0.5f
        }
    }

    private fun updateCardUi(state: MetronomeState) {
        val card = cardRoot ?: return
        val beatContainer = card.findViewById<LinearLayout>(R.id.overlay_beat_dots)
        UiHelper.renderBeatDots(context, beatContainer, state, dotSizeDp = 13, gapDp = 8) { idx ->
            MetronomeController.cycleBeatLevel(context, idx)
        }

        card.findViewById<TextView>(R.id.txt_ov_bpm).text = "${state.bpm}"

        val seekBpm = card.findViewById<FlatDiamondSeekBar>(R.id.seek_ov_bpm)
        suppressSeekSync = true
        seekBpm.setValue(state.bpm, notify = false)
        suppressSeekSync = false

        val btnPlay = card.findViewById<TextView>(R.id.btn_ov_play)
        if (state.isPlaying) {
            btnPlay.text = "❚❚ 停止"
            UiHelper.styleTier2(context, btnPlay)
        } else {
            btnPlay.text = "▶ 开始"
            UiHelper.styleTier2(context, btnPlay)
        }

        val btnTimer = card.findViewById<TextView>(R.id.btn_ov_timer)
        if (state.timerDurationSec > 0) {
            btnTimer.text = formatCountdown(state.timerRemainingSec)
            UiHelper.styleTier2(context, btnTimer)
        } else {
            btnTimer.text = "∞"
            UiHelper.styleTier3(context, btnTimer)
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
        if (showPillAfter) {
            pillRoot?.visibility = View.VISIBLE
            updatePillUi(lastState)
        }
    }
}
