package io.feys.metronome

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/**
 * Multi-stop vertical legibility veil matching the A-1a starry-mist composition:
 * darkens upper Prussian sky cleanly while letting the bottom ~14% pearl mist breathe around the CTA.
 */
class StarryVeilView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastH = 0

    override fun onDraw(canvas: Canvas) {
        val h = height
        if (h <= 0 || width <= 0) return
        if (h != lastH) {
            lastH = h
            paint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(
                    Color.argb(88, 8, 13, 24),
                    Color.argb(56, 8, 13, 24),
                    Color.argb(108, 8, 13, 24),
                    Color.argb(20, 8, 13, 24),
                    Color.argb(0, 225, 232, 240)
                ),
                floatArrayOf(0f, 0.55f, 0.78f, 0.88f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), h.toFloat(), paint)
    }
}

/**
 * M3 Elevated Cathedral Arch pendulum view:
 * 1dp antique-gold arc, gliding 4-point star jewel, harmonic wake, and Beat-1 crisp gold strike ring.
 * Phase-locks directly to MetronomeController beat pulses and idles at 0% CPU when paused.
 */
class CathedralArchView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val halfAngDeg = 56.0
    private val dp = context.resources.displayMetrics.density

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.1f * dp
        color = Color.argb(122, 223, 195, 132)
    }
    private val wakePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.7f * dp
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(145, 240, 218, 162)
    }
    private val endStarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(175, 223, 195, 132)
    }
    private val jewelFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFF3EFE5")
    }
    private val jewelStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.9f * dp
        color = Color.parseColor("#FFDFC384")
    }
    private val strikeRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FFF5E1A8")
    }

    private val arcRect = RectF()
    private val starPath = Path()

    private var isPlaying = false
    private var bpm = 120
    private var lastPulseSeq = -1L
    private var anchorBeatCount = 0
    private var anchorTimeMs = 0L
    private var isDownbeatColor = false

    private var ringStartMs = 0L
    private var ringOnLeft = true
    private var animating = false

    private val frameRunnable = Runnable {
        if (!isPlaying && !isRingActive(SystemClock.uptimeMillis())) {
            animating = false
            invalidate()
            return@Runnable
        }
        invalidate()
        scheduleFrame()
    }

    fun updateFromState(state: MetronomeState) {
        val wasPlaying = isPlaying
        isPlaying = state.isPlaying
        bpm = state.bpm.coerceIn(30, 200)

        if (!isPlaying) {
            lastPulseSeq = state.beatPulseSeq
            isDownbeatColor = false
            if (wasPlaying) invalidate()
            return
        }

        val now = SystemClock.uptimeMillis()
        if (!wasPlaying) {
            anchorBeatCount = 0
            anchorTimeMs = now
        }

        if (state.beatPulseSeq != lastPulseSeq) {
            lastPulseSeq = state.beatPulseSeq
            if (state.currentSubIndex == 0 && state.currentBeatIndex >= 0) {
                anchorBeatCount = if (!wasPlaying) 0 else anchorBeatCount + 1
                anchorTimeMs = now
                val downbeat = state.currentBeatIndex == 0 && state.currentBeatLevel != BeatLevel.MUTE
                isDownbeatColor = downbeat
                if (downbeat) {
                    ringStartMs = now
                    ringOnLeft = (anchorBeatCount % 2 == 0)
                }
            }
        }

        if (!animating) {
            animating = true
            scheduleFrame()
        }
    }

    private fun scheduleFrame() {
        removeCallbacks(frameRunnable)
        postOnAnimation(frameRunnable)
    }

    private fun isRingActive(now: Long): Boolean =
        ringStartMs > 0L && (now - ringStartMs) < 460L

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(frameRunnable)
        animating = false
    }

    private fun polarX(cx: Float, r: Float, degFromTop: Double): Float {
        val rad = Math.toRadians(degFromTop - 90.0)
        return cx + (cos(rad) * r).toFloat()
    }

    private fun polarY(cy: Float, r: Float, degFromTop: Double): Float {
        val rad = Math.toRadians(degFromTop - 90.0)
        return cy + (sin(rad) * r).toFloat()
    }

    private fun buildFourPointStar(cx: Float, cy: Float, outerR: Float, innerR: Float) {
        starPath.reset()
        starPath.moveTo(cx, cy - outerR)
        starPath.lineTo(cx + innerR, cy - innerR)
        starPath.lineTo(cx + outerR, cy)
        starPath.lineTo(cx + innerR, cy + innerR)
        starPath.lineTo(cx, cy + outerR)
        starPath.lineTo(cx - innerR, cy + innerR)
        starPath.lineTo(cx - outerR, cy)
        starPath.lineTo(cx - innerR, cy - innerR)
        starPath.close()
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return

        val cx = width * 0.5f
        val crownY = 18f * dp
        val targetRise = 68f * dp
        val maxHalfSpan = (width * 0.5f - 18f * dp).coerceAtLeast(40f * dp)
        val halfRad = Math.toRadians(halfAngDeg)
        val r = min(
            targetRise / (1.0 - cos(halfRad)),
            maxHalfSpan / sin(halfRad)
        ).toFloat()
        val cy = crownY + r

        arcRect.set(cx - r, cy - r, cx + r, cy + r)

        // 1. Static 1px antique gold cathedral arch
        canvas.drawArc(arcRect, (-90.0 - halfAngDeg).toFloat(), (halfAngDeg * 2.0).toFloat(), false, arcPaint)

        // 2. Endpoint 4-point stars + apex pin
        val endLx = polarX(cx, r, -halfAngDeg)
        val endLy = polarY(cy, r, -halfAngDeg)
        val endRx = polarX(cx, r, halfAngDeg)
        val endRy = polarY(cy, r, halfAngDeg)

        buildFourPointStar(endLx, endLy, 3.6f * dp, 1.0f * dp)
        canvas.drawPath(starPath, endStarPaint)
        buildFourPointStar(endRx, endRy, 3.6f * dp, 1.0f * dp)
        canvas.drawPath(starPath, endStarPaint)
        canvas.drawCircle(cx, crownY, 1.6f * dp, endStarPaint)

        // 3. Beat-1 crisp expanding strike ring
        val now = SystemClock.uptimeMillis()
        if (isRingActive(now)) {
            val t = ((now - ringStartMs) / 460f).coerceIn(0f, 1f)
            val eased = 1f - (1f - t).pow(3)
            val ringR = (3f + 13f * eased) * dp
            strikeRingPaint.alpha = ((1f - eased) * 230f).toInt().coerceIn(0, 230)
            strikeRingPaint.strokeWidth = (1.5f - 1.1f * eased) * dp
            val rx = if (ringOnLeft) endLx else endRx
            val ry = if (ringOnLeft) endLy else endRy
            canvas.drawCircle(rx, ry, ringR, strikeRingPaint)
        }

        // 4. Gliding jewel + harmonic wake
        val jx: Float
        val jy: Float
        if (isPlaying) {
            val beatProgress = ((now - anchorTimeMs) * (bpm / 60_000.0)).coerceIn(0.0, 1.08)
            val phase = anchorBeatCount.toDouble() + beatProgress
            val u = -cos(PI * phase)
            val vel = sin(PI * phase)
            val deg = u * halfAngDeg
            jx = polarX(cx, r, deg)
            jy = polarY(cy, r, deg)

            val wakeSpan = abs(vel) * 16.0
            val lagDeg = (deg - sign(vel) * wakeSpan).coerceIn(-halfAngDeg, halfAngDeg)
            val startDeg = min(deg, lagDeg)
            val sweepDeg = abs(deg - lagDeg)
            if (sweepDeg > 0.6) {
                canvas.drawArc(arcRect, (-90.0 + startDeg).toFloat(), sweepDeg.toFloat(), false, wakePaint)
            }
        } else {
            jx = cx
            jy = crownY
        }

        jewelFillPaint.color = Color.parseColor(if (isDownbeatColor) "#FFF3D98B" else "#FFF3EFE5")
        buildFourPointStar(jx, jy, 8.2f * dp, 2.5f * dp)
        canvas.drawPath(starPath, jewelFillPaint)
        canvas.drawPath(starPath, jewelStrokePaint)
    }
}

