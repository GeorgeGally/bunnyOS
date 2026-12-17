package com.bunnyos.voice

import com.bunnyos.friends.Animal
import com.bunnyos.friends.face.FriendFaceController

/** Why the friend is speaking a line it already knows. */
internal enum class LocalLine { GREETING, DIDNT_HEAR, OFFLINE, THINKING, GOODBYE }

/**
 * Local voice: authored lines the friend can say with no network and no reply from anywhere, such
 * as when the gateway is unreachable or speech was not understood. Every line is written here,
 * nothing is generated, and each is a short sentence in the friend's own manner.
 */
internal object LocalVoice {
    private val common = mapOf(
        LocalLine.GREETING to listOf("Hello! Shall we play?", "Hi there! I am so happy to see you."),
        LocalLine.DIDNT_HEAR to listOf("Hmm, I did not hear that. Can you say it again?", "Oops, say that one more time?"),
        LocalLine.OFFLINE to listOf("My thinking cap is asleep right now. Let us play instead!", "I cannot think that far right now, but I am still here."),
        LocalLine.THINKING to listOf("Hmm, let me think.", "Ooh, good question."),
        LocalLine.GOODBYE to listOf("Bye bye! See you soon.", "See you later!"),
    )

    private val own = mapOf(
        Animal.BUNNY to mapOf(LocalLine.GREETING to listOf("Hop hop, hello!")),
        Animal.HOPPER to mapOf(LocalLine.GREETING to listOf("Hi hi! Let us go for a walk!")),
        Animal.CAT to mapOf(LocalLine.GREETING to listOf("Meow! Hello, friend.")),
        Animal.BEAR to mapOf(LocalLine.GREETING to listOf("Hello, friend. A big bear hug for you!")),
        Animal.WOLF to mapOf(LocalLine.GREETING to listOf("Hello, pack mate! Ready for an adventure?")),
        Animal.CUB to mapOf(LocalLine.GREETING to listOf("Squeak squeak! Can we play now?")),
        Animal.CALICO to mapOf(LocalLine.GREETING to listOf("Hello, sweet friend. Purr purr.")),
        Animal.PEAR to mapOf(LocalLine.GREETING to listOf("Hello! I saved some seeds for you.")),
        Animal.SPROUT to mapOf(LocalLine.GREETING to listOf("Hello! I am growing tall today.")),
        Animal.FOX to mapOf(LocalLine.GREETING to listOf("Hello! I have a secret game to show you.")),
    )

    /** Every line a friend can say for [line]; [pick] chooses among them. */
    fun lines(animal: Animal, line: LocalLine): List<String> = (own[animal]?.get(line).orEmpty()) + common.getValue(line)

    fun pick(animal: Animal, line: LocalLine, seed: Int = System.nanoTime().toInt()): String =
        lines(animal, line).let { it[Math.floorMod(seed, it.size)] }

    fun say(speaker: Speaker, animal: Animal, line: LocalLine, face: FriendFaceController, onDone: () -> Unit) =
        speaker.speak(pick(animal, line), face, onDone)
}
