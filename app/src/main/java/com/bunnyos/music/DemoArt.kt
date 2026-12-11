package com.bunnyos.music

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader

/**
 * Cover art for the demo tunes, painted in code; one tune has no art at all so the fallback
 * record is exercised.
 */
object DemoArt {
    private const val S = 256

    fun paint(i: Int): Bitmap? = when (i) {
        0 -> pebbles()
        1 -> moon()
        3 -> stripes()
        4 -> clouds()
        else -> null
    }

    private fun pebbles(): Bitmap {
        val b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, S.toFloat(), 0xFFFFC24A.toInt(), 0xFFFF7A2E.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, S.toFloat(), S.toFloat(), p)
        p.shader = null
        val colors = intArrayOf(0xFFFFF1D6.toInt(), 0xFF2B2622.toInt(), 0xFFFFE08A.toInt(), 0xFFE8501C.toInt())
        val rnd = java.util.Random(3)
        for (k in 0 until 26) {
            p.color = colors[k % colors.size]
            val x = rnd.nextFloat() * S; val y = rnd.nextFloat() * S
            val rr = 10f + rnd.nextFloat() * 22f
            c.drawOval(x - rr * 1.25f, y - rr, x + rr * 1.25f, y + rr, p)
        }
        return b
    }

    private fun moon(): Bitmap {
        val b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, S.toFloat(), 0xFF2E3A8C.toInt(), 0xFF7B6FD6.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, S.toFloat(), S.toFloat(), p)
        p.shader = null
        p.color = 0xFFFFE9A8.toInt()
        c.drawCircle(S * 0.42f, S * 0.42f, S * 0.24f, p)
        p.color = 0xFF3A4296.toInt()
        c.drawCircle(S * 0.52f, S * 0.34f, S * 0.21f, p)
        p.color = Color.WHITE
        val rnd = java.util.Random(9)
        val star = Path()
        for (k in 0 until 14) {
            val x = rnd.nextFloat() * S; val y = rnd.nextFloat() * S
            val r = 2f + rnd.nextFloat() * 4f
            star.reset(); star.addCircle(x, y, r, Path.Direction.CW)
            c.drawPath(star, p)
        }
        p.color = 0xFFF2ECE1.toInt()
        c.drawRoundRect(-20f, S * 0.78f, S + 20f, S + 40f, 60f, 60f, p)
        return b
    }

    private fun stripes(): Bitmap {
        val b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFF9ED8B4.toInt())
        p.color = 0xFF5FB386.toInt()
        for (k in -4 until 12) {
            val x = k * 36f
            val path = Path(); path.moveTo(x, 0f); path.lineTo(x + 18f, 0f); path.lineTo(x + 18f + S, S.toFloat()); path.lineTo(x + S, S.toFloat()); path.close()
            c.drawPath(path, p)
        }
        p.color = 0xFFFFF1D6.toInt()
        c.drawCircle(S * 0.5f, S * 0.56f, S * 0.2f, p)
        p.color = 0xFFE8501C.toInt()
        c.drawCircle(S * 0.5f, S * 0.56f, S * 0.09f, p)
        return b
    }

    private fun clouds(): Bitmap {
        val b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, S.toFloat(), 0xFFFFB8C8.toInt(), 0xFFFFE3D1.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, S.toFloat(), S.toFloat(), p)
        p.shader = null
        p.color = Color.WHITE
        for ((x, y, r) in listOf(Triple(0.3f, 0.4f, 0.16f), Triple(0.46f, 0.34f, 0.2f), Triple(0.64f, 0.42f, 0.15f), Triple(0.72f, 0.74f, 0.12f), Triple(0.58f, 0.78f, 0.15f))) {
            c.drawCircle(S * x, S * y, S * r, p)
        }
        c.drawRect(S * 0.3f, S * 0.4f, S * 0.66f, S * 0.56f, p)
        return b
    }
}
