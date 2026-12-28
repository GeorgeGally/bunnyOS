package com.bunnyos.voice

import com.bunnyos.music.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every title and artist here is invented. */
class SongRequestsTest {
    private val titles = listOf(
        "Dinosaur Stomp", "The Wobbly Teapot Song", "Bunny Hop Hooray", "Dancing Bear", "Seven Sleepy Snails",
        "Rainy Day Boots (Official Video)", "Rocket Socks", "Outside With You",
    )
    private var on = false
    private val router = ActionRouter(songs = { titles.map { Track(it, it, "", 0L) } }, musicOn = { on })

    private fun result(text: String, r: ActionRouter = router) = r.route(text).also { assertTrue("'$text' gave $it", it is RouteResult.Local) } as RouteResult.Local
    private fun effect(text: String) = result(text).effect
    private fun any(vararg phrases: String) = phrases.forEach { assertEquals("'$it'", RouteResult.Local(SongRequests.HERE, LocalEffect.PlaySong(null)), result(it)) }
    private fun song(title: String, vararg phrases: String) = phrases.forEach { assertEquals("'$it'", RouteResult.Local(SongRequests.HERE, LocalEffect.PlaySong(title)), result(it)) }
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

    // ---- artists, albums and file names

    private val shelf = listOf(
        Track("a.mp3", "Dinosaur Stomp", "The Wobbling Teapots", 0L, album = "Jelly Parade"),
        Track("b.mp3", "Rocket Socks", "Mirabel Quickfoot", 0L),
        Track("c.mp3", "Snail Mail (Zed Remix)", "Mirabel Quickfoot feat. DJ Crumpet", 0L),
        Track("d.mp3", "Moon Bakery", "Zoë Ñandú", 0L),
        Track("e.mp3", "Puddle / F.G.Marlow", "Various Disc9", 0L),
        Track("f.mp3", "Gloop", "Gloop", 0L),
        Track("g.mp3", "Crayon Rain", "Gloop", 0L),
        Track("h.mp3", "Cloud Boots", "Q.Z.B.", 0L),
        Track("The Noodle Knights - Soup Castle.mp3", "Track 07", "", 0L),
        Track("bunny-00000000-0000-4000-8000-000000000000.m4a", "Forty Winks to Mend Your Kite", "Otto & the Tin Whistles", 0L),
    )
    private val band = ActionRouter(songs = { shelf })
    private fun plays(id: String, vararg phrases: String) = phrases.forEach { assertEquals("'$it'", RouteResult.Local(SongRequests.HERE, LocalEffect.PlaySong(id)), result(it, band)) }
    private fun missing(vararg phrases: String) = phrases.forEach { assertEquals("'$it'", RouteResult.Local(SongRequests.NOT_FOUND, null), result(it, band)) }

    @Test fun playsByArtist() {
        plays("a.mp3", "play the wobbling teapots", "Play the Wobbling Teapots.", "play some wobbling teapots", "play wobbling teapot", "play a wobbling teapots song",
            "play something by the wobbling teapots", "play songs by the wobbling teapots", "can you play some music by the wobbling teapots please",
            "I want to hear the wobbling teapots", "play the band wobbling teapots", "put on the wobbling teapots", "play me some of the wobbling teapots", "play the wobbly teapots")
        plays("b.mp3", "play mirabel quickfoot", "play mirabel", "play quick foot", "play miracle quickfoot", "play anything from mirabel quickfoot")
        plays("c.mp3", "play dj crumpet", "play snail mail by mirabel quickfoot")
        plays("h.mp3", "play qzb", "play q z b")
        plays("bunny-00000000-0000-4000-8000-000000000000.m4a", "play otto and the tin whistles", "play tin whistles", "play 40 winks", "play forty winks to mend your kite")
    }

    @Test fun accentsDoNotMatter() = plays("d.mp3", "play zoe nandu", "play Zoë Ñandú", "play zoe")

    @Test fun playsByAlbumFileNameOrPartOfATitle() {
        plays("a.mp3", "play jelly parade", "play the album jelly parade", "play dinosaur")
        plays("The Noodle Knights - Soup Castle.mp3", "play the noodle knights", "play soup castle", "play soup")
        plays("e.mp3", "play fg marlow", "play f g marlow")
        plays("c.mp3", "play zed remix")
    }

