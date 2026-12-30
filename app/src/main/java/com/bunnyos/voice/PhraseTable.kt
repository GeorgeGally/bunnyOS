package com.bunnyos.voice

import com.bunnyos.LITTLE_NOTES_PAGE_ID
import com.bunnyos.game.GamesWorld

/**
 * The data the router matches against. To teach the Friend a new phrase, add a line here: phrases
 * are written naturally and run through the same cleaning as speech (lowercase, no punctuation,
 * number words as digits, fillers and the friend's name dropped), and must then match the whole
 * utterance, so a longer sentence that merely contains a phrase goes to the cloud instead.
 */
internal enum class Intent {
    TIME, DATE, JOKE, HELLO, GOODBYE, GOOD_NIGHT, STOP, NAME, HOW_ARE_YOU, THANKS, LOVE,
    CAPABILITIES, CHEER, ACK, PRESENT, BORED,
}

internal object PhraseTable {
    private val PHRASES: Map<Intent, List<String>> = mapOf(
        Intent.TIME to listOf(
            "what time is it", "what is the time", "tell me the time", "tell me what time it is", "time",
            "the time", "what time do you have", "do you know the time", "have you got the time",
            "what is the time now", "tell me the time", "what time is it there",
        ),
        Intent.DATE to listOf(
            "what day is it", "what is the day", "what day is today", "what is the date",
            "what is todays date", "what is the date today", "which day is it", "tell me the day",
            "what date is it", "which date is it", "tell me the date", "do you know the date", "do you know what day it is",
            "tell me what day it is", "what day of the week is it", "what day is this",
        ),
        Intent.JOKE to listOf(
            "tell me a joke", "joke", "a joke", "jokes", "tell a joke", "tell me jokes", "tell me another joke",
            "another joke", "another one", "one more joke", "make me laugh", "say something funny",
            "tell me something funny", "do you know a joke", "do you know any jokes", "know any jokes",
            "got any jokes", "tell me a funny joke", "i want a joke", "i want to hear a joke", "be funny",
            "say a joke", "give me a joke", "funny", "i want another joke", "more jokes", "do you have a joke",
        ),
        Intent.HELLO to listOf(
            "hello", "hi", "hey", "hiya", "yo", "howdy", "good morning", "morning", "good afternoon",
            "good evening", "hello there", "hi there", "hey there", "hello friend", "wake up", "i am back",
            "hello again", "greetings",
        ),
        Intent.GOODBYE to listOf(
            "goodbye", "bye", "bye bye", "see you later", "see you", "see you soon", "see you tomorrow",
            "later", "i have to go", "i need to go", "i am going now", "talk to you later", "good bye",
            "bye for now", "see you next time",
        ),
        Intent.GOOD_NIGHT to listOf(
            "good night", "night night", "nighty night", "night", "sleep well", "i am going to bed",
            "i am going to sleep", "time for bed", "it is bedtime", "sweet dreams",
        ),
        Intent.STOP to listOf(
            "stop", "be quiet", "quiet", "shh", "shhh", "shhhh", "sh", "shush", "hush", "silence", "enough", "that is enough",
            "stop talking", "stop it", "be silent", "no more", "be still", "stop speaking", "quiet down",
            "shut up",
        ),
        Intent.NAME to listOf(
            "what is your name", "who are you", "what are you called", "what should i call you",
            "tell me your name", "your name", "do you have a name", "what is you name", "who am i talking to",
        ),
        Intent.HOW_ARE_YOU to listOf(
            "how are you", "how are you doing", "how do you feel", "how is it going", "how is your day",
            "what is up", "how are things", "are you okay", "are you good", "how have you been",
            "how you doing", "are you happy",
        ),
        Intent.THANKS to listOf(
            "thank you", "thanks", "thank you very much", "thanks a lot", "thank you so much",
            "many thanks", "thanks a bunch",
        ),
        Intent.LOVE to listOf("i love you", "love you", "i like you", "you are the best", "you are my best friend"),
        Intent.CAPABILITIES to listOf(
            "what can you do", "what do you do", "what can you help with", "what can i ask you",
            "what can i say", "what do you know", "how do you work",
        ),
        Intent.CHEER to listOf(
            "cheer me up", "say something nice", "tell me something nice", "make me smile",
            "give me a compliment", "compliment me", "say something kind", "i need a smile",
        ),
        Intent.ACK to listOf("okay", "cool", "wow", "great", "nice", "awesome", "yay", "yippee", "hooray", "super"),
        Intent.PRESENT to listOf(
            "are you there", "are you awake", "can you hear me", "do you hear me", "hear me", "are you listening",
            "are you still there",
        ),
        Intent.BORED to listOf("i am bored", "bored", "i am so bored", "i am a bit bored", "i have nothing to do"),
    )

