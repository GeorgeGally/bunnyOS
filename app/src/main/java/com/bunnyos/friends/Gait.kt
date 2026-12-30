package com.bunnyos.friends

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * One walk cycle for every Friend, shared by the live Friend and the steps page. A stride is one turn of
 * [phase] (in cycles): the left foot passes the right at 0, so the feet alternate, the body is highest as a
 * foot passes and lowest at each footfall (twice a stride), leans over the planted foot, and the arms swing
 * against the legs while the tail and ears trail a beat behind.
 */
internal object Gait {
    private const val TAU = 6.2831855f

    /** The pose for [phase], [strength] 0..1, written over a rig that already holds the idle pose. */
    fun apply(rig: Rig, phase: Float, strength: Float, sway: Float = 1f) {
        val w = TAU * phase
        val s = sin(w)
        val c = cos(w)
        val a = strength
        // legs swing from the hip and lift while they pass; these bones are the gait's alone
        for (side in 0..1) {
            val foot = if (side == 0) Part.FOOT_L else Part.FOOT_R
            val k = if (side == 0) 1f else -1f
            val passing = k * c
            rig[foot, Ch.RX] = .4f * k * s * a
            rig[foot, Ch.TY] = -.09f * (if (passing > 0f) passing else 0f) * a
        }
        // the body rides up over the passing foot and settles at each footfall
        rig[Part.BODY, Ch.TY] = -.055f * c * c * a
        rig[Part.BODY, Ch.RZ] += .05f * c * a
        rig[Part.HEAD, Ch.RZ] += -.03f * c * a
        rig[Part.HEAD, Ch.RX] += .035f * cos(2f * w) * a
        rig[Part.ROOT, Ch.RY] += .28f * sway * s * a
        // arms against the legs, a little outward on the forward swing so it reads from the front too
        rig[Part.ARM_L, Ch.RX] = -.55f * s * a * rig.armSwingL
        rig[Part.ARM_R, Ch.RX] = .55f * s * a * rig.armSwingR
        rig[Part.ARM_L, Ch.RZ] += -.14f * s * a * rig.armSwingL
        rig[Part.ARM_R, Ch.RZ] += -.14f * s * a * rig.armSwingR
        // ears flop on the bounce, mirrored
        val flop = .1f * sin(2f * w - .9f) * a
        rig[Part.EAR_L, Ch.RZ] += flop
        rig[Part.EAR_R, Ch.RZ] -= flop
        // the tail wags across and lifts a beat behind the body
        val t = rig.tailSwing
        rig[Part.TAIL, Ch.RY] = .4f * sin(w - .7f) * a * t
        rig[Part.TAIL, Ch.RZ] += .12f * sin(2f * w - .5f) * a * t
    }

    /** The steps page's pose for picture [frame] of [frames] in one stride. */
    fun stepsFrame(rig: Rig, frame: Int, frames: Int) = stepsPose(rig, frame * TAU / frames)

    /** The steps page: the figure turned three-quarters to show the stride, walking on the spot. */
    fun stepsPose(rig: Rig, phase: Float) {
        rig.reset()
        rig[Part.ROOT, Ch.RY] = .5f
        apply(rig, phase / (2f * 3.1415927f), 1f, sway = .35f)
    }
}
