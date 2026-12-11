package com.bunnyos.face

/**
 * Face parameter vector. Every expression is a set of targets for these values; the brain
 * drives each one with its own spring. Geometry values are relative to the base layout
 * (FaceLayout.SOFT), so proportions can be tuned in one place.
 */
object P {
    const val W_L = 0          // eye half-width multiplier
    const val W_R = 1
    const val H_L = 2          // eye half-height multiplier
    const val H_R = 3
    const val ROUND = 4        // added corner roundness (0 = style default, 1 = fully round)
    const val LID_L = 5        // top lid cut, fraction of eye height
    const val LID_R = 6
    const val LID_ANG = 7      // lid slant, radians; + = inner corners down (cross), - = inner up (sad)
    const val LID_BOT = 8      // happy squint: curved cut from below, fraction of eye height
    const val ARCH_L = 9       // morph to a closed happy arch
    const val ARCH_R = 10
    const val HEART = 11       // morph to hearts
    const val SPIRAL = 12      // morph to spirals
    const val BROW_A = 13      // brow visibility
    const val BROW_Y_L = 14    // brow gap above eye, in eye half-heights
    const val BROW_Y_R = 15
    const val BROW_ANG = 16    // brow slant, + = inner down (cross)
    const val MOUTH_A = 17
    const val MOUTH_W = 18     // mouth half-width in eye half-widths
    const val MOUTH_CURVE = 19 // + smile, - frown
    const val MOUTH_OPEN = 20  // open laughing mouth
    const val MOUTH_O = 21     // round "o" mouth
    const val MOUTH_X = 22     // sideways offset in eye half-widths
    const val BLUSH = 23
    const val COFFEE = 24
    const val QUESTION = 25
    const val ZZZ = 26
    const val THINK = 27
    const val LISTEN = 28
    const val HEARTS = 29
    const val SPARK = 30
    const val STARS = 31
    const val TEAR = 32
    const val LOOK_X = 33      // expression gaze bias, -1..1
    const val LOOK_Y = 34
    const val TILT = 35        // head tilt, radians
    const val EYES_Y = 36      // vertical eye shift in eye half-heights
    const val EXCLAIM = 37
    const val SHIFT_X = 38     // whole face sideways, in eye half-widths
    const val COUNT = 39

    val DEFAULTS = FloatArray(COUNT).also {
        it[W_L] = 1f; it[W_R] = 1f; it[H_L] = 1f; it[H_R] = 1f
        it[BROW_Y_L] = 0.55f; it[BROW_Y_R] = 0.55f
        it[MOUTH_W] = 0.55f; it[MOUTH_CURVE] = 0.6f
    }

    /** Alpha-like params use a critically damped spring so they never overshoot below zero. */
    fun isAlpha(i: Int) = i == BROW_A || i == MOUTH_A || i == BLUSH || (i in COFFEE..TEAR) || i == EXCLAIM ||
        i == HEART || i == SPIRAL || i == ARCH_L || i == ARCH_R
}

