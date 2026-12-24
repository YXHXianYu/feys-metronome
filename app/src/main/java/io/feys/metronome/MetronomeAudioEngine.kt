package io.feys.metronome

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import kotlin.math.ceil
import kotlin.math.tanh

/**
 * Sample-accurate 48 kHz AudioTrack streaming metronome engine.
 * - Zero cumulative drift (fractional sample counter in Double).
 * - Does not request exclusive AudioFocus so it mixes seamlessly with music/video apps.
 * - Supports in-phase start & live phase re-alignment for TAP-to-start syncing.
 */
class MetronomeAudioEngine(
    private val onStep: (beatIndex: Int, subIndex: Int, level: BeatLevel) -> Unit,
    private val onTimerTick: (remainingSec: Int) -> Unit,
    private val onTimerFinished: () -> Unit
) {
    @Volatile var bpm: Int = 120
    @Volatile var beatsPerBar: Int = 4
    @Volatile var beatLevels: List<BeatLevel> = defaultBeatLevels(4)
    @Volatile var subdivision: Subdivision = Subdivision.QUARTER
    @Volatile var soundProfile: SoundProfile = SoundProfile.WOODBLOCK
    @Volatile var volume: Float = 0.85f
    @Volatile var timerDurationSec: Int = 0

    @Volatile private var running = false
    @Volatile private var elapsedSamples: Long = 0L

    // Live phase re-sync request (used when user continues tapping to refine BPM/phase)
    @Volatile private var pendingResyncBeat: Int = -1
    @Volatile private var pendingResyncBpm: Int = 0

    private var workerThread: Thread? = null

    private class ActiveVoice {
        var samples: FloatArray? = null
        var offset: Int = 0
        var gain: Float = 1f
    }

    fun isRunning(): Boolean = running

    fun resetElapsed() {
        elapsedSamples = 0L
    }

    /**
     * @param startBeatIndex Beat index to start on (0 = Beat 1; e.g. 1 when starting on Tap #2).
     * @param initialDelaySteps Number of subdivision steps to wait before first click (0 = click immediately).
     */
    fun start(startBeatIndex: Int = 0, initialDelaySteps: Double = 0.0) {
        if (running) return
        val targetSamples = timerDurationSec.toLong() * SoundSynthesizer.SAMPLE_RATE
        if (targetSamples > 0L && elapsedSamples >= targetSamples) {
            elapsedSamples = 0L
        }
        pendingResyncBeat = -1
        pendingResyncBpm = 0
        running = true
        val t = Thread(
            { runAudioLoop(startBeatIndex.coerceAtLeast(0), initialDelaySteps.coerceAtLeast(0.0)) },
            "FeysMetronomeAudio"
        )
        workerThread = t
        t.start()
    }

    /**
     * Smoothly snaps the running engine's phase so that the beat the user just tapped
     * (`justTappedBeatIndex`) aligns with "now", scheduling the next subdivision step cleanly.
     */
    fun resyncAfterTap(justTappedBeatIndex: Int, newBpm: Int) {
        bpm = newBpm.coerceIn(30, 200)
        pendingResyncBpm = bpm
        pendingResyncBeat = justTappedBeatIndex
    }

    fun stop() {
        running = false
        val t = workerThread
        workerThread = null
        if (t != null && t !== Thread.currentThread()) {
            try {
                t.join(350)
            } catch (_: InterruptedException) {
            }
        }
    }

    private fun createAudioTrack(): AudioTrack {
        val sampleRate = SoundSynthesizer.SAMPLE_RATE
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(CHUNK_FRAMES * 4)
        val bufferBytes = (minBuf * 2).coerceAtLeast(CHUNK_FRAMES * 4)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val builder = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= 26) {
            try {
                val track = builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build()
                if (track.state == AudioTrack.STATE_INITIALIZED) return track
                track.release()
            } catch (_: Exception) {
            }
            return AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_NONE)
                .build()
        }
        return builder.build()
    }

    private fun triggerVoice(voices: Array<ActiveVoice>, samples: FloatArray, gain: Float = 1f) {
        var slot = voices.firstOrNull { it.samples == null }
        if (slot == null) {
            slot = voices.maxByOrNull { it.offset } ?: voices[0]
        }
        slot.samples = samples
        slot.offset = 0
        slot.gain = gain
    }

    private fun runAudioLoop(startBeatIndex: Int, initialDelaySteps: Double) {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        } catch (_: Exception) {
        }

        val track = try {
            createAudioTrack()
        } catch (_: Exception) {
            running = false
            return
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            try {
                track.release()
            } catch (_: Exception) {
            }
            running = false
            return
        }

        val chunk = ShortArray(CHUNK_FRAMES)
        val voices = Array(8) { ActiveVoice() }
        val initBeats = beatsPerBar.coerceIn(1, 12)
        val initSteps = subdivision.stepsPerBeat
        var beatIdx = startBeatIndex % initBeats
        var subIdx = 0
        val initStepSamples = SoundSynthesizer.SAMPLE_RATE * 60.0 /
            (bpm.coerceIn(30, 200).toDouble() * initSteps.toDouble())
        var samplesUntilNextStep = initialDelaySteps * initStepSamples
        var lastReportedRemSec = -1
        var stoppingForChime = false
        var chimeSamplesLeft = 0
        var finishedByTimer = false

        try {
            track.play()
            while (running) {
                val curBpm = bpm.coerceIn(30, 200)
                val curBeats = beatsPerBar.coerceIn(1, 12)
                val curLevels = beatLevels
                val curSub = subdivision
                val curSteps = curSub.stepsPerBeat
                val bank = SoundSynthesizer.getBank(soundProfile)
                val curVol = volume.coerceIn(0f, 1f)
                val curTimerSec = timerDurationSec
                val targetSamples = curTimerSec.toLong() * SoundSynthesizer.SAMPLE_RATE

                // Apply any live TAP phase resync smoothly before rendering the next chunk
                val resyncBeat = pendingResyncBeat
                if (resyncBeat >= 0 && !stoppingForChime) {
                    pendingResyncBeat = -1
                    val syncedBpm = pendingResyncBpm.coerceIn(30, 200)
                    val tappedBeat = resyncBeat % curBeats
                    val stepSamples = SoundSynthesizer.SAMPLE_RATE * 60.0 /
                        (syncedBpm.toDouble() * curSteps.toDouble())
                    if (curSteps > 1) {
                        beatIdx = tappedBeat
                        subIdx = 1
                    } else {
                        beatIdx = (tappedBeat + 1) % curBeats
                        subIdx = 0
                    }
                    // Compensate slightly (~1 chunk) for AudioTrack output buffer latency
                    samplesUntilNextStep = (stepSamples - CHUNK_FRAMES).coerceAtLeast(1.0)
                }

                if (beatIdx >= curBeats) beatIdx = 0
                if (subIdx >= curSteps) subIdx = 0

                for (i in 0 until CHUNK_FRAMES) {
                    if (!stoppingForChime) {
                        if (samplesUntilNextStep <= 0.0) {
                            val reachedTimer = targetSamples > 0L && elapsedSamples >= targetSamples
                            val atBarBoundary = beatIdx == 0 && subIdx == 0
                            val overdueCap = targetSamples > 0L && elapsedSamples >= targetSamples + SoundSynthesizer.SAMPLE_RATE * 4L

                            if (reachedTimer && (atBarBoundary || overdueCap)) {
                                stoppingForChime = true
                                finishedByTimer = true
                                val chime = SoundSynthesizer.finishChime
                                triggerVoice(voices, chime, 1f)
                                chimeSamplesLeft = chime.size + CHUNK_FRAMES
                                onTimerTick(0)
                            } else {
                                val level = curLevels.getOrElse(beatIdx) { BeatLevel.NORMAL }
                                if (level != BeatLevel.MUTE) {
                                    if (subIdx == 0) {
                                        val wav = if (level == BeatLevel.ACCENT) bank.accent else bank.normal
                                        triggerVoice(voices, wav, 1f)
                                    } else {
                                        triggerVoice(voices, bank.sub, 1f)
                                    }
                                }
                                onStep(beatIdx, subIdx, level)

                                subIdx++
                                if (subIdx >= curSteps) {
                                    subIdx = 0
                                    beatIdx = (beatIdx + 1) % curBeats
                                }
                                val samplesPerStep = SoundSynthesizer.SAMPLE_RATE * 60.0 / (curBpm.toDouble() * curSteps.toDouble())
                                samplesUntilNextStep += samplesPerStep
                            }
                        }
                        samplesUntilNextStep -= 1.0

                        if (targetSamples > 0L) {
                            elapsedSamples++
                            val remSamples = (targetSamples - elapsedSamples).coerceAtLeast(0L)
                            val remSec = ceil(remSamples.toDouble() / SoundSynthesizer.SAMPLE_RATE).toInt()
                            if (remSec != lastReportedRemSec) {
                                lastReportedRemSec = remSec
                                onTimerTick(remSec)
                            }
                        } else {
                            lastReportedRemSec = -1
                        }
                    } else {
                        chimeSamplesLeft--
                    }

                    var mix = 0f
                    for (v in voices) {
                        val arr = v.samples ?: continue
                        val pos = v.offset
                        if (pos < arr.size) {
                            mix += arr[pos] * v.gain
                            v.offset = pos + 1
                        } else {
                            v.samples = null
                        }
                    }

                    val scaled = (tanh((mix * curVol).toDouble()) * 32767.0).toInt().coerceIn(-32768, 32767)
                    chunk[i] = scaled.toShort()
                }

                val written = track.write(chunk, 0, CHUNK_FRAMES)
                if (written < 0) break

                if (stoppingForChime && chimeSamplesLeft <= 0) {
                    running = false
                    break
                }
            }
        } catch (_: Exception) {
            running = false
        } finally {
            try {
                track.pause()
                track.flush()
                track.stop()
                track.release()
            } catch (_: Exception) {
            }
            if (finishedByTimer) {
                elapsedSamples = 0L
                onTimerFinished()
            }
        }
    }

    companion object {
        private const val CHUNK_FRAMES = 512
    }
}
