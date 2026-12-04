package com.copyroute.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2

class SensorSynthesizerTest {

    private val synth = SensorSynthesizer()

    @Test
    fun synthesizeIsDeterministicAndSmooth() {
        val a = synth.synthesize(speedMps = 1.4f, bearingDeg = 45f, isMoving = true, elapsedSec = 3.25, cadenceHz = 1.8f)
        val b = synth.synthesize(speedMps = 1.4f, bearingDeg = 45f, isMoving = true, elapsedSec = 3.25, cadenceHz = 1.8f)
        assertEquals(a, b)

        val next = synth.synthesize(speedMps = 1.4f, bearingDeg = 45f, isMoving = true, elapsedSec = 3.27, cadenceHz = 1.8f)
        assertTrue(abs(next.accelZ - a.accelZ) < 1.5f)
        assertTrue(abs(next.gyroX - a.gyroX) < 0.5f)
    }

    @Test
    fun stationaryProducesSubtleHandTremorAndZeroSteps() {
        val frames = (0..10).map { i ->
            synth.synthesize(
                speedMps = 0.0f,
                bearingDeg = 0f,
                isMoving = false,
                elapsedSec = i * 0.1,
                cadenceHz = 1.8f
            )
        }
        assertTrue(frames.all { it.totalSteps == 0L })
        assertTrue(frames.all { abs(it.accelZ - 9.81f) < 0.3f })
        assertTrue(frames.all { abs(it.accelX) < 0.3f && abs(it.accelY) < 0.3f })
        // Hand tremor is non-zero over time
        assertTrue(frames.any { abs(it.accelX) > 0.01f })
    }

    @Test
    fun walkingAndRunningRegimesScaleAmplitudeAndSteps() {
        val walkPeakZ = (0..40).maxOf { i ->
            abs(synth.synthesize(1.4f, 0f, true, i * 0.05, 1.8f).accelZ - 9.81f)
        }
        val runPeakZ = (0..40).maxOf { i ->
            abs(synth.synthesize(4.0f, 0f, true, i * 0.05, 1.8f).accelZ - 9.81f)
        }
        assertTrue("Walking peak Z should be clear (>0.5), was $walkPeakZ", walkPeakZ > 0.5f)
        assertTrue("Running peak Z ($runPeakZ) should exceed walking ($walkPeakZ)", runPeakZ > walkPeakZ)

        val walkSteps = synth.synthesize(1.4f, 0f, true, 10.0, 1.8f).totalSteps
        val runSteps = synth.synthesize(4.0f, 0f, true, 10.0, 1.8f).totalSteps
        assertTrue("Walking should accumulate steps, got $walkSteps", walkSteps in 12L..25L)
        assertTrue("Running steps ($runSteps) should exceed walking ($walkSteps)", runSteps > walkSteps)
    }

    @Test
    fun vehicleRegimeHasLowAmplitudeVibrationAndZeroSteps() {
        val frames = (0..20).map { i ->
            synth.synthesize(speedMps = 14.0f, bearingDeg = 90f, isMoving = true, elapsedSec = i * 0.1, cadenceHz = 1.8f)
        }
        assertTrue(frames.all { it.totalSteps == 0L })
        val maxDeviation = frames.maxOf { abs(it.accelZ - 9.81f) }
        assertTrue("Vehicle vertical vibration should stay gentle (<0.8), was $maxDeviation", maxDeviation < 0.8f)
    }

    @Test
    fun orientAlphaMatchesWebDeviceOrientationConventionAndMagnetometer() {
        assertEquals(0.0f, SensorSynthesizer.orientAlphaDegrees(0f), 1e-4f)
        assertEquals(270.0f, SensorSynthesizer.orientAlphaDegrees(90f), 1e-4f)
        assertEquals(180.0f, SensorSynthesizer.orientAlphaDegrees(180f), 1e-4f)
        assertEquals(90.0f, SensorSynthesizer.orientAlphaDegrees(270f), 1e-4f)
        assertEquals(0.0f, SensorSynthesizer.orientAlphaDegrees(360f), 1e-4f)

        val bearings = listOf(0f, 45f, 90f, 180f, 270f)
        for (bearing in bearings) {
            val frame = synth.synthesize(1.5f, bearing, true, 0.0, 1.8f)
            val expectedAlpha = SensorSynthesizer.orientAlphaDegrees(bearing)
            val magAngleDeg = ((Math.toDegrees(atan2(frame.magX.toDouble(), frame.magY.toDouble())) % 360.0) + 360.0) % 360.0
            val diff = abs(magAngleDeg - expectedAlpha).let { if (it > 180.0) 360.0 - it else it }
            assertTrue("Bearing $bearing -> expected alpha $expectedAlpha, mag gave $magAngleDeg", diff < 2.0)
        }
    }
}
