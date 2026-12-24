package io.feys.metronome

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.roundToInt

/**
 * Single source of truth for metronome playback, timing, and TAP-to-start sync.
 * Shared across MainActivity and MetronomeService (floating overlay).
 */
object MetronomeController {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<(MetronomeState) -> Unit>()
    private val exitCallbacks = CopyOnWriteArrayList<() -> Unit>()

    @Volatile private var initialized = false
    private lateinit var appContext: Context
    private lateinit var store: MetronomeStore
    private lateinit var engine: MetronomeAudioEngine

    @Volatile
    private var state: MetronomeState = MetronomeState()

    private val tapTimestamps = ArrayDeque<Long>()
    private var tapSessionFromPaused = false
    private var tapTotalCount = 0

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
                    clearTapSession()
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

    fun addExitCallback(callback: () -> Unit) {
        exitCallbacks.addIfAbsent(callback)
    }

    fun removeExitCallback(callback: () -> Unit) {
        exitCallbacks.remove(callback)
    }

    fun notifyAppExit() {
        val runAll = {
            for (cb in exitCallbacks) {
                try {
                    cb()
                } catch (_: Exception) {
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runAll()
        } else {
            mainHandler.post(runAll)
        }
    }

    /** Stops playback cleanly during full app exit without poking MetronomeService. */
    fun stopForExit(context: Context) {
        ensureInitialized(context)
        clearTapSession()
        engine.stop()
        updateState(persist = false) {
            it.copy(
                isPlaying = false,
                currentBeatIndex = -1,
                currentSubIndex = 0
            )
        }
    }

    fun togglePlay(context: Context) {
        ensureInitialized(context)
        if (state.isPlaying) stop(context) else start(context)
    }

    fun start(context: Context, startBeatIndex: Int = 0, initialDelaySteps: Double = 0.0) {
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
        engine.start(startBeatIndex = startBeatIndex, initialDelaySteps = initialDelaySteps)
        MetronomeService.notifyStateChanged(appContext)
    }

    fun stop(context: Context, resetTimer: Boolean = false) {
        ensureInitialized(context)
        clearTapSession()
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
        val clamped = bpm.coerceIn(30, 200)
        if (clamped == state.bpm) return
        engine.bpm = clamped
        updateState(persist = true) { it.copy(bpm = clamped) }
        MetronomeService.notifyStateChanged(appContext)
    }

    fun adjustBpm(context: Context, delta: Int) {
        ensureInitialized(context)
        setBpm(context, state.bpm + delta)
    }

    fun setTapAutoPlay(context: Context, enabled: Boolean) {
        ensureInitialized(context)
        if (state.tapAutoPlay == enabled) return
        updateState(persist = true) { it.copy(tapAutoPlay = enabled) }
    }

    /**
     * TAP Tempo with optional auto-start & Beat-1 phase lock:
     * When paused and `tapAutoPlay == true`:
     * - Tap #1 marks Beat 1 (visual flash on Beat 1 dot).
     * - Tap #2 computes BPM and immediately starts looping in phase (Beat 2 -> Beat 3 -> Beat 4 -> Beat 1 Accent).
     * - Subsequent taps within 2.2s further refine BPM and keep phase locked to the user's taps.
     */
    fun tapTempo(context: Context): Int? {
        ensureInitialized(context)
        val now = SystemClock.elapsedRealtime()
        val last = tapTimestamps.lastOrNull()
        val timedOut = last == null || (now - last) > 2200L
        if (timedOut) {
            tapTimestamps.clear()
            tapTotalCount = 0
            tapSessionFromPaused = !state.isPlaying && state.tapAutoPlay
        }

        tapTimestamps.addLast(now)
        tapTotalCount++
        while (tapTimestamps.size > 6) {
            tapTimestamps.removeFirst()
        }

        if (tapTimestamps.size < 2) {
            // Tap #1 from paused with auto-play enabled: register visual Beat 1 cue
            if (tapSessionFromPaused && !state.isPlaying) {
                val lvl0 = state.beatLevels.getOrElse(0) { BeatLevel.ACCENT }
                updateState(persist = false) {
                    it.copy(
                        currentBeatIndex = 0,
                        currentSubIndex = 0,
                        currentBeatLevel = lvl0,
                        beatPulseSeq = it.beatPulseSeq + 1L
                    )
                }
            }
            return null
        }

        val spanMs = tapTimestamps.last() - tapTimestamps.first()
        val intervals = tapTimestamps.size - 1
        if (spanMs <= 0L) return null
        val avgMs = spanMs.toDouble() / intervals.toDouble()
        val detected = (60_000.0 / avgMs).roundToInt().coerceIn(30, 200)

        if (tapSessionFromPaused) {
            val tappedBeatIdx = (tapTotalCount - 1) % state.beatsPerBar
            if (!state.isPlaying) {
                // Tap #2: set BPM and start playback immediately on Beat 2 (tappedBeatIdx = 1)
                engine.bpm = detected
                updateState(persist = true) { it.copy(bpm = detected) }
                start(context, startBeatIndex = tappedBeatIdx, initialDelaySteps = 0.0)
            } else {
                // Tap #3+: refine BPM and smoothly lock phase to the tapped beat
                engine.resyncAfterTap(tappedBeatIdx, detected)
                updateState(persist = true) { it.copy(bpm = detected) }
                MetronomeService.notifyStateChanged(appContext)
            }
        } else {
            setBpm(context, detected)
        }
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

    private fun clearTapSession() {
        tapTimestamps.clear()
        tapTotalCount = 0
        tapSessionFromPaused = false
    }

    private fun syncEngineFromState(s: MetronomeState) {
        engine.bpm = s.bpm
        engine.beatsPerBar = s.beatsPerBar
        engine.beatLevels = s.beatLevels
        engine.subdivision = s.subdivision
        engine.soundProfile = SoundProfile.WOODBLOCK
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