/**
 * Geometric beat pip (4-point star for Accent, diamond for Normal, muted crossed diamond for Mute).
 */
class DiamondPipView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val dp = context.resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()

    private var level: BeatLevel = BeatLevel.NORMAL
    private var activeMain: Boolean = false
    private var activeSub: Boolean = false

    fun bind(beatLevel: BeatLevel, isMainHit: Boolean, isSubHit: Boolean) {
        if (level == beatLevel && activeMain == isMainHit && activeSub == isSubHit) return
        level = beatLevel
        activeMain = isMainHit
        activeSub = isSubHit
        val s = if (isMainHit && beatLevel != BeatLevel.MUTE) 1.18f else 1.0f
        scaleX = s
        scaleY = s
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = min(width, height) * 0.42f
        if (r <= 1f) return

        path.reset()
        when (level) {
            BeatLevel.ACCENT -> {
                val inner = r * 0.31f
                path.moveTo(cx, cy - r)
                path.lineTo(cx + inner, cy - inner)
                path.lineTo(cx + r, cy)
                path.lineTo(cx + inner, cy + inner)
                path.lineTo(cx, cy + r)
                path.lineTo(cx - inner, cy + inner)
                path.lineTo(cx - r, cy)
                path.lineTo(cx - inner, cy - inner)
                path.close()

                fillPaint.color = when {
                    activeMain -> Color.parseColor("#FFF2DFA8")
                    activeSub -> Color.parseColor("#99DFC384")
                    else -> Color.parseColor("#38DFC384")
                }
                strokePaint.color = Color.parseColor("#FFDFC384")
                strokePaint.strokeWidth = 1.2f * dp
                canvas.drawPath(path, fillPaint)
                canvas.drawPath(path, strokePaint)
            }
            BeatLevel.NORMAL -> {
                val dr = r * 0.80f
                path.moveTo(cx, cy - dr)
                path.lineTo(cx + dr, cy)
                path.lineTo(cx, cy + dr)
                path.lineTo(cx - dr, cy)
                path.close()

                fillPaint.color = when {
                    activeMain -> Color.parseColor("#FFF3EFE5")
                    activeSub -> Color.parseColor("#66F3EFE5")
                    else -> Color.TRANSPARENT
                }
                strokePaint.color = if (activeMain) Color.parseColor("#FFF3EFE5") else Color.parseColor("#66E2E8F0")
                strokePaint.strokeWidth = 1.15f * dp
                if (fillPaint.color != Color.TRANSPARENT) {
                    canvas.drawPath(path, fillPaint)
                }
                canvas.drawPath(path, strokePaint)
            }
            BeatLevel.MUTE -> {
                val dr = r * 0.68f
                path.moveTo(cx, cy - dr)
                path.lineTo(cx + dr, cy)
                path.lineTo(cx, cy + dr)
                path.lineTo(cx - dr, cy)
                path.close()

                strokePaint.color = Color.parseColor("#44C8D4E4")
                strokePaint.strokeWidth = 1.0f * dp
                canvas.drawPath(path, strokePaint)
                canvas.drawLine(cx - dr * 0.6f, cy - dr * 0.6f, cx + dr * 0.6f, cy + dr * 0.6f, strokePaint)
            }
        }
    }
}

