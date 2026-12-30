package com.bunnyos.friends

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The bones of a toy. Every surface of the mesh belongs to exactly one. */
internal object Part {
    const val ROOT = 0
    const val BODY = 1
    const val HEAD = 2
    const val EAR_L = 3
    const val EAR_R = 4
    const val ARM_L = 5
    const val ARM_R = 6
    const val FOOT_L = 7
    const val FOOT_R = 8
    const val TAIL = 9
    const val EYE_L = 10
    const val EYE_R = 11
    const val COUNT = 12

    /** The bone each one hangs from. Parents come first, so one pass solves the skeleton. */
    val parent = intArrayOf(-1, ROOT, BODY, HEAD, HEAD, BODY, BODY, ROOT, ROOT, BODY, HEAD, HEAD)

    /** Where each bone turns, in model units: floor, hip, neck, ear roots, shoulders, hips of the legs, tail root, eyes. */
    val pivot = floatArrayOf(
        0f, 2.02f, 0f,
        0f, 1.72f, 0f,
        0f, .66f, 0f,
        -.5f, -.56f, 0f,
        .5f, -.56f, 0f,
        -.38f, .74f, 0f,
        .38f, .74f, 0f,
        -.27f, 1.6f, 0f,
        .27f, 1.6f, 0f,
        0f, 1.37f, -.4f,
        -.365f, .073f, .69f,
        .365f, .073f, .69f,
    )
}

/** Channels of one bone's pose. */
internal object Ch {
    const val RX = 0
    const val RY = 1
    const val RZ = 2
    const val TX = 3
    const val TY = 4
    const val TZ = 5
    const val SX = 6
    const val SY = 7
    const val SZ = 8
    const val COUNT = 9
}

/**
 * A pose for the bones plus the matrices that put every vertex where that pose wants it.
 * Both arrays are allocated once; a frame only writes into them.
 */
internal class Rig {
    val pose = FloatArray(Part.COUNT * Ch.COUNT)

    /** Pivots in model units; ears differ per animal, see [earRoot]. */
    val pivot = Part.pivot.copyOf()

    /** Seat both ear joints at the roots of this animal's ears. */
    fun earRoot(x: Float, y: Float) {
        pivot[Part.EAR_L * 3] = -x; pivot[Part.EAR_L * 3 + 1] = y
        pivot[Part.EAR_R * 3] = x; pivot[Part.EAR_R * 3 + 1] = y
    }

    /** How far each arm, the tail and the ears take part in a walk; a held wand or a wave stays nearly still. */
    var armSwingL = 1f
        private set
    var armSwingR = 1f
        private set
    var tailSwing = 1f
        private set

    /**
     * Seat every joint where this animal's art puts it: ear roots, shoulders where the sleeves meet the
     * torso, the tail root where the tail leaves the back. Call once after making the rig.
     */
    fun fit(animal: Animal) {
        val (ex, ey) = earRoot(animal)
        earRoot(ex, ey)
        armSwingL = 1f; armSwingR = 1f; tailSwing = 1f
        earInward = Float.MAX_VALUE
        fun joint(part: Int, x: Float, y: Float, z: Float = 0f) {
            pivot[part * 3] = x; pivot[part * 3 + 1] = y; pivot[part * 3 + 2] = z
        }
        when (animal) {
            // the left arm holds the wand out to the side; its sleeve starts under the chest
            Animal.FOX -> { joint(Part.ARM_L, -.3f, .93f); armSwingL = .3f }
            // the right arm is raised in a wave
            Animal.SPROUT -> { joint(Part.ARM_R, .42f, 1.05f); armSwingR = .25f; tailSwing = 0f }
            else -> Unit
        }
        when (animal) {
            Animal.CAT, Animal.CALICO, Animal.WOLF, Animal.FOX -> joint(Part.TAIL, .135f, 1.46f, -.38f)
            else -> Unit
        }
    }

    /** The furthest an ear may swing towards the middle of the head; a hat between the ears lowers it. */
    private var earInward = Float.MAX_VALUE

