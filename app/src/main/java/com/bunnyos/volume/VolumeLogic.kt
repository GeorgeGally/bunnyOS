package com.bunnyos.volume

import kotlin.math.ceil
import kotlin.math.roundToInt

/** Pure volume rules: five chunky steps, never above [CAP] of what the speaker can do. */
object VolumeLogic {
    const val STEPS = 5
    const val MIN_LEVEL = 1
    const val DEFAULT_LEVEL = 4
    /** Below this share of the cap the Friend is too quiet to follow. */
    const val VOICE_FLOOR = 0.6f
    /** The loudest a child can set, as a share of the device's own maximum. */
    const val CAP = 0.8f

    /** An alarm is never quieter than this share of the device's maximum. */
    const val ALARM_FLOOR = 0.6f

    fun clamp(level: Int) = level.coerceIn(MIN_LEVEL, STEPS)

    /** The loudest stream index allowed on a stream whose maximum is [max]; always at least 1. */
    fun capIndex(max: Int) = (max * CAP).toInt().coerceAtLeast(1).coerceAtMost(max.coerceAtLeast(1))

    /** The stream index for [level]: the five steps are spread evenly up to the cap. */
    fun indexFor(level: Int, max: Int): Int {
        val cap = capIndex(max)
        return (clamp(level).toFloat() / STEPS * cap).roundToInt().coerceIn(1, cap)
    }

    /** The alarm's index for [level]: it follows the one volume, but never drops too low to wake anyone. */
    fun alarmIndexFor(level: Int, max: Int): Int =
        maxOf(ceil(max * ALARM_FLOOR).toInt(), (clamp(level) * max / STEPS.toFloat()).roundToInt()).coerceIn(1, max.coerceAtLeast(1))

    /** The step that best matches a stream [index], so a volume set elsewhere still shows true. */
    fun levelFor(index: Int, max: Int): Int {
        val cap = capIndex(max)
        return clamp((index.coerceIn(0, cap).toFloat() / cap * STEPS).roundToInt())
    }

    /** The step for a watch that never had one chosen: the default, or the current volume when that is louder. */
    fun firstLevel(index: Int, max: Int) = maxOf(DEFAULT_LEVEL, levelFor(index, max))

    /** The index to raise a quiet stream to before the Friend speaks at [level], or null to leave it alone. Never lowers. */
    fun raiseTo(index: Int, level: Int, max: Int): Int? =
        indexFor(level, max).takeIf { index < capIndex(max) * VOICE_FLOOR && it > index }

    /** True when the stream is louder than a child may have it. */
    fun overCap(index: Int, max: Int) = index > capIndex(max)

    /** How long the crown keeps owning volume after a sound ends or the volume changed, so a turn does not jump pages. */
    const val HOLD_MS = 2500L

    /**
     * True when a turn of the crown changes the volume instead of the page: only for a short sound (a Friend reply, a
     * walkie message) or just after a change. A song can play for an hour, so while one goes the crown stays the page's.
     */
    fun crownIsVolume(soundPlaying: Boolean, songGoing: Boolean, sinceChangeMs: Long) =
        !songGoing && (soundPlaying || sinceChangeMs < HOLD_MS)

    /** One step up or down from [level], held inside the range. */
    fun step(level: Int, dir: Int) = clamp(level + dir.coerceIn(-1, 1))
}

/** Where the Volume page puts things on the round dial, in dial widths from its top left. */
object VolumeLayout {
    const val BUTTON_R = .112f
    const val BUTTON_Y = .5f
    const val QUIETER_X = .165f
    const val LOUDER_X = .835f
    /** How far round the smile the bubbles spread, in degrees either side of straight down. */
    private const val SPREAD = 40.0
    private const val SMILE_R = .365

    /** Bubble [i] of five (0 is the quietest): its centre and radius. They sit on a smile under the Friend, each bigger than the last. */
    fun bubble(i: Int): FloatArray {
        val a = Math.toRadians(90.0 + SPREAD - 2 * SPREAD * i / (VolumeLogic.STEPS - 1))
        return floatArrayOf((.5 + SMILE_R * Math.cos(a)).toFloat(), (.5 + SMILE_R * Math.sin(a)).toFloat(), .028f + .0058f * i)
    }
}

/** The little bit of storage the volume needs; a SharedPreferences in the app, a map in tests. */
interface VolumeKeep {
    fun get(): Int?
    fun put(level: Int)
}

/** The remembered level, always inside the range, whatever was written. */
class VolumeStore(private val keep: VolumeKeep) {
    fun saved(): Int? = keep.get()?.let { VolumeLogic.clamp(it) }
    fun save(level: Int): Int = VolumeLogic.clamp(level).also { keep.put(it) }
}
