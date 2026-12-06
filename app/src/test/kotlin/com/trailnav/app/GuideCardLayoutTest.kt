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
        assertEquals(24, GuideCardLayout.RIBBON_LEGEND_HEIGHT_DP)
        assertEquals(108, GuideCardLayout.LAST_SPOKEN_HEIGHT_DP)
        assertEquals(56, GuideCardLayout.CONTROL_ROW_HEIGHT_DP)
        assertEquals(64, GuideCardLayout.END_BUTTON_HEIGHT_DP)
        assertEquals(10, GuideCardLayout.CONTROL_ROW_GAP_DP)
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
}