    private val INDEX: Map<String, Intent> = buildMap {
        for ((intent, phrases) in PHRASES) for (p in phrases) {
            val key = SpeechText.clean(p).joinToString(" ")
            val old = putIfAbsent(key, intent)
            check(old == null || old == intent) { "phrase '$p' is in both $old and $intent" }
        }
    }

    fun intent(tokens: List<String>): Intent? = INDEX[tokens.joinToString(" ")]

    // ---- pages and games ------------------------------------------------------------------

    class Target(val label: String, val effect: LocalEffect, val aliases: List<String>)

    private fun page(id: String, label: String, vararg aliases: String) = Target(label, LocalEffect.OpenPage(id), aliases.toList())
    private fun game(index: Int, label: String, vararg aliases: String) = Target(label, LocalEffect.OpenGame(index), aliases.toList())

    val TARGETS: List<Target> = listOf(
        page(
            "clock", "home", "home", "home screen", "back home", "back", "go back", "home page", "the start",
            "go home", "take me home", "bring me home", "back to home", "back to the start", "main screen", "go back home",
        ),
        page("friend", "your friend", "my friend", "the friend", "friend page", "my friend page"),
        page("clock", "the clock", "clock", "watch face", "faces", "watch faces", "watch", "what is the clock", "my watch"),
        page("alarms", "the alarms", "alarm", "alarms", "alarm clock", "alarm page", "my alarms", "wake up alarm"),
        page("timer", "the timer", "timer", "timers", "timer page", "countdown", "egg timer"),
        page("stopwatch", "the stopwatch", "stopwatch", "stop watch", "stopwatch page", "time something", "race timer"),
        page(
            "weather", "the weather", "weather", "forecast", "weather like", "what is the weather", "what is the weather like",
            "how is the weather", "what is the weather like outside", "how is the weather outside", "is it raining",
            "is it sunny", "is it snowing", "is it cold", "is it hot", "is it warm", "is it cold outside",
            "is it hot outside", "will it rain", "is it going to rain", "what is it like outside",
            "temperature", "what is the temperature", "how warm is it", "how cold is it", "how hot is it", "is it windy",
            "what is it like out", "how is it outside", "is it nice outside", "do i need a coat", "do i need an umbrella",
            "what is the forecast", "weather forecast", "what is the weather going to be", "weather report",
        ),
        page(
            "compass", "the compass", "compass", "north", "where is north", "which way is north",
            "which way am i facing", "which way is north please", "which way is up", "what direction am i facing",
            "which direction am i facing", "show me which way is north", "compass page", "direction", "directions",
        ),
        page(
            "location", "where you are", "where am i", "where are we", "my location", "location", "where am i right now",
            "what is my location", "show my location", "show me where i am", "where in the world am i", "gps", "map",
            "coordinates", "find me", "find where i am", "location page", "where is here", "what place is this",
            "where are we now", "tell me where i am", "can you find me",
        ),
        page(
            // asking to hear music is SongRequests' job; this is only for opening the page
            "music", "the music", "music", "songs", "tunes", "music player", "radio",
        ),
        page(
            "games", "the games", "game", "games", "arcade", "play", "something to play", "a game", "some games",
            "a fun game", "something fun", "play a game", "play some games", "i want to play a game",
            "lets play a game", "play a game with me", "fun", "games page", "fun and games",
        ),
        game(
            GamesWorld.POCKET_MEMORY, "Pocket Memory", "pocket memory", "memory", "memory game", "matching game",
            "peekaboo", "peek a boo", "pocket", "matching", "match game",
        ),
        game(
            GamesWorld.MATHS_CHAMPION, "Maths Champion", "maths champion", "math champion", "champion game", "moonshot", "moon shot",
            "rocket", "moon rocket", "math race", "maths race", "math game", "maths game", "rocket game", "moon game", "space rocket",
        ),
        game(GamesWorld.SKI, "Ski", "ski", "skiing", "skis", "ski game", "snow game", "ski run", "go skiing"),
        game(GamesWorld.RACE, "Race", "race", "racing", "race car", "racecar", "car race", "racing game", "race game", "car game", "cars", "driving"),
        game(
            GamesWorld.PUDDLE_HOP, "Puddle Hop", "puddle hop", "puddle", "puddles", "puddle game", "puddle hopping", "puddle jump",
            "hopping", "hopping game", "hop game", "jumping", "jumping game", "jump game", "running game", "running",
            "hurdles", "hurdle", "hurdle game",
        ),
        game(GamesWorld.MAZE, "Maze", "maze", "the maze", "maze game", "labyrinth", "maze page"),
        game(GamesWorld.OOTD, "Dress Up", "dress up", "dressing up", "dress up game", "outfits", "outfit of the day", "ootd", "fashion game", "dress up friend"),
        game(GamesWorld.ORBIT, "Orbit", "orbit", "planets", "orbit game", "planet game", "space game", "solar system"),
        game(GamesWorld.EIGHT_BALL, "the Magic Eight Ball", "eight ball", "magic eight ball", "magic ball", "magic 8 ball", "8 ball", "magic 8"),
        game(
            GamesWorld.NOUGHTS, "Noughts and Crosses", "noughts and crosses", "noughts & crosses", "naughts and crosses",
            "tic tac toe", "tic-tac-toe", "noughts", "crosses", "x and o", "xs and os", "noughts game",
        ),
        game(GamesWorld.ZOO, "the Zoo", "zoo", "zoo game", "zoo page", "zoo animals", "animal game", "animals game"),
        page("calculator", "the calculator", "calculator", "calculators", "calc", "sums", "do sums", "do some sums", "number buttons"),
        page(LITTLE_NOTES_PAGE_ID, "Little Notes", "notes", "little notes", "my notes", "love notes", "sweet notes"),
        page(
            "steps", "your steps", "steps", "step count", "how many steps", "how many steps have i taken",
            "how many steps did i take", "step counter", "how many steps today", "my step count", "count my steps",
            "how far have i walked", "how much have i walked", "walking", "pedometer", "how many steps have i done",
            "show my steps", "steps page",
        ),
        page(
            "heart", "your heart", "heart", "heart rate", "heartbeat", "pulse", "how is my heart", "my heart rate",
            "what is my heart rate", "how fast is my heart", "check my heart", "measure my heart", "heart page",
            "heart beat", "how is my heart beating", "check my pulse", "what is my pulse",
        ),
        page(
            "colour", "the colours", "colour", "color", "change colour", "change color", "pick a colour", "pick a color",
            "accent colour", "colours", "colors", "change the colour", "change the color", "choose a colour",
            "choose a color", "new colour", "new color", "different colour", "different color", "favourite colour",
            "favorite colour", "favorite color", "change colours", "change colors", "colour page",
        ),
    )

