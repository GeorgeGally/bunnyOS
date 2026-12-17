package com.bunnyos.alarms

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import kotlin.math.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path

internal val cream = Color(0xFFFFF4EF)
internal val orange get() = Color(com.bunnyos.Accent.base)
internal val muted = Color(0xFF7A5A53)
internal val charcoal = Color(0xFF24211E)

internal data class Voxel(val x: Float, val y: Float, val z: Float, val w: Float, val d: Float, val h: Float, val color: Color, val layer: Int = 0)
private val white = Color(0xFFF5F6F8)
private val red = Color(0xFFD9183A)
private val coral = Color(0xFFF16A52)
private val yellow = Color(0xFFFFD644)
private val dark = Color(0xFF271920)
private val pink = Color(0xFFFFA6B4)

private fun model(sound: AlarmSound): List<Voxel> = buildList {
    fun box(x: Number, y: Number, z: Number, w: Number, d: Number, h: Number, c: Color, layer: Int = 0) {
        add(Voxel(x.toFloat(), y.toFloat(), z.toFloat(), w.toFloat(), d.toFloat(), h.toFloat(), c, layer))
    }
    when (sound) {
        AlarmSound.BUNNY -> {
            box(-2.3, -1.7, 1, 4.6, 3.4, 4, white)
            box(-2.8, -2, 5, 5.6, 4, 5, white)
            for (x in listOf(-2.2, 1.0)) {
                box(x, -.7, 10, 1.2, 1.6, 4.8, white)
                box(x+.3, .94, 10.8, .6, .12, 3.3, pink)
                box(x-.3, 1.1, .2, 1.8, 2.2, 1.2, white)
            }
            for (x in listOf(-1.8, 1.1)) box(x, 2.04, 7.3, .7, .2, 1, dark)
            box(-.35, 2.08, 6.2, .7, .25, .5, pink)
            box(-2.25, 2.05, 6.25, .8, .13, .45, pink)
            box(1.45, 2.05, 6.25, .8, .13, .45, pink)
        }
        AlarmSound.ROOSTER -> {
            box(-2.8, -2, 3, 5.6, 4, 6, coral)
            box(-2.5, -1.8, 8, 5, 3.8, 5.5, coral)
            for (x in listOf(-1.4, .7)) {
                box(x, .2, .8, .6, .8, 2.4, yellow)
                box(x-.35, .3, .25, 1.3, 2.8, .65, yellow)
            }
            box(2.8, -1.5, 4.4, .65, 3.5, 3, coral)
            box(3.45, -.9, 5, .4, 2.3, 1.9, Color(0xFFD35447))
            box(-.8, -3.9, 5.2, 2, 2, 4.2, Color(0xFFAA423F))
            box(-.7, -4.6, 8, .8, 1.2, 3.1, Color(0xFFBF4B40))
            box(.2, -3.9, 8, .8, 1.2, 2.2, coral)
            for ((x,h) in listOf(-1.6 to .8, -.3 to 1.3, 1.0 to 1.0)) box(x, -.4, 13.5, .95, 1.3, h, red)
            for (x in listOf(-1.9, .75)) {
                box(x, 2.03, 10.3, 1.15, .18, 1.7, white)
                box(x+.35, 2.23, 10.45, .65, .12, 1.15, dark)
            }
            box(-.65, 2.1, 9, 1.5, 1.3, 1.15, yellow)
            box(-.35, 2.14, 7.9, .85, .65, 1.1, red)
        }
        AlarmSound.TRUMPET -> {
            box(-4.2, -.5, 5, 5.7, 1, 1.2, yellow)
            box(-4.8, -.8, 4.7, .6, 1.6, 1.8, cream)
            box(-3.4, -.5, 2.6, 4, 1, .9, yellow)
            box(-3.4, -.5, 3.4, .8, 1, 1.6, yellow)
            box(-.2, -.5, 3.4, .8, 1, 1.6, yellow)
            for (x in listOf(-2.5, -1.2, .1)) {
                box(x, -.2, 6.2, .4, .4, 1.5, orange)
                box(x-.25, -.45, 7.7, .9, .9, .35, cream)
            }
            box(1.3, -.9, 4.7, 1, 1.8, 1.8, orange)
            box(2.3, -1.4, 4.2, .8, 2.8, 2.8, orange)
            box(3.1, -2, 3.6, .65, 4, 4, orange)
            box(3.78, -1.6, 4, .12, 3.2, 3.2, dark)
            box(-2.3, .55, 5.35, .4, .1, .45, dark)
            box(-1.2, .55, 5.35, .4, .1, .45, dark)
        }
        AlarmSound.ROBOT -> {
            box(-2.1, -1.4, 1.5, 4.2, 3.2, 4.7, white)
            box(-3.8, -2.2, 6.4, 7.6, 4.8, 4.8, white)
            box(-3.4, 2.65, 7.65, 6.8, .2, 2.45, dark)
            box(-3.4, 2.87, 7.65, .5, .1, 2.45, Color(0xFF247BFF), layer = 1)
            box(3.82, -1.8, 7.65, .13, 4.4, 2.45, dark)
            for ((x,height) in listOf(-2.1 to 3.0, 1.9 to 6.0)) {
                box(x, -1.2, 11.2, .55, .55, height, white)
                box(x-.08, -1.28, 11.2+height, .71, .71, .6, red)
            }
            box(-3.1, -.2, 2.9, 1, 2, 2.2, white)
            box(2.1, -.2, 2.9, 1, 2, 2.2, white)
            box(-3.2, 1.85, 3, 1.2, .9, 1.3, dark)
            box(2, 1.85, 3, 1.2, .9, 1.3, dark)
            box(-2.1, .2, .2, 1.9, 2.6, 1.2, dark)
            box(.25, .2, .2, 1.9, 2.6, 1.2, dark)
        }
    }
}

