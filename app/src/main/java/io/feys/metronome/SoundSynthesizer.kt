package io.feys.metronome

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Generates crisp, zero-GC precomputed PCM float waveforms for woodblock clicks and finish chime.
 */
object SoundSynthesizer {
    const val SAMPLE_RATE = 48_000

    data class SoundBank(
        val accent: FloatArray,
        val normal: FloatArray,
        val sub: FloatArray
    )

    private val woodblockBank: SoundBank by lazy {
        SoundBank(
            accent = synthWoodblock(1380.0, 2240.0, 0.036, 0.98f),
            normal = synthWoodblock(960.0, 1560.0, 0.032, 0.78f),
            sub = synthWoodblock(1760.0, 2820.0, 0.020, 0.42f)
        )
    }

    val finishChime: FloatArray by lazy { synthFinishChime() }

    fun getBank(@Suppress("UNUSED_PARAMETER") profile: SoundProfile): SoundBank = woodblockBank

    private fun synthWoodblock(f1: Double, f2: Double, durSec: Double, gain: Float): FloatArray {
        val len = (SAMPLE_RATE * durSec).toInt()
        val out = FloatArray(len)
        val attackSamples = (SAMPLE_RATE * 0.0005).toInt().coerceAtLeast(1)
        for (i in 0 until len) {
            val t = i.toDouble() / SAMPLE_RATE
            val atk = if (i < attackSamples) i.toDouble() / attackSamples else 1.0
            val env1 = exp(-t * 115.0)
            val env2 = exp(-t * 210.0)
            val clickEnv = exp(-t * 950.0)
            val body = 0.72 * sin(2.0 * PI * f1 * t) * env1 +
                0.35 * sin(2.0 * PI * f2 * t) * env2 +
                0.28 * sin(2.0 * PI * (f2 * 1.48) * t) * clickEnv
            out[i] = (tanh(body * 1.45) * atk * gain).toFloat()
        }
        return out
    }

    /** Gentle two-note completion chime played cleanly when practice timer ends. */
    private fun synthFinishChime(): FloatArray {
        val durSec = 0.42
        val len = (SAMPLE_RATE * durSec).toInt()
        val out = FloatArray(len)
        val note2Start = (SAMPLE_RATE * 0.10).toInt()
        for (i in 0 until len) {
            val t1 = i.toDouble() / SAMPLE_RATE
            var sig = (0.55 * sin(2.0 * PI * 1046.50 * t1) + 0.18 * sin(2.0 * PI * 2093.0 * t1)) *
                exp(-t1 * 11.0) * (if (i < 120) i / 120.0 else 1.0)
            if (i >= note2Start) {
                val j = i - note2Start
                val t2 = j.toDouble() / SAMPLE_RATE
                val atk2 = if (j < 120) j / 120.0 else 1.0
                sig += (0.60 * sin(2.0 * PI * 1567.98 * t2) + 0.20 * sin(2.0 * PI * 3135.96 * t2)) *
                    exp(-t2 * 9.5) * atk2
            }
            out[i] = (tanh(sig * 1.1) * 0.82).toFloat()
        }
        return out
    }
}