    @Test fun aSongNamedLikeItsBandComesFirst() = plays("f.mp3", "play gloop", "play some gloop", "play gloop by gloop")

    @Test fun whatIsNotThereIsSaidKindly() = missing("play the purple elephants", "play purple elephant", "play the purple elephant song", "play something by the purple elephants",
        "play 00000000", "play unknown")

    @Test fun shallIPlaySomethingElse() {
        for (yes in listOf("yes", "Yes please!", "okay", "yeah", "please", "sure")) {
            missing("play the purple elephants")
            assertEquals(yes, LocalEffect.PlaySong(null), effect2(yes))
        }
        missing("play the purple elephants")
        assertEquals(RouteResult.Local("Okay!", null), band.route("no thank you"))
        assertEquals("only straight after she asked", RouteResult.Cloud, band.route("yes"))
        missing("play the purple elephants")
        plays("f.mp3", "play gloop")
        assertEquals(RouteResult.Cloud, band.route("yes"))
    }
    private fun effect2(text: String) = result(text, band).effect

    @Test fun gamesAndTalkAreNotMusic() {
        for (t in listOf("play hide and seek", "play outside", "play with me", "play chess with me", "play tag", "play pretend", "I want to hear a story",
            "I like the wobbling teapots", "who are the wobbling teapots", "I want to hear about dinosaurs")) assertEquals(t, RouteResult.Cloud, band.route(t))
    }

    @Test fun everyAppAndGameNameOpensItAndNeverPlaysMusic() {
        // songs that share words with the apps must not win either
        val tricky = ActionRouter(songs = { PhraseTable.TARGETS.mapIndexed { i, t -> Track("$i.mp3", "${t.aliases[0]} boogie", t.label, 0L) } })
        val wrong = mutableListOf<String>()
        for (t in PhraseTable.TARGETS) {
            if (t.effect == LocalEffect.OpenPage("music")) continue
            val name = t.label.removePrefix("the ").removePrefix("your ").let { when (it) { "where you are" -> "location"; "friend" -> "my friend"; else -> it } }
            for (lead in listOf("give me the", "give me", "show me the", "open the", "open", "I want the", "I want", "can I have the", "take me to the", "go to the", "play the", "play")) for (r in listOf(band, tricky)) {
                val got = r.route("$lead $name")
                if ((got as? RouteResult.Local)?.effect != t.effect) wrong += "$lead $name -> $got"
            }
            assertEquals(name, t.effect, tricky.song(name).effect)
        }
        assertEquals(emptyList<String>(), wrong)
        for (say in listOf("Give me the Magic 8 Ball", "give me the magic eight ball", "play the magic 8 ball", "Give me the Magic 8-Ball."))
            assertEquals(say, LocalEffect.OpenGame(com.bunnyos.game.GamesWorld.EIGHT_BALL), effect2(say))
        assertEquals(LocalEffect.OpenPage("games"), effect2("show me the games"))
        assertEquals(LocalEffect.OpenPage("music"), effect2("show me the music"))
        assertEquals(LocalEffect.PlaySong(null), effect2("give me a song"))
    }

    @Test fun whatTheChatHeardIsLookedForHere() {
        fun ask(q: String) = band.song(q)
        assertEquals(LocalEffect.PlaySong("a.mp3"), ask("The Wobbling Teapots").effect)
        assertEquals(LocalEffect.PlaySong("b.mp3"), ask("Rocket Socks by Mirabel Quickfoot").effect)
        assertEquals(LocalEffect.PlaySong("b.mp3"), ask("can you put on mirabel quickfoot for me").effect)
        for (any in listOf("", "a song", "music", "something")) assertEquals(any, LocalEffect.PlaySong(null), ask(any).effect)
        assertEquals(RouteResult.Local(SongRequests.NOT_FOUND, null), ask("The Purple Elephants"))
        assertEquals(LocalEffect.PlaySong(null), effect2("yes"))
    }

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
        assertEquals(SongRequests.NOT_FOUND, result("play dinosaur stomp", bare).reply)
    }

    @Test fun shortWordsMustBeTheSame() {
        assertEquals(0.0, SongMatch.alike("cat", "hat"), 0.0)
        assertNull(SongMatch.best(listOf(listOf("cat")), listOf(Track("x", "Hat Parade", "", 0L)), sure = true))
    }
}
