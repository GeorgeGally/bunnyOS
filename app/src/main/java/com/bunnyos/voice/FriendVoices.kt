package com.bunnyos.voice

import com.bunnyos.friends.Animal

/**
 * One child-friendly voice per friend: the same offline engine, a different [pitch], [rate] and
 * [slot]. Slot picks among the best installed offline English voices (see [OfflineVoicePicker], wrapping when there
 * are fewer). Every pitch is above the engine's own, so no Friend sounds like a grown man. Pitch and rate stay gentle: a stretched pitch is what makes an engine sound robotic, so friends also differ in timbre where the watch allows it.
 */
internal data class FriendVoice(val pitch: Float, val rate: Float, val slot: Int)

internal object FriendVoices {
    private val table = mapOf(
        Animal.BUNNY to FriendVoice(pitch = 1.30f, rate = 1.00f, slot = 0),  // bright, quick
        Animal.HOPPER to FriendVoice(pitch = 1.22f, rate = 1.06f, slot = 2), // cheerful, always on the move
        Animal.CAT to FriendVoice(pitch = 1.20f, rate = 0.95f, slot = 1),    // soft, lilting
        Animal.BEAR to FriendVoice(pitch = 1.12f, rate = 0.88f, slot = 2),   // slow and cuddly
        Animal.WOLF to FriendVoice(pitch = 1.16f, rate = 0.94f, slot = 3),   // steady pup
        Animal.CUB to FriendVoice(pitch = 1.35f, rate = 1.04f, slot = 1),    // squeaky mouse, eager
        Animal.CALICO to FriendVoice(pitch = 1.12f, rate = 0.92f, slot = 0), // warm, gentle
        Animal.PEAR to FriendVoice(pitch = 1.18f, rate = 0.96f, slot = 2),   // round, cosy hamster
        Animal.SPROUT to FriendVoice(pitch = 1.40f, rate = 1.06f, slot = 3), // tiny and chirpy
        Animal.FOX to FriendVoice(pitch = 1.08f, rate = 1.08f, slot = 1),    // sly, brisk
    )

    fun of(animal: Animal): FriendVoice = table.getValue(animal)
}
