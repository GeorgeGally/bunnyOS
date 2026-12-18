package com.bunnyos.faces

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.os.BatteryManager
import com.bunnyos.steps.StepHistoryStore
import java.io.InputStream
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import kotlin.math.min
import kotlin.math.sin

/**
 * One look of the bunnyOS watch face, drawn live inside the app.
 *
 * The looks exist once, as the scenes of the system face (watchface.xml and its images, packed into the app's assets by
 * the build). This draws the small part of the Watch Face Format those scenes use, so the clock in the app and the face
 * on the watch cannot drift apart. The colour is the app's system colour and the Friend is the one chosen in the app.
 */
internal class WornFace private constructor(
    private val scene: FaceNode,
    private val fonts: Map<String, Map<String, FaceNode>>,
    private val images: Map<String, Bitmap>,
    private val context: Context,
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()
    private val now = HashMap<String, Double>()
    private var weekday = ""
    private var readAt = -1

    fun draw(canvas: Canvas, size: Float, alpha: Float, hour: Int, minute: Int, second: Int, fraction: Float) {
        read(hour, minute, second, fraction)
        val layer = if (alpha < 1f) canvas.saveLayerAlpha(0f, 0f, size, size, (alpha * 255).toInt()) else canvas.save()
        canvas.scale(size / SIZE, size / SIZE)
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        canvas.drawRect(0f, 0f, SIZE, SIZE, paint)
        children(canvas, scene, 1f)
        canvas.restoreToCount(layer)
    }

    private fun read(hour: Int, minute: Int, second: Int, fraction: Float) {
        now["HOUR_0_23"] = hour.toDouble()
        now["HOUR_1_12"] = twelve(hour).toDouble()
        now["AMPM_STATE"] = if (hour >= 12) 1.0 else 0.0
        now["MINUTE"] = minute.toDouble()
        now["SECOND"] = second.toDouble()
        now["SECOND_MILLISECOND"] = fraction * 1000.0
        now["MILLISECOND"] = fraction * 1000.0
        if (readAt == minute) return
        readAt = minute
        val today = LocalDate.now()
        weekday = today.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
        now["DAY"] = today.dayOfMonth.toDouble()
        now["MONTH"] = today.monthValue.toDouble()
        now["BATTERY_PERCENT"] = context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).toDouble()
        now["STEP_COUNT"] = (StepHistoryStore.get(context).history.value[today]?.count ?: 0L).toDouble()
    }

    private fun children(canvas: Canvas, node: FaceNode, alpha: Float) {
        for (child in node.children) draw(canvas, child, alpha)
    }

    private fun draw(canvas: Canvas, node: FaceNode, alpha: Float) {
        when (node.tag) {
            "ListConfiguration", "ListOption" -> children(canvas, node, alpha)
            "Condition" -> {
                val tests = node.child("Expressions")?.children.orEmpty()
                val hit = node.children.firstOrNull { c ->
                    c.tag == "Compare" && tests.any { it["name"] == c["expression"] && it.formula(it.text)(now) != 0.0 }
                } ?: node.child("Default")
                if (hit != null) children(canvas, hit, alpha)
            }
            "Group" -> placed(canvas, node) { children(canvas, node, alpha * (node.moving("alpha", 255f) / 255f)) }
            "AnalogClock" -> placed(canvas, node) { for (hand in node.children) hand(canvas, hand, alpha) }
            "DigitalClock" -> placed(canvas, node) { for (text in node.children) time(canvas, text, alpha) }
            "PartImage" -> node.child("Image")?.let {
                val x = node.num("x"); val y = node.num("y"); val w = node.num("width"); val h = node.num("height")
                canvas.save()
                canvas.rotate(node.moving("angle", node.num("angle")), x + w * node.num("pivotX"), y + h * node.num("pivotY"))
                paint.colorFilter = node.tint
                image(canvas, it["resource"], x, y, w, h, alpha)
                paint.colorFilter = null
                canvas.restore()
            }
            "PartDraw" -> placed(canvas, node) { for (shape in node.children) shape(canvas, shape, alpha) }
            "PartText" -> placed(canvas, node) {
                val text = node.child("Text") ?: return@placed
                val font = text.child("Font") ?: return@placed
                val template = font.child("Template") ?: return@placed
                val values = template.children.map { p ->
                    if (p["expression"] == "[DAY_OF_WEEK_S]") weekday else p.formula(p["expression"])(now).toInt()
                }
                write(canvas, font, template.text.trim().format(Locale.getDefault(), *values.toTypedArray()), text["align"], node.num("width"), node.num("height"), alpha)
            }
        }
    }

    private inline fun placed(canvas: Canvas, node: FaceNode, block: () -> Unit) {
        canvas.save()
        canvas.translate(node.num("x"), node.moving("y", node.num("y")))
        val angle = node.moving("angle", node.num("angle"))
        if (angle != 0f) canvas.rotate(angle, node.num("width") * node.pivot("pivotX"), node.num("height") * node.pivot("pivotY"))
        block()
        canvas.restore()
    }

    /** The value of [target], from the node's own Transform when it has one. */
    private fun FaceNode.moving(target: String, still: Float): Float =
        children.firstOrNull { it.tag == "Transform" && it["target"] == target }?.let { it.formula(it["value"])(now).toFloat() } ?: still

    private fun hand(canvas: Canvas, node: FaceNode, alpha: Float) {
        val second = now.getValue("SECOND")
        val minute = now.getValue("MINUTE") + second / 60.0
        val angle = when (node.tag) {
            "HourHand" -> (now.getValue("HOUR_0_23") % 12 + minute / 60.0) * 30.0
            "MinuteHand" -> minute * 6.0
            "SecondHand" -> second * 6.0
            else -> return
        }
        val x = node.num("x"); val y = node.num("y"); val w = node.num("width"); val h = node.num("height")
        canvas.save()
        canvas.rotate(angle.toFloat(), x + w * node.num("pivotX"), y + h * node.num("pivotY"))
        paint.colorFilter = node.tint
        image(canvas, node["resource"], x, y, w, h, alpha)
        paint.colorFilter = null
        canvas.restore()
    }

    private fun image(canvas: Canvas, name: String, x: Float, y: Float, w: Float, h: Float, alpha: Float) {
        val bitmap = images[name] ?: return
        box.set(x, y, x + w, y + h)
        paint.color = Color.BLACK
        paint.alpha = (alpha * 255).toInt()
        canvas.drawBitmap(bitmap, null, box, paint)
    }

    private fun shape(canvas: Canvas, node: FaceNode, alpha: Float) {
        for (ink in node.children) {
            if (ink.tag != "Fill" && ink.tag != "Stroke") continue
            paint.color = ink.color
            paint.alpha = (paint.alpha * alpha).toInt()
            paint.style = if (ink.tag == "Fill") Paint.Style.FILL else Paint.Style.STROKE
            paint.strokeWidth = ink.num("thickness")
            paint.strokeCap = if (ink["cap"] == "ROUND") Paint.Cap.ROUND else Paint.Cap.BUTT
            val w = node.num("width"); val h = node.num("height")
            box.set(node.num("x"), node.num("y"), node.num("x") + w, node.num("y") + h)
            when (node.tag) {
                "Rectangle" -> canvas.drawRect(box, paint)
                "RoundRectangle" -> canvas.drawRoundRect(box, node.num("cornerRadiusX"), node.num("cornerRadiusY"), paint)
                "Ellipse" -> canvas.drawOval(box, paint)
                "Arc" -> {
                    box.set(node.num("centerX") - w / 2f, node.num("centerY") - h / 2f, node.num("centerX") + w / 2f, node.num("centerY") + h / 2f)
                    val from = node.moving("startAngle", node.num("startAngle"))
                    canvas.drawArc(box, from - 90f, node.moving("endAngle", node.num("endAngle")) - from, false, paint)
                }
            }
        }
        paint.style = Paint.Style.FILL
    }

    private fun time(canvas: Canvas, node: FaceNode, alpha: Float) {
        val hour = now.getValue("HOUR_0_23").toInt()
        val h = if (node["hourFormat"] == "24") hour else twelve(hour)
        val text = when (node["format"]) {
            "h" -> "$h"
            "hh" -> "%02d".format(Locale.ROOT, h)
            "mm" -> "%02d".format(Locale.ROOT, now.getValue("MINUTE").toInt())
            "ss" -> "%02d".format(Locale.ROOT, now.getValue("SECOND").toInt())
            "h:mm:ss" -> "%d:%02d:%02d".format(Locale.ROOT, h, now.getValue("MINUTE").toInt(), now.getValue("SECOND").toInt())
            else -> "%d:%02d".format(Locale.ROOT, h, now.getValue("MINUTE").toInt())
        }
        val w = node.num("width"); val high = node.num("height")
        val font = node.child("Font")
        if (font != null) { write(canvas, font, text, node["align"], w, high, alpha); return }
        val bitmapFont = node.child("BitmapFont") ?: return
        val glyphs = fonts[bitmapFont["family"]] ?: return
        val size = bitmapFont.num("size")
        val line = text.mapNotNull { glyphs[it.toString()] }
        fun wide(g: FaceNode) = g.num("width") * size / g.num("height")
        var x = start(node["align"], w, line.sumOf { wide(it).toDouble() }.toFloat())
        for (g in line) {
            image(canvas, g["resource"], x, (high - size) / 2f, wide(g), size, alpha)
            x += wide(g)
        }
    }

    private fun write(canvas: Canvas, font: FaceNode, text: String, align: String, w: Float, h: Float, alpha: Float) {
        paint.color = font.color
        paint.alpha = (paint.alpha * alpha).toInt()
        paint.textSize = font.num("size")
        paint.typeface = if (font["weight"] == "BOLD") Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        canvas.drawText(text, start(align, w, paint.measureText(text)), h / 2f - (paint.ascent() + paint.descent()) / 2f, paint)
    }

    private fun start(align: String, w: Float, wide: Float) = if (align == "CENTER") (w - wide) / 2f else 0f

    private fun twelve(hour: Int) = if (hour % 12 == 0) 12 else hour % 12

    companion object {
        private const val SIZE = 450f
        private const val DIR = "watchface"

        /** Reads the look and its images; slow, so never on the main thread. */
        fun load(context: Context, face: FaceChoice, colour: Int, friend: String = FaceFriend.current(context)): WornFace {
            val assets = context.assets
            val file = assets.open("$DIR/watchface.xml").use { FaceFile.read(it, face.mode, colour, friend) }
            val paths = assets.list(DIR).orEmpty().associateBy { it.substringBeforeLast('.') }
            val images = file.images().associateWith { name ->
                assets.open("$DIR/${paths.getValue(name)}").use { checkNotNull(BitmapFactory.decodeStream(it)) { name } }
            }
            return WornFace(file.scene, file.fonts, images, context.applicationContext)
        }
    }
}

