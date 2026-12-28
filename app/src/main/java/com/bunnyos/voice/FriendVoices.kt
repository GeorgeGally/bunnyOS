package com.bunnyos.voice

import com.bunnyos.friends.Animal

/**
 * One child-friendly voice per friend, told apart by ear.
 *
 * The natural voice comes from the gateway, which has only four light voices for ten Friends (FRIEND_VOICES in
 * companion/bunnyvoice/speech.mjs, which also gives each its own speaking style). The watch plays it [lift] times
 * higher and quicker; Friends who share a gateway voice are a little apart in that, gently, since a stretched voice is
 * what sounds like a computer. No other change is made to the sound.
 *
 * The offline engine gets a different [pitch], [rate] and [slot] (see [OfflineVoicePicker], wrapping when there are
 * fewer voices). Every pitch is above the engine's own, so no Friend sounds like a grown man.
 */
internal data class FriendVoice(val pitch: Float, val rate: Float, val slot: Int, val lift: Double)

internal object FriendVoices {
    private val table = mapOf(
        // coral
        Animal.BEAR to FriendVoice(pitch = 1.06f, rate = 0.88f, slot = 2, lift = 1.06),   // slow and cuddly
        Animal.PEAR to FriendVoice(pitch = 1.12f, rate = 0.97f, slot = 2, lift = 1.12),   // round, jolly hamster
        Animal.BUNNY to FriendVoice(pitch = 1.18f, rate = 1.02f, slot = 0, lift = 1.18),  // bright, quick
        // nova
        Animal.WOLF to FriendVoice(pitch = 1.08f, rate = 0.94f, slot = 3, lift = 1.07),   // steady pup
        Animal.HOPPER to FriendVoice(pitch = 1.14f, rate = 1.08f, slot = 0, lift = 1.12), // cheerful, always on the move
        Animal.SPROUT to FriendVoice(pitch = 1.20f, rate = 1.06f, slot = 3, lift = 1.18), // tiny and chirpy
        // shimmer
        Animal.CAT to FriendVoice(pitch = 1.10f, rate = 0.95f, slot = 1, lift = 1.08),    // soft, lilting
        Animal.CUB to FriendVoice(pitch = 1.19f, rate = 1.04f, slot = 1, lift = 1.16),    // squeaky mouse, eager
        // sage
        Animal.CALICO to FriendVoice(pitch = 1.07f, rate = 0.92f, slot = 0, lift = 1.07), // warm, gentle
        Animal.FOX to FriendVoice(pitch = 1.16f, rate = 1.10f, slot = 2, lift = 1.15),    // sly, brisk
    )

    fun of(animal: Animal): FriendVoice = table.getValue(animal)
}
