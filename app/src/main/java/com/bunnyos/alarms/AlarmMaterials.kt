package com.bunnyos.alarms

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bunnyos.face.ClockDial
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.toArgb
import android.graphics.*
import com.bunnyos.face.Glyphs
import com.bunnyos.music.MusicType

internal val LocalAlarmDiameter = staticCompositionLocalOf { 450f }

internal val alarmInk = Color(0xFF714D47)
internal val alarmPink = Color(0xFFF587A3)
private const val IVORY = 0xFFFFF6F0.toInt()
private const val BLUSH = 0xFFF7E4E2.toInt()
private const val ROSE = 0xFFF58BA6.toInt()
private const val ROSE_SHADE = 0xFFD96786.toInt()

private fun Paint.softShadow(radius: Float, color: Int) {
    shader = null; this.color = color
    maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
}

@Composable
internal fun AlarmPlate(modifier: Modifier = Modifier, rings: Boolean = false) {
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier) {
        drawIntoCanvas {
            val c = it.nativeCanvas
            val r = size.minDimension / 2f
            val x = center.x; val y = center.y
            fun disc(radius: Float, lit: Int, shade: Int, offset: Float = .24f) {
                paint.maskFilter = null; paint.alpha=255
                paint.shader = RadialGradient(x-r*offset, y-r*.48f, r*1.6f,
                    lit, shade, Shader.TileMode.CLAMP)
                c.drawCircle(x,y,radius,paint)
                paint.shader = null
            }
            disc(r, IVORY, BLUSH)
            if (rings) {
                paint.softShadow(r*.026f, 0x5588504E)
                c.drawCircle(x+r*.008f,y+r*.014f,r*.926f,paint)
                disc(r*.927f, 0xFFFFB7C8.toInt(), ROSE_SHADE)
                paint.softShadow(r*.018f, 0x559A4D63)
                c.drawCircle(x,y-r*.018f,r*.872f,paint)
                disc(r*.866f, 0xFFFFFAF6.toInt(), 0xFFECC3C7.toInt())
                paint.softShadow(r*.025f, 0x558F5B55)
                c.drawCircle(x+r*.006f,y+r*.016f,r*.812f,paint)
                disc(r*.807f, IVORY, BLUSH)
            }
            paint.maskFilter=null; paint.style=Paint.Style.FILL
        }
    }
}

@Composable
internal fun AlarmText(
    text: String, size: Int = 13, color: Color = alarmInk, modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Center
) {
    val context = LocalContext.current
    MusicType.load(context)
    val face = remember(context) {
        Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 600, 'wdth' 100").build()
    }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    val density = LocalDensity.current
    val pixels = with(density) { size.sp.toPx() }
    val naturalWidth = MusicType.width(text, pixels)
    val width = with(density) { (naturalWidth + 4.dp.toPx()).toDp() }
    val height = with(density) { (pixels * 1.65f).toDp() }
    Canvas(modifier.width(width).height(height).semantics { contentDescription = text }) {
        val fitted = pixels * minOf(1f, (this.size.width - 2.dp.toPx()).coerceAtLeast(1f) / naturalWidth.coerceAtLeast(1f))
        val x = when (align) {
            TextAlign.Start -> MusicType.width(text, fitted) / 2f + 1.dp.toPx()
            TextAlign.End -> this.size.width - MusicType.width(text, fitted) / 2f - 1.dp.toPx()
            else -> this.size.width / 2f
        }
        drawIntoCanvas {
            val c = it.nativeCanvas
            paint.typeface=face; paint.textSize=fitted; paint.textAlign=Paint.Align.CENTER
            val baseline=this.size.height/2f-(paint.ascent()+paint.descent())/2f
            paint.shader=null; paint.color=Color.White.copy(alpha=color.alpha*.75f).toArgb()
            c.drawText(text,x,baseline+fitted*.045f,paint)
            val lit=if(color==Color.White) 0xFFFFFFFF.toInt() else color.copy(alpha=1f).toArgb()
            val dark=if(color==Color.White) 0xFFFFEBE8.toInt() else Color(color.red*.86f,color.green*.86f,color.blue*.86f).toArgb()
            paint.alpha=(color.alpha*255).toInt()
            paint.shader=LinearGradient(0f,baseline-fitted,0f,baseline,lit,dark,Shader.TileMode.CLAMP)
            c.drawText(text,x,baseline,paint)
            paint.shader=null
        }
    }
}

