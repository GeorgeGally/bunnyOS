package com.bunnyos.pages

/**
 * Vertical stacks inside a section loop endlessly: past the last page comes the first again,
 * sliding on in the same direction. A stack keeps an unbounded integer goal (one step per
 * swipe or crown detent); the page shown is the goal modulo the page count, and each layer is
 * drawn at its signed distance around the loop.
 */
object Loop {
    /** Signed distance from position [p] to page [i] around a loop of [n] pages, in [-n/2, n/2). */
    fun distance(i: Int, p: Float, n: Int): Float {
        if (n <= 1) return i - p
        var d = (i - p) % n
        if (d < -n / 2f) d += n
        if (d >= n / 2f) d -= n
        return d
    }

    /** The goal nearest [goal] that shows page [index] (so setting a page moves the short way). */
    fun nearest(goal: Int, index: Int, n: Int): Int {
        if (n <= 1) return goal
        var d = (index - goal.mod(n)).mod(n)
        if (d > n / 2) d -= n
        return goal + d
    }
}

/** Where a section's vertical stack is: [count] pages, showing [index]. */
data class Vertical(val count: Int, val index: Int)