    /** Seat the joints for a whole outfit: the animal's own, and the room its hat leaves the ears. */
    fun fit(look: Look) {
        fit(look.animal)
        if (look.santaHat) earInward = SantaFit.EAR_INWARD
    }

    /** Row-major 3x4 per bone: x' = m0 x + m1 y + m2 z + m3, and so on. */
    val world = FloatArray(Part.COUNT * 12)

    init { reset() }

    fun reset() {
        pose.fill(0f)
        for (p in 0 until Part.COUNT) for (c in Ch.SX..Ch.SZ) pose[p * Ch.COUNT + c] = 1f
        solve()
    }

    operator fun get(part: Int, channel: Int) = pose[part * Ch.COUNT + channel]
    operator fun set(part: Int, channel: Int, value: Float) { pose[part * Ch.COUNT + channel] = value }

    /** Turn the channels into world matrices. Rotation is yaw, then pitch, then roll, about the bone's pivot. */
    fun solve() {
        for (p in 0 until Part.COUNT) {
            val c = p * Ch.COUNT
            val cx = cos(pose[c + Ch.RX]); val sx = sin(pose[c + Ch.RX])
            val cy = cos(pose[c + Ch.RY]); val sy = sin(pose[c + Ch.RY])
            val roll = when (p) {
                Part.EAR_L -> min(pose[c + Ch.RZ], earInward)
                Part.EAR_R -> max(pose[c + Ch.RZ], -earInward)
                else -> pose[c + Ch.RZ]
            }
            val cz = cos(roll); val sz = sin(roll)
            // R = Rz * Rx * Ry
            val r00 = cz * cy - sz * sx * sy
            val r01 = -sz * cx
            val r02 = cz * sy + sz * sx * cy
            val r10 = sz * cy + cz * sx * sy
            val r11 = cz * cx
            val r12 = sz * sy - cz * sx * cy
            val r20 = -cx * sy
            val r21 = sx
            val r22 = cx * cy
            val scx = pose[c + Ch.SX]; val scy = pose[c + Ch.SY]; val scz = pose[c + Ch.SZ]
            // A = R * S
            val a00 = r00 * scx; val a01 = r01 * scy; val a02 = r02 * scz
            val a10 = r10 * scx; val a11 = r11 * scy; val a12 = r12 * scz
            val a20 = r20 * scx; val a21 = r21 * scy; val a22 = r22 * scz
            val px = pivot[p * 3]; val py = pivot[p * 3 + 1]; val pz = pivot[p * 3 + 2]
            val ox = px + pose[c + Ch.TX] - (a00 * px + a01 * py + a02 * pz)
            val oy = py + pose[c + Ch.TY] - (a10 * px + a11 * py + a12 * pz)
            val oz = pz + pose[c + Ch.TZ] - (a20 * px + a21 * py + a22 * pz)
            val w = p * 12
            val parent = Part.parent[p]
            if (parent < 0) {
                world[w] = a00; world[w + 1] = a01; world[w + 2] = a02; world[w + 3] = ox
                world[w + 4] = a10; world[w + 5] = a11; world[w + 6] = a12; world[w + 7] = oy
                world[w + 8] = a20; world[w + 9] = a21; world[w + 10] = a22; world[w + 11] = oz
            } else {
                val q = parent * 12
                for (row in 0..2) {
                    val m0 = world[q + row * 4]; val m1 = world[q + row * 4 + 1]; val m2 = world[q + row * 4 + 2]
                    world[w + row * 4] = m0 * a00 + m1 * a10 + m2 * a20
                    world[w + row * 4 + 1] = m0 * a01 + m1 * a11 + m2 * a21
                    world[w + row * 4 + 2] = m0 * a02 + m1 * a12 + m2 * a22
                    world[w + row * 4 + 3] = m0 * ox + m1 * oy + m2 * oz + world[q + row * 4 + 3]
                }
            }
        }
    }
}