@Composable
internal fun AlarmDigits(text: String, modifier: Modifier = Modifier, selected: Boolean = false, alignStart: Boolean = false) {
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style=Paint.Style.STROKE; strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND
    } }
    val path = remember { Path() }
    val dots = remember { FloatArray(3) }
    val part = remember { Path() }
    val colonGap = 3.0f
    val groups = text.split(':')
    val paired = groups.size == 2
    Canvas(modifier.semantics { contentDescription = text }) {
        val glyphWidth = if (paired) groups.sumOf { Glyphs.width(it,ClockDial.DIGIT_GAP,tabular=true).toDouble() }.toFloat()+Glyphs.COLON_W+colonGap*2
            else Glyphs.width(text, ClockDial.DIGIT_GAP, tabular = true)
        val h = minOf(size.height*.66f, size.width*.88f*10f/(glyphWidth+3f))
        drawIntoCanvas {
            val c=it.nativeCanvas
            val cx=if(alignStart) (glyphWidth/2f+1.225f)*h/10f else center.x
            if (paired) {
                val k=h/10f
                val leftWidth=Glyphs.width(groups[0],ClockDial.DIGIT_GAP,tabular=true)*k
                val rightWidth=Glyphs.width(groups[1],ClockDial.DIGIT_GAP,tabular=true)*k
                val start=cx-glyphWidth*k/2f
                Glyphs.path(path,groups[0],start+leftWidth/2f,center.y,h,ClockDial.DIGIT_GAP,tabular=true)
                val colonX=start+leftWidth+(colonGap+Glyphs.COLON_W/2f)*k
                Glyphs.path(part,groups[1],start+glyphWidth*k-rightWidth/2f,center.y,h,ClockDial.DIGIT_GAP,tabular=true)
                path.addPath(part)
                dots[0]=colonX; dots[1]=center.y-h*.2f; dots[2]=center.y+h*.24f
            } else Glyphs.path(path,text,cx,center.y,h,ClockDial.DIGIT_GAP,dots,tabular=true)
            paint.strokeWidth=h*.245f
            paint.softShadow(h*.06f, 0x407F4B45)
            c.save(); c.translate(h*.015f,h*.06f); c.drawPath(path,paint); c.restore()
            paint.maskFilter=null; paint.alpha=255
            paint.shader=LinearGradient(0f,center.y-h*.5f,0f,center.y+h*.6f,
                if(selected) 0xFFFFB4C6.toInt() else 0xFF967169.toInt(),
                if(selected) ROSE_SHADE else 0xFF67433F.toInt(),Shader.TileMode.CLAMP)
            c.drawPath(path,paint); paint.shader=null
            if (!dots[0].isNaN()) {
                paint.style=Paint.Style.FILL; paint.color=ROSE
                c.drawCircle(dots[0],dots[1],h*.09f,paint)
                c.drawCircle(dots[0],dots[2],h*.09f,paint)
                paint.style=Paint.Style.STROKE
            }
        }
    }
}

