package io.feys.metronome

import android.content.Context

class MetronomeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadInitialState(): MetronomeState {
        val bpm = prefs.getInt(KEY_BPM, 120).coerceIn(30, 200)
        val beats = prefs.getInt(KEY_BEATS, 4).coerceIn(1, 12)
        val unit = prefs.getInt(KEY_BEAT_UNIT, 4)
        val sub = Subdivision.fromSteps(prefs.getInt(KEY_SUBDIVISION, 1))
        val volume = prefs.getFloat(KEY_VOLUME, 0.85f).coerceIn(0f, 1f)
        val timerSec = prefs.getInt(KEY_TIMER_SEC, 0).coerceAtLeast(0)
        val tapAutoPlay = prefs.getBoolean(KEY_TAP_AUTO_PLAY, true)
        val levels = parseBeatLevels(prefs.getString(KEY_BEAT_LEVELS, null), beats)
        return MetronomeState(
            bpm = bpm,
            beatsPerBar = beats,
            beatUnit = unit,
            beatLevels = levels,
            subdivision = sub,
            soundProfile = SoundProfile.WOODBLOCK,
            volume = volume,
            timerDurationSec = timerSec,
            timerRemainingSec = timerSec,
            tapAutoPlay = tapAutoPlay
        )
    }

    fun saveMetronomeConfig(state: MetronomeState) {
        prefs.edit()
            .putInt(KEY_BPM, state.bpm)
            .putInt(KEY_BEATS, state.beatsPerBar)
            .putInt(KEY_BEAT_UNIT, state.beatUnit)
            .putInt(KEY_SUBDIVISION, state.subdivision.stepsPerBeat)
            .putFloat(KEY_VOLUME, state.volume)
            .putInt(KEY_TIMER_SEC, state.timerDurationSec)
            .putBoolean(KEY_TAP_AUTO_PLAY, state.tapAutoPlay)
            .putString(KEY_BEAT_LEVELS, state.beatLevels.joinToString(",") { it.code.toString() })
            .apply()
    }

    fun isOverlayEnabled(): Boolean = prefs.getBoolean(KEY_OVERLAY_ENABLED, false)
    fun setOverlayEnabled(v: Boolean) = prefs.edit().putBoolean(KEY_OVERLAY_ENABLED, v).apply()

    fun isOverlayDockRight(): Boolean = prefs.getBoolean(KEY_OVERLAY_DOCK_RIGHT, true)
    fun setOverlayDockRight(v: Boolean) = prefs.edit().putBoolean(KEY_OVERLAY_DOCK_RIGHT, v).apply()

    fun overlayYRatio(): Float = prefs.getFloat(KEY_OVERLAY_Y_RATIO, 0.34f).coerceIn(0.05f, 0.88f)
    fun setOverlayYRatio(v: Float) = prefs.edit().putFloat(KEY_OVERLAY_Y_RATIO, v.coerceIn(0.05f, 0.88f)).apply()

    fun isOverlayPinned(): Boolean = prefs.getBoolean(KEY_OVERLAY_PINNED, false)
    fun setOverlayPinned(v: Boolean) = prefs.edit().putBoolean(KEY_OVERLAY_PINNED, v).apply()

    fun isAutoUpdateEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_UPDATE, true)
    fun setAutoUpdateEnabled(v: Boolean) = prefs.edit().putBoolean(KEY_AUTO_UPDATE, v).apply()

    fun updateProxy(): String = prefs.getString(KEY_UPDATE_PROXY, "").orEmpty()
    fun setUpdateProxy(v: String) = prefs.edit().putString(KEY_UPDATE_PROXY, v.trim()).apply()

    private fun parseBeatLevels(raw: String?, beats: Int): List<BeatLevel> {
        if (raw.isNullOrBlank()) return defaultBeatLevels(beats)
        val parts = raw.split(',').mapNotNull { it.trim().toIntOrNull()?.let(BeatLevel::fromCode) }
        return if (parts.size == beats) parts else defaultBeatLevels(beats)
    }

    companion object {
        private const val PREFS_NAME = "feys_metronome_prefs"
        private const val KEY_BPM = "bpm"
        private const val KEY_BEATS = "beats"
        private const val KEY_BEAT_UNIT = "beat_unit"
        private const val KEY_BEAT_LEVELS = "beat_levels"
        private const val KEY_SUBDIVISION = "subdivision"
        private const val KEY_VOLUME = "volume"
        private const val KEY_TIMER_SEC = "timer_sec"
        private const val KEY_TAP_AUTO_PLAY = "tap_auto_play"
        private const val KEY_OVERLAY_ENABLED = "overlay_enabled"
        private const val KEY_OVERLAY_DOCK_RIGHT = "overlay_dock_right"
        private const val KEY_OVERLAY_Y_RATIO = "overlay_y_ratio"
        private const val KEY_OVERLAY_PINNED = "overlay_pinned"
        private const val KEY_AUTO_UPDATE = "auto_update"
        private const val KEY_UPDATE_PROXY = "update_proxy"
    }
}
