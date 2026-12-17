package com.bunnyos.voice

import com.bunnyos.friends.Accessory
import com.bunnyos.friends.Animal
import com.bunnyos.friends.Glasses
import com.bunnyos.friends.Hat
import com.bunnyos.game.GamesWorld
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import kotlin.random.Random

class ActionRouterTest {
    // Thursday 17 December 2026, 10:05.
    private val at = LocalDateTime.of(2026, 12, 17, 10, 5)
    private fun router(friend: String = "BUNNY", now: LocalDateTime = at) =
        ActionRouter({ now }, { friend }, Random(7))

    private val r = router()
    private fun local(text: String, router: ActionRouter = r): RouteResult.Local {
        val result = router.route(text)
        assertTrue("'$text' should be handled locally but was $result", result is RouteResult.Local)
        return result as RouteResult.Local
    }
    private fun effect(text: String) = local(text).effect
    private fun cloud(text: String) = assertEquals("'$text'", RouteResult.Cloud, r.route(text))

    // ---- time and date --------------------------------------------------------------------

    @Test fun tellsTheTime() = assertEquals("It is ten oh five in the morning.", local("what time is it").reply)
    @Test fun timeWithNameAndPlease() = assertEquals("It is ten oh five in the morning.", local("hey bunny, what's the time please?").reply)
    @Test fun timePoliteFiller() = assertEquals("It is ten oh five in the morning.", local("um can you tell me the time").reply)
    @Test fun timeShoutedWithNoise() = assertEquals("It is ten oh five in the morning.", local("WHAT TIME IS IT RIGHT NOW!!").reply)
    @Test fun timeAtNight() =
        assertEquals("It is three o'clock in the afternoon.", local("what time is it", router(now = at.withHour(15).withMinute(0))).reply)
    @Test fun tellsTheDay() = assertTrue(local("what day is it today").reply.contains("Thursday, December 17th"))

    // ---- timers ---------------------------------------------------------------------------

    @Test fun timerMinutes() {
        val l = local("set a timer for five minutes")
        assertEquals(LocalEffect.SetTimer(300), l.effect)
        assertEquals("Okay! Timer for five minutes.", l.reply)
    }
    @Test fun timerShortForm() = assertEquals(LocalEffect.SetTimer(600), effect("ten minute timer"))
    @Test fun timerHoursAndMinutes() = assertEquals(LocalEffect.SetTimer(5400), effect("start a timer for one hour and thirty minutes"))
    @Test fun timerSeconds() = assertEquals(LocalEffect.SetTimer(90), effect("set a timer for ninety seconds"))
    @Test fun timerHalfAnHour() = assertEquals(LocalEffect.SetTimer(1800), effect("timer for half an hour"))
    @Test fun timerNoisy() = assertEquals(LocalEffect.SetTimer(1500), effect("um uh set a timer for uh twenty five minutes please"))
    @Test fun timerAMinute() = assertEquals(LocalEffect.SetTimer(60), effect("set a timer for a minute"))
    @Test fun timerAndAHalf() = assertEquals(LocalEffect.SetTimer(150), effect("set a timer for 2 and a half minutes"))
    @Test fun timerWithoutDurationAsks() {
        val l = local("set a timer")
        assertNull(l.effect)
        assertTrue(l.reply.startsWith("For how long"))
    }
    @Test fun timerTooLongIsRefusedGently() {
        val l = local("set a timer for thirty hours")
        assertNull(l.effect)
        assertTrue(l.reply.contains("too long"))
    }
    @Test fun timerForSomethingElseGoesToCloud() = cloud("set a timer for my pizza")

    // ---- alarms ---------------------------------------------------------------------------

    @Test fun alarmNextOccurrenceWithoutAmPm() = assertEquals(LocalEffect.SetAlarm(19, 30), effect("set an alarm for seven thirty"))
    @Test fun alarmWithAm() = assertEquals(LocalEffect.SetAlarm(7, 0), effect("set an alarm for 7 am"))
    @Test fun alarmHalfPast() = assertEquals(LocalEffect.SetAlarm(6, 30), effect("wake me up at half past six in the morning"))
    @Test fun alarmQuarterTo() = assertEquals(LocalEffect.SetAlarm(19, 45), effect("alarm for quarter to eight pm"))
    @Test fun alarmOClock() = assertEquals(LocalEffect.SetAlarm(21, 0), effect("set an alarm for nine o'clock"))
    @Test fun alarmTomorrowMorningWhenEarlierPassed() =
        assertEquals(LocalEffect.SetAlarm(7, 15), local("set an alarm for seven fifteen", router(now = at.withHour(23))).effect)
    @Test fun alarmInMinutesIsATimer() = assertEquals(LocalEffect.SetTimer(600), effect("set an alarm in ten minutes"))
    @Test fun alarmNonsenseGoesToCloud() { cloud("set an alarm for banana"); cloud("set an alarm for 25 pm") }
    @Test fun alarmWithoutTimeAsks() = assertNull(local("set an alarm").effect)
    @Test fun alarmsPageIsNotAnAlarm() = assertEquals(LocalEffect.OpenPage("alarms"), effect("open the alarms"))

