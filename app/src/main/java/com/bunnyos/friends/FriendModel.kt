package com.bunnyos.friends

import com.bunnyos.Accent
import com.bunnyos.friends.ToyMesh.Point
import com.bunnyos.friends.face.FaceRig
import kotlin.math.*

/** Original vinyl figures. The face, ears, feet and accessories all share the same depth buffer. */
private const val SORBET = Accent.SORBET and 0xFFFFFF

/** The steps bunny's peach ear linings and tangerine shoes. */
private const val PEACH_EAR = 0xf4b3a3
private const val TANGERINE = 0xff7a2e

internal class FriendModel(private val look: Look, private val sleeping: Boolean = false) : ToyParts() {
    private val festiveHat = look.occasion != null && !look.keepHat && look.occasion != com.bunnyos.occasions.Occasion.VALENTINES
    /** Something that covers the top of the head; the sports band and the flower crown go round it and leave it free. */
    private val hasHat = FriendDress.hatOn(look)
    private val hopper = look.animal == Animal.HOPPER
    private val bunny = look.animal == Animal.BUNNY || hopper
    private val cat = look.animal == Animal.CAT
    private val calico = look.animal == Animal.CALICO
    private val fox = look.animal == Animal.FOX
    private val wolf = look.animal == Animal.WOLF
    private val mouse = look.animal == Animal.CUB
    private val sprout = look.animal == Animal.SPROUT
    private val hamster = look.animal == Animal.PEAR
    private val bear = look.animal == Animal.BEAR
    private val rose = look.fur == Accent.ROSE and 0xFFFFFF

    private val lips = mutableListOf<ToyMesh.Surface>()
    private var muzzle: ToyMesh.Surface? = null
    private var crease: ToyMesh.Surface? = null

    private fun fur(x: Float, y: Float): Int {
        if (look.fur != SORBET) return look.fur
        val aqua = mix(0x95efc5, 0x81caff, .48f + .58f * x)
        return mix(aqua, 0xc897fb, .45f * y + .32f * x)
    }

    private fun head() {
        // A broad, slightly flattened chin and a narrower forehead.
        val patterned = cat || wolf || calico || fox
        mesh.sweep(if (patterned) 64 else 40, if (patterned) 112 else 72) { t, a, b ->
            val v = -cos(t * PI_F)
            val radius = HeadShape.fullness(v)
            val cheek = if (wolf) {
                val tuft = max(0f, 1f - abs(v - .25f) * 4f) + max(0f, 1f - abs(v - .57f) * 6f)
                .095f * tuft * a.pow(6)
            } else 0f
            val x = a * radius * (1f + .13f * v + cheek)
            val y = HeadShape.HEIGHT * v
            val z = HeadShape.DEPTH * b * radius
            var color = fur(x, y)
            if ((cat || fox) && b > 0) {
                val dx = (abs(x) - .36f) / .38f
                val dy = (y - .13f) / .48f
                val bib = min(dx * dx + dy * dy, (x / .7f).pow(2) + ((y - .32f) / .26f).pow(2))
                val accent = when {
                    fox -> mix(0xffe4a7, CREAM, y * 2.1f + .24f)
                    rose -> 0xb7edda
                    else -> mix(color, CREAM, .67f)
                }
                color = mix(color, accent, (1.17f - bib) * 3f)
            }
            if (calico) {
                val patch = ((abs(x) - .71f) / .57f).pow(2) + ((y + .52f) / (if (x < 0) .64f else .49f)).pow(2)
                color = mix(CREAM, if (x < 0) 0x734736 else color, (1.05f - patch) * 8f)
            }
            if (wolf && b > 0) {
                val mask = ((abs(x) - .355f) / .359f).pow(2) + ((y - .128f) / .52f).pow(2)
                color = mix(color, CREAM, max((1.1f - mask) * 5f, (v - .18f) * 10f))
            }
            if (!bunny && b > 0) color = blush(color, x, y)
            Point(x, y, z, color)
        }
        if (hopper) Unit else if (bunny) {
            mesh.sweep(32, 60) { t, a, b ->
                val v = -cos(t * PI_F)
                val r = sin(t * PI_F).pow(.81f)
                val x = .77f * a * r * (1f + .12f * v)
                val y = .105f + .54f * v
                Point(x, y, .35f + .47f * r * b, blush(CREAM, x, y))
            }
        } else if (!sprout) {
            muzzle = oval(0f, .225f, .692f, .292f, .224f, if (wolf) .237f else .161f,
                if (mouse) mix(fur(0f, .2f), CREAM, .6f) else CREAM, rings = 18)
        }
    }

