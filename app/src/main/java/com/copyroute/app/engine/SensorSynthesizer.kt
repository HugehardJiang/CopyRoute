package com.copyroute.app.engine

import com.copyroute.app.model.AntiDetectProfile
import com.copyroute.app.model.SensorFrame
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Deterministic, smooth synthetic IMU generator covering stationary hand-tremor,
 * walking, running, and vehicle motion regimes.
 *
 * Magnetometer X/Y axes are aligned so Web `DeviceOrientationEvent.alpha` follows
 * `(360.0 - bearingDeg) % 360.0` (0° = North, 270° = East, 180° = South, 90° = West).
 */
class SensorSynthesizer {

    enum class MotionRegime {
        STATIONARY,
        WALKING,
        RUNNING,
        VEHICLE
    }

    /**
     * Generates a smooth, deterministic [SensorFrame] for the given motion parameters.
     */
    fun synthesize(
        speedMps: Float,
        bearingDeg: Float,
        isMoving: Boolean,
        elapsedSec: Double,
        cadenceHz: Float
    ): SensorFrame = synthesize(
        speedMps = speedMps,
        bearingDeg = bearingDeg,
        isMoving = isMoving,
        elapsedSec = elapsedSec,
        cadenceHz = cadenceHz,
        antiDetect = AntiDetectProfile(),
        timestampMs = (elapsedSec * 1000.0).toLong().coerceAtLeast(0L)
    )

