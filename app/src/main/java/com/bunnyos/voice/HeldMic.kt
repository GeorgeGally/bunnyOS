package com.bunnyos.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Carries microphone chunks to the speech service in the order they were heard, however late it starts reading:
 * what the child says while the service is still waking up waits here, in memory, instead of being lost. At most
 * [maxBytes] are taken; [finish] ends the stream after the last chunk. Never written anywhere but [out].
 */
internal class PcmRelay(private val out: OutputStream, private val maxBytes: Int) {
    private val queue = LinkedBlockingQueue<ByteArray>()
    private var taken = 0
    @Volatile var closed = false
        private set

    /** From the microphone thread; false once the stream is full or over. */
    fun offer(chunk: ByteArray): Boolean {
        if (closed || taken >= maxBytes) return false
        val part = if (taken + chunk.size > maxBytes) chunk.copyOf(maxBytes - taken) else chunk
        taken += part.size
        queue.put(part)
        return taken < maxBytes
    }

    /** No more will come: the service reads to the end of what is waiting, then sees the stream close. */
    fun finish() { queue.put(END) }

    /** Drops everything at once, for a cancel. */
    fun abandon() { closed = true; queue.clear(); queue.put(END) }

    /** On its own thread: writes until [finish] or [abandon], then closes [out]. A reader that goes away ends it too. */
    fun pump() {
        try {
            while (true) {
                val chunk = queue.take()
                if (chunk === END || closed) break
                out.write(chunk)
            }
        } catch (e: Exception) {
        } finally {
            closed = true
            queue.clear()
            runCatching { out.close() }
        }
    }

    private companion object { val END = ByteArray(0) }
}

/**
 * The watch's own microphone, opened by bunnyOS the moment a hold starts, rather than when the speech service gets
 * round to it about a second later. It always records from the built-in microphone, never a headset's, and hands the
 * sound to the service through [source]. Nothing is saved, logged or kept after the phrase.
 */
@SuppressLint("MissingPermission")
internal class HeldMic private constructor(
    private val record: AudioRecord,
    private val pipe: Array<ParcelFileDescriptor>,
    private val onOpen: () -> Unit,
    private val onLevel: (Float) -> Unit,
) {
    private val relay = PcmRelay(ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]), MAX_BYTES)
    @Volatile private var running = true
    /** Until this uptime the microphone passes on silence: the Friend is saying hello over it. */
    @Volatile private var hushUntil = 0L

    /** The end the speech service reads from. */
    val source: ParcelFileDescriptor get() = pipe[0]

    fun hush(ms: Long) { hushUntil = SystemClock.uptimeMillis() + ms }

    private fun begin(): Boolean {
        try { record.startRecording() } catch (e: RuntimeException) { return false }
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) return false
        Thread(::capture, "held-mic").apply { isDaemon = true }.start()
        Thread(relay::pump, "held-mic-out").apply { isDaemon = true }.start()
        return true
    }

    private fun capture() {
        val chunk = ByteArray(CHUNK_BYTES)
        var opened = false
        try {
            while (running) {
                val n = record.read(chunk, 0, chunk.size)
                if (n <= 0) { if (n < 0) break else continue }
                if (!opened) { opened = true; onOpen() }
                if (SystemClock.uptimeMillis() < hushUntil) java.util.Arrays.fill(chunk, 0, n, 0)
                onLevel(level(chunk, n))
                if (!relay.offer(chunk.copyOf(n))) break
            }
        } finally {
            runCatching { record.stop() }
            record.release()
            relay.finish()
        }
    }

    /** The child let go: what was heard goes on to the service, then the stream ends. */
    fun finish() { running = false }

    /** Drop it all now. */
    fun cancel() { running = false; relay.abandon() }

    /** After the phrase, the service's end of the pipe is let go too. */
    fun close() { cancel(); runCatching { pipe[0].close() } }

    companion object {
        const val RATE = 16_000
        private const val CHUNK_BYTES = RATE / 50 * 2
        /** 15 seconds, the longest hold. */
        private const val MAX_BYTES = RATE * 2 * 15

        /** Null when the microphone cannot be had this way; the speech service then opens its own. */
        fun open(context: Context, onOpen: () -> Unit, onLevel: (Float) -> Unit): HeldMic? {
            val size = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (size <= 0) return null
            val record = try {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(size, RATE))
            } catch (e: RuntimeException) { return null }
            if (record.state != AudioRecord.STATE_INITIALIZED) { record.release(); return null }
            // a connected headset may offer its own microphone; the watch's is the one next to the child's mouth
            context.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_INPUTS)
                ?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }?.let { record.setPreferredDevice(it) }
            val pipe = try { ParcelFileDescriptor.createPipe() } catch (e: Exception) { record.release(); return null }
            val mic = HeldMic(record, pipe, onOpen, onLevel)
            if (!mic.begin()) { record.release(); runCatching { pipe[0].close(); pipe[1].close() }; return null }
            return mic
        }

        /** Loudness of a chunk for the ring, 0..1, on the same scale as the speech service's own. */
        internal fun level(pcm: ByteArray, n: Int): Float {
            var sum = 0.0
            var count = 0
            var i = 0
            while (i + 1 < n) {
                val s = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xff)).toShort().toDouble()
                sum += s * s; count++; i += 2
            }
            if (count == 0) return 0f
            val db = 20 * log10(sqrt(sum / count).coerceAtLeast(1.0) / 32768.0) + 60
            return ((db.toFloat() / 6f + 2f) / 12f).coerceIn(0f, 1f)
        }
    }
}
