package com.bunnyos.voice

import com.bunnyos.friends.Accessory
import com.bunnyos.friends.Animal
import com.bunnyos.friends.Glasses
import com.bunnyos.friends.Hat
import com.bunnyos.game.GamesWorld
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun everyMinuteOfTheDayIsAWholeSentence() {
        val shape = Regex("It is (\\w+) (o'clock|oh \\w+|[\\w-]+) (in the morning|in the afternoon|in the evening|at night)\\.")
        for (h in 0..23) for (m in 0..59) {
            val reply = local("what time is it", router(now = at.withHour(h).withMinute(m))).reply
            assertTrue(reply, shape.matches(reply))
        }
    }
    @Test fun timeIsToldAsItIsNow() {
        fun told(h: Int, m: Int) = local("what's the time", router(now = at.withHour(h).withMinute(m))).reply
        assertEquals("It is six twenty in the evening.", told(18, 20))
        assertEquals("It is twelve oh one at night.", told(0, 1))
        assertEquals("It is twelve o'clock in the afternoon.", told(12, 0))
        assertEquals("It is nine fifty-nine at night.", told(21, 59))
    }
    @Test fun timeAndDayAreOnlySaidWhole() {
        for (p in listOf("what's the time", "what time is it", "what is the time", "tell me the time", "what day is it"))
            assertTrue(p, local(p).whole)
        assertFalse(local("tell me a joke").whole)
    }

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
        assertEquals(LocalEffect.OpenPage("timer"), l.effect)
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
    @Test fun alarmWithoutTimeAsks() = assertEquals(LocalEffect.OpenPage("alarms"), effect("set an alarm"))
    @Test fun alarmsPageIsNotAnAlarm() = assertEquals(LocalEffect.OpenPage("alarms"), effect("open the alarms"))

    // ---- pages and games ------------------------------------------------------------------

    @Test fun opensWeather() = assertEquals(LocalEffect.OpenPage("weather"), effect("open the weather"))
    @Test fun weatherQuestion() = assertEquals(LocalEffect.OpenPage("weather"), effect("what is the weather like"))
    @Test fun showsCompass() = assertEquals(LocalEffect.OpenPage("compass"), effect("show me the compass"))
    @Test fun wantsAGame() = assertEquals(LocalEffect.OpenPage("games"), effect("i want to play a game"))
    @Test fun opensOneGame() = assertEquals(LocalEffect.OpenGame(GamesWorld.SKI), effect("let's play ski"))
    @Test fun opensMazeByPage() = assertEquals(LocalEffect.OpenGame(GamesWorld.MAZE), effect("go to the maze game"))
    @Test fun opensEightBall() = assertEquals(LocalEffect.OpenGame(GamesWorld.EIGHT_BALL), effect("take me to the magic eight ball"))
    @Test fun boredOpensGames() = assertEquals(LocalEffect.OpenPage("games"), effect("I'm bored"))
    @Test fun bareWordWorks() = assertEquals(LocalEffect.OpenPage("compass"), effect("compass"))

    // ---- spoken requests that open things -------------------------------------------------

    private fun opens(page: String, vararg phrases: String) = phrases.forEach { assertEquals("'$it'", LocalEffect.OpenPage(page), effect(it)) }
    private fun plays(game: Int, vararg phrases: String) = phrases.forEach { assertEquals("'$it'", LocalEffect.OpenGame(game), effect(it)) }

    @Test fun compassPhrases() = opens("compass", "open the compass", "can you open the compass please", "show me the compass", "which way is north")
    @Test fun whereAmIOpensLocation() = opens("location", "where am I", "Where am I right now?", "show my location", "hey bunny where am i", "find me")
    @Test fun weatherPhrases() = opens("weather", "what's the weather", "what is the weather today", "how's the weather", "is it raining", "I want to see the weather", "um open the weather please")
    @Test fun stepsPhrases() = opens("steps", "how many steps", "how many steps have I taken", "how many steps today", "show my steps")
    @Test fun heartPhrases() = opens("heart", "show my heart rate", "what is my heart rate", "check my pulse", "open the heart")
    @Test fun colourPhrases() = opens("colour", "change my colour", "change my color", "pick a colour", "can you change the colour")
    @Test fun musicPhrases() = opens("music", "open the music", "show me the music", "go to music", "music player")
    @Test fun gamesPhrases() = opens("games", "play a game", "open the games", "I want to play a game", "let's play a game", "something to play")
    @Test fun goHomePhrases() = opens("friend", "go home", "go back", "take me home", "back home", "go to the home screen", "home")
    @Test fun clockFacePhrases() {
        opens("clock", "open the clock", "show me the clock")
        opens("alarms", "open the alarms", "show my alarms")
        opens("timer", "open the timer", "show me the timer", "start a timer")
        opens("stopwatch", "open the stopwatch", "start the stopwatch", "stopwatch")
    }
    @Test fun everyGameByName() {
        plays(GamesWorld.SKI, "play the ski game", "play ski", "let's play the skiing game")
        plays(GamesWorld.POCKET_MEMORY, "play pocket memory", "play peekaboo", "play the memory game")
        plays(GamesWorld.RACE, "play race", "play the racing game", "let's play the car game")
        plays(GamesWorld.PUDDLE_HOP, "play puddle hop", "play the puddle game", "play the hopping game", "play the jumping game", "play hurdles", "play the hurdle game")
        plays(GamesWorld.MAZE, "play the maze", "open the maze game")
        plays(GamesWorld.OOTD, "play dress up", "play the dress up game")
        plays(GamesWorld.ORBIT, "play orbit", "play the orbit game", "play the planet game")
        plays(GamesWorld.EIGHT_BALL, "play the magic eight ball", "open the magic eight ball", "play the 8 ball")
        plays(GamesWorld.MATHS_CHAMPION, "play maths champion", "play the math champion game", "open maths champion",
            "play moonshot", "play the math race", "play maths race", "play the rocket game")
        plays(GamesWorld.ZOO, "open the zoo", "go to the zoo", "take me to the zoo", "play the zoo game", "show me the zoo", "zoo")
    }
    @Test fun settingAnAlarmForSevenFromNoon() = assertEquals(LocalEffect.SetAlarm(19, 0), effect("set an alarm for seven"))
    @Test fun timerForFiveMinutesWithFiller() = assertEquals(LocalEffect.SetTimer(300), effect("hey bunny can you start a timer for five minutes please"))
    @Test fun stopTheTimerCancelsIt() {
        for (p in listOf("stop the timer", "cancel the timer", "cancel my timer", "turn off the timer")) assertEquals("'$p'", LocalEffect.CancelTimer, effect(p))
    }
    @Test fun stopAloneStillOnlyStopsSpeaking() = assertEquals(LocalEffect.StopSpeaking, effect("stop"))
    @Test fun openQuestionsStillGoToTheCloud() {
        cloud("why is the sky blue")
        cloud("how do airplanes fly")
        cloud("what is the biggest animal in the sea")
        cloud("who is the president")
    }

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
        assertEquals("I am Hamster, your friend!", local("who are you", router("PEAR")).reply)
    }
    @Test fun theChildsOwnNameIsAskedOfTheGateway() = listOf("what's my name", "what is my name?", "who am i", "do you know my name").forEach(::cloud)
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
