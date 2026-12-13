package com.trailnav.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GuideCardLayoutTest {
    @Test
    fun fixedHeightsAndGapsMatchTheGuideScreenSpec() {
        assertEquals(256, GuideCardLayout.STATUS_CARD_HEIGHT_DP)
        assertEquals(108, GuideCardLayout.PROGRESS_CARD_HEIGHT_DP)
        assertEquals(92, GuideCardLayout.RIBBON_HEIGHT_DP)
        assertEquals(24, GuideCardLayout.RIBBON_LEGEND_MIN_HEIGHT_DP)
        assertEquals(108, GuideCardLayout.LAST_SPOKEN_HEIGHT_DP)
        assertEquals(56, GuideCardLayout.CONTROL_ROW_MIN_HEIGHT_DP)
        assertEquals(64, GuideCardLayout.END_BUTTON_HEIGHT_DP)
        assertEquals(10, GuideCardLayout.CONTROL_ROW_GAP_DP)
        assertEquals(6, GuideCardLayout.PROGRESS_LABEL_GAP_DP)
        assertEquals(12, GuideCardLayout.CARD_GAP_DP)
    }

    @Test
    fun lastSpokenLineReductionUsesMeasuredShortageAndExactBoundaries() {
        assertEquals(3, GuideCardLayout.lastSpokenLinesFor(300, 300, 22))
        assertEquals(3, GuideCardLayout.lastSpokenLinesFor(301, 300, 22))
        assertEquals(2, GuideCardLayout.lastSpokenLinesFor(299, 300, 22))
        assertEquals(2, GuideCardLayout.lastSpokenLinesFor(278, 300, 22))
        assertEquals(1, GuideCardLayout.lastSpokenLinesFor(277, 300, 22))
        assertEquals(1, GuideCardLayout.lastSpokenLinesFor(256, 300, 22))
        assertEquals(1, GuideCardLayout.lastSpokenLinesFor(100, 300, 22))
        assertEquals(3, GuideCardLayout.lastSpokenLinesFor(0, 300, 0))
    }

    @Test
    fun offRouteFreezesTheLastOnRouteProgressAndResumeUsesLiveProgress() {
        assertEquals(430.0, GuideCardLayout.progressMetersForDisplay(true, 512.0, 430.0))
        assertEquals(512.0, GuideCardLayout.progressMetersForDisplay(false, 512.0, 430.0))
        assertNull(GuideCardLayout.progressMetersForDisplay(true, 512.0, null))
    }

    @Test
    fun arrivalFillsOnlyTheDisplayedProgressAndPreservesOtherInputs() {
        assertEquals(1_000.0, GuideCardLayout.progressMetersAtArrival(true, 950.0, 1_000.0))
        assertEquals(950.0, GuideCardLayout.progressMetersAtArrival(false, 950.0, 1_000.0))
        assertEquals(950.0, GuideCardLayout.progressMetersAtArrival(true, 950.0, Double.NaN))
        assertEquals(950.0, GuideCardLayout.progressMetersAtArrival(true, 950.0, 0.0))
    }

    @Test
    fun ribbonBoundsKeepTheWholeDotInsideAndCollapseForNarrowBoxes() {
        assertEquals(GuideCardLayout.RibbonPointBounds(24f, 76f), GuideCardLayout.ribbonPointBounds(0f, 100f, 20f))
        assertEquals(GuideCardLayout.RibbonPointBounds(23.5f, 23.5f), GuideCardLayout.ribbonPointBounds(0f, 47f, 20f))
        assertEquals(GuideCardLayout.RibbonPointBounds(15f, 15f), GuideCardLayout.ribbonPointBounds(20f, 10f, 1f))
    }

    @Test
    fun offRouteDisplayPinsTheWarningMarkerToLastOnRouteProgress() {
        val current = progress(700.0, listOf(TraversedInterval(100.0, 300.0), TraversedInterval(600.0, 700.0)))
        val lastOnRoute = progress(650.0, listOf(TraversedInterval(100.0, 300.0), TraversedInterval(600.0, 650.0)))

        val display = GuideCardLayout.progressDisplay(
            current = current,
            lastOnRoute = lastOnRoute,
            offRoute = true,
            waitingForEntry = false,
            confirmingDirection = false,
            arrived = false,
        )

        assertEquals(650.0, display.markerMeters)
        assertEquals(ProgressMarkerColor.WARNING, display.markerColor)
        assertEquals(lastOnRoute.traversed, display.traversed)
        assertEquals(250.0, display.walkedMeters)
        assertEquals(65, display.percent)
    }

    @Test
    fun offRouteWithoutARecordedOnRoutePositionHasNoMarkerAndAnEmptyTrack() {
        val current = progress(500.0, listOf(TraversedInterval(500.0, 500.0)))

        val display = GuideCardLayout.progressDisplay(
            current = current,
            lastOnRoute = null,
            offRoute = true,
            waitingForEntry = false,
            confirmingDirection = false,
            arrived = false,
        )

        assertEquals(null, display.markerMeters)
        assertEquals(0.0, display.walkedMeters)
        assertEquals(false, display.showWalked)
        assertEquals(true, display.emptyTrack)
    }

    @Test
    fun arrivalPreservesRecordedDisconnectedTraversedIntervals() {
        val recorded = listOf(TraversedInterval(100.0, 200.0), TraversedInterval(400.0, 900.0))
        val current = progress(900.0, recorded)

        val display = GuideCardLayout.progressDisplay(
            current = current,
            lastOnRoute = current,
            offRoute = false,
            waitingForEntry = false,
            confirmingDirection = false,
            arrived = true,
        )

        assertEquals(recorded, display.traversed)
    }
    @Test
    fun arrivalShowsOneHundredPercentWithoutInventingTraversedDistance() {
        val current = progress(900.0, listOf(TraversedInterval(100.0, 200.0), TraversedInterval(400.0, 900.0)))

        val display = GuideCardLayout.progressDisplay(
            current = current,
            lastOnRoute = current,
            offRoute = false,
            waitingForEntry = false,
            confirmingDirection = false,
            arrived = true,
        )

        assertEquals(1_000.0, display.markerMeters)
        assertEquals(100, display.percent)
        assertEquals(600.0, display.walkedMeters)
        assertEquals(listOf(TraversedInterval(100.0, 200.0), TraversedInterval(400.0, 900.0)), display.traversed)
    }

    @Test
    fun progressFillRangesPreserveMiddleStartAndDisconnectedGaps() {
        val ranges = GuideCardLayout.progressFillRanges(
            intervals = listOf(TraversedInterval(400.0, 600.0), TraversedInterval(700.0, 800.0)),
            totalMeters = 1_000.0,
            left = 10f,
            widthPx = 100f,
        )

        assertEquals(
            listOf(
                GuideCardLayout.ProgressFillRange(50f, 70f),
                GuideCardLayout.ProgressFillRange(80f, 90f),
            ),
            ranges,
        )
    }

    @Test
    fun invalidOrZeroProgressTotalHasNoFillRanges() {
        val intervals = listOf(TraversedInterval(0.0, 10.0))
        assertEquals(emptyList(), GuideCardLayout.progressFillRanges(intervals, 0.0, 0f, 100f))
        assertEquals(emptyList(), GuideCardLayout.progressFillRanges(intervals, Double.NaN, 0f, 100f))
        assertEquals(emptyList(), GuideCardLayout.progressFillRanges(intervals, 100.0, 0f, 0f))
    }

    private fun progress(position: Double, traversed: List<TraversedInterval>) = RouteProgressState(
        totalMeters = 1_000.0,
        progressMeters = position,
        startMeters = traversed.firstOrNull()?.startMeters ?: position,
        turnaroundMeters = null,
        marks = emptyList(),
        traversed = traversed,
    )
}
