package com.bunnyos.friends

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class FriendBrainTest {
    private fun brain(seed: Int = 7) = FriendBrain(Random(seed))

    /** Step the brain for [seconds] at 60 Hz and write the pose each frame, as the page does. */
    private fun FriendBrain.run(seconds: Float, rig: Rig = Rig()): Rig {
        var t = 0f
        while (t < seconds) { update(1f / 60f); apply(rig); t += 1f / 60f }
        return rig
    }

    @Test fun springSettlesOnItsTargetAndOvershootsFirst() {
        val s = Spring(3f, .3f)
        var peak = 0f
        repeat(240) { s.step(1f, 1f / 60f); peak = maxOf(peak, s.x) }
        assertEquals(1f, s.x, 1e-2f)
        assertTrue("underdamped spring should overshoot, peak $peak", peak > 1.1f)
    }

    @Test fun springStaysFiniteForHugeSteps() {
        val s = Spring(3.8f, .22f)
        repeat(20) { s.step(1f, 5f) }
        assertTrue(s.x.isFinite() && s.v.isFinite())
        assertEquals(1f, s.x, .05f)
    }

    @Test fun restPoseIsTheIdentity() {
        val rig = Rig()
        for (p in 0 until Part.COUNT) {
            val m = rig.world
            val o = p * 12
            assertEquals(1f, m[o], 1e-6f); assertEquals(1f, m[o + 5], 1e-6f); assertEquals(1f, m[o + 10], 1e-6f)
            assertEquals(0f, m[o + 3], 1e-6f); assertEquals(0f, m[o + 7], 1e-6f); assertEquals(0f, m[o + 11], 1e-6f)
        }
    }

    @Test fun aBoneTurnsAboutItsPivotAndCarriesItsChildren() {
        val rig = Rig()
        rig[Part.HEAD, Ch.RZ] = .5f
        rig.solve()
        fun move(part: Int, x: Float, y: Float, z: Float): FloatArray {
            val m = rig.world; val o = part * 12
            return floatArrayOf(m[o] * x + m[o + 1] * y + m[o + 2] * z + m[o + 3],
                m[o + 4] * x + m[o + 5] * y + m[o + 6] * z + m[o + 7],
                m[o + 8] * x + m[o + 9] * y + m[o + 10] * z + m[o + 11])
        }
        val neck = move(Part.HEAD, 0f, Part.pivot[Part.HEAD * 3 + 1], 0f)
        assertEquals(0f, neck[0], 1e-5f)
        assertEquals(Part.pivot[Part.HEAD * 3 + 1], neck[1], 1e-5f)
        // the top of the head leans right, and an ear (a child) goes with it
        assertTrue(move(Part.HEAD, 0f, -.8f, 0f)[0] > .2f)
        assertTrue(move(Part.EAR_R, .5f, -.9f, 0f)[0] > .5f + .2f)
        // the body is untouched
        assertEquals(0f, move(Part.BODY, 0f, 1f, 0f)[0], 1e-6f)
    }

    @Test fun tiltingLeansBodyAndHeadTheSameWayAndHeadLeadsIt() {
        val right = brain(); right.tilt(.8f, 0f)
        val rig = Rig()
        right.update(1f / 60f); right.apply(rig)
        val early = rig[Part.BODY, Ch.RZ]
        assertTrue("one frame must not snap to the tilt, was $early", early < .05f)
        right.run(1.5f, rig)
        assertTrue(rig[Part.BODY, Ch.RZ] > .12f)
        val left = brain(); left.tilt(-.8f, 0f)
        left.run(1.5f, rig)
        assertTrue(rig[Part.BODY, Ch.RZ] < -.12f)
    }

    @Test fun tiltIsClampedAndRelaxesWhenLevelled() {
        val b = brain(); b.tilt(5f, -9f)
        val rig = b.run(2f)
        assertTrue(abs(rig[Part.BODY, Ch.RZ]) < .5f && abs(rig[Part.HEAD, Ch.RX]) < 1f)
        b.tilt(0f, 0f)
        b.run(3f, rig)
        assertEquals(0f, rig[Part.BODY, Ch.RZ], .03f)
    }

    @Test fun earsLagTheHeadAndSettleBack() {
        val b = brain(); b.run(1f)
        val rig = Rig()
        b.tilt(.9f, 0f)
        var worstEar = 0f
        var t = 0f
        while (t < .5f) { b.update(1f / 60f); b.apply(rig); worstEar = minOf(worstEar, rig[Part.EAR_R, Ch.RZ] - .12f); t += 1f / 60f }
        // while the head swings right the right ear trails to the left of where it hangs at rest
        assertTrue("ear should trail the head, got $worstEar", worstEar < -.01f)
        b.run(4f, rig)
        assertEquals(.12f, rig[Part.EAR_R, Ch.RZ], .1f)
    }

    @Test fun tapChoiceDependsOnZoneNeverRepeatsAndTicklesWhenRapid() {
        for (zone in Zone.entries) {
            val pool = if (zone == Zone.HEAD) Reactions.headTaps else Reactions.bodyTaps
            val seen = mutableSetOf<Reaction>()
            for (last in pool + null) for (roll in 0 until 50) {
                val r = Reactions.forTap(zone, 1, false, last, roll)
                assertNotEquals(last, r)
                assertTrue(r in pool)
                seen += r
            }
            assertEquals(pool.toSet(), seen)
        }
        assertEquals(Reaction.GIGGLE, Reactions.forTap(Zone.BODY, Reactions.RAPID_TAPS, false, null, 0))
        assertEquals(Reaction.STARTLE, Reactions.forTap(Zone.HEAD, 1, true, null, 0))
        assertEquals(Zone.HEAD, Reactions.zoneAt(-.4f))
        assertEquals(Zone.BODY, Reactions.zoneAt(.6f))
    }

    @Test fun tapsPlayDifferentReactionsInARow() {
        val b = brain()
        val played = mutableListOf<Reaction?>()
        repeat(6) { b.tap(0f, -.3f); played += b.reaction; b.run(2f) }
        assertTrue(played.all { it != null })
        assertTrue(played.zipWithNext().all { (a, c) -> a != c })
        assertTrue(played.toSet().size >= 3)
    }

    @Test fun doubleTapJumpsLongPressHugsAndShakeMakesItDizzy() {
        val b = brain()
        b.doubleTap(); assertEquals(Reaction.JUMP, b.reaction)
        var peak = 0f
        var t = 0f
        while (t < 1.2f) { b.update(1f / 60f); peak = maxOf(peak, b.hop); t += 1f / 60f }
        assertTrue("a jump leaves the floor, peak $peak", peak > .3f)
        assertNull(b.reaction)
        b.longPress(); assertEquals(Reaction.HUG, b.reaction)
        b.run(3f) // still held: stays a hug
        assertEquals(Reaction.HUG, b.reaction)
        b.longPressEnd(); b.run(1.2f)
        assertNull(b.reaction)
        b.shake(); assertEquals(Reaction.DIZZY, b.reaction)
        b.tap(0f, 0f); assertEquals("dizzy is not interrupted", Reaction.DIZZY, b.reaction)
        b.run(Reaction.DIZZY.seconds + .2f)
        assertNull(b.reaction)
    }

    @Test fun crownDetentsWhileTurningCarryTheTurnOnAndItEndsFacingFront() {
        val b = brain()
        val rig = Rig()
        var prev = 0f
        var furthest = 0f
        var t = 0f
        // a detent every 110 ms for 1.5 s, as when the crown is rolled
        var nextDetent = 0f
        while (t < 1.5f) {
            if (t >= nextDetent) { b.crown(1); nextDetent += .11f }
            b.update(1f / 60f); b.apply(rig)
            val spin = rig[Part.ROOT, Ch.RY]
            assertTrue("turned back from $prev to $spin at $t s", spin >= prev - 1e-4f)
            prev = spin; furthest = maxOf(furthest, spin)
            t += 1f / 60f
        }
        assertTrue("kept turning past one turn, got $furthest", furthest > 2f * Math.PI.toFloat())
        b.run(3f, rig)
        val left = rig[Part.ROOT, Ch.RY].mod(2f * Math.PI.toFloat())
        assertTrue("faces front again, off by $left", minOf(left, 2f * Math.PI.toFloat() - left) < .02f)
    }

    @Test fun everyReactionIsFiniteAndReturnsToRest() {
        for (reaction in Reaction.entries) {
            val b = brain()
            b.play(reaction)
            assertEquals(reaction, b.reaction)
            val rig = Rig()
            var t = 0f
            while (t < reaction.seconds + 3f) {
                b.update(1f / 60f); b.apply(rig)
                assertTrue("$reaction produced a bad pose", rig.pose.all { it.isFinite() } && rig.world.all { it.isFinite() })
                t += 1f / 60f
            }
            assertNull("$reaction ended", b.reaction)
            assertEquals("$reaction hop", 0f, b.hop, 1e-6f)
            assertEquals("$reaction roll", 0f, rig[Part.BODY, Ch.RZ], .05f)
        }
    }

    @Test fun leftAloneItBlinksLooksAroundAndBreathes() {
        val b = brain()
        val rig = Rig()
        var minOpen = 1f
        var minBreath = 2f
        var maxBreath = 0f
        var yaw = 0f
        var t = 0f
        while (t < 9f) {
            b.tilt(0f, 0f)
            b.update(1f / 60f); b.apply(rig)
            minOpen = minOf(minOpen, b.eyeOpen)
            minBreath = minOf(minBreath, rig[Part.BODY, Ch.SY]); maxBreath = maxOf(maxBreath, rig[Part.BODY, Ch.SY])
            yaw = maxOf(yaw, abs(rig[Part.HEAD, Ch.RY]))
            t += 1f / 60f
        }
        assertTrue("it should have blinked, min $minOpen", minOpen < .4f)
        assertTrue("it should breathe", maxBreath - minBreath > .01f)
        assertTrue("it should look around, yaw $yaw", yaw > .03f)
    }

    @Test fun nothingHappeningMakesItSleepyThenAsleepAndATouchWakesIt() {
        val b = brain()
        b.run(DRY)
        assertTrue("drowsy by ${FriendBrain.DROWSY_AFTER}s: ${b.sleep}", b.sleep in .05f..1f)
        b.run(FriendBrain.SLEEP_AFTER)
        assertTrue(b.sleep > .95f)
        assertTrue("eyes shut, was ${b.eyeOpen}", b.eyeOpen <= .1f)
        assertEquals(Mood.ASLEEP, b.mood)
        b.tap(0f, 0f)
        assertEquals(Reaction.STARTLE, b.reaction)
        b.run(3f)
        assertTrue("awake again, sleep ${b.sleep}", b.sleep < .3f)
        assertNotEquals(Mood.ASLEEP, b.mood)
    }

    @Test fun nightSendsItToSleepSooner() {
        val day = brain(); day.run(FriendBrain.SLEEP_AFTER * .6f)
        val night = brain(); night.night = true; night.run(FriendBrain.SLEEP_AFTER * .6f)
        assertTrue(night.sleep > day.sleep + .3f)
    }

    @Test fun movingTheWristKeepsItAwakeButHoldingStillDoesNot() {
        val moving = brain()
        var t = 0f
        while (t < 60f) { moving.tilt(if ((t * 2f).toInt() % 2 == 0) .5f else -.5f, 0f); moving.update(1f / 60f); t += 1f / 60f }
        assertTrue(moving.sleep < .2f)
        val still = brain(); still.tilt(.5f, 0f); still.run(60f)
        assertTrue(still.sleep > .9f)
    }

    @Test fun poseFiltersSensorNoise() {
        // a trembling wrist (±.03 around level) leaves the friend upright
        val b = brain(); val rig = Rig()
        var worst = 0f
        var t = 0f
        while (t < 3f) {
            b.tilt(if ((t * 60).toInt() % 2 == 0) .03f else -.03f, 0f)
            b.update(1f / 60f); b.apply(rig)
            worst = maxOf(worst, abs(rig[Part.BODY, Ch.RZ]))
            t += 1f / 60f
        }
        assertTrue("trembling moved the body by $worst", worst < .02f)
    }

    @Test fun posingMovesOnlyTheBonesAskedFor() {
        val look = Look(Animal.BEAR, 0x85ceff, Accessory.NONE)
        val toy = FriendModel(look).build()
        val side = 160
        val rgb = IntArray(side * side)
        val depth = FloatArray(side * side)
        fun draw(rig: Rig) = IntArray(side * side).also { toy.render(rig, side, rgb, depth, TOY_TOP, TOY_BOTTOM); rgb.copyInto(it) }
        val rest = draw(Rig())
        assertTrue(rest.count { it != 0 } > 4000)
        val nod = Rig().also { it[Part.HEAD, Ch.RZ] = .6f; it.solve() }
        val posed = draw(nod)
        assertFalse(rest.contentEquals(posed))
        // the feet are on the lowest fifth of the frame, and a nod does not touch them
        val feet = (side * 4 / 5) * side until side * side
        assertTrue(feet.all { rest[it] == posed[it] })
        // a blink hides the eyes, which is a different picture again
        val blink = Rig().also { it[Part.EYE_L, Ch.SY] = .06f; it[Part.EYE_R, Ch.SY] = .06f; it.solve() }
        assertFalse(rest.contentEquals(draw(blink)))
        // the old turntable path still works and turns the whole figure
        val turned = IntArray(side * side).also { toy.render(.8f, side, rgb, depth); rgb.copyInto(it) }
        assertFalse(rest.contentEquals(turned))
    }

    companion object {
        private val DRY = FriendBrain.DROWSY_AFTER + 5f
    }

    @Test fun stepsMakeItWalkThenCalmWhenTheyStop() {
        val b = brain()
        b.run(1f)
        assertEquals(0f, b.walkAmount, 1e-6f)
        repeat(6) { b.step(); b.run(.5f) }
        assertTrue("walking, ${b.walkAmount}", b.walkAmount > .8f)
        assertTrue(b.hop > 0f || b.walkAmount > .8f)
        b.run(6f)
        assertEquals(0f, b.walkAmount, 1e-3f)
        assertEquals(Mood.IDLE, b.mood.takeIf { it != Mood.BUSY } ?: Mood.IDLE)
    }

    @Test fun walkAlternatesTheFeetBobsTheBodyAndComesBackToRest() {
        val b = brain()
        val rig = Rig().also { it.fit(Animal.FOX) }
        b.run(.2f, rig)
        repeat(6) { b.step(); b.run(.5f, rig) }
        var leftHigh = false; var rightHigh = false; var bobbed = false
        var t = 0f
        while (t < 2f) {
            b.step(); b.run(.5f / 30f, rig); t += .5f / 30f
            val l = -rig[Part.FOOT_L, Ch.TY]; val r = -rig[Part.FOOT_R, Ch.TY]
            // one foot is in the air while the other is planted
            if (l > .03f) { leftHigh = true; assertTrue("right planted, $r", r < .03f) }
            if (r > .03f) { rightHigh = true; assertTrue("left planted, $l", l < .03f) }
            if (rig[Part.BODY, Ch.TY] < -.03f) bobbed = true
            for (i in rig.pose.indices) assertTrue(rig.pose[i].isFinite())
            // no bone ever leaves its joint: arms and feet stay within a stride's reach
            assertTrue(abs(rig[Part.ARM_L, Ch.RX]) < .7f && abs(rig[Part.FOOT_L, Ch.RX]) < .5f)
        }
        assertTrue("both feet lift in turn", leftHigh && rightHigh)
        assertTrue("the body bobs", bobbed)
        b.run(8f, rig)
        for (part in listOf(Part.FOOT_L, Part.FOOT_R, Part.TAIL)) {
            assertEquals(0f, rig[part, Ch.TY], 1e-4f)
            assertEquals(0f, rig[part, Ch.RX], 1e-4f)
        }
        assertEquals(0f, rig[Part.BODY, Ch.TY], 1e-4f)
        assertEquals(0f, rig[Part.TAIL, Ch.RY], 1e-4f)
    }

    @Test fun everyFriendSeatsItsJointsInsideItsBody() {
        for (animal in Animal.values()) {
            val rig = Rig().also { it.fit(animal) }
            // the legs hang from inside the torso, the shoulders sit at its edge
            for (foot in listOf(Part.FOOT_L, Part.FOOT_R)) assertTrue(rig.pivot[foot * 3 + 1] in 1.4f..1.7f)
            for (arm in listOf(Part.ARM_L, Part.ARM_R)) assertTrue(rig.pivot[arm * 3 + 1] in .6f..1.2f)
            assertTrue(abs(rig.pivot[Part.TAIL * 3 + 2]) in .3f..0.45f)
        }
    }

    @Test fun twoStepsAreNotAWalk() {
        val b = brain()
        b.step(); b.run(.5f); b.step(); b.run(1f)
        assertEquals(0f, b.walkAmount, 1e-6f)
    }

    @Test fun conversationIgnoresShakesAndSteps() {
        val b = brain()
        b.engaged = true
        b.shake(); b.jolt()
        repeat(6) { b.step(); b.run(.3f) }
        assertNull(b.reaction)
        assertEquals(0f, b.walkAmount, 1e-6f)
    }

    @Test fun shakeMakesItDizzyWithSwirlingEyesThatSettle() {
        val b = brain()
        b.shake()
        assertEquals(Reaction.DIZZY, b.reaction)
        var swirl = 0f; var wide = 0f
        var t = 0f
        while (t < 1.5f) { b.update(1f / 60f); swirl = maxOf(swirl, abs(b.eyeGazeX)); wide = maxOf(wide, b.eyeWide); t += 1f / 60f }
        assertTrue(swirl > .01f && wide > .05f)
        b.run(3f)
        assertNull(b.reaction)
        assertEquals(0f, b.eyeGazeX, 1e-6f)
        assertEquals(0f, b.eyeWide, 1e-6f)
    }

    @Test fun liftLeapsLandsAndTicksOnce() {
        val b = brain()
        b.run(.5f)
        b.lift(); assertEquals(Reaction.LEAP, b.reaction)
        var peak = 0f
        var t = 0f
        val rig = Rig()
        while (t < Reaction.LEAP.seconds + .1f) { b.update(1f / 60f); b.apply(rig); peak = maxOf(peak, b.hop); t += 1f / 60f }
        assertTrue("hop $peak", peak > .2f && peak < .45f)
        assertEquals(1, b.landings)
        assertNull(b.reaction)
    }

    @Test fun liftYieldsToShakeAndChat() {
        val b = brain()
        b.shake(); b.lift(); assertEquals(Reaction.DIZZY, b.reaction)
        val c = brain(); c.engaged = true; c.lift(); assertNull(c.reaction)
    }
}
