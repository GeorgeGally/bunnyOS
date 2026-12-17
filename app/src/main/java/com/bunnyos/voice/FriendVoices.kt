package com.bunnyos.voice

import com.bunnyos.friends.Animal

/**
 * One child-friendly voice per friend: the same offline engine, a different [pitch], [rate] and
 * [slot]. Slot picks among the installed offline English voices, American first (wrapping when there
 * are fewer), so friends also differ in timbre where the watch allows it.
 */
internal data class FriendVoice(val pitch: Float, val rate: Float, val slot: Int)

internal object FriendVoices {
    private val table = mapOf(
        Animal.BUNNY to FriendVoice(pitch = 1.45f, rate = 1.00f, slot = 0),  // bright, quick
        Animal.CAT to FriendVoice(pitch = 1.30f, rate = 0.95f, slot = 1),    // soft, lilting
        Animal.BEAR to FriendVoice(pitch = 0.80f, rate = 0.85f, slot = 2),   // low and slow
        Animal.WOLF to FriendVoice(pitch = 0.70f, rate = 0.92f, slot = 3),   // deepest, steady
        Animal.CUB to FriendVoice(pitch = 1.60f, rate = 1.05f, slot = 1),    // smallest, eager
        Animal.CALICO to FriendVoice(pitch = 1.20f, rate = 0.90f, slot = 0), // warm, gentle
        Animal.PEAR to FriendVoice(pitch = 0.95f, rate = 0.95f, slot = 2),   // round and cosy
        Animal.SPROUT to FriendVoice(pitch = 1.75f, rate = 1.10f, slot = 3), // tiny and chirpy
        Animal.FOX to FriendVoice(pitch = 1.10f, rate = 1.12f, slot = 1),    // sly, brisk
    )

    fun of(animal: Animal): FriendVoice = table.getValue(animal)
}