/**
 * Zero-gradient flat Diamond-Eye slider (3.5dp track, solid antique gold fill, rotated diamond thumb).
 */
class FlatDiamondSeekBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val dp = context.resources.displayMetrics.density
    private val trackBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#E0080F1E")
    }
    private val trackBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * dp
        color = Color.parseColor("#73DFC384")
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFDFC384")
    }
    private val thumbFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FF0A1324")
    }
    private val thumbBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * dp
        color = Color.parseColor("#FFF3EFE5")
    }
    private val thumbPath = Path()

    var minValue: Int = 30
    var maxValue: Int = 200
    var compact: Boolean = false
    var value: Int = 120
        private set

    var onValueChanged: ((Int, Boolean) -> Unit)? = null

    fun setValue(newVal: Int, notify: Boolean = false) {
        val clamped = newVal.coerceIn(minValue, maxValue)
        if (clamped == value) return
        value = clamped
        invalidate()
        if (notify) onValueChanged?.invoke(value, false)
    }

    private fun thumbHalfDiag(): Float = (if (compact) 5.5f else 8.5f) * dp

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                updateFromTouchX(event.x)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                updateFromTouchX(event.x)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateFromTouchX(x: Float) {
        val pad = thumbHalfDiag() + 2f * dp
        val usable = (width - pad * 2f).coerceAtLeast(1f)
        val frac = ((x - pad) / usable).coerceIn(0f, 1f)
        val next = (minValue + frac * (maxValue - minValue)).roundToInt().coerceIn(minValue, maxValue)
        if (next != value) {
            value = next
            invalidate()
            onValueChanged?.invoke(value, true)
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        val pad = thumbHalfDiag() + 2f * dp
        val left = pad
        val right = width - pad
        val cy = height * 0.5f
        val halfH = (if (compact) 1.5f else 1.9f) * dp
        val frac = ((value - minValue).toFloat() / (maxValue - minValue).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        val thumbX = left + (right - left) * frac

        canvas.drawRect(left, cy - halfH, right, cy + halfH, trackBgPaint)
        if (thumbX > left) {
            canvas.drawRect(left, cy - halfH, thumbX, cy + halfH, fillPaint)
        }
        canvas.drawRect(left, cy - halfH, right, cy + halfH, trackBorderPaint)

        val d = thumbHalfDiag()
        thumbPath.reset()
        thumbPath.moveTo(thumbX, cy - d)
        thumbPath.lineTo(thumbX + d, cy)
        thumbPath.lineTo(thumbX, cy + d)
        thumbPath.lineTo(thumbX - d, cy)
        thumbPath.close()
        canvas.drawPath(thumbPath, thumbFillPaint)
        canvas.drawPath(thumbPath, thumbBorderPaint)
    }
}

/**
 * Tier-1 Pointed-Ear Obsidian Plaque CTA button:
 * Hexagonal chamfered ears, crisp 1px antique gold frame, twin gold diamonds, Play/Pause glyph + ZhiSong Screen text.
 */
class PlaqueCtaView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val dp = context.resources.displayMetrics.density

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * dp
        color = Color.parseColor("#FFDFC384")
    }
    private val diamondPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFDFC384")
    }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16.5f, context.resources.displayMetrics)
        typeface = FontHelper.cn(context)
        letterSpacing = 0.28f
    }

    private val plaquePath = Path()
    private val iconPath = Path()
    private val diamondPath = Path()

    var playing: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val inset = 1f * dp
        val ear = 16f * dp
        val cy = h * 0.5f

        plaquePath.reset()
        plaquePath.moveTo(ear, inset)
        plaquePath.lineTo(w - ear, inset)
        plaquePath.lineTo(w - inset, cy)
        plaquePath.lineTo(w - ear, h - inset)
        plaquePath.lineTo(ear, h - inset)
        plaquePath.lineTo(inset, cy)
        plaquePath.close()

        fillPaint.color = Color.parseColor(if (playing) "#FF231F18" else "#FF080E1B")
        val contentColor = Color.parseColor(if (playing) "#FFF5E4B8" else "#FFF3EFE5")
        glyphPaint.color = contentColor
        textPaint.color = contentColor

        canvas.drawPath(plaquePath, fillPaint)
        canvas.drawPath(plaquePath, borderPaint)

        // Left & right antique gold diamonds
        val dOff = 26f * dp
        val dR = 3.2f * dp
        drawDiamond(canvas, dOff, cy, dR)
        drawDiamond(canvas, w - dOff, cy, dR)

        // Centered icon + text
        val label = if (playing) "停 止" else "开 始"
        val txtW = textPaint.measureText(label)
        val iconW = 10f * dp
        val gap = 10f * dp
        val totalW = iconW + gap + txtW
        val startX = (w - totalW) * 0.5f

        if (playing) {
            val barW = 3f * dp
            val barH = 10f * dp
            canvas.drawRect(startX, cy - barH * 0.5f, startX + barW, cy + barH * 0.5f, glyphPaint)
            canvas.drawRect(startX + iconW - barW, cy - barH * 0.5f, startX + iconW, cy + barH * 0.5f, glyphPaint)
        } else {
            val triH = 5.5f * dp
            iconPath.reset()
            iconPath.moveTo(startX, cy - triH)
            iconPath.lineTo(startX + iconW, cy)
            iconPath.lineTo(startX, cy + triH)
            iconPath.close()
            canvas.drawPath(iconPath, glyphPaint)
        }

        val fm = textPaint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(label, startX + iconW + gap, baseline, textPaint)
    }

    private fun drawDiamond(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        diamondPath.reset()
        diamondPath.moveTo(cx, cy - r)
        diamondPath.lineTo(cx + r, cy)
        diamondPath.lineTo(cx, cy + r)
        diamondPath.lineTo(cx - r, cy)
        diamondPath.close()
        canvas.drawPath(diamondPath, diamondPaint)
    }
}
