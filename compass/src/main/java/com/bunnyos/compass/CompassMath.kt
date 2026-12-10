package com.bunnyos.compass

object CompassMath {
    fun headingDegrees(magneticHeading: Float): Float =
        ((magneticHeading % 360f) + 360f) % 360f

    fun needsCalibration(headingAccuracyRadians: Float): Boolean =
        !headingAccuracyRadians.isFinite() || headingAccuracyRadians < 0f || headingAccuracyRadians > 0.2f

    fun smoothHeading(previous: Float, next: Float, amount: Float): Float {
        val delta = (next - previous + 540f) % 360f - 180f
        return (previous + delta * amount + 360f) % 360f
    }
}
