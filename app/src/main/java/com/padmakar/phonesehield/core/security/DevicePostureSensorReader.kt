package com.padmakar.phonesehield.core.security

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

data class DeviceTamperPosture(
    val isProximityCovered: Boolean = false,
    val isFaceDown: Boolean = false,
    val isUpsideDown: Boolean = false,
    val proximityDistanceCm: Float? = null,
    val gravityX: Float? = null,
    val gravityY: Float? = null,
    val gravityZ: Float? = null,
) {
    val isTamperedPosture: Boolean
        get() = isProximityCovered || isFaceDown || isUpsideDown

    fun describeReason(): String = buildList {
        if (isProximityCovered) add("hand/object covering front sensor")
        if (isFaceDown) add("device turned face-down")
        if (isUpsideDown) add("device held upside-down")
    }.joinToString(" & ").ifBlank { "normal posture" }
}

@Singleton
class DevicePostureSensorReader @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    suspend fun samplePosture(timeoutMillis: Long = 240L): DeviceTamperPosture {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return DeviceTamperPosture()
        val proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        val orientationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        if (proximitySensor == null && orientationSensor == null) {
            return DeviceTamperPosture()
        }

        val handlerThread = HandlerThread("PhoneShieldPostureProbe").apply { start() }
        val handler = Handler(handlerThread.looper)

        var proximityDistance: Float? = null
        var isProximityNear = false
        var gx: Float? = null
        var gy: Float? = null
        var gz: Float? = null
        var isFaceDown = false
        var isUpsideDown = false

        var listenerRef: SensorEventListener? = null
        try {
            withTimeoutOrNull(timeoutMillis) {
                suspendCancellableCoroutine { cont ->
                    var needProximity = proximitySensor != null
                    var needGravity = orientationSensor != null

                    val listener = object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent) {
                            when (event.sensor.type) {
                                Sensor.TYPE_PROXIMITY -> {
                                    val dist = event.values.firstOrNull() ?: return
                                    val maxRange = event.sensor.maximumRange
                                    proximityDistance = dist
                                    isProximityNear = dist < min(maxRange, 5.0f)
                                    needProximity = false
                                }
                                Sensor.TYPE_GRAVITY,
                                Sensor.TYPE_ACCELEROMETER -> {
                                    if (event.values.size < 3) return
                                    val x = event.values[0]
                                    val y = event.values[1]
                                    val z = event.values[2]
                                    val mag = sqrt(x * x + y * y + z * z)
                                    if (mag > 1.5f) {
                                        gx = x
                                        gy = y
                                        gz = z
                                        val normY = y / mag
                                        val normZ = z / mag
                                        isFaceDown = normZ < FACE_DOWN_NORM_Z_THRESHOLD
                                        isUpsideDown = normY < UPSIDE_DOWN_NORM_Y_THRESHOLD
                                        needGravity = false
                                    }
                                }
                            }
                            if (!needProximity && !needGravity && cont.isActive) {
                                cont.resumeWith(Result.success(Unit))
                            }
                        }

                        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    }
                    listenerRef = listener

                    if (proximitySensor != null) {
                        val registered = sensorManager.registerListener(
                            listener,
                            proximitySensor,
                            SensorManager.SENSOR_DELAY_FASTEST,
                            handler,
                        )
                        if (!registered) needProximity = false
                    }
                    if (orientationSensor != null) {
                        val registered = sensorManager.registerListener(
                            listener,
                            orientationSensor,
                            SensorManager.SENSOR_DELAY_FASTEST,
                            handler,
                        )
                        if (!registered) needGravity = false
                    }
                    if (!needProximity && !needGravity && cont.isActive) {
                        cont.resumeWith(Result.success(Unit))
                    }
                }
            }
        } finally {
            listenerRef?.let { runCatching { sensorManager.unregisterListener(it) } }
            handlerThread.quitSafely()
        }

        return DeviceTamperPosture(
            isProximityCovered = isProximityNear,
            isFaceDown = isFaceDown,
            isUpsideDown = isUpsideDown,
            proximityDistanceCm = proximityDistance,
            gravityX = gx,
            gravityY = gy,
            gravityZ = gz,
        )
    }

    companion object {
        const val FACE_DOWN_NORM_Z_THRESHOLD = -0.58f
        const val UPSIDE_DOWN_NORM_Y_THRESHOLD = -0.58f
    }
}