    private fun blush(color: Int, x: Float, y: Float): Int {
        val r = ((abs(x) - .54f) / .184f).pow(2) + ((y - .225f) / .128f).pow(2)
        return mix(color, 0xff718e, .55f * exp(-r))
    }

    private fun ear(side: Float) {
        mesh.part = if (side < 0f) Part.EAR_L else Part.EAR_R
        val outer = if (bunny && side < 0 && look.fur == SORBET) 0xffaac4 else fur(side * .63f, -.8f)
        val inner = if (cat && rose) 0x8ce4ce else if (hopper) PEACH_EAR else 0xffa6b5
        when (look.animal) {
            Animal.BUNNY, Animal.HOPPER -> {
                // Under a Christmas hat the ears lean apart from their roots, clear of the cone between them.
                val (rootX, rootY) = earRoot(look.animal)
                val splay = if (look.santaHat) side * SantaFit.EAR_SPLAY else 0f
                // Roll the rim into the recessed pink part of the ear.
                mesh.sweep(38, 60) { t, a, b ->
                    val v = -cos(PI_F * t)
                    val r = sin(PI_F * t).pow(.84f)
                    val u = .213f * a * r * (1f - .08f * v)
                    val inset = if (b > 0) (1f - (u / .134f).pow(2) - (v / .81f).pow(2)).coerceAtLeast(0f) else 0f
                    val x = side * (.392f - .105f * v) + u - side * rootX
                    val y = -.85f + .33f * v - rootY
                    Point(side * rootX + x * cos(splay) - y * sin(splay), rootY + x * sin(splay) + y * cos(splay), .169f * r * b + .055f - .061f * inset,
                        mix(outer, mix(0xe37e9b, inner, inset * 1.7f), inset * 5f))
                }
            }
            Animal.CAT, Animal.CALICO, Animal.WOLF, Animal.FOX -> {
                for (inside in listOf(false, true)) mesh.sweep(18, 24) { t, a, b ->
                    val v = -cos(PI_F * t)
                    val r = sin(PI_F * t).pow(if (wolf) 1.15f else .85f) * (1f + (if (wolf) .63f else .41f) * v)
                    val w = if (inside) .197f else .322f
                    Point(side * (.66f - .072f * v) + w * r * a,
                        -.742f + (if (inside) .309f else .438f) * v,
                        if (inside) .133f + .148f * r * b else .249f * r * b,
                        if (inside) inner else if (calico && side < 0) 0x734736 else outer)
                }
            }
            Animal.BEAR -> {
                // Small, thick, round ears set wide on the crown.
                val radius = .31f
                val y = -1.18f + radius
                oval(side * .68f, y, -.045f, radius, radius, .22f, outer, rings = 18)
                oval(side * .68f, y, .105f, radius * .6f, radius * .6f, .1f, 0xd9958c, rings = 14)
            }
            Animal.CUB -> {
                // Mouse: big, thin, upright round ears with a pink lining.
                oval(side * .62f, -.78f, -.02f, .35f, .4f, .075f, outer, rings = 18)
                oval(side * .62f, -.76f, .05f, .25f, .3f, .06f, 0xffb3c4, rings = 14)
            }
            Animal.PEAR -> {
                // Hamster: tiny ears tucked right against the head.
                oval(side * .55f, -.72f, .02f, .17f, .19f, .13f, outer, rings = 14)
                oval(side * .55f, -.72f, .1f, .1f, .12f, .07f, 0xffa6b5, rings = 12)
            }
            Animal.SPROUT -> Unit
        }
    }