    /** Words that point at a thing without being part of its name. */
    val DETERMINERS = setOf("a", "an", "the", "my", "your", "some", "any", "that", "this")

    val OPEN_VERBS: List<List<String>> = listOf(
        "open", "go to", "go", "show me", "show", "take me to", "take me", "launch", "start", "play with", "play",
        "let us play", "i want to play", "i want to see", "i want to go to", "i want to open", "see",
        "check", "look at", "switch to", "i want", "how about", "can i play", "can i see", "let me see",
        "let me play", "i want to look at", "bring up", "pull up",
        "give me", "get me", "bring me", "i need", "can i have", "can we have", "can we play", "can we see", "may i have", "may i play", "i would like",
        "i would like to play", "i would like to see", "i want to use", "we want", "we want to play", "let us see", "let us open", "let me have", "use", "turn on", "switch on",
    ).map { it.split(' ') }.sortedByDescending { it.size }

    /** Spoken after the name: "the weather page", "ski game". */
    val OPEN_NOUNS = setOf("page", "app", "screen", "game")

    private fun dropDeterminers(tokens: List<String>) = tokens.filterNot { it in DETERMINERS }

    private val TARGET_INDEX: Map<String, Target> = buildMap {
        for (t in TARGETS) for (a in t.aliases) {
            val key = dropDeterminers(SpeechText.clean(a)).joinToString(" ")
            val old = putIfAbsent(key, t)
            check(old == null || old === t) { "alias '$a' belongs to both ${old?.label} and ${t.label}" }
        }
    }

    /** Starts with "open", "show me" and the like. */
    fun opens(words: List<String>) = OPEN_VERBS.any { words.size > it.size && words.subList(0, it.size) == it }

    fun target(tokens: List<String>): Target? {
        val t = dropDeterminers(tokens)
        if (t.isEmpty()) return null
        val verb = OPEN_VERBS.firstOrNull { t.size >= it.size && t.subList(0, it.size) == it }
        val rest = if (verb != null) t.subList(verb.size, t.size) else null
        for (candidate in listOfNotNull(t, rest)) {
            if (candidate.isEmpty()) continue
            TARGET_INDEX[candidate.joinToString(" ")]?.let { return it }
            if (candidate.size > 1 && candidate.last() in OPEN_NOUNS) {
                TARGET_INDEX[candidate.dropLast(1).joinToString(" ")]?.let { return it }
            }
        }
        return null
    }

    // ---- wardrobe -------------------------------------------------------------------------

    /** [item] is an enum name of com.bunnyos.friends Hat, Glasses or Accessory. */
    class Wearable(val slot: DressSlot, val item: String, val spoken: String, val aliases: List<String>)