@Composable
internal fun MouldedSurface(primary: Boolean, modifier: Modifier = Modifier, round: Boolean = false) {
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier) {
        drawIntoCanvas {
            val c=it.nativeCanvas
            val hw=if(round) size.minDimension*.42f else size.width*.46f
            val hh=if(round) hw else size.height*.38f
            val x=center.x; val y=center.y
            val rect=RectF(x-hw,y-hh,x+hw,y+hh)
            paint.softShadow(hh*.25f,0x508D4B52)
            c.save(); c.translate(hh*.03f,hh*.16f)
            c.drawRoundRect(rect,hh,hh,paint); c.restore()
            paint.maskFilter=null; paint.alpha=255
            paint.shader=LinearGradient(x-hw,y-hh,x+hw*.3f,y+hh,
                intArrayOf(if(primary) 0xFFFFB3C6.toInt() else IVORY,
                    if(primary) ROSE else 0xFFF9E7E3.toInt(),
                    if(primary) ROSE_SHADE else 0xFFE7C9C4.toInt()),
                floatArrayOf(0f,.6f,1f),Shader.TileMode.CLAMP)
            c.drawRoundRect(rect,hh,hh,paint); paint.shader=null
            paint.style=Paint.Style.STROKE; paint.strokeWidth=hh*.035f
            paint.color=0x88FFFFFF.toInt()
            c.drawRoundRect(RectF(rect.left+1,rect.top+1,rect.right-1,rect.bottom-1),hh,hh,paint)
            paint.style=Paint.Style.FILL
        }
    }
}

@Composable
internal fun AlarmBunny(modifier: Modifier = Modifier, asleep: Boolean = false) {
    val paint=remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier) {
        drawIntoCanvas {
            val c=it.nativeCanvas
            val w=size.width; val h=size.height
            fun clay(rect: RectF, rotation: Float = 0f) {
                c.save()
                c.rotate(rotation,rect.centerX(),rect.centerY())
                paint.maskFilter=null; paint.alpha=255
                paint.shader=RadialGradient(rect.left+rect.width()*.3f,rect.top+rect.height()*.22f,
                    rect.width()*1.25f, intArrayOf(0xFFFFFDFA.toInt(),0xFFF5E6DF.toInt(),0xFFE4BDAF.toInt()),
                    floatArrayOf(0f,.65f,1f),Shader.TileMode.CLAMP)
                c.drawOval(rect,paint); paint.shader=null
                c.restore()
            }
            paint.softShadow(w*.055f,0x408F5A4A)
            c.drawOval(RectF(w*.17f,h*.78f,w*.89f,h*.97f),paint)
            clay(RectF(w*.27f,h*.035f,w*.49f,h*.57f),-13f)
            clay(RectF(w*.56f,h*.015f,w*.78f,h*.55f),5f)
            clay(RectF(w*.075f,h*.37f,w*.94f,h*.94f))
            for (x in listOf(.57f,.78f)) {
                val rect=RectF(w*(x-.035f),h*.625f,w*(x+.035f),h*.742f)
                paint.alpha=255
                if (asleep) {
                    paint.shader=null; paint.color=0xFF71534B.toInt()
                    paint.style=Paint.Style.STROKE; paint.strokeCap=Paint.Cap.ROUND; paint.strokeWidth=w*.021f
                    c.drawArc(RectF(rect.left-w*.014f,rect.top,rect.right+w*.014f,rect.bottom-h*.035f),0f,180f,false,paint)
                    paint.style=Paint.Style.FILL
                } else {
                    paint.shader=LinearGradient(rect.left,rect.top,rect.right,rect.bottom,
                        0xFF6A5149.toInt(),0xFF302725.toInt(),Shader.TileMode.CLAMP)
                    c.drawOval(rect,paint); paint.shader=null
                    paint.color=0x88FFFFFF.toInt()
                    c.drawOval(RectF(rect.left+w*.012f,rect.top+h*.012f,rect.left+w*.027f,rect.top+h*.04f),paint)
                }
            }
            paint.maskFilter=null; paint.shader=null
        }
    }
}