    private fun face() {
        val eyeZ = if (bunny && !hopper) .763f else .686f
        val noseZ = when {
            hopper -> .725f
            bunny -> .824f
            wolf -> .93f
            else -> .853f
        }
        for (side in listOf(-1f, 1f)) {
            val x = side * .365f
            mesh.part = if (side < 0f) Part.EYE_L else Part.EYE_R
            if (sleeping) {
                // A closed eye: a short downward curve resting on the cheek.
                cord(INK, .024f, rows = 12) { t ->
                    val u = 2f * t - 1f
                    Bend(x + .118f * u, .066f + .05f * (1f - u * u), eyeZ + .03f - .05f * u * u, PI_F / 2,
                        min(1f, sin(PI_F * t) * 5f))
                }
            } else {
                oval(x, .073f, eyeZ, .108f, .132f, .074f, INK, rings = 14)
                oval(x - .033f, .018f, eyeZ + .063f, .024f, .026f, .012f, 0xffffff)
            }
            mesh.part = Part.HEAD
            if (hamster) {
                // Puffy cheeks that stick out past the head.
                oval(side * .62f, .33f, .43f, .31f, .29f, .28f, mix(fur(side * .6f, .33f), CREAM, .5f), rings = 16)
            }
            if (cat || calico || mouse) for (i in -1..1) {
                cord(INK, .016f, rows = 8) { t ->
                    val u = if (side > 0f) t else 1f - t
                    Bend(side * (.674f + .212f * u), .24f + i * (.066f + .049f * u),
                        .547f - .091f * u, -PI_F / 2, min(1f, sin(PI_F * t) * 6f))
                }
            }
            if (wolf) for (i in 0..1) {
                oval(side * (.527f + .058f * i), .217f + .039f * i, .625f - .031f * i,
                    .018f, .013f, .014f, 0x9c5c53)
            }
            if (!sprout) lips += cord(if (hopper) mix(fur(0f, .2f), INK, .3f) else INK, .0195f) { t ->
                val a = .12f + (PI_F - .38f) * t
                val u = .061f * (1f - cos(a))
                Bend(side * u, .242f + .052f * sin(a),
                    noseZ - .009f - (if (bunny) .2f else .67f) * u * u, -side * a)
            }
        }
        if (sprout) {
            smile(.257f, .707f, .127f, .05f)
            return
        }
        if (!hopper) crease = oval(0f, .209f, noseZ - .007f, .018f, .063f, .021f, INK)
        if (mouse) oval(0f, .158f, noseZ + .05f, .068f, .062f, .105f, PINK, rings = 12) // pointed nose
        if (bear) oval(0f, .168f, noseZ + .002f, .13f, .092f, .068f, INK, rings = 12) // big round nose
        val noseColor = if (hopper) INK else if (bunny || cat || calico || fox || mouse || hamster) PINK else INK
        mesh.sweep(12, 20) { t, a, b ->
            val v = -cos(t * PI_F)
            val r = sin(t * PI_F)
            Point(a * r * .092f * (1f - .25f * v), .149f + v * .062f, noseZ + b * r * .058f, noseColor)
        }
    }

    private fun body() {
        mesh.part = Part.BODY
        mesh.sweep(32, 52) { t, a, b ->
            val v = -cos(t * PI_F)
            val r = sin(t * PI_F) * (1f + .175f * v)
            val x = .55f * r * a
            val y = 1.107f + .586f * v
            val coat = if (calico) 0x548b78 else fur(x, y)
            val shadow = ((1.11f - y) * .56f).coerceIn(0f, .26f)
            Point(x, y, .46f * b * r, mix(coat, 0x613452, shadow))
        }
        if (mouse) oval(0f, 1.2f, .3f, .25f, .36f, .2f, mix(fur(0f, 1.2f), CREAM, .7f), rings = 28)
        else if (hamster) oval(0f, 1.2f, .27f, .46f, .5f, .26f, CREAM, rings = 28)
        else if (!calico && !hopper && !bear) oval(0f, 1.177f, .271f, .355f, .426f, .235f, CREAM, rings = 28)
        for (side in listOf(-1f, 1f)) {
            mesh.part = if (side < 0f) Part.ARM_L else Part.ARM_R
            val sleeve = if (calico) CREAM else fur(.59f * side, 1.18f)
            when {
                fox && side < 0f -> {
                    oval(-.559f, 1.015f, .142f, .181f, .341f, .186f, sleeve, 1.31f, 14)
                    oval(-.813f, 1.076f, .211f, .154f, .155f, .153f, CREAM)
                }
                sprout && side > 0f -> {
                    oval(.634f, .931f, .11f, .176f, .354f, .18f, sleeve, .998f, 14)
                    oval(.91f, .741f, .166f, .157f, .174f, .16f, CREAM)
                    oval(.798f, .689f, .21f, .068f, .097f, .081f, CREAM, -.34f)
                }
                else -> {
                    oval(side * .553f, 1.081f, 0f, .175f, .438f, .191f, sleeve, -side * .443f, 14)
                    oval(side * .705f, 1.37f, .032f, .158f, .18f, .177f, if (hopper || bear) sleeve else if (mouse) PEACH_EAR else CREAM, -side * .32f)
                }
            }
            mesh.part = if (side < 0f) Part.FOOT_L else Part.FOOT_R
            val boot = if (calico) CREAM else if (hopper) TANGERINE else if (mouse) mix(fur(.41f * side, 1.78f), PEACH_EAR, .6f) else fur(.41f * side, 1.78f)
            oval(side * .269f, 1.621f, 0f, .231f, .323f, .25f, boot, rings = 14)
            oval(side * .274f, 1.827f, .067f, .248f, .196f, .321f, boot, rings = 14)
        }
    }