    // ---- pages and games ------------------------------------------------------------------

    @Test fun opensWeather() = assertEquals(LocalEffect.OpenPage("weather"), effect("open the weather"))
    @Test fun weatherQuestion() = assertEquals(LocalEffect.OpenPage("weather"), effect("what is the weather like"))
    @Test fun showsCompass() = assertEquals(LocalEffect.OpenPage("compass"), effect("show me the compass"))
    @Test fun playsMusic() = assertEquals(LocalEffect.OpenPage("music"), effect("play some music please"))
    @Test fun wantsAGame() = assertEquals(LocalEffect.OpenPage("games"), effect("i want to play a game"))
    @Test fun opensOneGame() = assertEquals(LocalEffect.OpenGame(GamesWorld.SKI), effect("let's play ski"))
    @Test fun opensMazeByPage() = assertEquals(LocalEffect.OpenGame(GamesWorld.MAZE), effect("go to the maze game"))
    @Test fun opensEightBall() = assertEquals(LocalEffect.OpenPage("magic-eight-ball"), effect("take me to the magic eight ball"))
    @Test fun boredOpensGames() = assertEquals(LocalEffect.OpenPage("games"), effect("I'm bored"))
    @Test fun bareWordWorks() = assertEquals(LocalEffect.OpenPage("compass"), effect("compass"))

    // ---- wardrobe -------------------------------------------------------------------------

    @Test fun putsOnACrown() = assertEquals(LocalEffect.Dress(DressSlot.HAT, "CROWN"), effect("put on a crown"))
    @Test fun wearsSunglasses() = assertEquals(LocalEffect.Dress(DressSlot.GLASSES, "SUNGLASSES"), effect("wear sunglasses"))
    @Test fun takesOffHat() = assertEquals(LocalEffect.Dress(DressSlot.HAT, "NONE"), effect("take off your hat"))
    @Test fun putCrownOn() = assertEquals(LocalEffect.Dress(DressSlot.HAT, "CROWN"), effect("put the crown on"))
    @Test fun genericHatAsksWhich() {
        val l = local("wear a hat")
        assertNull(l.effect)
        assertTrue(l.reply.startsWith("Which hat"))
    }

    // ---- jokes and friendly lines ---------------------------------------------------------

    @Test fun tellsAJoke() {
        val l = local("tell me a joke")
        assertTrue(l.reply in RouterContent.JOKES + RouterContent.JOKES_BY_FRIEND.getValue("BUNNY"))
        assertNull(l.effect)
    }
    @Test fun jokesDoNotRepeatBackToBack() {
        val router = router()
        var previous = ""
        repeat(60) {
            val joke = local("another joke", router).reply
            assertNotEquals(previous, joke)
            previous = joke
        }
    }
    @Test fun enoughAuthoredJokesAndLines() {
        assertTrue(RouterContent.JOKES.size >= 25)
        assertEquals(RouterContent.JOKES.size, RouterContent.JOKES.toSet().size)
        assertTrue(RouterContent.CHEER.size >= 10)
        assertTrue(RouterContent.FALLBACKS.size >= 5)
        for (animal in Animal.entries) assertTrue("${animal.name} jokes", RouterContent.JOKES_BY_FRIEND[animal.name].orEmpty().size >= 2)
        for (animal in Animal.entries) assertTrue("${animal.name} flavour", animal.name in RouterContent.FLAVOUR)
    }
    @Test fun saysHelloInCharacter() {
        assertEquals("Hop hop! Hello!", local("hello").reply)
        assertEquals("Meow! Hello!", local("hello", router("CAT")).reply)
        assertEquals("Hop hop! Hello!", local("hi bunny").reply)
        assertEquals("Hop hop! Hello!", local("hello hello").reply)
    }
    @Test fun saysGoodbye() = assertEquals("Hop along now! Goodbye!", local("goodbye").reply)
    @Test fun saysItsName() {
        assertEquals("I am Bunny, your friend!", local("what is your name").reply)
        assertEquals("I am Pear Bear, your friend!", local("who are you", router("PEAR")).reply)
    }
    @Test fun howAreYou() = assertTrue(local("how are you").reply in RouterContent.HOW_ARE_YOU)
    @Test fun stopIsSilent() {
        assertEquals(RouteResult.Local("", LocalEffect.StopSpeaking), r.route("stop"))
        assertEquals(RouteResult.Local("", LocalEffect.StopSpeaking), r.route("be quiet please"))
        assertEquals(RouteResult.Local("", LocalEffect.StopSpeaking), r.route("Shhh"))
    }
    @Test fun thanksAndGoodNight() {
        assertTrue(local("thank you bunny").reply in RouterContent.THANKS)
        assertTrue(local("good night").reply in RouterContent.GOOD_NIGHT)
    }
    @Test fun whatCanYouDo() = assertEquals(RouterContent.CAPABILITIES, local("what can you do").reply)
    @Test fun fallbackIsFriendly() = assertTrue(r.fallback() in RouterContent.FALLBACKS)