/** One element of watchface.xml, with its numbers, colours and formulas read once. */
internal class FaceNode(val tag: String, private val attributes: Map<String, String>) {
    val children = ArrayList<FaceNode>()
    var text = ""
    private val numbers = HashMap<String, Float>()
    private var formula: Formula? = null

    operator fun get(name: String) = attributes[name].orEmpty()
    fun num(name: String) = numbers.getOrPut(name) { attributes[name]?.toFloat() ?: 0f }
    /** Where the node turns, as a part of its size: the middle unless it says. */
    fun pivot(name: String) = numbers.getOrPut(name) { attributes[name]?.toFloat() ?: .5f }
    val color by lazy { Color.parseColor(this["color"]) }
    /** The watch multiplies a tint with the picture, so tinted pictures are white. */
    val tint by lazy { attributes["tintColor"]?.let { PorterDuffColorFilter(Color.parseColor(it), PorterDuff.Mode.MULTIPLY) } }
    fun child(tag: String) = children.firstOrNull { it.tag == tag }
    /** The node's one formula, [source]. */
    fun formula(source: String): Formula = formula ?: FaceFormula.parse(source).also { formula = it }
    fun all(): Sequence<FaceNode> = sequenceOf(this) + children.asSequence().flatMap { it.all() }
}

