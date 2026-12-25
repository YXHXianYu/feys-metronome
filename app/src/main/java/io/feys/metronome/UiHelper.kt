package io.feys.metronome

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

object UiHelper {
    fun dp(ctx: Context, value: Int): Int = (value * ctx.resources.displayMetrics.density).toInt()
    fun dpF(ctx: Context, value: Int): Float = value * ctx.resources.displayMetrics.density

    /** Flat rectangular background (0dp radius by default, zero gradients). */
    fun flatBox(
        fillHex: String,
        strokeHex: String? = null,
        strokePx: Int = 0
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 0f
        setColor(Color.parseColor(fillHex))
        if (strokeHex != null && strokePx > 0) {
            setStroke(strokePx, Color.parseColor(strokeHex))
        }
    }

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

    /** Tier 3 (Regular / Unselected — Cool Prussian Glass): #D1080F1D + 1px #47DFC384 + #C8D4E4 */
    fun styleTier3(ctx: Context, view: View) {
        view.background = flatBox("#D1080F1D", "#47DFC384", dp(ctx, 1).coerceAtLeast(1))
        if (view is TextView) view.setTextColor(Color.parseColor("#FFC8D4E4"))
    }

    /** Tier 2 (Selected / Active / Open Tray — Warm Charcoal Gold): #FF231F18 + 1px #FFDFC384 + #F5E4B8 */
    fun styleTier2(ctx: Context, view: View) {
        view.background = flatBox("#FF231F18", "#FFDFC384", dp(ctx, 1).coerceAtLeast(1))
        if (view is TextView) view.setTextColor(Color.parseColor("#FFF5E4B8"))
    }

    /** Tier 2 over Gold-Foil Band (TAP button): #E0231F18 + 1px #FFDFC384 + #F5E4B8 */
    fun styleTier2Band(ctx: Context, view: View) {
        view.background = flatBox("#E0231F18", "#FFDFC384", dp(ctx, 1).coerceAtLeast(1))
        if (view is TextView) view.setTextColor(Color.parseColor("#FFF5E4B8"))
    }

    fun styleButton(
        ctx: Context,
        view: View,
        fillHex: String = "#D1080F1D",
        strokeHex: String = "#47DFC384",
        @Suppress("UNUSED_PARAMETER") radiusDp: Int = 0
    ) {
        view.background = flatBox(fillHex, strokeHex, dp(ctx, 1).coerceAtLeast(1))
    }

    fun styleChip(ctx: Context, tv: TextView, selected: Boolean) {
        if (selected) styleTier2(ctx, tv) else styleTier3(ctx, tv)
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
        val effectiveSizeDp = if (count >= 6 && dotSizeDp >= 24) (dotSizeDp - 4) else dotSizeDp
        val effectiveGapDp = if (count >= 6 && gapDp >= 10) (gapDp - 4) else gapDp
        val expectedTag = "$count:$effectiveSizeDp:$effectiveGapDp"

        if (container.tag != expectedTag || container.childCount != count) {
            container.removeAllViews()
            container.tag = expectedTag
            val sizePx = dp(ctx, effectiveSizeDp)
            val gapPx = dp(ctx, effectiveGapDp)
            for (i in 0 until count) {
                val pip = DiamondPipView(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                        if (i > 0) marginStart = gapPx
                    }
                    setOnClickListener { onClickBeat(i) }
                }
                container.addView(pip)
            }
        }

        for (i in 0 until count) {
            val pip = container.getChildAt(i) as? DiamondPipView ?: continue
            val level = state.beatLevels.getOrElse(i) { BeatLevel.NORMAL }
            val active = state.currentBeatIndex == i
            val mainHit = active && state.currentSubIndex == 0
            val subHit = active && state.currentSubIndex > 0
            pip.bind(level, mainHit, subHit)
        }
    }
}
