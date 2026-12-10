package com.bunnyos.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import kotlin.math.cos
import kotlin.math.sin

/**
 * Deterministic offline renders used for design review: a 20 second showcase reel and a still
 * of every expression. Frames are written to the app's files dir and pulled with
 * `adb exec-out run-as com.bunnyos tar c files/reel` (debug builds only).
 */
object ReelRecorder {
    private const val TAG = "bunnyOS.reel"
    const val FPS = 30
    const val SIZE = 450

    private class Cue(val at: Float, val run: (FaceBrain) -> Unit)

    fun renderReel(context: Context) {
        val dir = File(context.filesDir, "reel").apply { deleteRecursively(); mkdirs() }
        val brain = FaceBrain(seed = 7L)
        val renderer = FaceRenderer()
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        brain.hour = 11f
        val cues = listOf(
            Cue(0.0f) { it.snap(Expression.NEUTRAL) },
            Cue(1.5f) { it.show(Expression.HAPPY) },
            Cue(2.6f) { it.show(Expression.LAUGH) },
            Cue(3.7f) { it.show(Expression.LOVE) },
            Cue(4.9f) { it.show(Expression.WINK) },
            Cue(5.9f) { it.show(Expression.SURPRISED) },
            Cue(6.9f) { it.show(Expression.CURIOUS) },
            Cue(7.9f) { it.show(Expression.THINKING) },
            Cue(9.0f) { it.show(Expression.LISTENING) },
            Cue(10.1f) { it.show(Expression.SAD) },
            Cue(11.1f) { it.show(Expression.ANGRY) },
            Cue(12.1f) { it.show(Expression.DIZZY) },
            Cue(13.2f) { it.show(Expression.BORED) },
            Cue(14.2f) { it.show(Expression.COFFEE) },
            // the day cycle on the watch face
            Cue(15.6f) { it.hour = 8.25f; it.show(Expression.HAPPY); it.setClock(true) },
            Cue(16.8f) { it.hour = 14.5f; it.minuteTick(); it.show(Expression.NEUTRAL) },
            Cue(17.8f) { it.hour = 22.78f; it.show(Expression.SLEEPY) },
        )
        val ambientFrom = 19.0f
        val total = 20f
        val dt = 1f / FPS
        var cueIdx = 0
        var frame = 0
        var t = 0f
        brain.autonomous = false
        while (t < total) {
            while (cueIdx < cues.size && t >= cues[cueIdx].at) { cues[cueIdx].run(brain); cueIdx++ }
            // a finger drifts across the screen at the start; the eyes follow it
            if (t in 0.3f..1.3f) {
                val u = (t - 0.3f)
                brain.touch(-0.8f + 1.6f * u, 0.25f * sin(u * 6f))
            } else if (t > 1.3f && t < 1.35f) brain.release()
            brain.update(dt)
            val clockText = FaceWorld.timeText(if (brain.clock > 0.01f) brain.hour else 11f)
            if (t >= ambientFrom) {
                val m = 1L
                renderer.draw(canvas, SIZE.toFloat(), brain, FaceWorld.timeText(22.8f), ambient = true,
                    driftX = (sin(m * 0.7) * 1.6).toFloat(), driftY = (cos(m * 1.3) * 1.6).toFloat())
            } else {
                renderer.draw(canvas, SIZE.toFloat(), brain, clockText)
            }
            FileOutputStream(File(dir, "f%04d.png".format(frame))).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            frame++
            t += dt
        }
        File(dir, "DONE").writeText(frame.toString())
        Log.i(TAG, "reel done: $frame frames")
    }

    /** One settled still per expression, plus watch-face day, night and ambient. */
    fun renderPoses(context: Context) {
        val dir = File(context.filesDir, "poses").apply { deleteRecursively(); mkdirs() }
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        fun save(name: String) {
            FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        for (e in Expression.entries) {
            val brain = FaceBrain(seed = 3L).apply { puppet = true; autonomous = false; hour = 11f }
            val renderer = FaceRenderer()
            brain.snap(Expression.NEUTRAL)
            brain.show(e, anticipation = false)
            repeat(60) { brain.update(1f / FPS) }
            renderer.draw(canvas, SIZE.toFloat(), brain, "10:09")
            save(e.name.lowercase())
        }
        val scenes = listOf(
            Triple("watchface-morning", 8.25f, Expression.HAPPY),
            Triple("watchface-day", 14.5f, Expression.NEUTRAL),
            Triple("watchface-night", 22.8f, Expression.SLEEPY),
        )
        for ((name, hour, e) in scenes) {
            val brain = FaceBrain(seed = 3L).apply { puppet = true; autonomous = false; this.hour = hour }
            val renderer = FaceRenderer()
            brain.snap(e)
            brain.setClock(true, instant = true)
            repeat(60) { brain.update(1f / FPS) }
            renderer.draw(canvas, SIZE.toFloat(), brain, FaceWorld.timeText(hour))
            save(name)
        }
        val brain = FaceBrain(seed = 3L)
        val renderer = FaceRenderer()
        renderer.draw(canvas, SIZE.toFloat(), brain, "10:48", ambient = true)
        save("ambient")
        File(dir, "lit.txt").writeText("ambient lit fraction: ${renderer.litFraction}\n")
        File(dir, "DONE").writeText("ok")
        Log.i(TAG, "poses done")
    }
}