    private fun tail() {
        mesh.part = Part.TAIL
        if (sprout) return
        if (mouse) {
            // A long, thin, bare tail that curls up behind.
            cord(0xffa3ad, .062f, rows = 34, sides = 8) { t ->
                val dx = .42f * 4.6f * cos(4.6f * t)
                Bend(.42f * sin(4.6f * t), 1.58f - .95f * t, -.46f - .12f * t, atan2(-dx, -.95f),
                    (1f - .4f * t) * min(1f, min(t * 12f, (1f - t) * 12f)))
            }
            return
        }
        if (!(cat || calico || wolf || fox)) {
            val r = if (bunny) .235f else if (hamster) .09f else .15f
            oval(0f, 1.37f, -.446f, r, r, r, if (bunny && !hopper || hamster) CREAM else fur(0f, 1.37f), rings = 14)
            return
        }
        mesh.sweep(32, 22) { t, a, b ->
            val u = 1f - t
            val angle = 1.43f * u
            val width = if (wolf || fox) .268f else .204f
            val radius = width * sin(PI_F * t).pow(if (wolf) .86f else .5f) * (.72f + u * .64f)
            val base = fur(.6f, 1.48f)
            val color = when {
                calico -> mix(mix(CREAM, base, (u - .31f) * 20f), 0x734736, (u - .68f) * 14f)
                fox -> mix(base, 0xa2e5fa, (u - .72f) * 9f)
                else -> mix(base, CREAM, (u - .61f) * 9f)
            }
            Point(.135f + (.806f + radius * a) * sin(angle), .741f + (.759f + radius * a) * cos(angle),
                -.42f + b * radius, color)
        }
    }

    private fun smile(y: Float, z: Float, width: Float, rise: Float, depth: Float = .01f) {
        lips += cord(INK, .018f) { t ->
            val v = t * 2f - 1f
            Bend(width * v, y - rise * v * v, z - depth * v * v,
                -PI_F / 2f - atan(2f * rise * v / width), min(1f, sin(PI_F * t) * 7f))
        }
    }

    private fun pendant() {
        // Enamel pendant seated on the belly patch.
        oval(0f, 1.066f, .499f, .156f, .188f, .051f, 0xc58c46)
        oval(0f, 1.066f, .543f, .108f, .142f, .058f, 0x00a799)
        oval(-.029f, 1.024f, .596f, .02f, .039f, .01f, CREAM, .54f)
    }

    private fun starFox(portrait: Boolean) {
        // Five tapered points and a puffed centre, pinned to the wand and forehead.
        fun star(x: Float, y: Float, z: Float, r: Float) {
            for (i in 0..4) {
                val a = i * 2f * PI_F / 5f
                oval(x + .449f * r * sin(a), y - .449f * r * cos(a), z,
                    .229f * r, .587f * r, .19f * r, GOLD, a)
            }
            oval(x, y, z, .489f * r, .489f * r, .289f * r, 0xffce4e)
        }
        mesh.part = Part.HEAD
        star(0f, -.468f, .647f, .155f)
        if (portrait) return
        mesh.part = Part.ARM_L
        oval(-.866f, .915f, .327f, .037f, .527f, .037f, 0x905039, -.24f)
        star(-.982f, .454f, .338f, .237f)
    }

