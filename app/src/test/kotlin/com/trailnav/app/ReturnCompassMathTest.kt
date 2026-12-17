package com.trailnav.app

import android.hardware.SensorManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReturnCompassMathTest {
    @Test
    fun relativeBearingUsesTheShortestClockwiseAngleAcrossNorth() {
        assertEquals(2.0, ReturnCompassMath.relativeBearingDegrees(1.0, 359.0)!!, absoluteTolerance = 1e-9)
        assertEquals(358.0, ReturnCompassMath.relativeBearingDegrees(359.0, 1.0)!!, absoluteTolerance = 1e-9)
    }

    @Test
    fun westDeclinationIsAddedAsANegativeCorrection() {
        assertEquals(20.0, ReturnCompassMath.trueHeadingDegrees(30.0, -10.0)!!, absoluteTolerance = 1e-9)
        assertEquals(40.0, ReturnCompassMath.trueHeadingDegrees(30.0, 10.0)!!, absoluteTolerance = 1e-9)
    }

    @Test
    fun angularSmoothingCrossesZeroWithoutMakingAFullTurnAndConverges() {
        val wrapped = ReturnCompassMath.smoothAngle(previousDegrees = 359.0, targetDegrees = 1.0)
        assertEquals(359.4, wrapped!!, absoluteTolerance = 1e-9)

        var smoothed = 0.0
        repeat(10) {
            smoothed = ReturnCompassMath.smoothAngle(smoothed, 90.0)!!
        }
        assertEquals(80.3, smoothed, absoluteTolerance = 0.5)
    }

    @Test
    fun missingSensorAccuracyBearingOrDeclinationHidesArrow() {
        val accurate = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
        assertNull(ReturnCompassMath.arrowRelativeBearing(45.0, 30.0, -5.0, accurate, hasSensor = false))
        assertNull(
            ReturnCompassMath.arrowRelativeBearing(
                45.0,
                30.0,
                -5.0,
                SensorManager.SENSOR_STATUS_ACCURACY_LOW,
                hasSensor = true,
            ),
        )
        assertNull(ReturnCompassMath.arrowRelativeBearing(45.0, 30.0, -5.0, null, hasSensor = true))
        assertNull(ReturnCompassMath.arrowRelativeBearing(null, 30.0, -5.0, accurate, hasSensor = true))
        assertNull(ReturnCompassMath.arrowRelativeBearing(45.0, 30.0, null, accurate, hasSensor = true))
    }
}
