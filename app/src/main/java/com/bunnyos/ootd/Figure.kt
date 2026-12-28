package com.bunnyos.ootd

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.LruCache

/** Cache cropped art by view and dye. Only the finished poses need the full canvas. */
class Figure(private val assets: AssetManager, val m: Manifest, private val wardrobe: Wardrobe = Wardrobe(m)) {
    private val tinted = object : LruCache<Layer, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: Layer, value: Bitmap) = value.byteCount
    }
    private val scratch = IntArray(m.canvasW * m.canvasH)

    private fun layerBitmap(layer: Layer): Bitmap {
        tinted.get(layer)?.let { return it }
        val src = assets.open("ootd/${layer.file}").use { BitmapFactory.decodeStream(it) }
        val bmp = if (layer.tint == null) src else {
            val w = src.width
            val h = src.height
            src.getPixels(scratch, 0, w, 0, 0, w, h)
            src.recycle()
            val tile = m.patterns.getOrNull(layer.pattern)?.let(Patterns::tile)
            Tint.apply(scratch, w, h, layer.tint, tile, scratch, studio = true)
            Bitmap.createBitmap(scratch, w, h, Bitmap.Config.ARGB_8888)
        }
        tinted.put(layer, bmp)
        return bmp
    }

    @Synchronized
    fun compose(o: Outfit, angle: Int = REST_ANGLE): Bitmap =
        paint(wardrobe.layers(o), angle, intArrayOf(0, 0, m.canvasW, m.canvasH))

    /** A square of [o] facing front: [side] canvas pixels from ([left], [top]). */
    @Synchronized
    fun square(o: Outfit, left: Int, top: Int, side: Int): Bitmap = paint(wardrobe.layers(o), 0, intArrayOf(left, top, left + side, top + side))

    @Synchronized
    fun itemBitmap(item: Item, worn: Worn): Bitmap {
        val layers = buildList {
            add(Layer(item.shade, 0f, worn.main, if (item.patternable) worn.pattern else -1))
            item.trimFile?.let { add(Layer(it, .5f, worn.trim, -1)) }
        }
        return paint(layers, 0, item.bounds)
    }

    private fun paint(layers: List<Layer>, angle: Int, bounds: IntArray): Bitmap {
        val (left, top, right, bottom) = bounds
        val out = Bitmap.createBitmap(right - left, bottom - top, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        for (layer in layers) {
            val file = m.viewFile(layer.file, angle)
            val (x, y) = m.origins.getValue(file)
            canvas.drawBitmap(layerBitmap(layer.copy(file = file)), (x - left).toFloat(), (y - top).toFloat(), null)
        }
        return out
    }
}
