package com.bunnyos.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every title here is invented. */
class SongRequestsTest {
    private val titles = listOf(
        "Dinosaur Stomp", "The Wobbly Teapot Song", "Bunny Hop Hooray", "Dancing Bear", "Seven Sleepy Snails",
        "Rainy Day Boots (Official Video)", "Rocket Socks", "Outside With You",
    )
    private var on = false
    private val router = ActionRouter(songs = { titles }, musicOn = { on })

    private fun result(text: String, r: ActionRouter = router) = r.route(text).also { assertTrue("'$text' gave $it", it is RouteResult.Local) } as RouteResult.Local
    private fun effect(text: String) = result(text).effect
    private fun any(vararg phrases: String) = phrases.forEach { assertEquals("'$it'", RouteResult.Local(SongRequests.HERE, LocalEffect.PlaySong(null)), result(it)) }
    private fun song(title: String, vararg phrases: String) = phrases.forEach { assertEquals("'$it'", RouteResult.Local(SongRequests.FOUND, LocalEffect.PlaySong(title)), result(it)) }
    private fun does(command: MusicCommand, vararg phrases: String) = phrases.forEach { assertEquals("'$it'", LocalEffect.Music(command), effect(it)) }
    private fun cloud(vararg phrases: String) = phrases.forEach { assertEquals("'$it'", RouteResult.Cloud, router.route(it)) }

    @Test fun playsAnySong() = any(
        "play a song", "play music", "play some music please", "play something", "can you play a song", "hey bunny, play me a song!",
        "can you play me some music please", "put on some music", "put some music on", "I want to hear a song", "I want to listen to music",
        "can I listen to a song", "sing a song", "sing me a song", "I want music", "music", "a song please", "start the music",
        "turn on the music", "play a happy song", "play my favourite song", "play music with me", "let's hear some music",
        "could you play a song for me please", "play one of my songs", "can we have some music", "play songs",
    )

    @Test fun playsASongByName() {
        song("Dinosaur Stomp", "play dinosaur stomp", "play the dinosaur song", "can you play dinosaur stomp please", "play the song dinosaur stomp",
            "play a song called dinosaur stomp", "I want to hear dinosaur stomp", "put on dinosaur stomp", "sing dinosaur stomp")
        song("The Wobbly Teapot Song", "play the wobbly teapot song", "play wobbly teapot", "play the teapot song")
        song("Seven Sleepy Snails", "play seven sleepy snails", "play 7 sleepy snails")
        song("Rainy Day Boots (Official Video)", "play rainy day boots")
    }

    @Test fun aTitleHeardRoughlyStillMatches() {
        song("Dinosaur Stomp", "play dinosaurs stomp", "play dino saur stomp", "play dinosaur stamp")
        song("The Wobbly Teapot Song", "play wobbly tea pot")
        song("Rocket Socks", "play rocket sock")
    }

    @Test fun aTitleMayHoldAFriendsName() {
        song("Bunny Hop Hooray", "play bunny hop hooray", "hey bunny play bunny hop hooray")
        song("Dancing Bear", "play dancing bear", "play the dancing bear song")
    }

    @Test fun aSongThatIsNotThereGetsAnother() =
        assertEquals(RouteResult.Local(SongRequests.OTHER, LocalEffect.PlaySong(null)), result("play the purple elephant song"))

    @Test fun steersTheMusic() {
        does(MusicCommand.NEXT, "next song", "next", "skip this song", "play the next song", "play another song", "can you play a different song")
        does(MusicCommand.PREVIOUS, "previous song", "play the last song", "go back to the last song")
        does(MusicCommand.PAUSE, "pause", "pause the music", "stop the music", "stop the music please", "turn off the music", "turn the music off", "stop playing")
        does(MusicCommand.RESUME, "resume", "turn the music on", "keep playing", "continue the music", "unpause")
        does(MusicCommand.LOUDER, "louder", "turn it up", "volume up", "turn the music up", "make it louder")
        does(MusicCommand.QUIETER, "quieter", "turn it down", "volume down", "turn down the music", "too loud")
    }

    @Test fun stopMeansTheMusicOnlyWhileItPlays() {
        assertEquals(LocalEffect.StopSpeaking, effect("stop"))
        on = true
        does(MusicCommand.PAUSE, "stop", "be quiet")
    }

    @Test fun otherRequestsAreLeftAlone() {
        assertEquals(LocalEffect.OpenPage("music"), effect("open the music"))
        assertEquals(LocalEffect.OpenPage("games"), effect("play a game"))
        assertEquals(LocalEffect.OpenGame(com.bunnyos.game.GamesWorld.MATHS_CHAMPION), effect("play the rocket game"))
        assertEquals(LocalEffect.Dress(DressSlot.HAT, "CROWN"), effect("put on a crown"))
        assertEquals(LocalEffect.CancelTimer, effect("stop the timer"))
        cloud("can I have a music box", "play hide and seek", "play outside", "play with me", "I like music", "what is your favourite song", "why do birds sing",
            "stop the music and tell me about frogs", "who made the first song", "what do dinosaurs eat", "I have a dinosaur")
    }

    @Test fun repliesNeverNameTheSong() {
        for (t in titles) assertFalse(t, result("play $t").reply.contains(t.split(' ')[1], ignoreCase = true))
    }

    @Test fun withNoSongsAtAllAnyStillWorks() {
        val bare = ActionRouter()
        assertEquals(LocalEffect.PlaySong(null), result("play a song", bare).effect)
        assertEquals(RouteResult.Cloud, bare.route("play dinosaur stomp"))
    }

    @Test fun shortWordsMustBeTheSame() {
        assertEquals(0.0, SongMatch.alike("cat", "hat"), 0.0)
        assertNull(SongMatch.best(listOf(listOf("cat")), listOf("Hat Parade"), sure = true))
    }
}
