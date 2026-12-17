package com.trailnav.app

import android.hardware.SensorManager

internal object ReturnCompassMath {
    const val SMOOTHING_FACTOR = 0.2

    fun trueHeadingDegrees(magneticHeadingDegrees: Double?, declinationDegrees: Double?): Double? {
        val magnetic = magneticHeadingDegrees?.takeIf(Double::isFinite) ?: return null
        val declination = declinationDegrees?.takeIf(Double::isFinite) ?: return null
        return normalizeDegrees(magnetic + declination)
    }

    fun relativeBearingDegrees(targetBearingDegrees: Double?, phoneHeadingDegrees: Double?): Double? {
        val target = targetBearingDegrees?.takeIf(Double::isFinite) ?: return null
        val heading = phoneHeadingDegrees?.takeIf(Double::isFinite) ?: return null
        return normalizeDegrees(target - heading)
    }

    fun smoothAngle(
        previousDegrees: Double?,
        targetDegrees: Double?,
        factor: Double = SMOOTHING_FACTOR,
    ): Double? {
        val target = targetDegrees?.takeIf(Double::isFinite)?.let(::normalizeDegrees) ?: return null
        val previous = previousDegrees?.takeIf(Double::isFinite)?.let(::normalizeDegrees) ?: return target
        val boundedFactor = factor.takeIf(Double::isFinite)?.coerceIn(0.0, 1.0) ?: return target
        val delta = shortestAngleDelta(previous, target)
        return normalizeDegrees(previous + delta * boundedFactor)
    }

    fun shortestAngleDelta(fromDegrees: Double, toDegrees: Double): Double {
        val from = normalizeDegrees(fromDegrees)
        val to = normalizeDegrees(toDegrees)
        return ((to - from + 540.0) % 360.0) - 180.0
    }

    fun arrowRelativeBearing(
        targetBearingDegrees: Double?,
        magneticHeadingDegrees: Double?,
        declinationDegrees: Double?,
        accuracy: Int?,
        hasSensor: Boolean,
    ): Double? {
        if (!hasSensor || accuracy == null || accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW) return null
        val trueHeading = trueHeadingDegrees(magneticHeadingDegrees, declinationDegrees) ?: return null
        return relativeBearingDegrees(targetBearingDegrees, trueHeading)
    }

    fun normalizeDegrees(degrees: Double): Double {
        val normalized = degrees % 360.0
        return if (normalized < 0.0) normalized + 360.0 else normalized
    }
}