enum class Expression(val label: String, private val build: FloatArray.() -> Unit) {
    NEUTRAL("neutral", {}),
    HAPPY("happy", {
        this[P.H_L] = 0.94f; this[P.H_R] = 0.94f; this[P.ROUND] = 0.25f
        this[P.LID_BOT] = 0.3f
        this[P.MOUTH_A] = 1f; this[P.MOUTH_W] = 0.5f; this[P.MOUTH_CURVE] = 1f
        this[P.BLUSH] = 0.7f; this[P.LOOK_Y] = -0.15f
    }),
    LAUGH("laugh", {
        this[P.ARCH_L] = 1f; this[P.ARCH_R] = 1f
        this[P.MOUTH_A] = 1f; this[P.MOUTH_OPEN] = 1f; this[P.MOUTH_W] = 0.62f; this[P.MOUTH_CURVE] = 1f
        this[P.BLUSH] = 0.9f; this[P.SPARK] = 0.6f
    }),
    LOVE("love", {
        this[P.HEART] = 1f
        this[P.W_L] = 1.15f; this[P.W_R] = 1.15f; this[P.H_L] = 1.0f; this[P.H_R] = 1.0f
        this[P.MOUTH_A] = 1f; this[P.MOUTH_W] = 0.34f; this[P.MOUTH_CURVE] = 1f
        this[P.BLUSH] = 1f; this[P.HEARTS] = 1f
    }),
    WINK("wink", {
        this[P.ARCH_R] = 1f
        this[P.LID_BOT] = 0.18f
        this[P.MOUTH_A] = 1f; this[P.MOUTH_W] = 0.48f; this[P.MOUTH_CURVE] = 0.9f; this[P.MOUTH_X] = 0.18f
        this[P.SPARK] = 1f; this[P.TILT] = 0.07f; this[P.BLUSH] = 0.4f
    }),
    SURPRISED("surprised", {
        this[P.W_L] = 1.12f; this[P.W_R] = 1.12f; this[P.H_L] = 1.16f; this[P.H_R] = 1.16f
        this[P.ROUND] = 0.75f
        this[P.BROW_A] = 1f; this[P.BROW_Y_L] = 0.9f; this[P.BROW_Y_R] = 0.9f; this[P.BROW_ANG] = -0.18f
        this[P.MOUTH_A] = 1f; this[P.MOUTH_O] = 1f
        this[P.EXCLAIM] = 1f; this[P.EYES_Y] = -0.08f
    }),
    LISTENING("listening", {
        this[P.W_L] = 1.06f; this[P.W_R] = 1.0f; this[P.H_L] = 1.12f; this[P.H_R] = 1.04f
        this[P.BROW_A] = 1f; this[P.BROW_Y_L] = 0.75f; this[P.BROW_Y_R] = 0.62f; this[P.BROW_ANG] = -0.14f
        this[P.LISTEN] = 1f; this[P.TILT] = -0.09f; this[P.LOOK_Y] = -0.2f
    }),
    THINKING("thinking", {
        this[P.LOOK_X] = 0.85f; this[P.LOOK_Y] = -0.85f
        this[P.LID_L] = 0.16f; this[P.LID_R] = 0.05f; this[P.LID_BOT] = 0.08f
        this[P.BROW_A] = 1f; this[P.BROW_Y_L] = 0.3f; this[P.BROW_Y_R] = 0.62f; this[P.BROW_ANG] = 0.08f
        this[P.MOUTH_A] = 1f; this[P.MOUTH_W] = 0.28f; this[P.MOUTH_CURVE] = -0.25f; this[P.MOUTH_X] = 0.3f
        this[P.THINK] = 1f
    }),
    CURIOUS("curious", {
        this[P.H_L] = 1.14f; this[P.W_L] = 1.06f; this[P.H_R] = 0.9f
        this[P.LID_R] = 0.14f
        this[P.BROW_A] = 1f; this[P.BROW_Y_L] = 0.95f; this[P.BROW_Y_R] = 0.4f; this[P.BROW_ANG] = 0.02f
        this[P.QUESTION] = 1f; this[P.TILT] = 0.11f; this[P.LOOK_X] = -0.35f
    }),
    BORED("bored", {
        this[P.H_L] = 0.17f; this[P.H_R] = 0.17f; this[P.W_L] = 1.1f; this[P.W_R] = 1.1f
        this[P.ROUND] = 1f; this[P.EYES_Y] = 0.15f
        this[P.MOUTH_A] = 1f; this[P.MOUTH_W] = 0.3f; this[P.MOUTH_CURVE] = -0.05f; this[P.MOUTH_X] = -0.3f
        this[P.LOOK_X] = 0.6f; this[P.LOOK_Y] = 0.1f
    }),
    SLEEPY("sleepy", {
        this[P.LID_L] = 0.66f; this[P.LID_R] = 0.7f; this[P.LID_ANG] = -0.08f
        this[P.H_L] = 0.94f; this[P.H_R] = 0.94f
        this[P.ZZZ] = 1f; this[P.LOOK_Y] = 0.55f; this[P.TILT] = 0.05f
    }),
    COFFEE("coffee break", {
        this[P.LID_L] = 0.42f; this[P.LID_R] = 0.42f; this[P.LID_BOT] = 0.12f
        this[P.W_L] = 0.9f; this[P.W_R] = 0.9f; this[P.H_L] = 0.9f; this[P.H_R] = 0.9f
        this[P.SHIFT_X] = -0.75f; this[P.LOOK_Y] = 0.35f; this[P.LOOK_X] = 0.55f
        this[P.MOUTH_A] = 1f; this[P.MOUTH_W] = 0.24f; this[P.MOUTH_CURVE] = 0.7f; this[P.MOUTH_X] = 0.25f
        this[P.COFFEE] = 1f; this[P.BLUSH] = 0.35f
    }),
    SAD("sad", {
        this[P.LID_L] = 0.3f; this[P.LID_R] = 0.3f; this[P.LID_ANG] = -0.42f
        this[P.H_L] = 0.92f; this[P.H_R] = 0.92f
        this[P.BROW_A] = 1f; this[P.BROW_Y_L] = 0.35f; this[P.BROW_Y_R] = 0.35f; this[P.BROW_ANG] = -0.42f
        this[P.MOUTH_A] = 1f; this[P.MOUTH_W] = 0.42f; this[P.MOUTH_CURVE] = -0.9f
        this[P.LOOK_Y] = 0.6f; this[P.TEAR] = 1f; this[P.EYES_Y] = 0.06f
    }),
    ANGRY("angry", {
        this[P.LID_L] = 0.38f; this[P.LID_R] = 0.38f; this[P.LID_ANG] = 0.5f
        this[P.W_L] = 1.05f; this[P.W_R] = 1.05f; this[P.H_L] = 0.9f; this[P.H_R] = 0.9f
        this[P.BROW_A] = 1f; this[P.BROW_Y_L] = 0.12f; this[P.BROW_Y_R] = 0.12f; this[P.BROW_ANG] = 0.5f
        this[P.MOUTH_A] = 1f; this[P.MOUTH_W] = 0.46f; this[P.MOUTH_CURVE] = -0.85f
    }),
    DIZZY("dizzy", {
        this[P.SPIRAL] = 1f; this[P.ROUND] = 1f
        this[P.STARS] = 1f
        this[P.MOUTH_A] = 1f; this[P.MOUTH_W] = 0.42f; this[P.MOUTH_CURVE] = -0.2f
    }),
    SHY("shy", {
        this[P.LID_L] = 0.22f; this[P.LID_R] = 0.22f; this[P.LID_BOT] = 0.24f
        this[P.H_L] = 0.9f; this[P.H_R] = 0.9f
        this[P.LOOK_X] = -0.7f; this[P.LOOK_Y] = 0.65f
        this[P.BLUSH] = 1f; this[P.MOUTH_A] = 1f; this[P.MOUTH_W] = 0.26f; this[P.MOUTH_CURVE] = 0.8f
        this[P.TILT] = -0.06f
    }),
    EXCITED("excited", {
        this[P.W_L] = 1.08f; this[P.W_R] = 1.08f; this[P.H_L] = 1.1f; this[P.H_R] = 1.1f
        this[P.ROUND] = 0.55f
        this[P.MOUTH_A] = 1f; this[P.MOUTH_OPEN] = 0.7f; this[P.MOUTH_W] = 0.5f; this[P.MOUTH_CURVE] = 1f
        this[P.SPARK] = 1f; this[P.BLUSH] = 0.5f
    }),
    /** A quiet, pleased resting face for the games: round eyes, a small smile and a little blush. Not on the crown's wheel. */
    CONTENT("content", {
        this[P.MOUTH_A] = 1f; this[P.MOUTH_W] = 0.42f; this[P.MOUTH_CURVE] = 0.85f
        this[P.BLUSH] = 0.55f
    });

    val targets: FloatArray = P.DEFAULTS.copyOf().also { build(it) }

    companion object {
        /** Order the crown walks through. */
        val wheel = listOf(NEUTRAL, HAPPY, LAUGH, LOVE, WINK, EXCITED, SURPRISED, CURIOUS, LISTENING, THINKING, SHY, BORED, COFFEE, SLEEPY, SAD, ANGRY, DIZZY)

        fun byName(name: String?): Expression? = entries.firstOrNull { it.name.equals(name, true) || it.label.equals(name, true) }
    }
}