/** The awake scene of one mode of watchface.xml in one colour, and the bitmap fonts by family and character. */
internal class FaceFile private constructor(val scene: FaceNode, val fonts: Map<String, Map<String, FaceNode>>) {
    /** Every image the scene can show. */
    fun images(): Set<String> = scene.all().flatMap { node ->
        if (node.tag == "BitmapFont") fonts.getValue(node["family"]).values.asSequence().map { it["resource"] }
        else sequenceOf(node["resource"])
    }.filter { it.isNotEmpty() }.toSet()

    companion object {
        fun read(xml: InputStream, mode: String, colour: Int, friend: String? = null): FaceFile {
            val chosen = HashMap<String, String>()
            val fonts = HashMap<String, Map<String, FaceNode>>()
            var scene: FaceNode? = null
            val open = ArrayList<FaceNode>()
            var skipping = 0
            val handler = object : DefaultHandler() {
                override fun startElement(uri: String?, local: String?, name: String, a: Attributes) {
                    if (skipping > 0) { skipping++; return }
                    val node = FaceNode(name, (0 until a.length).associate { a.getQName(it) to a.getValue(it) })
                    val parent = open.lastOrNull()
                    if (name == "ListConfiguration" && node["defaultValue"].isNotEmpty()) chosen[node["id"]] = when (node["id"]) {
                        "mode" -> mode
                        "colour" -> "c$colour"
                        "friend" -> friend ?: node["defaultValue"]
                        else -> node["defaultValue"]
                    }
                    // only what is in use is kept: the file holds every Friend in every colour, the always-on scenes
                    // and the copies for the app's choice
                    val unused = (name == "ListOption" && node["id"] != chosen[parent?.get("id")]) ||
                        (name == "Group" && node["name"] == "ambient") || name == "ComplicationSlot"
                    if (unused) { skipping = 1; return }
                    parent?.children?.add(node)
                    open.add(node)
                }

                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (skipping == 0) open.lastOrNull()?.let { it.text += String(ch, start, length) }
                }

                override fun endElement(uri: String?, local: String?, name: String) {
                    if (skipping > 0) { skipping--; return }
                    val node = open.removeAt(open.lastIndex)
                    if (name == "BitmapFont" && node["name"].isNotEmpty()) fonts[node["name"]] = node.children.associateBy { it["name"] }
                    if (name == "Group" && node["name"] == "awake") scene = node
                }
            }
            SAXParserFactory.newInstance().newSAXParser().parse(xml, handler)
            return FaceFile(checkNotNull(scene) { "no awake scene" }, fonts)
        }
    }
}

