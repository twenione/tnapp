package com.trailnav.app

internal object GuideCardLayout {
    const val STATUS_CARD_HEIGHT_DP = 256
    const val PROGRESS_CARD_HEIGHT_DP = 108
    const val RIBBON_HEIGHT_DP = 92
    const val RIBBON_LEGEND_HEIGHT_DP = 24
    const val LAST_SPOKEN_HEIGHT_DP = 108
    const val CONTROL_ROW_HEIGHT_DP = 56
    const val END_BUTTON_HEIGHT_DP = 64
    const val CONTROL_ROW_GAP_DP = 10
    const val CARD_GAP_DP = 12
    const val LAST_SPOKEN_MAX_LINES = 3

    fun lastSpokenLinesFor(viewportPx: Int, contentPxAtThreeLines: Int, linePx: Int): Int {
        if (linePx <= 0) return LAST_SPOKEN_MAX_LINES
        return when {
            viewportPx >= contentPxAtThreeLines -> 3
            viewportPx >= contentPxAtThreeLines - linePx -> 2
            else -> 1
        }
    }

    fun progressMetersForDisplay(
        offRoute: Boolean,
        liveProgressMeters: Double?,
        lastOnRouteProgressMeters: Double?,
    ): Double? = if (offRoute) lastOnRouteProgressMeters else liveProgressMeters

    fun progressMetersAtArrival(
        arrived: Boolean,
        progressMeters: Double,
        totalMeters: Double,
    ): Double = if (arrived && totalMeters.isFinite() && totalMeters > 0.0) totalMeters else progressMeters

    /** Arguments and returned coordinates are dp; the 4 dp inset keeps the dot away from the box edge. */
    fun ribbonPointBounds(left: Float, right: Float, dotRadius: Float): RibbonPointBounds {
        val safeLeft = minOf(left, right)
        val safeRight = maxOf(left, right)
        val inset = dotRadius.coerceAtLeast(0f) + 4f
        val midpoint = (safeLeft + safeRight) / 2f
        return if (safeRight - safeLeft <= inset * 2f) {
            RibbonPointBounds(midpoint, midpoint)
        } else {
            RibbonPointBounds(safeLeft + inset, safeRight - inset)
        }
    }

    data class RibbonPointBounds(val left: Float, val right: Float)
}
