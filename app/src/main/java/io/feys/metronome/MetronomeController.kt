package io.feys.metronome

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.roundToInt

/**
 * Single source of truth for metronome playback, timing, and presets.
 * Shared across MainActivity and MetronomeService (floating overlay).
 */
object MetronomeController {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<(MetronomeState) -> Unit>()

    @Volatile private var initialized = false
    private lateinit var appContext: Context
    private lateinit var store: MetronomeStore
    private lateinit var engine: MetronomeAudioEngine

    @Volatile
    private var state: MetronomeState = MetronomeState()

    private val tapTimestamps = ArrayDeque<Long>()

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) return
        appContext = context.applicationContext
        store = MetronomeStore(appContext)
        state = store.loadInitialState()
        engine = MetronomeAudioEngine(
            onStep = { beatIdx, subIdx, level ->
                mainHandler.post {
                    if (!state.isPlaying) return@post
                    updateState(persist = false) {
                        it.copy(
                            currentBeatIndex = beatIdx,
                            currentSubIndex = subIdx,
                            currentBeatLevel = level,
                            beatPulseSeq = it.beatPulseSeq + 1L
                        )
                    }
                }
            },
            onTimerTick = { remSec ->
                mainHandler.post {
                    if (!state.isPlaying) return@post
                    if (state.timerRemainingSec != remSec) {
                        updateState(persist = false) { it.copy(timerRemainingSec = remSec) }
                        MetronomeService.notifyStateChanged(appContext)
                    }
                }
            },
            onTimerFinished = {
                mainHandler.post {
                    updateState(persist = false) {
                        it.copy(
                            isPlaying = false,
                            currentBeatIndex = -1,
                            currentSubIndex = 0,
                            timerRemainingSec = it.timerDurationSec,
                            timerFinishedSeq = it.timerFinishedSeq + 1L
                        )
                    }
                    MetronomeService.notifyStateChanged(appContext)
                }
            }
        )
        syncEngineFromState(state)
        initialized = true
    }

    fun getStore(context: Context): MetronomeStore {
        ensureInitialized(context)
        return store
    }

    fun currentState(context: Context): MetronomeState {
        ensureInitialized(context)
        return state
    }

    fun addListener(context: Context, listener: (MetronomeState) -> Unit) {
        ensureInitialized(context)
        listeners.addIfAbsent(listener)
        listener(state)
    }

    fun removeListener(listener: (MetronomeState) -> Unit) {
        listeners.remove(listener)
    }

    fun togglePlay(context: Context) {
        ensureInitialized(context)
        if (state.isPlaying) stop(context) else start(context)
    }

    fun start(context: Context) {
        ensureInitialized(context)
        if (state.isPlaying) return
        val resetRem = if (state.timerDurationSec > 0 && state.timerRemainingSec <= 0) {
            engine.resetElapsed()
            state.timerDurationSec
        } else {
            state.timerRemainingSec
        }
        syncEngineFromState(state)
        updateState(persist = false) {
            it.copy(isPlaying = true, timerRemainingSec = resetRem)
        }
        MetronomeService.ensureRunning(appContext)
        engine.start()
        MetronomeService.notifyStateChanged(appContext)
    }

    fun stop(context: Context, resetTimer: Boolean = false) {
        ensureInitialized(context)
        engine.stop()
        if (resetTimer) {
            engine.resetElapsed()
        }
        updateState(persist = false) {
            it.copy(
                isPlaying = false,
                currentBeatIndex = -1,
                currentSubIndex = 0,
                timerRemainingSec = if (resetTimer) it.timerDurationSec else it.timerRemainingSec
            )
        }
        MetronomeService.notifyStateChanged(appContext)
    }

    fun resetTimer(context: Context) {
        ensureInitialized(context)
        engine.resetElapsed()
        updateState(persist = false) {
            it.copy(timerRemainingSec = it.timerDurationSec)
        }
        MetronomeService.notifyStateChanged(appContext)
    }

    fun setBpm(context: Context, bpm: Int) {
        ensureInitialized(context)
        val clamped = bpm.coerceIn(30, 300)
        if (clamped == state.bpm) return
        engine.bpm = clamped
        updateState(persist = true) { it.copy(bpm = clamped) }
        MetronomeService.notifyStateChanged(appContext)
    }

    fun adjustBpm(context: Context, delta: Int) {
        ensureInitialized(context)
        setBpm(context, state.bpm + delta)
    }

    fun tapTempo(context: Context): Int? {
        ensureInitialized(context)
        val now = SystemClock.elapsedRealtime()
        val last = tapTimestamps.lastOrNull()
        if (last != null && now - last > 2200L) {
            tapTimestamps.clear()
        }
        tapTimestamps.addLast(now)
        while (tapTimestamps.size > 6) {
            tapTimestamps.removeFirst()
        }
        if (tapTimestamps.size < 2) return null
        val spanMs = tapTimestamps.last() - tapTimestamps.first()
        val intervals = tapTimestamps.size - 1
        if (spanMs <= 0L) return null
        val avgMs = spanMs.toDouble() / intervals.toDouble()
        val detected = (60_000.0 / avgMs).roundToInt().coerceIn(30, 300)
        setBpm(context, detected)
        return detected
    }

    fun setMeter(context: Context, beatsPerBar: Int, beatUnit: Int) {
        ensureInitialized(context)
        val clampedBeats = beatsPerBar.coerceIn(1, 12)
        val levels = defaultBeatLevels(clampedBeats)
        engine.beatsPerBar = clampedBeats
        engine.beatLevels = levels
        updateState(persist = true) {
            it.copy(beatsPerBar = clampedBeats, beatUnit = beatUnit, beatLevels = levels)
        }
        MetronomeService.notifyStateChanged(appContext)
    }

    fun cycleMeter(context: Context) {
        ensureInitialized(context)
        val idx = COMMON_METERS.indexOfFirst { it.beats == state.beatsPerBar && it.unit == state.beatUnit }
        val next = COMMON_METERS[(idx + 1) % COMMON_METERS.size]
        setMeter(context, next.beats, next.unit)
    }

    fun cycleBeatLevel(context: Context, beatIndex: Int) {
        ensureInitialized(context)
        if (beatIndex !in state.beatLevels.indices) return
        val nextList = state.beatLevels.toMutableList()
        nextList[beatIndex] = nextList[beatIndex].next()
        engine.beatLevels = nextList
        updateState(persist = true) { it.copy(beatLevels = nextList) }
    }

    fun setSubdivision(context: Context, subdivision: Subdivision) {
        ensureInitialized(context)
        if (state.subdivision == subdivision) return
        engine.subdivision = subdivision
        updateState(persist = true) { it.copy(subdivision = subdivision) }
    }

    fun cycleSubdivision(context: Context) {
        ensureInitialized(context)
        setSubdivision(context, state.subdivision.next())
    }

    fun setSoundProfile(context: Context, profile: SoundProfile) {
        ensureInitialized(context)
        if (state.soundProfile == profile) return
        engine.soundProfile = profile
        updateState(persist = true) { it.copy(soundProfile = profile) }
    }

    fun setVolume(context: Context, volume: Float) {
        ensureInitialized(context)
        val clamped = volume.coerceIn(0f, 1f)
        engine.volume = clamped
        updateState(persist = true) { it.copy(volume = clamped) }
    }

    fun setTimerSeconds(context: Context, seconds: Int) {
        ensureInitialized(context)
        val clamped = seconds.coerceIn(0, 7200)
        engine.timerDurationSec = clamped
        engine.resetElapsed()
        updateState(persist = true) {
            it.copy(timerDurationSec = clamped, timerRemainingSec = clamped)
        }
        MetronomeService.notifyStateChanged(appContext)
    }

    fun cycleQuickTimer(context: Context) {
        ensureInitialized(context)
        val idx = QUICK_TIMER_SECONDS.indexOf(state.timerDurationSec)
        val next = QUICK_TIMER_SECONDS[(idx + 1) % QUICK_TIMER_SECONDS.size]
        setTimerSeconds(context, next)
    }

    fun applyPreset(context: Context, preset: MetronomePreset) {
        ensureInitialized(context)
        engine.bpm = preset.bpm
        engine.beatsPerBar = preset.beatsPerBar
        engine.beatLevels = preset.beatLevels
        engine.subdivision = preset.subdivision
        engine.timerDurationSec = preset.timerSeconds
        engine.resetElapsed()
        updateState(persist = true) {
            it.copy(
                bpm = preset.bpm,
                beatsPerBar = preset.beatsPerBar,
                beatUnit = preset.beatUnit,
                beatLevels = preset.beatLevels,
                subdivision = preset.subdivision,
                timerDurationSec = preset.timerSeconds,
                timerRemainingSec = preset.timerSeconds
            )
        }
        MetronomeService.notifyStateChanged(appContext)
    }

    fun saveCurrentAsPreset(context: Context, nameRaw: String): MetronomePreset? {
        ensureInitialized(context)
        val name = nameRaw.trim().ifEmpty { "${state.bpm} BPM" }
        val preset = MetronomePreset(
            id = UUID.randomUUID().toString(),
            name = name,
            bpm = state.bpm,
            beatsPerBar = state.beatsPerBar,
            beatUnit = state.beatUnit,
            subdivision = state.subdivision,
            timerSeconds = state.timerDurationSec,
            beatLevels = state.beatLevels
        )
        val nextPresets = listOf(preset) + state.presets
        store.savePresets(nextPresets)
        updateState(persist = false) { it.copy(presets = nextPresets) }
        return preset
    }

    fun deletePreset(context: Context, presetId: String) {
        ensureInitialized(context)
        val nextPresets = state.presets.filterNot { it.id == presetId }
        store.savePresets(nextPresets)
        updateState(persist = false) { it.copy(presets = nextPresets) }
    }

    private fun syncEngineFromState(s: MetronomeState) {
        engine.bpm = s.bpm
        engine.beatsPerBar = s.beatsPerBar
        engine.beatLevels = s.beatLevels
        engine.subdivision = s.subdivision
        engine.soundProfile = s.soundProfile
        engine.volume = s.volume
        engine.timerDurationSec = s.timerDurationSec
    }

    private fun updateState(persist: Boolean, transform: (MetronomeState) -> MetronomeState) {
        val next = transform(state)
        state = next
        if (persist) {
            store.saveMetronomeConfig(next)
        }
        val deliver = {
            for (l in listeners) {
                try {
                    l(next)
                } catch (_: Exception) {
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            deliver()
        } else {
            mainHandler.post(deliver)
        }
    }
}
