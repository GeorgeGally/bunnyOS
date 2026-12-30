package com.bunnyos.music

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * A finger on the wheel of songs: the wheel goes with it row for row, and let go at speed it runs on, slowing down, and
 * stops with a song in the middle. Positions are in rows, 0 to the last one. The crown does not come here.
 */
internal class WheelTouch {
    var x = 0f
        private set
    var held = false
        private set
    /** The row the wheel is running to; past either end when it will run into it. */
    private var target: Float? = null
    private var grabbedAt = 0f

    /** The finger, or the push it gave, is moving the wheel. */
    val moving get() = held || target != null

    fun grab(at: Float) { x = at; grabbedAt = at; held = true; target = null }

    fun stop() { held = false; target = null }

    /** Past an end the wheel gives only a third. */
    fun drag(rows: Float, last: Int) {
        if (!held) return
        x += if ((x < 0f && rows < 0f) || (x > last && rows > 0f)) rows / 3f else rows
    }

    /** Lets go at [speed] rows a second. True when the wheel, already at an end, was pulled well past it: that leaves the songs. */
    fun release(speed: Float, last: Int): Boolean {
        if (!held) return false
        held = false
        if ((grabbedAt < 0.5f && x < -PULL) || (grabbedAt > last - 0.5f && x > last + PULL)) return true
        if (abs(speed) >= SLOWEST && x > 0f && x < last) target = (x + speed * RUN).roundToInt().toFloat()
        return false
    }

    /** The songs moved by [rows] places under the finger. */
    fun shift(rows: Int) { x += rows; grabbedAt += rows; target = target?.plus(rows) }

    fun update(dt: Float, last: Int) {
        val to = target ?: return
        x = to + (x - to) * exp(-dt / RUN)
        if (x <= 0f || x >= last || abs(x - to) < 0.01f) { x = x.coerceIn(0f, last.toFloat()); target = null }
    }

    private companion object {
        /** Seconds the push lasts: it carries the wheel this times its speed. */
        const val RUN = 0.6f
        /** Slower than this, in rows a second, is no push: the wheel just settles on the nearest song. */
        const val SLOWEST = 1.5f
        const val PULL = 0.3f
    }
}
