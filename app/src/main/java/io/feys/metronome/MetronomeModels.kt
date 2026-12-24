package io.feys.metronome

enum class BeatLevel(val code: Int) {
    MUTE(0),
    NORMAL(1),
    ACCENT(2);

    fun next(): BeatLevel = when (this) {
        ACCENT -> NORMAL
        NORMAL -> MUTE
        MUTE -> ACCENT
    }

    companion object {
        fun fromCode(code: Int): BeatLevel = entries.firstOrNull { it.code == code } ?: NORMAL
    }
}

enum class Subdivision(val stepsPerBeat: Int, val label: String, val shortLabel: String) {
    QUARTER(1, "四分", "1/4"),
    EIGHTH(2, "八分", "1/8"),
    TRIPLET(3, "三连音", "1/3"),
    SIXTEENTH(4, "十六分", "1/16");

    fun next(): Subdivision {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromSteps(steps: Int): Subdivision = entries.firstOrNull { it.stepsPerBeat == steps } ?: QUARTER
    }
}

enum class SoundProfile(val id: String, val label: String, val shortLabel: String) {
    WOODBLOCK("woodblock", "木鱼 Wood", "木鱼"),
    DIGITAL("digital", "电子 Click", "电子"),
    MECHANICAL("mechanical", "机械节拍", "机械"),
    RIMSTICK("rimstick", "鼓棒 Stick", "鼓棒");

    companion object {
        fun fromId(id: String?): SoundProfile = entries.firstOrNull { it.id == id } ?: WOODBLOCK
    }
}

data class MeterOption(val beats: Int, val unit: Int) {
    val label: String get() = "$beats/$unit"
}

val COMMON_METERS = listOf(
    MeterOption(2, 4),
    MeterOption(3, 4),
    MeterOption(4, 4),
    MeterOption(5, 4),
    MeterOption(6, 8),
    MeterOption(7, 8)
)

val QUICK_TIMER_SECONDS = listOf(0, 60, 120, 180, 300, 600)

data class MetronomePreset(
    val id: String,
    val name: String,
    val bpm: Int,
    val beatsPerBar: Int,
    val beatUnit: Int,
    val subdivision: Subdivision,
    val timerSeconds: Int,
    val beatLevels: List<BeatLevel>
)

data class MetronomeState(
    val bpm: Int = 120,
    val beatsPerBar: Int = 4,
    val beatUnit: Int = 4,
    val beatLevels: List<BeatLevel> = defaultBeatLevels(4),
    val subdivision: Subdivision = Subdivision.QUARTER,
    val soundProfile: SoundProfile = SoundProfile.WOODBLOCK,
    val volume: Float = 0.85f,
    val timerDurationSec: Int = 0,
    val timerRemainingSec: Int = 0,
    val isPlaying: Boolean = false,
    val currentBeatIndex: Int = -1,
    val currentSubIndex: Int = 0,
    val currentBeatLevel: BeatLevel = BeatLevel.NORMAL,
    val beatPulseSeq: Long = 0L,
    val timerFinishedSeq: Long = 0L,
    val presets: List<MetronomePreset> = emptyList()
) {
    val meterLabel: String get() = "$beatsPerBar/$beatUnit"
}

fun defaultBeatLevels(beats: Int): List<BeatLevel> =
    List(beats.coerceIn(1, 12)) { idx -> if (idx == 0) BeatLevel.ACCENT else BeatLevel.NORMAL }

fun formatTimerShort(seconds: Int): String {
    if (seconds <= 0) return "∞"
    val m = seconds / 60
    val s = seconds % 60
    return if (s == 0 && m > 0) "${m}m" else String.format("%d:%02d", m, s)
}

fun formatCountdown(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val m = safe / 60
    val s = safe % 60
    return String.format("%02d:%02d", m, s)
}
