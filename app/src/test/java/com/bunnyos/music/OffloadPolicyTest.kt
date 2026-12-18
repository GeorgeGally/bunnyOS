package com.bunnyos.music

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OffloadPolicyTest {
    private val offload = AudioManager.DIRECT_PLAYBACK_OFFLOAD_SUPPORTED
    private val gapless = AudioManager.DIRECT_PLAYBACK_OFFLOAD_GAPLESS_SUPPORTED

    @Test
    fun android13UsesDirectPlaybackSupport() {
        assertEquals(AudioPath.OFFLOAD, OffloadPolicy.decide(OffloadPolicy.Facts(37, offload, false)))
        assertEquals(AudioPath.OFFLOAD, OffloadPolicy.decide(OffloadPolicy.Facts(33, offload or gapless, false)))
        assertEquals(AudioPath.SOFTWARE, OffloadPolicy.decide(OffloadPolicy.Facts(37, AudioManager.DIRECT_PLAYBACK_NOT_SUPPORTED, true)))
    }

    @Test
    fun androidTenToTwelveUsesTheOlderCheck() {
        assertEquals(AudioPath.OFFLOAD, OffloadPolicy.decide(OffloadPolicy.Facts(31, 0, true)))
        assertEquals(AudioPath.SOFTWARE, OffloadPolicy.decide(OffloadPolicy.Facts(30, 0, false)))
    }

    @Test
    fun speedChangeForcesTheSoftwarePath() {
        assertEquals(AudioPath.SOFTWARE, OffloadPolicy.decide(OffloadPolicy.Facts(37, offload, true), needsSpeedChange = true))
    }

    @Test
    fun onlyMp3AndAacHaveAnOffloadRoute() {
        assertEquals(android.media.AudioFormat.ENCODING_MP3, OffloadPolicy.encodingFor("audio/mpeg"))
        assertEquals(android.media.AudioFormat.ENCODING_AAC_LC, OffloadPolicy.encodingFor("audio/mp4a-latm"))
        assertNull(OffloadPolicy.encodingFor("audio/flac"))
        assertNull(OffloadPolicy.encodingFor(null))
    }

    @Test
    fun onlyMonoAndStereoOffload() {
        assertEquals(android.media.AudioFormat.CHANNEL_OUT_MONO, OffloadPolicy.channelMaskFor(1))
        assertEquals(android.media.AudioFormat.CHANNEL_OUT_STEREO, OffloadPolicy.channelMaskFor(2))
        assertNull(OffloadPolicy.channelMaskFor(6))
    }
}
