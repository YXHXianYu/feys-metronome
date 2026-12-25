package io.feys.metronome

import android.content.Context
import android.graphics.Typeface
import android.widget.TextView

object FontHelper {
    @Volatile private var cormorantMedium: Typeface? = null
    @Volatile private var cormorantSemiBold: Typeface? = null
    @Volatile private var zhiSongScreen: Typeface? = null
    @Volatile private var carianOrnament: Typeface? = null

    fun latinHero(ctx: Context): Typeface =
        cormorantMedium ?: synchronized(this) {
            cormorantMedium ?: loadAsset(ctx, "fonts/cormorant_medium.ttf").also { cormorantMedium = it }
        }

    fun latin(ctx: Context): Typeface =
        cormorantSemiBold ?: synchronized(this) {
            cormorantSemiBold ?: loadAsset(ctx, "fonts/cormorant_semibold.ttf").also { cormorantSemiBold = it }
        }

    fun cn(ctx: Context): Typeface =
        zhiSongScreen ?: synchronized(this) {
            zhiSongScreen ?: loadAsset(ctx, "fonts/lxgw_zhisong_screen.ttf").also { zhiSongScreen = it }
        }

    fun carian(ctx: Context): Typeface =
        carianOrnament ?: synchronized(this) {
            carianOrnament ?: loadAsset(ctx, "fonts/carian_ornament.ttf").also { carianOrnament = it }
        }

    fun applyLatinHero(tv: TextView) {
        tv.typeface = latinHero(tv.context)
        tv.fontFeatureSettings = "lnum, tnum"
    }

    fun applyLatin(tv: TextView) {
        tv.typeface = latin(tv.context)
        tv.fontFeatureSettings = "lnum, tnum"
    }

    fun applyCn(tv: TextView) {
        tv.typeface = cn(tv.context)
    }

    fun applyCarian(tv: TextView) {
        tv.typeface = carian(tv.context)
    }

    private fun loadAsset(ctx: Context, path: String): Typeface =
        try {
            Typeface.createFromAsset(ctx.applicationContext.assets, path)
        } catch (_: Exception) {
            Typeface.SERIF
        }
}