@Composable
internal fun AlarmWelcome(onStart: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment=Alignment.Center) {
        AlarmPlate(Modifier.fillMaxSize(), rings = true)
        val heroSize=maxWidth*.35f
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            AlarmBunny(Modifier.size(heroSize))
            AlarmText("Alarms",21)
            Spacer(Modifier.height(7.dp))
            MouldedPress("Open alarms",onStart,Modifier.size(48.dp)) {
                MouldedSurface(true,Modifier.fillMaxSize(),round=true)
                Canvas(Modifier.size(18.dp)) {
                    drawPath(androidx.compose.ui.graphics.Path().apply {
                        moveTo(size.width*.25f,size.height*.14f)
                        lineTo(size.width*.82f,size.height*.5f)
                        lineTo(size.width*.25f,size.height*.86f); close()
                    },Color.White)
                }
            }
        }
    }
}

@Composable
internal fun MouldedPress(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val amount by animateFloatAsState(if (pressed) .94f else 1f,
        spring(dampingRatio = .42f, stiffness = 420f), label = "alarm-button")
    Box(modifier.clickable(interactionSource = interactions, indication = null, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = androidx.compose.ui.Alignment.Center) {
        Box(Modifier.fillMaxSize().scale(amount), contentAlignment = androidx.compose.ui.Alignment.Center, content = content)
    }
}

@Composable
internal fun AlarmSetting(label: String, value: String, compact: Boolean, onClick: () -> Unit) {
    MouldedPress("$label: $value", onClick, Modifier.size(if(compact) 72.dp else 80.dp,if(compact) 42.dp else 48.dp)) {
        MouldedSurface(false,Modifier.fillMaxSize())
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            AlarmText(label,9,muted)
            AlarmText(value,12)
        }
    }
}

@Composable
internal fun AlarmCardSurface(modifier: Modifier = Modifier) {
    val paint=remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier) {
        drawIntoCanvas {
            val c=it.nativeCanvas
            val inset=4.dp.toPx(); val radius=19.dp.toPx()
            val rect=RectF(inset,inset,size.width-inset,size.height-inset)
            paint.softShadow(4.dp.toPx(),0x258F5A52)
            c.save(); c.translate(0f,2.dp.toPx()); c.drawRoundRect(rect,radius,radius,paint); c.restore()
            paint.maskFilter=null; paint.alpha=255
            paint.shader=LinearGradient(rect.left,rect.top,rect.right,rect.bottom,
                IVORY,0xFFF6DFDB.toInt(),Shader.TileMode.CLAMP)
            c.drawRoundRect(rect,radius,radius,paint); paint.shader=null
            paint.color=0xBBFFFFFF.toInt(); paint.style=Paint.Style.STROKE; paint.strokeWidth=1.dp.toPx()
            c.drawRoundRect(rect,radius,radius,paint); paint.style=Paint.Style.FILL
        }
    }
}

@Composable
internal fun AlarmSwitch(active: Boolean, modifier: Modifier = Modifier) {
    val position by animateFloatAsState(if(active) 1f else 0f,spring(stiffness=500f),label="alarm-switch")
    val paint=remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier) {
        drawIntoCanvas {
            val c=it.nativeCanvas
            val w=32.dp.toPx(); val h=19.dp.toPx()
            val rect=RectF(center.x-w/2,center.y-h/2,center.x+w/2,center.y+h/2)
            paint.alpha=255
            paint.shader=LinearGradient(0f,rect.top,0f,rect.bottom,
                if(active) 0xFFF99DB7.toInt() else 0xFFE3CEC8.toInt(),
                if(active) 0xFFDF6B8E.toInt() else 0xFFD8BEB6.toInt(),Shader.TileMode.CLAMP)
            c.drawRoundRect(rect,h/2,h/2,paint); paint.shader=null
            val r=h*.38f
            val x=rect.left+h/2+(w-h)*position
            paint.softShadow(1.dp.toPx(),0x558D4B52)
            c.drawCircle(x,center.y+1.dp.toPx(),r,paint)
            paint.maskFilter=null; paint.alpha=255
            paint.shader=RadialGradient(x-r*.4f,center.y-r*.5f,r*1.8f,
                0xFFFFFFFF.toInt(),0xFFF4E5DE.toInt(),Shader.TileMode.CLAMP)
            c.drawCircle(x,center.y,r,paint); paint.shader=null
        }
    }
}
