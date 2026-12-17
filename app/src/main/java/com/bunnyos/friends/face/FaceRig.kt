package com.bunnyos.friends.face

import com.bunnyos.friends.Animal
import com.bunnyos.friends.CREAM
import com.bunnyos.friends.INK
import com.bunnyos.friends.PI_F
import com.bunnyos.friends.Part
import com.bunnyos.friends.ToyMesh.Point
import com.bunnyos.friends.ToyMesh.Surface
import com.bunnyos.friends.ToyParts
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The parts of one friend's head that change shape: the lips it was sculpted with, a lower lip, the
 * inside of the mouth, tongue, teeth, the crease under the nose, the muzzle that stretches for the
 * jaw, and the eyes.
 *
 * [pose] moves the vertices in place and allocates nothing. The mouth lies on the skin, so it turns
 * with the head and hats, glasses and extras cover it like any other surface. At rest every vertex
 * is exactly where it was sculpted and the added surfaces are hidden.
 */
internal class FaceRig(
    toy: ToyParts, animal: Animal, lips: List<Surface>, private val muzzle: Surface?, crease: Surface?,
) {
    /** Remembers where a surface was sculpted. */
    private class Rest(val surface: Surface) {
        val xyz = FloatArray(surface.vertices.size * 3).also { a ->
            surface.vertices.forEachIndexed { i, p -> a[i * 3] = p.x; a[i * 3 + 1] = p.y; a[i * 3 + 2] = p.z }
        }

        fun restore() {
            val v = surface.vertices
            for (i in v.indices) { v[i].x = xyz[i * 3]; v[i].y = xyz[i * 3 + 1]; v[i].z = xyz[i * 3 + 2] }
            surface.normals()
        }
    }

    /** Sprout has one plain smile and no nose or muzzle; everyone else has a cat's double curve. */
    private val sprout = animal == Animal.SPROUT
    private val bunny = animal == Animal.BUNNY
    private val halfWidth = if (sprout) .127f else .12f
    private val top = if (sprout) .257f else .242f
    private val cord = if (sprout) .018f else .0195f
    private val muzzleDepth = if (animal == Animal.WOLF) .237f else .161f

    private val lipRest = lips.map(::Rest)
    private val muzzleRest = muzzle?.let(::Rest)
    private val creaseRest = crease?.let(::Rest)
    private val eyes = listOf(Part.EYE_L, Part.EYE_R).flatMap { toy.mesh.surfaces(it) }.map(::Rest)

    private fun patch(toy: ToyParts, rows: Int, sides: Int, color: Int, shade: Float) =
        toy.mesh.sweep(rows, sides, castsShadow = false) { _, _, _ -> Point(0f, top, .7f, color) }.also { s ->
            s.visible = false
            for (p in s.vertices) p.occlusion = shade
        }

    private val lower = patch(toy, 24, 8, INK, 0f)
    // occlusion takes the vinyl gloss off the inside of the mouth
    private val cavity = patch(toy, 5, 36, 0x5a2436, .3f)
    private val tongue = patch(toy, 4, 24, 0xf07f93, .04f)
    private val teeth = patch(toy, 3, 28, 0xfffaf0, 0f)

    private val mouth = FloatArray(Mouth.COUNT)
    private var squint = 0f
    private var jaw = 1f
    /** How proud of the skin this character's lips were sculpted. */
    private val lift: Float

    init {
        val lip = lips[0]
        var z = 0f
        for (j in 0 until lip.sides) z += lip.at(lip.rows / 2, j).z / lip.sides
        var x = 0f
        var y = 0f
        for (j in 0 until lip.sides) { x += lip.at(lip.rows / 2, j).x / lip.sides; y += lip.at(lip.rows / 2, j).y / lip.sides }
        lift = z - skin(x, y)
        Viseme.REST.shape.copyInto(mouth)
    }

    /**
     * Shape the face. [shape] is a set of [Mouth] channels; [arc] 0..1 closes the eyes into
     * the upward curves of a grin. Ordinary blinks are the eye bones' job.
     * Locked because a page that is leaving can settle while its last frame is still being drawn.
     */
    @Synchronized
    fun pose(shape: FloatArray, arc: Float) {
        if (arc != squint) { squint = arc; bendEyes() }
        if (shape.contentEquals(mouth)) return
        val stretched = shape[Mouth.JAW] != mouth[Mouth.JAW]
        shape.copyInto(mouth)
        jaw = 1f + .42f * mouth[Mouth.JAW]
        if (stretched) stretchMuzzle()
        val open = mouth[Mouth.OPEN] > .004f
        lower.visible = open
        cavity.visible = open
        tongue.visible = open && mouth[Mouth.TONGUE] > .05f
        teeth.visible = open && mouth[Mouth.TEETH] > .05f
        if (shape.contentEquals(Viseme.REST.shape)) { for (r in lipRest) r.restore(); creaseRest?.restore(); return }
        shortenCrease()
        upperLips()
        if (!open) return
        lowerLip()
        fillCavity()
        if (tongue.visible) placeTongue()
        if (teeth.visible) placeTeeth()
    }

    // ---- the outline: s runs −1..1 from corner to corner ----

    private fun lipX(s: Float) = s * halfWidth * mouth[Mouth.WIDTH]

    private fun lipY(s: Float, below: Boolean): Float {
        val open = mouth[Mouth.OPEN]
        val mid = mouth[Mouth.MID]
        val neutral = mouth[Mouth.NEUTRAL]
        val bow = sqrt(max(0f, 1f - s * s))
        val own = if (sprout) -.05f * s * s else {
            val c = 1f - 1.966f * abs(s)
            .052f * sqrt(max(0f, 1f - c * c))
        }
        val gap = if (below) mid + (1f - mid) * bow else mid * (1f - bow)
        // without its curves the line sits just under the nose rather than on it
        return top + neutral * own + (1f - neutral) * (if (sprout) 0f else .03f) + open * gap - mouth[Mouth.CORNER] * s * s
    }

    /** Depth of the face at a point: the head, the bunny's cream mask, or the stretched muzzle. */
    private fun skin(x: Float, y: Float): Float {
        var z: Float
        if (bunny) {
            val v = ((y - .105f) / .54f).coerceIn(-1f, 1f)
            val u = x / (.77f * (1f + .12f * v))
            z = .35f + .47f * sqrt(max(0f, (1f - v * v).pow(.81f) - u * u))
        } else {
            val v = (y / .79f).coerceIn(-1f, 1f)
            val u = x / (1f + .13f * v)
            z = .735f * sqrt(max(0f, (1f - v * v).pow(.81f) - u * u))
        }
        if (muzzle != null) {
            val u = x / .292f
            val v = (y - .225f) / (if (y > .225f) .224f * jaw else .224f)
            val r = 1f - u * u - v * v
            if (r > 0f) z = max(z, .692f + muzzleDepth * sqrt(r))
        }
        return z
    }

    private fun place(p: Point, x: Float, y: Float, above: Float) {
        p.x = x
        p.y = y
        p.z = skin(x, y) + above + .02f * mouth[Mouth.PUCKER]
    }

    /** One ring of a lip: a circle across the direction the line is travelling. */
    private fun ring(surface: Surface, row: Int, s: Float, below: Boolean, radius: Float) {
        val from = max(-1f, s - .01f)
        val to = min(1f, s + .01f)
        val dx = lipX(to) - lipX(from)
        val dy = lipY(to, below) - lipY(from, below)
        val length = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-6f)
        // the double curve was sculpted outwards from the nose, so its left half travels backwards
        val way = if (!sprout && !below && s < 0f) -1f else 1f
        val nx = way * dy / length
        val ny = -way * dx / length
        val x = lipX(s)
        val y = lipY(s, below)
        val z = skin(x, y) + lift + .02f * mouth[Mouth.PUCKER]
        for (j in 0 until surface.sides) {
            val angle = j * 2f * PI_F / surface.sides
            val p = surface.at(row, j)
            p.x = x + radius * cos(angle) * nx
            p.y = y + radius * cos(angle) * ny
            p.z = z + radius * sin(angle)
        }
    }

    private fun upperLips() {
        for (n in lipRest.indices) {
            val surface = lipRest[n].surface
            for (i in 0..surface.rows) {
                val t = i.toFloat() / surface.rows
                if (sprout) {
                    ring(surface, i, t * 2f - 1f, false, cord * min(1f, sin(PI_F * t.coerceIn(.0001f, .9999f)) * 7f + mouth[Mouth.OPEN] * 20f))
                } else {
                    val s = ((1f - cos(.12f + (PI_F - .38f) * t)) / 1.966f).coerceAtMost(1f)
                    ring(surface, i, if (n == 0) -s else s, false, cord)
                }
            }
            surface.normals()
        }
    }

    private fun lowerLip() {
        val radius = cord * min(1f, mouth[Mouth.OPEN] / .03f)
        for (i in 0..lower.rows) ring(lower, i, -cos(PI_F * i / lower.rows), true, radius)
        lower.normals()
    }

    private fun fillCavity() {
        val cy = (lipY(0f, false) + lipY(0f, true)) * .5f
        for (j in 0 until cavity.sides) {
            val angle = j * 2f * PI_F / cavity.sides
            val s = cos(angle)
            val x = lipX(s)
            val y = lipY(s, sin(angle) > 0f)
            for (i in 0..cavity.rows) {
                val r = i.toFloat() / cavity.rows
                place(cavity.at(i, j), x * r, cy + (y - cy) * r, .005f)
            }
        }
        cavity.normals()
    }

    private fun placeTongue() {
        val floor = lipY(0f, true)
        val height = (floor - lipY(0f, false)) * .23f * mouth[Mouth.TONGUE]
        val cy = floor - height * 1.1f
        val width = .56f * halfWidth * mouth[Mouth.WIDTH]
        for (j in 0 until tongue.sides) {
            val angle = j * 2f * PI_F / tongue.sides
            for (i in 0..tongue.rows) {
                val r = i.toFloat() / tongue.rows
                place(tongue.at(i, j), width * r * cos(angle), cy + height * r * sin(angle), .009f + .012f * (1f - r * r))
            }
        }
        tongue.normals()
    }

    private fun placeTeeth() {
        val height = (lipY(0f, true) - lipY(0f, false)) * .62f * mouth[Mouth.TEETH]
        for (j in 0 until teeth.sides) {
            val angle = j * 2f * PI_F / teeth.sides
            val s = .72f * sign(cos(angle)) * abs(cos(angle)).pow(.5f)
            val drop = height * (.5f + .5f * sign(sin(angle)) * abs(sin(angle)).pow(.5f))
            val x = lipX(s)
            val y = lipY(s, false) + drop
            val cy = lipY(0f, false) + height * .5f
            for (i in 0..teeth.rows) {
                val r = i.toFloat() / teeth.rows
                place(teeth.at(i, j), x * r, cy + (y - cy) * r, .014f)
            }
        }
        teeth.normals()
    }

    /** The line from nose to lips belongs to the resting smile; speech draws it up behind the nose. */
    private fun shortenCrease() {
        val rest = creaseRest ?: return
        val length = .4f + .6f * ((mouth[Mouth.NEUTRAL] - .3f) / .7f).coerceAtLeast(0f)
        val v = rest.surface.vertices
        for (i in v.indices) v[i].y = .146f + (rest.xyz[i * 3 + 1] - .146f) * length
        rest.surface.normals()
    }

    private fun stretchMuzzle() {
        val rest = muzzleRest ?: return
        val v = rest.surface.vertices
        for (i in v.indices) {
            val y = rest.xyz[i * 3 + 1]
            v[i].y = if (y > .225f) .225f + (y - .225f) * jaw else y
        }
        rest.surface.normals()
    }

    private fun bendEyes() {
        for (eye in eyes) {
            val v = eye.surface.vertices
            val side = if (eye.surface.part == Part.EYE_L) -1f else 1f
            // the white glint is the only other surface on an eye bone; a closed eye hides it
            val glint = eye.surface.rows < 14
            for (i in v.indices) {
                val x = eye.xyz[i * 3]
                val y = eye.xyz[i * 3 + 1]
                val z = eye.xyz[i * 3 + 2]
                val u = (x - side * EYE_X) / .108f
                val curve = EYE_Y + (y - EYE_Y) * .27f - .05f + .085f * u * u
                v[i].y = y + (curve - y) * squint
                v[i].z = if (glint) z - .12f * squint else z
            }
            eye.surface.normals()
        }
    }

    private companion object {
        const val EYE_X = .365f
        const val EYE_Y = .073f
    }
}
