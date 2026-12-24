package io.feys.metronome

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Generates crisp, zero-GC precomputed PCM float waveforms for each timbre and beat role.
 */
object SoundSynthesizer {
    const val SAMPLE_RATE = 48_000

    data class SoundBank(
        val accent: FloatArray,
        val normal: FloatArray,
        val sub: FloatArray
    )

    private val banks: Map<SoundProfile, SoundBank> by lazy {
        mapOf(
            SoundProfile.WOODBLOCK to SoundBank(
                accent = synthWoodblock(1380.0, 2240.0, 0.036, 0.98f),
                normal = synthWoodblock(960.0, 1560.0, 0.032, 0.78f),
                sub = synthWoodblock(1760.0, 2820.0, 0.020, 0.42f)
            ),
            SoundProfile.DIGITAL to SoundBank(
                accent = synthDigital(1760.0, 0.028, 0.95f),
                normal = synthDigital(1174.66, 0.024, 0.75f),
                sub = synthDigital(880.0, 0.016, 0.38f)
            ),
            SoundProfile.MECHANICAL to SoundBank(
                accent = synthMechanical(2600.0, 520.0, 0.030, 0.98f),
                normal = synthMechanical(1950.0, 410.0, 0.026, 0.78f),
                sub = synthMechanical(3100.0, 720.0, 0.016, 0.40f)
            ),
            SoundProfile.RIMSTICK to SoundBank(
                accent = synthRimStick(1620.0, 3400.0, 0.026, 0.98f),
                normal = synthRimStick(1260.0, 2750.0, 0.022, 0.76f),
                sub = synthRimStick(2100.0, 4200.0, 0.014, 0.38f)
            )
        )
    }

    val finishChime: FloatArray by lazy { synthFinishChime() }

    fun getBank(profile: SoundProfile): SoundBank = banks[profile] ?: banks.getValue(SoundProfile.WOODBLOCK)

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

    private fun synthDigital(freq: Double, durSec: Double, gain: Float): FloatArray {
        val len = (SAMPLE_RATE * durSec).toInt()
        val out = FloatArray(len)
        val attackSamples = (SAMPLE_RATE * 0.0006).toInt().coerceAtLeast(1)
        for (i in 0 until len) {
            val t = i.toDouble() / SAMPLE_RATE
            val atk = if (i < attackSamples) i.toDouble() / attackSamples else 1.0
            val env = exp(-t * 145.0)
            val sig = (0.85 * sin(2.0 * PI * freq * t) + 0.25 * sin(2.0 * PI * freq * 2.0 * t)) * env
            out[i] = (tanh(sig * 1.3) * atk * gain).toFloat()
        }
        return out
    }

    private fun synthMechanical(fHigh: Double, fLow: Double, durSec: Double, gain: Float): FloatArray {
        val len = (SAMPLE_RATE * durSec).toInt()
        val out = FloatArray(len)
        var seed = 0x12345678L
        for (i in 0 until len) {
            val t = i.toDouble() / SAMPLE_RATE
            seed = (seed * 1103515245L + 12345L) and 0x7fffffffL
            val noise = (seed.toDouble() / 0x3fffffffL) - 1.0
            val trans = noise * exp(-t * 1400.0) * 0.55
            val ping = sin(2.0 * PI * fHigh * t) * exp(-t * 320.0) * 0.65
            val thump = sin(2.0 * PI * fLow * t) * exp(-t * 140.0) * 0.45
            val atk = if (i < 16) i / 16.0 else 1.0
            out[i] = (tanh((trans + ping + thump) * 1.55) * atk * gain).toFloat()
        }
        return out
    }

    private fun synthRimStick(f1: Double, f2: Double, durSec: Double, gain: Float): FloatArray {
        val len = (SAMPLE_RATE * durSec).toInt()
        val out = FloatArray(len)
        var seed = 0x9E3779B9L
        for (i in 0 until len) {
            val t = i.toDouble() / SAMPLE_RATE
            seed = (seed * 1664525L + 1013904223L) and 0x7fffffffL
            val noise = (seed.toDouble() / 0x3fffffffL) - 1.0
            val crack = noise * exp(-t * 1800.0) * 0.72
            val wood1 = sin(2.0 * PI * f1 * t) * exp(-t * 190.0) * 0.65
            val wood2 = sin(2.0 * PI * f2 * t) * exp(-t * 360.0) * 0.48
            val atk = if (i < 12) i / 12.0 else 1.0
            out[i] = (tanh((crack + wood1 + wood2) * 1.5) * atk * gain).toFloat()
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