    private fun hat(item: String, spoken: String, vararg aliases: String) = Wearable(DressSlot.HAT, item, spoken, aliases.toList())
    private fun glasses(item: String, spoken: String, vararg aliases: String) = Wearable(DressSlot.GLASSES, item, spoken, aliases.toList())
    private fun extra(item: String, spoken: String, vararg aliases: String) = Wearable(DressSlot.ACCESSORY, item, spoken, aliases.toList())

    val WEARABLES: List<Wearable> = listOf(
        hat("CAP", "a baseball cap", "baseball cap", "cap", "ball cap"),
        hat("BEANIE", "a beanie", "beanie", "woolly hat", "winter hat"),
        hat("CHEF", "a chef hat", "chef hat", "chef", "chefs hat"),
        hat("BERET", "a beret", "beret"),
        hat("SUN", "a sun hat", "sun hat", "summer hat"),
        hat("CROWN", "a crown", "crown", "royal crown"),
        hat("PARTY", "a party hat", "party hat", "birthday hat"),
        hat("BUCKET", "a bucket hat", "bucket hat"),
        hat("WITCH", "a witch hat", "witch hat", "witchs hat"),
        hat("SAILOR", "a sailor hat", "sailor hat", "sailors hat"),
        hat("TOP_HAT", "a top hat", "top hat", "fancy hat"),
        hat("SPORT_BAND", "a sports band", "sports band", "sport band", "sweatband", "headband"),
        hat("FLOWER_CROWN", "a flower crown", "flower crown", "flower garland"),
        glasses("GLASSES", "round glasses", "round glasses", "glasses", "spectacles"),
        glasses("SQUARE", "square glasses", "square glasses"),
        glasses("HEART", "heart glasses", "heart glasses", "heart shaped glasses"),
        glasses("OVAL", "oval glasses", "oval glasses"),
        glasses("AVIATOR", "aviators", "aviators", "aviator glasses", "pilot glasses"),
        glasses("SUNGLASSES", "sunglasses", "sunglasses", "sun glasses", "shades"),
        glasses("STAR", "star glasses", "star glasses", "star shaped glasses"),
        glasses("CAT_EYE", "cat eye glasses", "cat eyes", "cat eye glasses"),
        glasses("GOGGLES", "goggles", "goggles", "swimming goggles"),
        glasses("HEX", "hexagon glasses", "hexagon glasses", "hexagonal glasses"),
        glasses("VISOR", "a visor", "visor"),
        glasses("THREE_D", "three D glasses", "3d glasses", "three d glasses", "cinema glasses"),
        extra("BOW", "a bow", "bow", "ribbon", "hair bow"),
        extra("DAISY", "a daisy", "daisy", "flower"),
        extra("BELL", "a bell", "bell"),
        extra("SCARF", "a scarf", "scarf"),
        extra("HEADPHONES", "headphones", "headphones"),
        extra("WINGS", "wings", "wings"),
        extra("CHERRIES", "cherries", "cherries"),
        extra("SATCHEL", "a satchel", "satchel", "bag"),
        extra("BOW_TIE", "a bow tie", "bow tie"),
        extra("CAMERA", "a camera", "camera"),
        extra("RAINBOW", "a rainbow", "rainbow"),
        extra("STAR_MEDAL", "a star medal", "star medal", "medal", "gold medal"),
        extra("BALLOON", "a balloon", "balloon", "red balloon"),
        extra("HERO_CAPE", "a hero cape", "hero cape", "cape", "superhero cape", "super hero cape"),
    )

    /** "take off your hat": the whole slot. */
    val SLOT_WORDS: Map<String, DressSlot> = mapOf(
        "hat" to DressSlot.HAT, "hats" to DressSlot.HAT,
        "glasses" to DressSlot.GLASSES, "sunglasses" to DressSlot.GLASSES,
        "accessory" to DressSlot.ACCESSORY,
    )

    val WEAR_VERBS: List<List<String>> = listOf(
        "put on", "wear", "try on", "i want to wear", "give me", "add", "put", "i want", "show me", "dress up as",
        "i want you to wear", "put on for me",
    ).map { it.split(' ') }.sortedByDescending { it.size }

    val REMOVE_VERBS: List<List<String>> = listOf(
        "take off", "remove", "get rid of", "no more", "i do not want", "i do not want you to wear",
    ).map { it.split(' ') }.sortedByDescending { it.size }

    val WEARABLE_INDEX: Map<String, Wearable> = buildMap {
        for (w in WEARABLES) for (a in w.aliases) {
            val key = dropDeterminers(SpeechText.clean(a)).joinToString(" ")
            val old = putIfAbsent(key, w)
            check(old == null || old === w) { "wearable '$a' belongs to both ${old?.item} and ${w.item}" }
        }
    }

    fun dropDeterminerWords(tokens: List<String>) = dropDeterminers(tokens)
}