    // ---- near misses and noise ------------------------------------------------------------

    @Test fun nearMissesGoToCloud() {
        cloud("what time does the zoo open")
        cloud("tell me a joke about dinosaurs")
        cloud("tell me a story")
        cloud("what is the capital of france")
        cloud("play hide and seek")
        cloud("why is the sky blue")
        cloud("show me the weather in paris")
        cloud("i like pizza")
        cloud("open the door")
        cloud("wear a crown to the party tomorrow")
        cloud("stop the music and tell me about frogs")
        cloud("hello how was school today")
    }
    @Test fun helpIsNeverAJoke() { cloud("help"); cloud("help me") }
    @Test fun longRamblingGoesToCloud() =
        cloud("so yesterday we went to the park and my brother fell in the pond and then we had ice cream and it was very good")
    @Test fun silenceAsksAgain() {
        assertTrue(local("").reply in RouterContent.DID_NOT_HEAR)
        assertTrue(local("uh um").reply in RouterContent.DID_NOT_HEAR)
    }
    @Test fun punctuationAndCaseDoNotMatter() = assertEquals(local("what time is it").reply, local("  WHAT'S... the   TIME?!  ").reply)

    // ---- text normalising and tables ------------------------------------------------------

    @Test fun numberWordsBecomeDigits() {
        assertEquals(listOf("25"), SpeechText.words("twenty five"))
        assertEquals(listOf("7", "05"), SpeechText.words("seven oh five"))
        assertEquals(listOf("7", "30"), SpeechText.words("seven thirty"))
        assertEquals(listOf("105"), SpeechText.words("one hundred and five"))
        assertEquals(listOf("7", "pm"), SpeechText.words("7pm"))
        assertEquals(listOf("7", "pm"), SpeechText.words("7 p.m."))
        assertEquals(listOf("7", "30"), SpeechText.words("7:30"))
    }
    @Test fun fillersAreStripped() =
        assertEquals(listOf("what", "time", "is", "it"), SpeechText.clean("Um, hey bunny, what time is it please"))
    @Test fun phraseTablesAreConsistentWithTheApp() {
        PhraseTable.intent(listOf("stop")) // builds the indexes; throws on conflicting phrases
        assertEquals(LocalEffect.StopSpeaking, (r.route("stop") as RouteResult.Local).effect)
        val hats = PhraseTable.WEARABLES.filter { it.slot == DressSlot.HAT }.map { it.item }.toSet()
        val glasses = PhraseTable.WEARABLES.filter { it.slot == DressSlot.GLASSES }.map { it.item }.toSet()
        val extras = PhraseTable.WEARABLES.filter { it.slot == DressSlot.ACCESSORY }.map { it.item }.toSet()
        assertEquals(Hat.entries.map { it.name }.toSet() - "NONE", hats)
        assertEquals(Glasses.entries.map { it.name }.toSet() - "NONE", glasses)
        assertEquals(Accessory.entries.map { it.name }.toSet() - "NONE", extras)
    }
    @Test fun everyGameIsReachable() {
        val games = PhraseTable.TARGETS.map { it.effect }.filterIsInstance<LocalEffect.OpenGame>().map { it.game }.toSet()
        assertEquals((0 until GamesWorld.PAGES).toSet(), games)
    }
    @Test fun timerBecomesAnExistingAlarm() {
        val alarm = LocalEffect.SetTimer(300).toAlarm("timer-1", 1_000_000L)
        assertEquals(1_300_000L, alarm.snoozedUntil)
        assertEquals(false, alarm.enabled)
        val set = LocalEffect.SetAlarm(7, 30).toAlarm("a1")
        assertEquals("07:30", set.timeText)
    }
}
