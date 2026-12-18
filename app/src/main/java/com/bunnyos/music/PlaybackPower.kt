package com.bunnyos.music

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.PowerManager
import java.io.File

/** Which route a stored song takes to the speaker. */
enum class AudioPath { OFFLOAD, SOFTWARE }

/**
 * Decides whether a song can be decoded by the watch's audio chip (hardware offload) while the
 * main processor sleeps, or must go through the normal software path. Pure, so it is tested
 * without a device; [OffloadProbe] reads the facts from the watch.
 */
object OffloadPolicy {
    /** What the watch said about one format. [direct] is `AudioManager.getDirectPlaybackSupport` (Android 13+), [legacy] is `isOffloadedPlaybackSupported` (Android 10-12). */
    data class Facts(val sdk: Int, val direct: Int, val legacy: Boolean)

    /** Playback speed change and silence skipping need the software path; the music page offers neither, so this stays false until one is added. */
    fun decide(facts: Facts, needsSpeedChange: Boolean = false): AudioPath {
        if (needsSpeedChange) return AudioPath.SOFTWARE
        val ok = if (facts.sdk >= 33) {
            facts.direct and (AudioManager.DIRECT_PLAYBACK_OFFLOAD_SUPPORTED or AudioManager.DIRECT_PLAYBACK_OFFLOAD_GAPLESS_SUPPORTED) != 0
        } else facts.legacy
        return if (ok) AudioPath.OFFLOAD else AudioPath.SOFTWARE
    }

    /** The encoding the audio system knows a file's codec by, or null when no offload route exists for it. */
    fun encodingFor(mime: String?): Int? = when (mime) {
        MediaFormat.MIMETYPE_AUDIO_MPEG -> AudioFormat.ENCODING_MP3
        MediaFormat.MIMETYPE_AUDIO_AAC -> AudioFormat.ENCODING_AAC_LC
        else -> null
    }

    /** Channel mask for a channel count; offload is only offered for mono and stereo. */
    fun channelMaskFor(channels: Int): Int? = when (channels) {
        1 -> AudioFormat.CHANNEL_OUT_MONO
        2 -> AudioFormat.CHANNEL_OUT_STEREO
        else -> null
    }
}

/** Asks the watch whether it can offload one file. Reads the file header, so call it off the main thread. */
object OffloadProbe {
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

    fun pathFor(context: Context, file: File): AudioPath {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            val f = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return AudioPath.SOFTWARE
            val encoding = OffloadPolicy.encodingFor(f.getString(MediaFormat.KEY_MIME)) ?: return AudioPath.SOFTWARE
            val mask = OffloadPolicy.channelMaskFor(f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)) ?: return AudioPath.SOFTWARE
            val format = AudioFormat.Builder().setEncoding(encoding)
                .setSampleRate(f.getInteger(MediaFormat.KEY_SAMPLE_RATE)).setChannelMask(mask).build()
            val sdk = Build.VERSION.SDK_INT
            OffloadPolicy.decide(
                OffloadPolicy.Facts(
                    sdk,
                    direct = if (sdk >= 33) AudioManager.getDirectPlaybackSupport(format, attrs) else 0,
                    legacy = sdk < 33 && AudioManager.isOffloadedPlaybackSupported(format, attrs)
                )
            )
        } catch (_: Exception) {
            AudioPath.SOFTWARE
        } finally {
            runCatching { extractor.release() }
        }
    }
}

/**
 * The only wake lock music takes: a CPU one, and only while a song stored on the watch is playing.
 * Never a Wi-Fi or network lock. It lapses on its own shortly after the song should have ended,
 * so a missed release cannot keep the watch awake.
 */
class PlaybackWakeLock(context: Context) {
    private val lock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bunnyOS:music").apply { setReferenceCounted(false) }

    fun hold(songMs: Long) {
        lock.acquire(songMs.coerceAtLeast(0L) + SLACK_MS)
    }

    fun release() {
        if (lock.isHeld) lock.release()
    }

    val held: Boolean get() = lock.isHeld

    private companion object {
        const val SLACK_MS = 2 * 60_000L
    }
}
