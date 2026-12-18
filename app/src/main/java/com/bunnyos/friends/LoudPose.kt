package com.bunnyos.friends

import com.bunnyos.friends.face.FaceRig
import com.bunnyos.friends.face.Mouth
import com.bunnyos.friends.face.Viseme

/**
 * How the Friend holds itself at each of the five volume steps, from a hush with a paw at its
 * lips to a cheer with both arms up. Each step is louder to look at than the one before.
 */
internal object LoudPose {
    const val STEPS = 5

    /** How far each arm is lifted at [level], in radians from hanging. */
    fun arm(level: Int) = floatArrayOf(.0f, .28f, .7f, 1.25f, 1.9f)[at(level)]

    /** The mouth at [level]: a tiny round "shh" that opens into the big happy smile. */
    fun mouth(level: Int): FloatArray {
        val out = FloatArray(Mouth.COUNT)
        when (at(level)) {
            0 -> Viseme.U.shape.copyInto(out)
            1 -> Mouth.blend(Viseme.REST.shape, Viseme.I.shape, .35f, out)
            2 -> Mouth.blend(Viseme.REST.shape, Viseme.SMILE.shape, .55f, out)
            3 -> Viseme.SMILE.shape.copyInto(out)
            else -> { Mouth.blend(Viseme.SMILE.shape, Viseme.A.shape, .45f, out); out[Mouth.WIDTH] = Viseme.SMILE.shape[Mouth.WIDTH] }
        }
        return out
    }

    /** Puts [rig] and [face] in the pose for [level]. */
    fun apply(rig: Rig, face: FaceRig?, level: Int) {
        val i = at(level)
        rig.reset()
        val lift = arm(level)
        rig[Part.ARM_L, Ch.RZ] = lift; rig[Part.ARM_R, Ch.RZ] = -lift
        when (i) {
            0 -> {
                // one paw up to the lips, head tipped, ears lowered
                rig[Part.ARM_R, Ch.RZ] = -2.25f; rig[Part.ARM_R, Ch.TZ] = .62f; rig[Part.ARM_R, Ch.TX] = -.2f
                rig[Part.HEAD, Ch.RZ] = -.09f; rig[Part.HEAD, Ch.RX] = .06f
                rig[Part.EAR_L, Ch.RZ] = .2f; rig[Part.EAR_R, Ch.RZ] = -.2f
                rig[Part.ROOT, Ch.SY] = .97f
            }
            1 -> { rig[Part.HEAD, Ch.RZ] = .05f; rig[Part.EAR_L, Ch.RZ] = .08f; rig[Part.EAR_R, Ch.RZ] = -.08f }
            2 -> Unit
            3 -> { rig[Part.EAR_L, Ch.RZ] = -.08f; rig[Part.EAR_R, Ch.RZ] = .08f; rig[Part.HEAD, Ch.RX] = -.04f }
            else -> {
                rig[Part.ARM_L, Ch.TZ] = .4f; rig[Part.ARM_R, Ch.TZ] = .4f
                rig[Part.EAR_L, Ch.RZ] = -.16f; rig[Part.EAR_R, Ch.RZ] = .16f
                rig[Part.HEAD, Ch.RX] = -.1f
            }
        }
        rig.solve()
        face?.pose(mouth(level), if (i == STEPS - 1) 1f else 0f)
    }

    private fun at(level: Int) = level.coerceIn(1, STEPS) - 1
}