internal fun project(x: Float, y: Float, z: Float, angle: Float): Offset {
    val a = angle * PI.toFloat() / 180f
    val rx = x*cos(a)-y*sin(a); val ry = x*sin(a)+y*cos(a)
    return Offset((rx-ry)*.866f, (rx+ry)*.43f-z)
}
internal fun Voxel.corners(angle: Float) = listOf(
    project(x,y,z,angle), project(x+w,y,z,angle), project(x+w,y+d,z,angle), project(x,y+d,z,angle),
    project(x,y,z+h,angle), project(x+w,y,z+h,angle), project(x+w,y+d,z+h,angle), project(x,y+d,z+h,angle))
internal fun Color.shade(k: Float) = Color((red*k).coerceIn(0f,1f), (green*k).coerceIn(0f,1f), (blue*k).coerceIn(0f,1f), alpha)

@Composable
internal fun AlarmCharacter(
    sound: AlarmSound, playing: Boolean, modifier: Modifier = Modifier,
    interactive: Boolean = false, onPreview: () -> Unit = {}
) {
    val cubes = remember(sound) { model(sound) }
    val all = remember(cubes) { (0 until 16).flatMap { turn -> cubes.flatMap { it.corners(turn*22.5f) } } }
    var angle by remember(sound) { mutableFloatStateOf(0f) }
    var velocity by remember(sound) { mutableFloatStateOf(0f) }
    var dragging by remember(sound) { mutableStateOf(false) }
    val active = LocalAlarmActive.current
    val preview by rememberUpdatedState(onPreview)
    LaunchedEffect(sound, dragging, active) {
        if (!active) { velocity = 0f; return@LaunchedEffect }
        if (!dragging && interactive) {
            var previous = withFrameNanos { it }
            while (abs(velocity) > 1f) {
                val now = withFrameNanos { it }
                val dt = ((now-previous)/1_000_000_000f).coerceAtMost(.04f)
                previous = now
                angle = (angle + velocity*dt) % 360f
                velocity *= exp(-dt*4.5f)
            }
        }
    }
    val interaction = if (!interactive) Modifier else Modifier
        .pointerInput(sound) {
            var lastTime = 0L
            detectDragGestures(onDragStart = { dragging=true; velocity=0f; lastTime=0L },
                onDragEnd = { dragging=false }, onDragCancel = { dragging=false; velocity=0f }) { change, delta ->
                change.consume()
                val step = delta.x/size.width*300f
                angle = (angle+step)%360f
                if (lastTime != 0L) {
                    val dt = ((change.uptimeMillis-lastTime)/1000f).coerceIn(.008f,.08f)
                    velocity = (velocity*.65f + step/dt*.35f).coerceIn(-720f,720f)
                }
                lastTime = change.uptimeMillis
            }
        }
        .pointerInput(sound) { detectTapGestures { preview() } }
        .semantics {
            contentDescription = "${sound.title}. Drag to spin; tap to hear."
            role = Role.Button
            onClick("Preview alarm") { preview(); true }
            customActions = listOf(
                CustomAccessibilityAction("Turn left") { angle-=45f; true },
                CustomAccessibilityAction("Turn right") { angle+=45f; true })
        }
    val minX = all.minOf { it.x }; val maxX = all.maxOf { it.x }
    val minY = all.minOf { it.y }; val maxY = all.maxOf { it.y }
    val bounce = remember { Animatable(0f) }
    LaunchedEffect(playing) {
        if (playing) while (true) { bounce.animateTo(1f,tween(180)); bounce.animateTo(0f,tween(320)) }
        else bounce.snapTo(0f)
    }
    Canvas(modifier.then(interaction)) {
        val factor = minOf(size.width*.94f/(maxX-minX), size.height*.90f/(maxY-minY))
        val ox = size.width/2-(minX+maxX)/2*factor
        val oy = size.height*.49f-(minY+maxY)/2*factor-bounce.value*size.height*.020f
        drawOval(Color(0xFF352A24).copy(alpha=.10f), Offset(size.width*.23f,size.height*.94f),Size(size.width*.54f,size.height*.04f))
        drawVoxels(cubes, angle, ox, oy, factor)
    }
}

/** Paints the voxels back to front from the given turn: the same soft isometric look for every alarm figure. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawVoxels(cubes: List<Voxel>, angle: Float, ox: Float, oy: Float, factor: Float) {
    fun face(points: List<Offset>, color: Color) {
        val path = Path().apply {
            points.forEachIndexed { i,p -> val q=Offset(ox+p.x*factor,oy+p.y*factor); if(i==0)moveTo(q.x,q.y)else lineTo(q.x,q.y) }
            close()
        }
        drawPath(path,color)
    }
    val radians = angle*PI.toFloat()/180f
    val ca=cos(radians); val sa=sin(radians)
    val showX = ca+sa > 0
    val showY = ca-sa > 0
    val ordered = cubes.sortedWith(compareBy<Voxel> { if (showY) it.layer else 0 }.thenBy {
        val x=it.x+it.w/2; val y=it.y+it.d/2
        x*(ca+sa)+y*(ca-sa)+(it.z+it.h/2)*.7f
    })
    ordered.forEach { c ->
        val p=c.corners(angle)
        if (showX) face(listOf(p[1],p[2],p[6],p[5]),c.color.shade(.72f))
        else face(listOf(p[0],p[3],p[7],p[4]),c.color.shade(.80f))
        if (showY) face(listOf(p[2],p[3],p[7],p[6]),c.color)
        else face(listOf(p[0],p[1],p[5],p[4]),c.color.shade(.86f))
        face(listOf(p[4],p[5],p[6],p[7]),c.color.shade(1.12f))
    }
}
