package io.feys.metronome

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

object UiHelper {
    fun dp(ctx: Context, value: Int): Int = (value * ctx.resources.displayMetrics.density).toInt()
    fun dpF(ctx: Context, value: Int): Float = value * ctx.resources.displayMetrics.density

    fun roundedBg(
        fillHex: String,
        radiusPx: Float,
        strokeHex: String? = null,
        strokePx: Int = 0
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(Color.parseColor(fillHex))
        if (strokeHex != null && strokePx > 0) {
            setStroke(strokePx, Color.parseColor(strokeHex))
        }
    }

    fun circleBg(
        fillColor: Int,
        strokeColor: Int? = null,
        strokePx: Int = 0
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fillColor)
        if (strokeColor != null && strokePx > 0) {
            setStroke(strokePx, strokeColor)
        }
    }

    fun renderBeatDots(
        ctx: Context,
        container: LinearLayout,
        state: MetronomeState,
        dotSizeDp: Int,
        gapDp: Int,
        onClickBeat: (Int) -> Unit
    ) {
        val count = state.beatsPerBar
        if (container.childCount != count) {
            container.removeAllViews()
            val sizePx = dp(ctx, dotSizeDp)
            val gapPx = dp(ctx, gapDp)
            for (i in 0 until count) {
                val tv = TextView(ctx).apply {
                    gravity = Gravity.CENTER
                    textSize = if (dotSizeDp >= 30) 12f else 10f
                    setTextColor(Color.parseColor("#DDE6E8EC"))
                    text = "${i + 1}"
                    layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                        if (i > 0) marginStart = gapPx
                    }
                    setOnClickListener { onClickBeat(i) }
                }
                container.addView(tv)
            }
        }

        val strokePx = dp(ctx, 2)
        for (i in 0 until count) {
            val tv = container.getChildAt(i) as? TextView ?: continue
            val level = state.beatLevels.getOrElse(i) { BeatLevel.NORMAL }
            val active = state.isPlaying && state.currentBeatIndex == i
            val mainHit = active && state.currentSubIndex == 0

            val (fill, stroke, textColor) = when {
                mainHit && level == BeatLevel.ACCENT -> Triple(
                    Color.parseColor("#FFF5A623"),
                    Color.parseColor("#FFFFD17A"),
                    Color.parseColor("#FF101318")
                )
                mainHit && level == BeatLevel.NORMAL -> Triple(
                    Color.parseColor("#FF3FB950"),
                    Color.parseColor("#FF7AE582"),
                    Color.parseColor("#FF101318")
                )
                active && level != BeatLevel.MUTE -> Triple(
                    Color.parseColor("#663FB950"),
                    Color.parseColor("#AA3FB950"),
                    Color.parseColor("#FFE6E8EC")
                )
                level == BeatLevel.ACCENT -> Triple(
                    Color.parseColor("#33F5A623"),
                    Color.parseColor("#AAF5A623"),
                    Color.parseColor("#FFF5A623")
                )
                level == BeatLevel.NORMAL -> Triple(
                    Color.parseColor("#18FFFFFF"),
                    Color.parseColor("#449AA3B2"),
                    Color.parseColor("#CCE6E8EC")
                )
                else -> Triple(
                    Color.parseColor("#0AFFFFFF"),
                    Color.parseColor("#229AA3B2"),
                    Color.parseColor("#559AA3B2")
                )
            }
            tv.background = circleBg(fill, stroke, strokePx)
            tv.setTextColor(textColor)
            tv.text = if (level == BeatLevel.MUTE) "×" else "${i + 1}"
            val targetScale = if (mainHit && level != BeatLevel.MUTE) 1.16f else 1.0f
            tv.scaleX = targetScale
            tv.scaleY = targetScale
        }
    }

    fun styleChip(ctx: Context, tv: TextView, selected: Boolean, accentHex: String = "#F5A623") {
        val r = dpF(ctx, 8)
        if (selected) {
            tv.background = roundedBg("#33${accentHex.removePrefix("#")}", r, "#99${accentHex.removePrefix("#")}", dp(ctx, 1))
            tv.setTextColor(Color.parseColor("#FFE6E8EC"))
        } else {
            tv.background = roundedBg("#14FFFFFF", r, "#1FFFFFFF", dp(ctx, 1))
            tv.setTextColor(Color.parseColor("#FF9AA3B2"))
        }
    }

    fun styleButton(ctx: Context, view: View, fillHex: String = "#1AFFFFFF", strokeHex: String = "#26FFFFFF", radiusDp: Int = 8) {
        view.background = roundedBg(fillHex, dpF(ctx, radiusDp), strokeHex, dp(ctx, 1))
    }
}