    private fun apron() {
        for (s in listOf(-1f, 1f)) {
            oval(.251f * s, .916f, .355f, .048f, .201f, .056f, 0x244732, .09f * s)
            oval(.25f * s, .965f, .402f, .031f, .031f, .025f, GOLD)
        }
        // A tiny cup on the apron.
        oval(.116f, 1.219f, .446f, .073f, .067f, .022f, CREAM)
        oval(.116f, 1.219f, .461f, .042f, .041f, .019f, 0x386548)
        oval(-.023f, 1.23f, .47f, .131f, .118f, .028f, CREAM)
        oval(-.023f, 1.172f, .488f, .123f, .029f, .018f, 0x704331)
    }

    private fun curl() {
        if (hasHat) return
        cord(fur(.155f, -.87f), .204f, rows = 26, sides = 20) { t ->
            val a = -.45f + t * 2.94f
            Bend(.112f - .322f * cos(a), -.63f - .366f * sin(a), .043f,
                a - PI_F, sin(PI_F * t).pow(.52f))
        }
    }

    private fun headphones() {
        val aqua = 0x30cfc7
        // Under a hat (the Christmas one too) the band is worn beneath it: a little thinner and drawn in close to the
        // head, so the hat covers it wherever the two meet and it shows only where the hat does not reach. Drawn over
        // the crown at its full size, it cut across the front of the hat as if the hat sat behind the headphones.
        val band = FriendDress.headband(hasHat)
        cord(aqua, band.radius, rows = 38, sides = 12) { t ->
            val angle = PI_F * t
            Bend(-band.across * cos(angle), .087f - band.up * sin(angle), band.forward + .155f * sin(angle), angle - PI_F)
        }
        for (s in listOf(-1f, 1f)) {
            oval(.968f * s, .116f, .148f, .156f, .297f, .255f, 0x30385a, rings = 14)
            oval(1.077f * s, .116f, .148f, .147f, .265f, .253f, aqua, rings = 14)
            oval(1.196f * s, .116f, .148f, .049f, .152f, .141f, 0xa4f6e6)
        }
    }

    private fun cherries() {
        for (s in listOf(-1f, 1f)) {
            cord(0x30734e, .022f) { t ->
                Bend(.64f + s * .152f * t * t, -.736f + .323f * t, .504f - s * .064f * t, -s * t)
            }
            val x = .64f + s * .152f
            val z = .504f - s * .064f
            oval(x, -.412f, z, .157f, .16f, .148f, 0xee2848, rings = 14)
            oval(x - .048f, -.468f, z + .128f, .027f, .04f, .009f, 0xffb7ae, .6f)
        }
        oval(.514f, -.771f, .501f, .073f, .166f, .058f, 0x57b968, -1.22f)
    }

    private fun bowTie() {
        for (s in listOf(-1f, 1f)) {
            mesh.sweep(18, 22) { t, a, b ->
                val r = sin(t * PI_F).pow(.57f) * (.52f + .71f * t)
                Point(s * (.018f + .373f * t), .876f - s * a * r * .213f, .484f + b * r * .107f, 0x34bba2)
            }
        }
        oval(0f, .876f, .529f, .122f, .119f, .122f, 0xffc34e)
    }

    private fun camera(icon: Boolean) {
        val navy = 0x333356
        if (!icon) for (s in listOf(-1f, 1f)) {
            cord(navy, .033f, rows = 10) { t ->
                Bend(s * (.375f - .173f * t), .684f + .436f * t, .215f + .357f * t, s * .376f)
            }
        }
        // A rounded case, lens barrel, viewfinder and shutter button.
        mesh.sweep(24, 36) { t, a, b ->
            val r = sin(PI_F * t).pow(.38f)
            Point(.37f * r * sign(a) * abs(a).pow(.48f), 1.263f - .239f * cos(t * PI_F),
                .502f + .137f * r * sign(b) * abs(b).pow(.48f), 0xffbd51)
        }
        oval(0f, 1.266f, .64f, .178f, .178f, .069f, CREAM, rings = 16)
        oval(0f, 1.266f, .692f, .136f, .136f, .061f, navy, rings = 14)
        oval(-.034f, 1.227f, .747f, .042f, .042f, .019f, 0x9cdcfb)
        oval(-.245f, 1.142f, .635f, .07f, .044f, .026f, CREAM)
        oval(.212f, 1.036f, .506f, .088f, .06f, .072f, navy)
    }

