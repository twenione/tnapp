package com.trailnav.app

import kotlin.math.roundToInt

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

    fun progressDisplay(
        current: RouteProgressState?,
        lastOnRoute: RouteProgressState?,
        offRoute: Boolean,
        waitingForEntry: Boolean,
        confirmingDirection: Boolean,
        arrived: Boolean,
    ): ProgressDisplay {
        val source = current ?: lastOnRoute
        val hint = when {
            waitingForEntry -> ProgressHint.PRE_ENTRY
            confirmingDirection -> ProgressHint.DIRECTION
            else -> null
        }
        val displayed = when {
            hint != null -> null
            arrived && source != null -> progressMetersAtArrival(true, source.progressMeters, source.totalMeters)
            offRoute -> lastOnRoute?.progressMeters
            else -> source?.progressMeters
        }
        val walkedSource = if (offRoute || arrived) lastOnRoute ?: current else current ?: source
        val percent = when {
            waitingForEntry || confirmingDirection -> 0
            arrived -> 100
            source == null || !source.totalMeters.isFinite() || source.totalMeters <= 0.0 -> 0
            else -> ((displayed ?: 0.0) / source.totalMeters * 100.0).roundToInt().coerceIn(0, 100)
        }
        val noOffRoutePosition = offRoute && displayed == null
        val fillIntervals = if (arrived && source != null && source.totalMeters.isFinite() && source.totalMeters > 0.0) {
            listOf(TraversedInterval(source.startMeters, source.totalMeters))
        } else {
            (if (offRoute) lastOnRoute else source)?.traversed.orEmpty()
        }
        return ProgressDisplay(
            progress = source,
            traversed = fillIntervals,
            displayedMeters = displayed,
            markerMeters = if (hint != null) null else displayed,
            markerColor = if (offRoute && displayed != null) ProgressMarkerColor.WARNING else ProgressMarkerColor.PRIMARY,
            percent = percent,
            walkedMeters = walkedSource?.let(::walkedMeters) ?: 0.0,
            showWalked = !waitingForEntry && !confirmingDirection && source != null && !noOffRoutePosition,
            hint = hint,
            emptyTrack = hint != null || noOffRoutePosition,
            hideEndpointLabels = hint != null || noOffRoutePosition,
        )
    }

    fun progressFillRanges(
        intervals: List<TraversedInterval>,
        totalMeters: Double,
        left: Float,
        widthPx: Float,
    ): List<ProgressFillRange> {
        if (!totalMeters.isFinite() || totalMeters <= 0.0 || !left.isFinite() || !widthPx.isFinite() || widthPx <= 0f) {
            return emptyList()
        }
        return intervals.mapNotNull { interval ->
            if (!interval.startMeters.isFinite() || !interval.endMeters.isFinite()) return@mapNotNull null
            val start = minOf(interval.startMeters, interval.endMeters).coerceIn(0.0, totalMeters)
            val end = maxOf(interval.startMeters, interval.endMeters).coerceIn(0.0, totalMeters)
            if (end <= start) return@mapNotNull null
            ProgressFillRange(
                left = left + (start / totalMeters).toFloat() * widthPx,
                right = left + (end / totalMeters).toFloat() * widthPx,
            )
        }
    }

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

    data class ProgressDisplay(
        val progress: RouteProgressState?,
        val traversed: List<TraversedInterval>,
        val displayedMeters: Double?,
        val markerMeters: Double?,
        val markerColor: ProgressMarkerColor,
        val percent: Int,
        val walkedMeters: Double,
        val showWalked: Boolean,
        val hint: ProgressHint?,
        val emptyTrack: Boolean,
        val hideEndpointLabels: Boolean,
    )

    data class ProgressFillRange(val left: Float, val right: Float)
}

internal enum class ProgressMarkerColor { PRIMARY, WARNING }

internal enum class ProgressHint { PRE_ENTRY, DIRECTION }