internal typealias Formula = (Map<String, Double>) -> Double

/** The arithmetic the face uses: + - * / %, comparisons, || and &&, sin, clamp and [SOURCE] values. True is 1. */
internal class FaceFormula private constructor(source: String) {
    private val tokens = TOKEN.findAll(source).map { it.value }.toList()
    private var at = 0

    private fun take(vararg wanted: String): String? = tokens.getOrNull(at)?.takeIf { it in wanted }?.also { at++ }

    private fun chain(next: () -> Formula, vararg signs: String): Formula {
        var left = next()
        while (true) {
            val sign = take(*signs) ?: return left
            val a = left
            val b = next()
            left = { v -> apply(sign, a(v), b(v)) }
        }
    }

    private fun or(): Formula = chain(::and, "||")
    private fun and(): Formula = chain(::compare, "&&")
    private fun compare(): Formula = chain(::sum, "<", "<=", ">", ">=", "==", "!=")
    private fun sum(): Formula = chain(::product, "+", "-")
    private fun product(): Formula = chain(::value, "*", "/", "%")

    private fun value(): Formula {
        val token = tokens[at++]
        return when {
            token == "-" -> value().let { f -> { v -> -f(v) } }
            token == "(" -> or().also { close() }
            token[0] == '[' -> token.substring(1, token.length - 1).let { name -> { v -> v.getValue(name) } }
            token == "sin" -> arguments().let { (x) -> { v -> sin(x(v)) } }
            token == "clamp" -> arguments().let { (x, low, high) -> { v -> min(maxOf(x(v), low(v)), high(v)) } }
            else -> token.toDouble().let { n -> { _ -> n } }
        }
    }

    private fun arguments(): List<Formula> {
        check(take("(") != null)
        val all = arrayListOf(or())
        while (take(",") != null) all += or()
        close()
        return all
    }

    private fun close() = check(take(")") != null) { "unclosed bracket in $tokens" }

    companion object {
        private val TOKEN = Regex("\\[[A-Z0-9_.]+]|[0-9.]+|[a-z]+|\\|\\||&&|[<>=!]=|[-+*/%()<>,]")

        fun parse(source: String): Formula = FaceFormula(source).run { or().also { check(at == tokens.size) { "cannot read $source" } } }

        private fun apply(sign: String, a: Double, b: Double): Double = when (sign) {
            "+" -> a + b
            "-" -> a - b
            "*" -> a * b
            "/" -> a / b
            "%" -> a % b
            "<" -> truth(a < b)
            "<=" -> truth(a <= b)
            ">" -> truth(a > b)
            ">=" -> truth(a >= b)
            "==" -> truth(a == b)
            "!=" -> truth(a != b)
            "||" -> truth(a != 0.0 || b != 0.0)
            else -> truth(a != 0.0 && b != 0.0)
        }

        private fun truth(yes: Boolean) = if (yes) 1.0 else 0.0
    }
}
