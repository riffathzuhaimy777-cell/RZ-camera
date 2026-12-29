package com.example.engine.rme

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import com.example.core.model.StabilizationLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.atan2
import kotlin.math.sqrt

data class MotionTelemetry(
    val pitchDegrees: Float = 0f,
    val rollDegrees: Float = 0f,
    val shakeMagnitude: Float = 0f,
    val gyroOffsetX: Float = 0f,
    val gyroOffsetY: Float = 0f,
    val motionWarning: Boolean = false
)

/**
 * RME — Ranzorr Motion Engine.
 * Uses real hardware Gyroscope & Accelerometer sensors with DisplayManager-based axis remapping
 * to drive the horizon level indicator, motion-gated frame fusion warnings, and STEADY EIS crop windows.
 */
class RanzorrMotionEngine(private val context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private val _telemetry = MutableStateFlow(MotionTelemetry())
    val telemetry: StateFlow<MotionTelemetry> = _telemetry.asStateFlow()

    private var smoothedPitch = 0f
    private var smoothedRoll = 0f
    private var smoothedShake = 0f
    private var offsetX = 0f
    private var offsetY = 0f
    private var running = false

    fun start() {
        if (running) return
        running = true
        accelSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        gyroSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun stop() {
        if (!running) return
        running = false
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val rotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
                val rawX = event.values[0]
                val rawY = event.values[1]
                val rawZ = event.values[2]
                val (ax, ay) = when (rotation) {
                    Surface.ROTATION_90 -> -rawY to rawX
                    Surface.ROTATION_180 -> -rawX to -rawY
                    Surface.ROTATION_270 -> rawY to -rawX
                    else -> rawX to rawY
                }
                val roll = Math.toDegrees(atan2(ax.toDouble(), ay.toDouble())).toFloat()
                val pitch = Math.toDegrees(atan2(rawZ.toDouble(), sqrt((ax * ax + ay * ay).toDouble()))).toFloat()
                smoothedRoll += (roll - smoothedRoll) * 0.16f
                smoothedPitch += (pitch - smoothedPitch) * 0.16f
                _telemetry.value = _telemetry.value.copy(
                    pitchDegrees = smoothedPitch,
                    rollDegrees = smoothedRoll
                )
            }
            Sensor.TYPE_GYROSCOPE -> {
                val gx = event.values[0]
                val gy = event.values[1]
                val gz = event.values[2]
                val mag = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
                smoothedShake += (mag - smoothedShake) * 0.25f
                // High-pass damped micro-compensation offset for EIS visualization
                offsetX = (offsetX * 0.85f + gy * 0.006f).coerceIn(-0.08f, 0.08f)
                offsetY = (offsetY * 0.85f + gx * 0.006f).coerceIn(-0.08f, 0.08f)
                _telemetry.value = _telemetry.value.copy(
                    shakeMagnitude = smoothedShake,
                    gyroOffsetX = offsetX,
                    gyroOffsetY = offsetY,
                    motionWarning = smoothedShake > 1.35f
                )
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        fun recommendedCropWindowPercent(level: StabilizationLevel): Int = when (level) {
            StabilizationLevel.OFF -> 100
            StabilizationLevel.STANDARD -> 94
            StabilizationLevel.STRONG -> 89
            StabilizationLevel.ULTRA_STEADY -> 82
        }
    }
}
