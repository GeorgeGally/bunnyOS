package com.bunnyos.compass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

class CompassActivity : ComponentActivity(), SensorEventListener {
    private val sensorManager by lazy { getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    private var rotationSensor: Sensor? = null
    private var accelerometer: Sensor? = null
    private var magnetometer: Sensor? = null
    private val gravity = FloatArray(3)
    private val magnetic = FloatArray(3)
    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private var heading by mutableFloatStateOf(0f)
    private var sensorAccuracy by mutableIntStateOf(SensorManager.SENSOR_STATUS_UNRELIABLE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        setContent {
            CompassScreen(
                heading = heading,
                calibrationNeeded = sensorAccuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW
            )
        }
    }

    override fun onResume() {
        super.onResume()
        if (rotationSensor != null) {
            sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_UI)
        } else {
            accelerometer?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
            magnetometer?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        }
    }

    override fun onPause() {
        sensorManager.unregisterListener(this)
        super.onPause()
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                sensorAccuracy = if (event.values.size > 4 && !CompassMath.needsCalibration(event.values[4])) {
                    SensorManager.SENSOR_STATUS_ACCURACY_HIGH
                } else {
                    SensorManager.SENSOR_STATUS_ACCURACY_LOW
                }
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientation)
                updateHeading(Math.toDegrees(orientation[0].toDouble()).toFloat())
            }
            Sensor.TYPE_ACCELEROMETER -> {
                event.values.copyInto(gravity)
                updateFallbackHeading()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                event.values.copyInto(magnetic)
                updateFallbackHeading()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD || sensor?.type == Sensor.TYPE_ROTATION_VECTOR) {
            sensorAccuracy = accuracy
        }
    }

    private fun updateFallbackHeading() {
        if (accelerometer == null || magnetometer == null) return
        if (SensorManager.getRotationMatrix(rotationMatrix, null, gravity, magnetic)) {
            SensorManager.getOrientation(rotationMatrix, orientation)
            updateHeading(Math.toDegrees(orientation[0].toDouble()).toFloat())
        }
    }

    private fun updateHeading(magneticHeading: Float) {
        val normalized = CompassMath.headingDegrees(magneticHeading)
        heading = CompassMath.smoothHeading(heading, normalized, 0.18f)
    }
}

@androidx.compose.runtime.Composable
private fun CompassScreen(
    heading: Float,
    calibrationNeeded: Boolean
) {
    val cream = Color(0xFFF2EBDD)
    val ink = Color(0xFF172021)
    val orange = Color(0xFFFF714A)
    Box(
        Modifier.fillMaxSize().background(ink).padding(22.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension * 0.43f
            val cardinal = listOf("N", "E", "S", "W")
            cardinal.forEachIndexed { index, _ ->
                val angle = Math.toRadians(index * 90.0 - 90.0)
                val point = Offset(
                    center.x + cos(angle).toFloat() * radius,
                    center.y + sin(angle).toFloat() * radius
                )
                drawCircle(if (index == 0) orange else cream, radius = 2.5.dp.toPx(), center = point)
            }
            val needleAngle = Math.toRadians((heading - 90f).toDouble())
            val tip = Offset(center.x + cos(needleAngle).toFloat() * radius * 0.57f, center.y + sin(needleAngle).toFloat() * radius * 0.57f)
            val left = Offset(center.x + cos(needleAngle + Math.PI / 2).toFloat() * 8.dp.toPx(), center.y + sin(needleAngle + Math.PI / 2).toFloat() * 8.dp.toPx())
            val right = Offset(center.x + cos(needleAngle - Math.PI / 2).toFloat() * 8.dp.toPx(), center.y + sin(needleAngle - Math.PI / 2).toFloat() * 8.dp.toPx())
            val needle = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(left.x, left.y)
                lineTo(center.x, center.y)
                lineTo(right.x, right.y)
                close()
            }
            drawPath(needle, orange)
            drawCircle(cream, radius = 4.dp.toPx(), center = center)
            drawCircle(cream.copy(alpha = 0.2f), radius = radius, center = center, style = Stroke(width = 1.dp.toPx()))
        }
        BasicText("N", Modifier.align(Alignment.TopCenter).padding(top = 5.dp), TextStyle(color = orange, fontSize = 15.sp, fontWeight = FontWeight.Bold))
        BasicText("E", Modifier.align(Alignment.CenterEnd).padding(end = 2.dp), TextStyle(color = cream, fontSize = 13.sp, fontWeight = FontWeight.Bold))
        BasicText("S", Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp), TextStyle(color = cream, fontSize = 13.sp, fontWeight = FontWeight.Bold))
        BasicText("W", Modifier.align(Alignment.CenterStart).padding(start = 2.dp), TextStyle(color = cream, fontSize = 13.sp, fontWeight = FontWeight.Bold))
        Column(
            Modifier.align(Alignment.Center).offset(y = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            BasicText(
                "${heading.toInt()}°",
                style = TextStyle(color = cream, fontSize = 39.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            )
        }
        if (calibrationNeeded) {
            BasicText(
                "Move in a figure eight",
                Modifier.align(Alignment.BottomCenter).padding(bottom = 25.dp),
                TextStyle(color = orange, fontSize = 10.sp, textAlign = TextAlign.Center)
            )
        }
    }
}