    /**
     * Generates a smooth, deterministic [SensorFrame] scaled by [antiDetect] parameters.
     */
    fun synthesize(
        speedMps: Float,
        bearingDeg: Float,
        isMoving: Boolean,
        elapsedSec: Double,
        cadenceHz: Float,
        antiDetect: AntiDetectProfile,
        timestampMs: Long
    ): SensorFrame {
        val alphaDeg = orientAlphaDegrees(bearingDeg)
        val alphaRad = Math.toRadians(alphaDeg.toDouble())
        val baseMagX = (EARTH_MAG_HORIZONTAL_UT * sin(alphaRad)).toFloat()
        val baseMagY = (EARTH_MAG_HORIZONTAL_UT * cos(alphaRad)).toFloat()
        val baseMagZ = EARTH_MAG_VERTICAL_UT

        if (!antiDetect.sensorSimulationEnabled) {
            return SensorFrame(
                accelX = 0.0f,
                accelY = 0.0f,
                accelZ = GRAVITY_MPS2,
                gyroX = 0.0f,
                gyroY = 0.0f,
                gyroZ = 0.0f,
                magX = baseMagX,
                magY = baseMagY,
                magZ = baseMagZ,
                stepCountDelta = 0,
                totalSteps = 0L,
                timestampMs = timestampMs
            )
        }

        val t = elapsedSec.coerceAtLeast(0.0)
        val regime = classifyRegime(speedMps, isMoving)
        val accelScale = (antiDetect.accelerometerNoiseStd / DEFAULT_ACCEL_STD).coerceIn(0.25f, 3.0f)
        val gyroScale = (antiDetect.gyroscopeNoiseStd / DEFAULT_GYRO_STD).coerceIn(0.25f, 3.0f)
        val baseCadence = cadenceHz.coerceIn(0.8f, 3.5f).toDouble()

        val accelX: Double
        val accelY: Double
        val accelZ: Double
        val gyroX: Double
        val gyroY: Double
        val gyroZ: Double
        val totalSteps: Long

        when (regime) {
            MotionRegime.STATIONARY -> {
                // Subtle physiological hand-tremor (~2.4 Hz & ~3.7 Hz)
                accelX = (0.06 * sin(2.0 * PI * 2.4 * t) + 0.03 * cos(2.0 * PI * 3.7 * t)) * accelScale
                accelY = (0.06 * cos(2.0 * PI * 2.1 * t) + 0.03 * sin(2.0 * PI * 3.3 * t)) * accelScale
                accelZ = GRAVITY_MPS2 +
                    (0.05 * sin(2.0 * PI * 2.6 * t) + 0.02 * cos(2.0 * PI * 4.1 * t)) * accelScale
                gyroX = (0.015 * sin(2.0 * PI * 1.9 * t) + 0.008 * cos(2.0 * PI * 3.1 * t)) * gyroScale
                gyroY = (0.015 * cos(2.0 * PI * 2.2 * t) + 0.008 * sin(2.0 * PI * 3.5 * t)) * gyroScale
                gyroZ = (0.010 * sin(2.0 * PI * 1.4 * t)) * gyroScale
                totalSteps = 0L
            }

            MotionRegime.WALKING -> {
                val speedNorm = ((speedMps - 0.3f) / 2.2f).coerceIn(0f, 1f).toDouble()
                val effCadence = baseCadence * (0.85 + 0.25 * speedNorm)
                val omega = 2.0 * PI * effCadence
                val azAmp = (1.1 + 1.1 * speedNorm) * accelScale
                val axAmp = (0.45 + 0.35 * speedNorm) * accelScale
                val ayAmp = (0.55 + 0.45 * speedNorm) * accelScale

                // Left-right sway occurs at half the step cadence; vertical bounce at full cadence
                accelX = axAmp * sin(0.5 * omega * t) + 0.12 * axAmp * sin(1.5 * omega * t)
                accelY = ayAmp * cos(omega * t) + 0.15 * ayAmp * sin(2.0 * omega * t)
                accelZ = GRAVITY_MPS2 + azAmp * sin(omega * t) + 0.30 * azAmp * cos(2.0 * omega * t)

                val gAmp = (0.18 + 0.16 * speedNorm) * gyroScale
                gyroX = gAmp * cos(omega * t)
                gyroY = gAmp * 0.85 * sin(0.5 * omega * t)
                gyroZ = gAmp * 0.65 * cos(0.5 * omega * t)

                totalSteps = floor(t * effCadence).toLong().coerceAtLeast(0L)
            }

            MotionRegime.RUNNING -> {
                val speedNorm = ((speedMps - 2.5f) / 3.0f).coerceIn(0f, 1f).toDouble()
                val effCadence = (baseCadence * (1.35 + 0.35 * speedNorm)).coerceIn(2.2, 4.0)
                val omega = 2.0 * PI * effCadence
                val azAmp = (3.0 + 2.2 * speedNorm) * accelScale
                val axAmp = (1.1 + 0.7 * speedNorm) * accelScale
                val ayAmp = (1.3 + 0.9 * speedNorm) * accelScale

                accelX = axAmp * sin(0.5 * omega * t) + 0.2 * axAmp * cos(1.5 * omega * t)
                accelY = ayAmp * cos(omega * t) + 0.25 * ayAmp * sin(2.0 * omega * t)
                accelZ = GRAVITY_MPS2 + azAmp * sin(omega * t) + 0.38 * azAmp * sin(2.0 * omega * t)

                val gAmp = (0.45 + 0.40 * speedNorm) * gyroScale
                gyroX = gAmp * cos(omega * t)
                gyroY = gAmp * 0.9 * sin(0.5 * omega * t)
                gyroZ = gAmp * 0.7 * cos(0.5 * omega * t)

                totalSteps = floor(t * effCadence).toLong().coerceAtLeast(0L)
            }

            MotionRegime.VEHICLE -> {
                // Smooth suspension & engine/road vibration without human step cadence
                val speedNorm = ((speedMps - 5.5f) / 20.0f).coerceIn(0f, 1f).toDouble()
                accelX = (0.14 * sin(2.0 * PI * 0.25 * t) + 0.08 * sin(2.0 * PI * 11.3 * t)) * accelScale
                accelY = (0.18 * cos(2.0 * PI * 0.18 * t) + 0.07 * cos(2.0 * PI * 13.7 * t)) * accelScale
                accelZ = GRAVITY_MPS2 +
                    ((0.20 + 0.18 * speedNorm) * sin(2.0 * PI * 9.5 * t) +
                        0.10 * cos(2.0 * PI * 21.0 * t)) * accelScale

                gyroX = 0.03 * sin(2.0 * PI * 0.4 * t) * gyroScale
                gyroY = 0.03 * cos(2.0 * PI * 0.35 * t) * gyroScale
                gyroZ = 0.05 * sin(2.0 * PI * 0.15 * t) * gyroScale
                totalSteps = 0L
            }
        }

        // Subtle geomagnetic micro-perturbation aligned to device heading
        val microMagX = 0.25 * sin(2.0 * PI * 0.7 * t)
        val microMagY = 0.25 * cos(2.0 * PI * 0.6 * t)
        val microMagZ = 0.30 * sin(2.0 * PI * 0.5 * t)

        return SensorFrame(
            accelX = accelX.toFloat(),
            accelY = accelY.toFloat(),
            accelZ = accelZ.toFloat(),
            gyroX = gyroX.toFloat(),
            gyroY = gyroY.toFloat(),
            gyroZ = gyroZ.toFloat(),
            magX = (baseMagX + microMagX).toFloat(),
            magY = (baseMagY + microMagY).toFloat(),
            magZ = (baseMagZ + microMagZ).toFloat(),
            stepCountDelta = 0,
            totalSteps = totalSteps,
            timestampMs = timestampMs
        )
    }

    companion object {
        const val GRAVITY_MPS2 = 9.81f
        const val EARTH_MAG_HORIZONTAL_UT = 25.0f
        const val EARTH_MAG_VERTICAL_UT = -40.0f
        private const val DEFAULT_ACCEL_STD = 0.25f
        private const val DEFAULT_GYRO_STD = 0.03f

        fun classifyRegime(speedMps: Float, isMoving: Boolean): MotionRegime {
            if (!isMoving || speedMps < 0.3f) return MotionRegime.STATIONARY
            return when {
                speedMps < 2.5f -> MotionRegime.WALKING
                speedMps <= 5.5f -> MotionRegime.RUNNING
                else -> MotionRegime.VEHICLE
            }
        }

        /**
         * Standard Web DeviceOrientation `alpha` angle aligned to [bearingDeg]:
         * `alpha = (360.0 - bearingDeg) % 360.0`.
         */
        fun orientAlphaDegrees(bearingDeg: Float): Float {
            if (!bearingDeg.isFinite()) return 0.0f
            val normBearing = ((bearingDeg % 360.0f) + 360.0f) % 360.0f
            val alpha = (360.0f - normBearing) % 360.0f
            return if (alpha >= 360.0f) 0.0f else alpha
        }
    }
}
