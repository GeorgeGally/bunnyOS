package com.bunnyos.friends.face

import com.bunnyos.friends.*
import com.bunnyos.friends.Mood
import com.bunnyos.voice.MouthPose
import com.bunnyos.voice.SpeechEnvelope
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class FriendFaceControllerTest {
    private class FakeClock(var ms: Long = 0, var playing: Boolean = true) : PlaybackClock {
        override fun positionMs() = ms
    }
    private val frame = 16L
    private fun controller() = FriendFaceController(FriendBrain(Random(5)))
    private fun FriendFaceController.run(ms: Long, clock: FakeClock? = null, each: () -> Unit = {}) {
        for (i in 0 until ms / frame) { if (clock?.playing == true) clock.ms += frame; update(frame.toFloat()); each() }
    }
    private val FriendFaceController.open get() = mouth[Mouth.OPEN]
    private val long = VisemeTimeline(listOf(VisemeEvent(0, Viseme.A)), 60_000)

    @Test fun mouthFollowsThePlayerNotTheWallClock() {
        val f = controller(); val clock = FakeClock(-1, playing = false)
        f.speak(VisemeTimeline(listOf(VisemeEvent(0, Viseme.A), VisemeEvent(1000, Viseme.CLOSED)), 2000), clock)
        f.run(500)
        assertEquals("still buffering", 0f, f.open, 0f)
        clock.ms = 0; clock.playing = true
        f.run(400, clock)
        assertEquals(Viseme.A.shape[Mouth.OPEN], f.open, .005f)
        clock.ms = 1200 // seek forward
        f.run(160, clock)
        assertEquals(0f, f.open, .005f)
        clock.ms = 100 // and back
        f.run(160, clock)
        assertEquals(Viseme.A.shape[Mouth.OPEN], f.open, .005f)
    }

    @Test fun pausedOrStarvedAudioRestsTheMouthAndResumes() {
        val f = controller(); val clock = FakeClock()
        f.speak(long, clock); f.run(400, clock)
        clock.playing = false
        f.run(96, clock)
        assertTrue("a short stutter holds the shape", f.open > .2f)
        f.run(500, clock)
        assertArrayEquals(Viseme.REST.shape, f.mouth, 0f)
        assertTrue("paused, not finished", f.speaking)
        clock.playing = true
        f.run(300, clock)
        assertTrue(f.open > .2f)
    }

    @Test fun speechEndsByItselfEvenIfThePlayerStopsShort() {
        for (stop in listOf(500L, 420L)) {
            val f = controller(); val clock = FakeClock()
            f.speak(VisemeTimeline(listOf(VisemeEvent(0, Viseme.A)), 500), clock)
            f.run(1500, clock) { if (clock.ms >= stop) { clock.ms = stop; clock.playing = false } }
            assertFalse("stopped at $stop", f.speaking)
            assertEquals(FaceState.IDLE, f.state)
            assertArrayEquals(Viseme.REST.shape, f.mouth, 0f)
        }
    }

    @Test fun smoothingLimitsEveryChannelEvenAcrossJumps() {
        val m = MouthSmoother()
        for (next in Viseme.entries + Viseme.entries.reversed()) repeat(3) {
            val before = m.now.copyOf()
            m.step(next.shape, 16f)
            for (c in before.indices) assertTrue(abs(m.now[c] - before[c]) <= Mouth.range[c] * (16f / MouthSmoother.FULL_MS + .005f))
        }
        repeat(30) { m.step(Viseme.REST.shape, 16f) }
        assertArrayEquals("lands exactly", Viseme.REST.shape, m.now, 0f)
        assertFalse(m.moving)
    }

    @Test fun loudnessDrivesTheMouthWhenThereIsNoTimeline() {
        val rate = 16000
        val pcm = ShortArray(rate) { i -> if (i in rate / 4 until rate * 3 / 4) (sin(i * .09) * 18000).toInt().toShort() else 0 }
        val f = controller(); val clock = FakeClock()
        f.speak(SpeechEnvelope.fromPcm(pcm, rate), rate, clock)
        f.run(160, clock); assertEquals("silence", 0f, f.open, 0f)
        f.run(400, clock); assertTrue("voice ${f.open}", f.open > .1f)
        f.run(400, clock); assertEquals("silence again", 0f, f.open, 0f)

        var loud = 0f; var round = 0f
        val live = controller(); val t = FakeClock()
        live.speak(SpeechLevel { _, _ -> MouthPose(loud, round) }, rate, t)
        var last = -1f
        for (step in 0..4) { loud = step / 4f; live.run(200, t); assertTrue(live.open > last); last = live.open }
        val wide = live.mouth[Mouth.WIDTH]
        round = 1f; live.run(200, t)
        assertTrue("round vowels are narrower", live.mouth[Mouth.WIDTH] < wide * .7f)
        live.stopSpeaking(); live.run(300)
        assertArrayEquals(Viseme.REST.shape, live.mouth, 0f)
    }

    @Test fun statesEaseInAndIdleReturnsToTheSculptedFace() {
        val f = controller(); val rig = Rig()
        fun pose(state: FaceState): Rig { f.setState(state); f.run(1500); f.apply(rig); return rig }
        assertTrue("taller eyes", pose(FaceState.LISTENING)[Part.EYE_L, Ch.SX] > 1.02f)
        pose(FaceState.THINKING)
        // the eyes wander while thinking, but stay up and on the side the pose looks to
        assertTrue("eyes up and aside", rig[Part.EYE_L, Ch.TY] < -.03f && rig[Part.EYE_L, Ch.TX] > .005f)
        assertTrue("small o", f.mouth[Mouth.WIDTH] < .5f)
        pose(FaceState.HAPPY); assertTrue(f.open > .15f)
        f.setState(FaceState.SURPRISED)
        val before = f.open; f.update(16f)
        assertTrue("no jump", abs(f.open - before) < .08f)
        pose(FaceState.IDLE)
        assertArrayEquals(Viseme.REST.shape, f.mouth, 0f)
        assertEquals(0f, rig[Part.EYE_L, Ch.TX], 0f)
        assertEquals(1f, rig[Part.EYE_L, Ch.SX], 0f)
    }

    @Test fun thinkingRaisesAPawToTheChinWithinAFewFramesAndLowersItAgain() {
        val f = controller(); val rig = Rig().also { it.fit(Animal.BUNNY) }
        fun arm(): Float { f.apply(rig); return rig[Part.ARM_R, Ch.RX] }
        f.run(400)
        assertEquals("arms hang before", 0f, arm(), 0f)
        f.setState(FaceState.THINKING)
        f.run(160)
        assertTrue("paw is up in ~150 ms", arm() > ThinkingLoop.ARM_FORWARD * .8f)
        f.run(3000)
        assertEquals("held there", ThinkingLoop.ARM_FORWARD, arm(), .06f)
        assertTrue("paw comes in to the chin", rig[Part.ARM_R, Ch.RZ] > .3f)
        f.setState(FaceState.IDLE)
        f.run(1500)
        assertEquals("back down", 0f, arm(), 0f)
        assertEquals(0f, rig[Part.ARM_L, Ch.RX], 0f)
    }

    @Test fun thinkingUsesTheFreeArm() {
        val f = controller(); val rig = Rig().also { it.fit(Animal.SPROUT) }
        f.setState(FaceState.THINKING); f.run(1000); f.apply(rig)
        assertTrue("sprout waves its right, so the left thinks", rig[Part.ARM_L, Ch.RX] > .5f && rig[Part.ARM_L, Ch.RZ] < -.3f)
        assertEquals(0f, rig[Part.ARM_R, Ch.RX], 0f)
    }

    @Test fun anotherStateInterruptsSpeechAndSpeechInterruptsAnother() {
        val f = controller(); val clock = FakeClock()
        f.setState(FaceState.THINKING); f.speak(long, clock)
        assertEquals(FaceState.SPEAKING, f.state)
        f.run(300, clock); assertTrue(f.open > .2f)
        f.setState(FaceState.LISTENING)
        assertFalse(f.speaking)
        f.run(300, clock); assertEquals(0f, f.open, 0f)
        f.stopSpeaking()
        assertEquals("nothing to stop", FaceState.LISTENING, f.state)
    }

    @Test fun ambientClosesTheMouthAtOnce() {
        val f = controller(); val clock = FakeClock()
        f.speak(long, clock); f.run(300, clock)
        f.settle()
        assertArrayEquals(Viseme.REST.shape, f.mouth, 0f)
        assertFalse(f.speaking)
        assertEquals(FaceState.IDLE, f.state)
    }

    @Test fun conversationKeepsItAwakeAndCalmAndOnlySpeechNeedsEveryFrame() {
        val f = controller()
        f.setState(FaceState.LISTENING)
        var fidgets = 0
        f.run(60_000) { if (f.brain.reaction != null) fidgets++ }
        assertEquals(0, fidgets)
        assertEquals(0f, f.brain.sleep, 0f)
        var busy = 0; var n = 0
        f.run(10_000) { n++; if (f.mood == Mood.BUSY) busy++ }
        assertTrue("listening is mostly still: $busy of $n", busy < n * .7f)
        f.speak(long, FakeClock())
        assertEquals(Mood.BUSY, f.mood)
    }

    @Test fun blinksComeAtUnevenIntervalsWithTheOddPair() {
        val b = BlinkScheduler(Random(11))
        val starts = mutableListOf<Float>()
        var t = 0f; var shut = false
        while (t < 3600f) { b.step(.01f); t += .01f; if (b.amount > 0f && !shut) starts += t; shut = b.amount > 0f }
        val gaps = starts.zipWithNext { a, c -> c - a - BlinkScheduler.SECONDS }
        val (pairs, singles) = gaps.partition { it < 1f }
        assertTrue(pairs.all { abs(it - BlinkScheduler.PAUSE) < .05f })
        assertTrue("${singles.min()}..${singles.max()}", singles.min() >= 2.45f && singles.max() <= 6.05f)
        assertEquals("uniform", 4.25f, singles.average().toFloat(), .2f)
        assertTrue("spread", singles.min() < 2.8f && singles.max() > 5.7f)
        assertTrue("some pairs: ${pairs.size} of ${gaps.size}", pairs.size in gaps.size / 15..gaps.size / 4)
        assertTrue("never three", gaps.zipWithNext().none { (a, c) -> a < 1f && c < 1f })
    }

    @Test fun everyFriendMovesOnlyItsFaceAndComesBackExactly() {
        val size = 200; val rgb = IntArray(size * size); val depth = FloatArray(rgb.size)
        for (animal in Animal.entries) {
            val toy = FriendModel(Look(animal, 0xff9ebf, Accessory.SCARF, Hat.CAP)).build()
            val face = toy.face!!
            fun draw(shape: FloatArray, arc: Float = 0f): IntArray {
                face.pose(shape, arc); toy.render(0f, size, rgb, depth); return rgb.copyOf()
            }
            val rest = draw(Viseme.REST.shape)
            val seen = mutableSetOf(rest.contentHashCode())
            for (v in Viseme.entries - Viseme.REST) {
                val now = draw(v.shape)
                assertTrue("$animal $v", seen.add(now.contentHashCode()))
                // below the cap's brim and above the scarf, between the cheeks
                val moved = now.indices.filter { now[it] != rest[it] }
                assertTrue("$animal $v stays in the muzzle", moved.all { it % size in size * 38 / 100..size * 62 / 100 && it / size in size * 36 / 100..size * 57 / 100 })
            }
            assertTrue("$animal grin", seen.add(draw(Viseme.REST.shape, 1f).contentHashCode()))
            assertArrayEquals("$animal returns", rest, draw(Viseme.REST.shape))
        }
    }

    @Test fun talkingAllocatesNothing() {
        // ThreadMXBean is not in android.jar, so reach it by name
        val bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
        val bytes = Class.forName("com.sun.management.ThreadMXBean").getMethod("getThreadAllocatedBytes", Long::class.java)
        fun used() = bytes.invoke(bean, Thread.currentThread().id) as Long
        val f = controller(); val clock = FakeClock(); val rig = Rig()
        val toy = FriendModel(Look(Animal.CAT, 0xff9ebf)).build()
        f.speak(VisemeTimeline.fromText("Happy bunnies eat very big purple berries. ".repeat(8), 30_000), clock)
        fun frames(n: Int) { for (i in 0 until n) { clock.ms += 16; f.update(16f); f.apply(rig); f.shape(toy) } }
        frames(600)
        val before = used(); frames(600); val each = (used() - before) / 600
        assertTrue("$each bytes a frame", each < 400)
    }
}
