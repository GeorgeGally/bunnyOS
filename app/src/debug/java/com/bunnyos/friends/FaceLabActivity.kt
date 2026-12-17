package com.bunnyos.friends

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowManager
import com.bunnyos.friends.face.FaceState
import com.bunnyos.friends.face.FriendFaceController
import com.bunnyos.friends.face.PlaybackClock
import com.bunnyos.friends.face.Viseme
import com.bunnyos.friends.face.VisemeEvent
import com.bunnyos.friends.face.VisemeTimeline
import com.bunnyos.voice.TtsSpeaker

/**
 * Debug-only look at every friend's face. With no extras it walks through all nine friends, every
 * state, every viseme and a spoken sample; a tap skips to the next friend.
 *   adb shell am start -S -n com.bunnyos/.friends.FaceLabActivity
 *   ... --es animal FOX --es state LISTENING
 *   ... --es animal FOX --es viseme A
 *   ... --es animal FOX --es say "Hello, shall we play a game?"
 *   ... --es animal FOX --ez blink true      (stops in the middle of a blink)
 *   ... --es animal FOX --es speak "Any words" [--ez loop true] [--ez envelope true]   (the real offline voice; see TtsSpeaker)
 *   ... --es hat SUN --es glasses HEART --es extra SCARF
 * Speech is a silent AudioTrack: no voice, but the mouth really follows a player's position.
 */
class FaceLabActivity : Activity() {
    private var stage: Stage? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        stage = Stage().also(::setContentView)
    }

    override fun onResume() { super.onResume(); stage?.run(true) }
    override fun onPause() { stage?.run(false); super.onPause() }

    private fun <T : Enum<T>> pick(key: String, all: List<T>): T? =
        intent.getStringExtra(key)?.let { name -> all.firstOrNull { it.name.equals(name, ignoreCase = true) } }

    private inner class Stage : View(this@FaceLabActivity) {
        private val onlyAnimal = pick("animal", Animal.entries)
        private val onlyState = pick("state", FaceState.entries)
        private val onlyViseme = pick("viseme", Viseme.entries)
        private val say = intent.getStringExtra("say")
        private val blink = intent.getBooleanExtra("blink", false)
        private val speakText = intent.getStringExtra("speak")
        private val loop = intent.getBooleanExtra("loop", false)
        private val touring = onlyState == null && onlyViseme == null && say == null && speakText == null && !blink
        private val states = FaceState.entries - FaceState.SPEAKING

        private var animal = onlyAnimal ?: Animal.BUNNY
        private var step = 0
        private var until = 0L
        private var running = false
        private var last = 0L
        private var frames = 0
        private var spent = 0L

        private val face = FriendFaceController()
        private val rig = Rig()
        private var toy: ToyMesh? = null
        private val rgb = IntArray(SIDE * SIDE)
        private val depth = FloatArray(SIDE * SIDE)
        private val bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        private val area = Rect()
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff674557.toInt(); textAlign = Paint.Align.CENTER }
        private var caption = ""
        private var track: AudioTrack? = null
        private var voice: TtsSpeaker? = null

        init { setOnClickListener { if (onlyAnimal == null) { dress(Animal.entries[(animal.ordinal + 1) % Animal.entries.size]); step = 0; play() } } }

        fun run(on: Boolean) {
            running = on
            if (!on) { hush(); face.settle(); return }
            dress(animal)
            play()
            last = 0L
            if (blink) while (face.brain.eyeOpen > .12f) face.update(8f)
            invalidate()
        }

        private fun dress(next: Animal) {
            animal = next
            toy = FriendModel(Look(next, com.bunnyos.Accent.base and 0xFFFFFF, pick("extra", Accessory.entries) ?: Accessory.NONE,
                pick("hat", Hat.entries) ?: Hat.NONE, pick("glasses", Glasses.entries) ?: Glasses.NONE)).build()
            val (x, y) = earRoot(next)
            rig.earRoot(x, y)
        }

        private fun play() {
            hush()
            val n = step
            when {
                !touring -> when {
                    onlyViseme != null -> hold(onlyViseme)
                    say != null -> talk(say)
                    speakText != null -> voice(speakText)
                    else -> show(onlyState ?: FaceState.IDLE)
                }
                n < states.size -> show(states[n])
                n < states.size + Viseme.entries.size -> hold(Viseme.entries[n - states.size])
                else -> talk("Hello! My name is ${animal.label}. Shall we play a game?")
            }
        }

        private fun show(state: FaceState) {
            face.setState(state)
            caption = if (blink) "Blink" else state.name.lowercase().replaceFirstChar(Char::uppercase)
            until = System.currentTimeMillis() + 2200
        }

        private fun hold(viseme: Viseme) {
            var t = 0L
            face.speak(VisemeTimeline(listOf(VisemeEvent(0, viseme)), Long.MAX_VALUE)) { t++ }
            caption = viseme.name
            until = System.currentTimeMillis() + 1100
        }

        private fun talk(text: String) {
            val ms = VisemeTimeline.estimateMs(text) + 600
            val rate = 16000
            val silence = ShortArray((ms * rate / 1000).toInt())
            val player = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(silence.size * 2).build()
            player.write(silence, 0, silence.size)
            player.play()
            track = player
            face.speak(VisemeTimeline.fromText(text, ms), PlaybackClock { (player.playbackHeadPosition.toLong() and 0xffffffffL) * 1000 / rate })
            caption = "Talking"
            until = System.currentTimeMillis() + ms + 500
        }

        private fun voice(text: String) {
            val speaker = voice ?: TtsSpeaker(context, friend = { animal }).also { it.usesEnvelope = intent.getBooleanExtra("envelope", false); voice = it }
            caption = "Speaking"
            until = Long.MAX_VALUE
            speaker.speak(text, face) {
                caption = "Done"
                if (loop) until = System.currentTimeMillis() + 1500 else until = Long.MAX_VALUE - 1
            }
        }

        private fun hush() {
            voice?.stop()
            face.stopSpeaking()
            track?.release()
            track = null
        }

        override fun onDraw(canvas: Canvas) {
            val mesh = toy ?: return
            val now = System.nanoTime()
            if (touring && System.currentTimeMillis() > until) {
                step++
                if (step > states.size + Viseme.entries.size) {
                    step = 0
                    if (onlyAnimal == null) dress(Animal.entries[(animal.ordinal + 1) % Animal.entries.size])
                }
                play()
            } else if (!touring && (say != null || loop && speakText != null) && System.currentTimeMillis() > until) play()
            if (!blink) face.update(if (last == 0L) 16f else (now - last) / 1e6f)
            last = now
            face.apply(rig)
            val start = System.nanoTime()
            face.shape(mesh)
            val shaped = System.nanoTime()
            mesh.render(rig, SIDE, rgb, depth, TOY_TOP - .3f, TOY_BOTTOM + .42f)
            spent += shaped - start
            if (++frames == 120) {
                Log.d("FaceLab", "face ${spent / frames / 1000} us, whole toy ${(System.nanoTime() - start) / 1000} us")
                frames = 0
                spent = 0
            }
            bitmap.setPixels(rgb, 0, SIDE, 0, 0, SIDE, SIDE)
            canvas.drawColor(Color.rgb(0xf8, 0xe9, 0xe2))
            area.set(0, 0, width, height)
            canvas.drawBitmap(bitmap, null, area, null)
            ink.textSize = height * .05f
            canvas.drawText("${animal.label}, $caption", width / 2f, height * .935f, ink)
            if (running) postInvalidateOnAnimation()
        }
    }

    private companion object { const val SIDE = 454 }
}
