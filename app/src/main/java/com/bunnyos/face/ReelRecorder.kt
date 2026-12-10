package com.bunnyos.face

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import kotlin.math.sin

/**
 * Deterministic offline renders for design review: a 20 second showcase reel and a still of
 * every expression and clock state. Frames go to the app's files dir; pull them with
 * `adb exec-out run-as com.bunnyos tar c files/reel` (debug builds only).
 */
object ReelRecorder {
    private const val TAG = "bunnyOS.reel"
    const val FPS = 30
    const val SIZE = 450

    private class Cue(val at: Float, val run: (FaceBrain) -> Unit)

    private fun ease(u: Float): Float { val t = u.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    fun renderReel(context: Context) {
        val dir = File(context.filesDir, "reel").apply { deleteRecursively(); mkdirs() }
        val brain = FaceBrain(seed = 7L).apply { autonomous = false; hour = 11f }
        val face = FaceRenderer()
        val clock = ClockScene()
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val a = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val oc = Canvas(out); val ac = Canvas(a); val bc = Canvas(b)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        val faceCues = listOf(
            Cue(0.0f) { it.snap(Expression.NEUTRAL) },
            Cue(1.2f) { it.show(Expression.HAPPY) },
            Cue(1.9f) { it.show(Expression.LAUGH) },
            Cue(2.6f) { it.show(Expression.LOVE) },
            Cue(3.4f) { it.show(Expression.WINK) },
            Cue(4.1f) { it.show(Expression.SURPRISED) },
            Cue(4.8f) { it.show(Expression.CURIOUS) },
            Cue(5.5f) { it.show(Expression.THINKING) },
            Cue(6.2f) { it.show(Expression.LISTENING) },
            Cue(6.9f) { it.show(Expression.SAD) },
            Cue(7.6f) { it.show(Expression.ANGRY) },
            Cue(8.3f) { it.show(Expression.DIZZY) },
            Cue(9.1f) { it.show(Expression.BORED) },
            Cue(9.7f) { it.show(Expression.COFFEE) },
        )
        val slideFrom = 10.8f; val slideTo = 11.4f
        val dayFrom = 11.4f; val dayTo = 13.9f
        val digitalAt = 14.0f
        val stopwatchAt = 15.2f
        val timerAt = 16.8f
        val ambientFrom = 19.4f
        val total = 20f
        val dt = 1f / FPS
        var cue = 0
        var frame = 0
        var t = 0f
        // stopwatch and timer run on simulated time; the timer is fast-forwarded so the ring drains on camera
        var simMs = 1_000_000L
        Chrono.clock = { simMs }
        Chrono.alarms = false
        Chrono.stopwatchLapOrReset(); if (Chrono.swRunning) { Chrono.stopwatchToggle(); Chrono.stopwatchLapOrReset() }
        Chrono.resetTimer(context)
        // the stopwatch has been running for a while when it comes on camera
        Chrono.stopwatchToggle(); simMs += 68_000L
        var lapped = false; var timerStarted = false
        clock.snap(8, 10, 0, false)
        while (t < total) {
            while (cue < faceCues.size && t >= faceCues[cue].at) { faceCues[cue].run(brain); cue++ }
            if (t in 0.3f..1.1f) brain.touch(-0.8f + 2f * (t - 0.3f), 0.25f * sin((t - 0.3f) * 6f))
            else if (t > 1.1f && t < 1.15f) brain.release()

            simMs += if (t >= timerAt + 0.3f && Chrono.timerRunning) (dt * 1000f * 34f).toLong() else (dt * 1000f).toLong()
            if (t >= stopwatchAt + 0.8f && !lapped) { lapped = true; Chrono.stopwatchLapOrReset() }
            if (t >= timerAt + 0.3f && !timerStarted) { timerStarted = true; Chrono.setMinutes(context, 1); Chrono.timerToggle(context) }

            // the time of day: morning, sweeping through the afternoon into bedtime
            val hour = 8.17f + (22.78f - 8.17f) * ease((t - dayFrom) / (dayTo - dayFrom))
            val hh = hour.toInt(); val mmF = (hour - hh) * 60f; val mm = mmF.toInt()
            val ss = ((mmF - mm) * 60f).toInt()
            brain.update(dt)
            clock.mode = when {
                t >= timerAt -> ClockScene.TIMER
                t >= stopwatchAt -> ClockScene.STOPWATCH
                t >= digitalAt -> ClockScene.DIGITAL
                else -> ClockScene.ANALOG
            }
            clock.update(dt, hh, mm, if (t < dayTo) ss else ((t * 1f).toInt() % 60), if (t < dayTo) 0f else t % 1f, smooth = mmF - mm)

            when {
                t >= ambientFrom -> {
                    val (dx, dy) = ClockScene.drift(1L)
                    clock.drawAmbient(oc, SIZE.toFloat(), 22, 47, dx, dy)
                }
                t < slideFrom -> face.draw(oc, SIZE.toFloat(), brain)
                t < slideTo -> {
                    // the side button: the face slides away and the clock slides in
                    val u = ease((t - slideFrom) / (slideTo - slideFrom))
                    face.draw(ac, SIZE.toFloat(), brain)
                    clock.draw(bc, SIZE.toFloat())
                    oc.drawColor(android.graphics.Color.BLACK)
                    oc.drawBitmap(a, -u * SIZE, 0f, paint)
                    oc.drawBitmap(b, (1f - u) * SIZE, 0f, paint)
                }
                else -> clock.draw(oc, SIZE.toFloat())
            }
            FileOutputStream(File(dir, "f%04d.png".format(frame))).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            frame++
            t += dt
        }
        Chrono.resetTimer(context)
        Chrono.clock = { android.os.SystemClock.elapsedRealtime() }
        Chrono.alarms = true
        File(dir, "DONE").writeText(frame.toString())
        Log.i(TAG, "reel done: $frame frames")
    }

    /** One settled still per expression, plus the clock in each mode and time of day. */
    fun renderPoses(context: Context) {
        val dir = File(context.filesDir, "poses").apply { deleteRecursively(); mkdirs() }
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        fun save(name: String) {
            FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        for (e in Expression.entries) {
            val brain = FaceBrain(seed = 3L).apply { puppet = true; autonomous = false; hour = 11f }
            brain.snap(Expression.NEUTRAL)
            brain.show(e, anticipation = false)
            repeat(60) { brain.update(1f / FPS) }
            FaceRenderer().draw(canvas, SIZE.toFloat(), brain)
            save(e.name.lowercase())
        }
        data class ClockShot(val name: String, val h: Int, val m: Int, val s: Int, val digital: Boolean)
        val shots = listOf(
            ClockShot("clock-morning", 8, 15, 42, false),
            ClockShot("clock-day", 10, 9, 30, false),
            ClockShot("clock-night", 22, 47, 12, false),
            ClockShot("digital-day", 10, 9, 30, true),
            ClockShot("digital-night", 22, 47, 12, true),
        )
        for (c in shots) {
            val scene = ClockScene()
            scene.snap(c.h, c.m, c.s, c.digital)
            repeat(30) { scene.update(1f / FPS, c.h, c.m, c.s, 0f) }
            scene.draw(canvas, SIZE.toFloat())
            save(c.name)
        }
        var sim = 5_000_000L
        Chrono.clock = { sim }
        Chrono.alarms = false
        fun chronoShot(name: String, mode: Int) {
            val scene = ClockScene()
            scene.snap(10, 9, 30, false)
            scene.snapMode(mode)
            repeat(10) { scene.update(1f / FPS, 10, 9, 30, 0f) }
            scene.draw(canvas, SIZE.toFloat())
            save(name)
        }
        Chrono.stopwatchToggle(); sim += 31_200L; Chrono.stopwatchLapOrReset(); sim += 52_700L
        chronoShot("stopwatch", ClockScene.STOPWATCH)
        Chrono.stopwatchToggle(); Chrono.stopwatchLapOrReset()
        Chrono.setMinutes(context, 3)
        chronoShot("timer-set", ClockScene.TIMER)
        Chrono.setMinutes(context, 5); Chrono.timerToggle(context); sim += 166_000L
        chronoShot("timer-running", ClockScene.TIMER)
        sim += 200_000L; Chrono.finish(); sim += 400L
        chronoShot("timer-done", ClockScene.TIMER)
        Chrono.resetTimer(context)
        Chrono.clock = { android.os.SystemClock.elapsedRealtime() }
        Chrono.alarms = true

        ClockScene().drawAmbient(canvas, SIZE.toFloat(), 10, 9, 0f, 0f)
        save("ambient")
        var lit = 0
        val px = IntArray(SIZE * SIZE)
        bmp.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        for (p in px) if ((p and 0xFFFFFF) != 0) lit++
        File(dir, "lit.txt").writeText("ambient lit pixels: $lit of ${(SIZE * SIZE * 0.785f).toInt()} on-screen (${"%.1f".format(lit * 100f / (SIZE * SIZE * 0.785f))}%)\n")
        File(dir, "DONE").writeText("ok")
        Log.i(TAG, "poses done")
    }

    /**
     * Short motion loops of the timer, stopwatch and seconds ring for the board, plus stopwatch
     * frames across tenths and seconds rollovers to check that no digit ever moves.
     */
    fun renderLoops(context: Context) {
        val root = File(context.filesDir, "loops").apply { deleteRecursively(); mkdirs() }
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val size = SIZE.toFloat(); val r = size / 2f; val c = size / 2f
        var sim = 9_000_000L
        Chrono.clock = { sim }
        Chrono.alarms = false
        fun reset() {
            Chrono.resetTimer(context)
            if (Chrono.swRunning) Chrono.stopwatchToggle()
            Chrono.stopwatchLapOrReset()
        }
        fun loop(name: String, seconds: Float, mode: Int, speed: (Float) -> Float = { 1f }, at: (Float, ClockScene) -> Unit) {
            val dir = File(root, name).apply { mkdirs() }
            val scene = ClockScene()
            scene.snap(10, 9, 30, false); scene.snapMode(mode)
            val dt = 1f / FPS
            var t = 0f; var frame = 0
            while (t < seconds) {
                at(t, scene)
                sim += (dt * 1000f * speed(t)).toLong()
                scene.update(dt, 10, 9, 30, 0f)
                scene.draw(canvas, size)
                FileOutputStream(File(dir, "f%03d.png".format(frame))).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                t += dt; frame++
            }
        }
        fun once(): (Float) -> Boolean { var done = false; return { _ -> if (done) false else { done = true; true } } }

        // timer: pick 5 minutes (the chip wobbles), press start (crouch, then go), ring drains
        reset(); Chrono.setMinutes(context, 3)
        val chip = once(); val start = once()
        loop("timer", 3.2f, ClockScene.TIMER, speed = { if (it > 1.1f) 40f else 1f }) { t, scene ->
            if (t >= 0.3f && chip(t)) scene.tap(c + 0.5f * r * 0.25f, c + r * 0.2f, size, context)
            if (t >= 1.0f && start(t)) scene.tap(c, c + r * 0.47f, size, context)
        }
        // finish: the last second of a minute, then the dial jiggles and the ring pulses
        reset(); Chrono.setMinutes(context, 1); Chrono.timerToggle(context); sim += 59_300L
        loop("finish", 3.4f, ClockScene.TIMER) { _, _ -> }
        // stopwatch: start, a few ticks, a lap
        reset()
        val swStart = once(); val lap = once()
        sim += 0L
        loop("stopwatch", 3.0f, ClockScene.STOPWATCH) { t, scene ->
            if (t >= 0.3f && swStart(t)) scene.tap(c + r * 0.27f, c + r * 0.47f, size, context)
            if (t >= 2.2f && lap(t)) scene.tap(c - r * 0.27f, c + r * 0.47f, size, context)
        }
        // digital seconds ring across the top of the minute
        run {
            val dir = File(root, "seconds").apply { mkdirs() }
            val scene = ClockScene(); scene.snap(10, 9, 57, true)
            var secs = 57.4f; var frame = 0
            while (secs < 61.2f) {
                val m = if (secs >= 60f) 10 else 9
                val s = secs % 60f
                scene.update(1f / FPS, 10, m, s.toInt(), s - s.toInt())
                scene.draw(canvas, size)
                FileOutputStream(File(dir, "f%03d.png".format(frame))).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                secs += 1f / FPS; frame++
            }
        }
        // rollover check: the stopwatch either side of x.9 -> y.0 and 19.9 -> 20.0
        run {
            val dir = File(root, "rollover").apply { mkdirs() }
            reset(); Chrono.stopwatchToggle()
            val begin = sim
            val scene = ClockScene(); scene.snap(10, 9, 30, false); scene.snapMode(ClockScene.STOPWATCH)
            repeat(40) { scene.update(1f / FPS, 10, 9, 30, 0f) }
            for (ms in longArrayOf(10_850, 10_950, 11_050, 19_850, 19_950, 20_050, 20_150)) {
                sim = begin + ms
                repeat(40) { scene.update(1f / FPS, 10, 9, 30, 0f) }   // let any pop settle: compare positions, not motion
                sim = begin + ms
                scene.draw(canvas, size)
                FileOutputStream(File(dir, "sw-$ms.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        reset()
        Chrono.clock = { android.os.SystemClock.elapsedRealtime() }
        Chrono.alarms = true
        File(root, "DONE").writeText("ok")
        Log.i(TAG, "loops done")
    }
}
