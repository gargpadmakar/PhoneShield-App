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

data class DeviceDisconnectMotion(
    val wasMoved: Boolean = false,
    val hasMotionSample: Boolean = false,
    val peakLinearAccel: Float = 0f,
    val peakGyroRadPerSec: Float = 0f,
    val posture: DeviceTamperPosture = DeviceTamperPosture(),
)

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

    /**
     * Samples motion sensors (linear acceleration, accelerometer baseline delta, gyroscope) alongside
     * posture/proximity for up to [windowMillis] after `ACTION_POWER_DISCONNECTED`.
     * - Turning off a wall adapter switch leaves the phone motionless on a surface (`wasMoved = false`).
     * - Picking up the phone or yanking the USB cable triggers clear accel/gyro motion (`wasMoved = true`).
     */
    suspend fun sampleDisconnectMotion(windowMillis: Long = 850L): DeviceDisconnectMotion {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return DeviceDisconnectMotion()

        val proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        val gravitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val linearAccelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        val gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        if (proximitySensor == null && gravitySensor == null && accelSensor == null &&
            linearAccelSensor == null && gyroSensor == null
        ) {
            return DeviceDisconnectMotion()
        }

        val handlerThread = HandlerThread("PhoneShieldDisconnectMotion").apply { start() }
        val handler = Handler(handlerThread.looper)

        val startTimeNs = System.nanoTime()
        var proximityDistance: Float? = null
        var isProximityNear = false
        var gx: Float? = null
        var gy: Float? = null
        var gz: Float? = null
        var isFaceDown = false
        var isUpsideDown = false

        var baseAx = 0f
        var baseAy = 0f
        var baseAz = 0f
        var hasAccelBaseline = false
        var hasMotionSample = false
        var peakLinearAccel = 0f
        var peakGyro = 0f
        var wasMoved = false

        var listenerRef: SensorEventListener? = null
        try {
            withTimeoutOrNull(windowMillis) {
                suspendCancellableCoroutine { cont ->
                    var needProximity = proximitySensor != null
                    var needGravity = (gravitySensor != null || accelSensor != null)
                    var registeredAny = false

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

                                Sensor.TYPE_GRAVITY -> {
                                    if (event.values.size < 3) return
                                    val x = event.values[0]
                                    val y = event.values[1]
                                    val z = event.values[2]
                                    val mag = sqrt(x * x + y * y + z * z)
                                    if (mag > 1.5f) {
                                        gx = x
                                        gy = y
                                        gz = z
                                        isFaceDown = (z / mag) < FACE_DOWN_NORM_Z_THRESHOLD
                                        isUpsideDown = (y / mag) < UPSIDE_DOWN_NORM_Y_THRESHOLD
                                        needGravity = false
                                    }
                                }

                                Sensor.TYPE_ACCELEROMETER -> {
                                    if (event.values.size < 3) return
                                    val x = event.values[0]
                                    val y = event.values[1]
                                    val z = event.values[2]
                                    val mag = sqrt(x * x + y * y + z * z)
                                    if (gravitySensor == null && mag > 1.5f) {
                                        gx = x
                                        gy = y
                                        gz = z
                                        isFaceDown = (z / mag) < FACE_DOWN_NORM_Z_THRESHOLD
                                        isUpsideDown = (y / mag) < UPSIDE_DOWN_NORM_Y_THRESHOLD
                                        needGravity = false
                                    }
                                    hasMotionSample = true
                                    if (!hasAccelBaseline) {
                                        baseAx = x
                                        baseAy = y
                                        baseAz = z
                                        hasAccelBaseline = true
                                    } else {
                                        val dx = x - baseAx
                                        val dy = y - baseAy
                                        val dz = z - baseAz
                                        val delta = sqrt(dx * dx + dy * dy + dz * dz)
                                        if (delta > peakLinearAccel) peakLinearAccel = delta
                                        if (delta >= ACCEL_DELTA_MOVEMENT_THRESHOLD) {
                                            wasMoved = true
                                        }
                                    }
                                }

                                Sensor.TYPE_LINEAR_ACCELERATION -> {
                                    if (event.values.size < 3) return
                                    val x = event.values[0]
                                    val y = event.values[1]
                                    val z = event.values[2]
                                    val linearMag = sqrt(x * x + y * y + z * z)
                                    hasMotionSample = true
                                    if (linearMag > peakLinearAccel) peakLinearAccel = linearMag
                                    if (linearMag >= LINEAR_ACCEL_MOVEMENT_THRESHOLD) {
                                        wasMoved = true
                                    }
                                }

                                Sensor.TYPE_GYROSCOPE -> {
                                    if (event.values.size < 3) return
                                    val x = event.values[0]
                                    val y = event.values[1]
                                    val z = event.values[2]
                                    val gyroMag = sqrt(x * x + y * y + z * z)
                                    hasMotionSample = true
                                    if (gyroMag > peakGyro) peakGyro = gyroMag
                                    if (gyroMag >= GYRO_MOVEMENT_THRESHOLD) {
                                        wasMoved = true
                                    }
                                }
                            }

                            val elapsedMs = (System.nanoTime() - startTimeNs) / 1_000_000L
                            if (!needProximity && !needGravity && wasMoved && elapsedMs >= 120L && cont.isActive) {
                                cont.resumeWith(Result.success(Unit))
                            }
                        }

                        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    }
                    listenerRef = listener

                    fun register(sensor: Sensor?): Boolean =
                        sensor != null && sensorManager.registerListener(
                            listener,
                            sensor,
                            SensorManager.SENSOR_DELAY_GAME,
                            handler,
                        )

                    if (register(proximitySensor)) registeredAny = true else needProximity = false
                    if (register(gravitySensor)) registeredAny = true
                    if (register(accelSensor)) registeredAny = true else if (gravitySensor == null) needGravity = false
                    if (register(linearAccelSensor)) registeredAny = true
                    if (register(gyroSensor)) registeredAny = true

                    if (!registeredAny && cont.isActive) {
                        cont.resumeWith(Result.success(Unit))
                    }
                }
            }
        } finally {
            listenerRef?.let { runCatching { sensorManager.unregisterListener(it) } }
            handlerThread.quitSafely()
        }

        val posture = DeviceTamperPosture(
            isProximityCovered = isProximityNear,
            isFaceDown = isFaceDown,
            isUpsideDown = isUpsideDown,
            proximityDistanceCm = proximityDistance,
            gravityX = gx,
            gravityY = gy,
            gravityZ = gz,
        )
        return DeviceDisconnectMotion(
            wasMoved = wasMoved || posture.isTamperedPosture,
            hasMotionSample = hasMotionSample,
            peakLinearAccel = peakLinearAccel,
            peakGyroRadPerSec = peakGyro,
            posture = posture,
        )
    }

    companion object {
        const val FACE_DOWN_NORM_Z_THRESHOLD = -0.58f
        const val UPSIDE_DOWN_NORM_Y_THRESHOLD = -0.58f
        const val LINEAR_ACCEL_MOVEMENT_THRESHOLD = 0.55f
        const val ACCEL_DELTA_MOVEMENT_THRESHOLD = 0.60f
        const val GYRO_MOVEMENT_THRESHOLD = 0.28f
    }
}
