package io.feys.metronome

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class MetronomeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadInitialState(): MetronomeState {
        val bpm = prefs.getInt(KEY_BPM, 120).coerceIn(30, 300)
        val beats = prefs.getInt(KEY_BEATS, 4).coerceIn(1, 12)
        val unit = prefs.getInt(KEY_BEAT_UNIT, 4)
        val sub = Subdivision.fromSteps(prefs.getInt(KEY_SUBDIVISION, 1))
        val sound = SoundProfile.fromId(prefs.getString(KEY_SOUND, SoundProfile.WOODBLOCK.id))
        val volume = prefs.getFloat(KEY_VOLUME, 0.85f).coerceIn(0f, 1f)
        val timerSec = prefs.getInt(KEY_TIMER_SEC, 0).coerceAtLeast(0)
        val levels = parseBeatLevels(prefs.getString(KEY_BEAT_LEVELS, null), beats)
        val presets = loadPresets()
        return MetronomeState(
            bpm = bpm,
            beatsPerBar = beats,
            beatUnit = unit,
            beatLevels = levels,
            subdivision = sub,
            soundProfile = sound,
            volume = volume,
            timerDurationSec = timerSec,
            timerRemainingSec = timerSec,
            presets = presets
        )
    }

    fun saveMetronomeConfig(state: MetronomeState) {
        prefs.edit()
            .putInt(KEY_BPM, state.bpm)
            .putInt(KEY_BEATS, state.beatsPerBar)
            .putInt(KEY_BEAT_UNIT, state.beatUnit)
            .putInt(KEY_SUBDIVISION, state.subdivision.stepsPerBeat)
            .putString(KEY_SOUND, state.soundProfile.id)
            .putFloat(KEY_VOLUME, state.volume)
            .putInt(KEY_TIMER_SEC, state.timerDurationSec)
            .putString(KEY_BEAT_LEVELS, state.beatLevels.joinToString(",") { it.code.toString() })
            .apply()
    }

    fun loadPresets(): List<MetronomePreset> {
        val raw = prefs.getString(KEY_PRESETS, null)
        if (raw.isNullOrBlank()) {
            val defaults = defaultPresets()
            savePresets(defaults)
            return defaults
        }
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<MetronomePreset>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val beats = o.optInt("beats", 4).coerceIn(1, 12)
                list.add(
                    MetronomePreset(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        name = o.optString("name", "预设"),
                        bpm = o.optInt("bpm", 120).coerceIn(30, 300),
                        beatsPerBar = beats,
                        beatUnit = o.optInt("unit", 4),
                        subdivision = Subdivision.fromSteps(o.optInt("sub", 1)),
                        timerSeconds = o.optInt("timer", 0).coerceAtLeast(0),
                        beatLevels = parseBeatLevels(o.optString("levels", ""), beats)
                    )
                )
            }
            list
        } catch (_: Exception) {
            defaultPresets()
        }
    }

    fun savePresets(presets: List<MetronomePreset>) {
        val arr = JSONArray()
        for (p in presets) {
            val o = JSONObject()
            o.put("id", p.id)
            o.put("name", p.name)
            o.put("bpm", p.bpm)
            o.put("beats", p.beatsPerBar)
            o.put("unit", p.beatUnit)
            o.put("sub", p.subdivision.stepsPerBeat)
            o.put("timer", p.timerSeconds)
            o.put("levels", p.beatLevels.joinToString(",") { it.code.toString() })
            arr.put(o)
        }
        prefs.edit().putString(KEY_PRESETS, arr.toString()).apply()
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

    private fun defaultPresets(): List<MetronomePreset> = listOf(
        MetronomePreset("p_slow80", "慢歌稳拍", 80, 4, 4, Subdivision.EIGHTH, 180, defaultBeatLevels(4)),
        MetronomePreset("p_double95", "双跳练习", 95, 4, 4, Subdivision.SIXTEENTH, 180, defaultBeatLevels(4)),
        MetronomePreset("p_basic120", "基本功", 120, 4, 4, Subdivision.QUARTER, 180, defaultBeatLevels(4)),
        MetronomePreset("p_single140", "单击冲刺", 140, 4, 4, Subdivision.QUARTER, 120, defaultBeatLevels(4)),
        MetronomePreset("p_free100", "自由持续", 100, 4, 4, Subdivision.QUARTER, 0, defaultBeatLevels(4))
    )

    companion object {
        private const val PREFS_NAME = "feys_metronome_prefs"
        private const val KEY_BPM = "bpm"
        private const val KEY_BEATS = "beats"
        private const val KEY_BEAT_UNIT = "beat_unit"
        private const val KEY_BEAT_LEVELS = "beat_levels"
        private const val KEY_SUBDIVISION = "subdivision"
        private const val KEY_SOUND = "sound_profile"
        private const val KEY_VOLUME = "volume"
        private const val KEY_TIMER_SEC = "timer_sec"
        private const val KEY_PRESETS = "presets_json"
        private const val KEY_OVERLAY_ENABLED = "overlay_enabled"
        private const val KEY_OVERLAY_DOCK_RIGHT = "overlay_dock_right"
        private const val KEY_OVERLAY_Y_RATIO = "overlay_y_ratio"
        private const val KEY_OVERLAY_PINNED = "overlay_pinned"
        private const val KEY_AUTO_UPDATE = "auto_update"
        private const val KEY_UPDATE_PROXY = "update_proxy"
    }
}