    private fun balloon(icon: Boolean) {
        val red = 0xf2465f
        // held in the right hand: a string up to a round balloon beside the head
        val bx = if (icon) 0f else 1.02f
        val by = if (icon) -.1f else -.42f
        if (!icon) cord(0x8e6f66, .014f, rows = 18) { t ->
            Bend(.72f + (bx - .72f) * t + .05f * sin(PI_F * t), 1.36f + (by + .36f - 1.36f) * t, .12f, 0f)
        }
        oval(bx, by, .1f, .3f, .36f, .3f, red, rings = 20)
        oval(bx, by + .37f, .1f, .05f, .04f, .05f, 0xc92f49)
        oval(bx - .11f, by - .14f, .34f, .05f, .1f, .02f, 0xffb3bf, .5f)
    }

    private fun cape(icon: Boolean) {
        val red = 0xe8334f
        val lining = 0xb81f3d
        // behind the body, wider at the hem, with a gentle ripple along it
        mesh.sweep(28, 40) { t, a, b ->
            val v = -cos(t * PI_F)
            val down = (v + 1f) / 2f
            val r = sin(t * PI_F).pow(.3f)
            val width = .56f + .52f * down
            val ripple = .035f * down * sin(a * 7f)
            Point(a * width * r, 1.2f + .5f * v, -.56f - .12f * down + b * .07f * r + ripple, if (b > 0f) lining else red)
        }
        // the tie round the neck and its gold clasp
        mesh.sweep(14, 40) { t, a, b ->
            val v = -cos(t * PI_F)
            val r = sin(t * PI_F).pow(.52f)
            Point(a * .56f * r, .8f + .1f * v, b * .5f * r, red)
        }
        oval(0f, .84f, .5f, .1f, .1f, .06f, GOLD, rings = 12)
        if (icon) oval(0f, .84f, .55f, .05f, .05f, .03f, 0xffe38a, rings = 8)
    }

    private fun accessory(icon: Boolean = false) {
        mesh.part = when (look.accessory) {
            Accessory.BOW, Accessory.DAISY, Accessory.HEADPHONES, Accessory.CHERRIES, Accessory.RAINBOW -> Part.HEAD
            else -> Part.BODY
        }
        val x = .658f
        val y = -.543f
        val z = .383f
        when (look.accessory) {
            Accessory.NONE -> Unit
            Accessory.BOW -> {
                for (s in listOf(-1f, 1f)) {
                    oval(x + s * .151f, y + s * .05f, z - s * .052f, .149f, .178f, .113f, CHERRY, .32f)
                    oval(x + s * .081f, y + .141f, z - .025f, .084f, .174f, .071f, 0xdf2f5a, -s * .46f)
                }
                oval(x, y, z + .089f, .104f, .101f, .095f, 0xff6780)
            }
            Accessory.DAISY -> {
                for (i in 0..7) {
                    val angle = PI_F * i / 4
                    oval(x - .176f * sin(angle), y + .176f * cos(angle), z,
                        .091f, .139f, .095f, 0xfff8e9, angle)
                }
                oval(x, y, z + .068f, .131f, .131f, .111f, GOLD)
            }
            Accessory.HEADPHONES -> headphones()
            Accessory.CHERRIES -> cherries()
            Accessory.BOW_TIE -> bowTie()
            Accessory.CAMERA -> camera(icon)
            Accessory.WINGS -> wings(icon)
            Accessory.BELL -> bell()
            Accessory.RAINBOW -> rainbow()
            Accessory.SATCHEL -> satchel(icon)
            Accessory.STAR_MEDAL -> starMedal(look.fur)
            Accessory.BALLOON -> balloon(icon)
            Accessory.HERO_CAPE -> cape(icon)
            Accessory.SCARF -> {
                val neck = .805f
                val width = .574f
                val depth = width * .876f
                mesh.sweep(18, 48) { t, a, b ->
                    val v = -cos(t * PI_F)
                    val r = sin(t * PI_F).pow(.52f)
                    Point(a * width * r, neck + .157f * v - .031f * a * r, b * depth * r, CHERRY)
                }
                oval(.358f, neck + .301f, depth - .046f, .121f, .33f, .091f, CHERRY, -.29f)
                oval(.24f, neck + .037f, depth - .041f, .151f, .153f, .129f, 0xff5e70)
            }
        }
    }

