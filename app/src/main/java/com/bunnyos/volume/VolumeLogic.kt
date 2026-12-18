package com.bunnyos.volume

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

    fun clamp(level: Int) = level.coerceIn(MIN_LEVEL, STEPS)

    /** The loudest stream index allowed on a stream whose maximum is [max]; always at least 1. */
    fun capIndex(max: Int) = (max * CAP).toInt().coerceAtLeast(1).coerceAtMost(max.coerceAtLeast(1))

    /** The stream index for [level]: the five steps are spread evenly up to the cap. */
    fun indexFor(level: Int, max: Int): Int {
        val cap = capIndex(max)
        return (clamp(level).toFloat() / STEPS * cap).roundToInt().coerceIn(1, cap)
    }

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

    /** One step up or down from [level], held inside the range. */
    fun step(level: Int, dir: Int) = clamp(level + dir.coerceIn(-1, 1))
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