    private fun portrait() {
        mesh.part = Part.HEAD
        head()
        ear(-1f)
        ear(1f)
        mesh.part = Part.HEAD
        face()
        mesh.face = FaceRig(this, look.animal, lips, muzzle, crease)
        when (look.animal) {
            Animal.SPROUT -> curl()
            Animal.PEAR -> {
                if (!hasHat) oval(0f, -.875f, .1f, .27f, .3f, .24f, fur(0f, -.85f), .0f, 14) // soft top-knot
            }
            else -> Unit
        }
    }

    // The ring uses the same sculpted heads and accessories as the large preview.
    fun iconMesh(): ToyMesh {
        when {
            look.hat == Hat.SPORT_BAND -> sportBand(Accent.DEFAULT and 0xFFFFFF)
            look.hat != Hat.NONE -> hat(look.hat)
            look.glasses != Glasses.NONE -> eyewear(look.glasses, wolf, icon = true)
            look.accessory != Accessory.NONE -> accessory(icon = true)
            else -> {
                portrait()
                if (calico) hat(Hat.BEANIE)
                if (fox) starFox(portrait = true)
            }
        }
        mesh.shadeContacts()
        return mesh
    }

    /** Head and headwear only, eyes closed; frame it with [ToyMesh.thumbnail]. */
    fun sleepingHead(): ToyMesh {
        portrait()
        hat(look.hat)
        if (look.hat == Hat.SPORT_BAND) sportBand(look.fur)
        mesh.part = Part.HEAD
        eyewear(look.glasses, wolf)
        mesh.shadeContacts()
        return mesh
    }

    /** [champion] dresses the figure for Maths Champion: a headband and a medal instead of any hat or extra. */
    fun build(champion: Boolean = false): ToyMesh {
        portrait()
        body()
        tail()
        mesh.part = Part.BODY
        if (champion) {
            championGear(look.fur)
            mesh.shadeContacts()
            return mesh
        }
        when (look.animal) {
            Animal.WOLF -> if (look.accessory !in overTheTummy) pendant()
            Animal.FOX -> starFox(portrait = false)
            Animal.CALICO -> if (look.accessory != Accessory.SATCHEL) apron()
            else -> Unit
        }
        mesh.part = Part.HEAD
        val day = look.occasion
        if (!festiveHat || !seasonalHat(day!!, look.fur, bunny)) {
            hat(look.hat)
            if (look.hat == Hat.SPORT_BAND) sportBand(look.fur)
            mesh.part = Part.HEAD
        }
        // heart glasses for Valentine's, unless she already wears a pair
        eyewear(if (day == com.bunnyos.occasions.Occasion.VALENTINES && look.glasses == Glasses.NONE) Glasses.HEART else look.glasses, wolf)
        // what she holds on the day takes the place of anything else in front of her tummy
        val holding = day != null && day != com.bunnyos.occasions.Occasion.FESTIVE
        if (!holding || look.accessory !in overTheTummy) accessory()
        if (holding) {
            mesh.part = Part.BODY
            seasonalProp(day!!, look.fur)
        }
        mesh.shadeContacts()
        return mesh
    }
}

/** The pure rules of what a Friend wears together. */
internal object FriendDress {
    /**
     * The headphones' band over the head: its thickness, how far it reaches out to the sides and up over the crown,
     * and how far forward it sits. Under a hat it is worn beneath it, thinner and close to the head.
     */
    data class Headband(val radius: Float, val across: Float, val up: Float, val forward: Float)

    val OVER_THE_HEAD = Headband(.076f, 1.024f, .94f, .175f)
    val UNDER_A_HAT = Headband(.046f, .995f, .83f, .13f)

    fun headband(hatOn: Boolean): Headband = if (hatOn) UNDER_A_HAT else OVER_THE_HEAD

    /** Whether a [look] has something on its head that the headphones' band would cut across. */
    fun hatOn(look: Look): Boolean =
        look.hat !in listOf(Hat.NONE, Hat.SPORT_BAND, Hat.FLOWER_CROWN) || (look.occasion != null && !look.keepHat && look.occasion != com.bunnyos.occasions.Occasion.VALENTINES)
}
