package com.trailnav.app

import com.trailnav.core.ProgressDirection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RibbonSimpleDrawingTest {
    @Test
    fun offRouteSegmentConnectsThePointEdgeToTheNearestBandEdge() {
        assertEquals(
            40f to 75f,
            ribbonOffRouteSegment(
                pointX = 30f,
                pointRadius = 10f,
                centerX = 100f,
                bandHalfWidth = 25f,
                left = 0f,
                right = 200f,
            ),
        )
        assertEquals(
            125f to 160f,
            ribbonOffRouteSegment(
                pointX = 170f,
                pointRadius = 10f,
                centerX = 100f,
                bandHalfWidth = 25f,
                left = 0f,
                right = 200f,
            ),
        )
        assertNull(
            ribbonOffRouteSegment(
                pointX = 100f,
                pointRadius = 10f,
                centerX = 100f,
                bandHalfWidth = 25f,
                left = 0f,
                right = 200f,
            ),
        )
    }

    @Test
    fun offRouteSegmentClampsAtTheViewEdge() {
        assertEquals(
            40f to 60f,
            ribbonOffRouteSegment(
                pointX = 30f,
                pointRadius = 10f,
                centerX = 100f,
                bandHalfWidth = 40f,
                left = 40f,
                right = 200f,
            ),
        )
    }

    @Test
    fun ribbonLegendDescribesBandOppositeTheDotAndDefinesCenteredOffRouteAsRightSide() {
        assertEquals(RibbonLegend.ON_ROUTE, ribbonLegendFor(ribbon(offRoute = false, signedOffset = 0.0)))
        assertEquals(RibbonLegend.OFF_ROUTE_BAND_RIGHT, ribbonLegendFor(ribbon(offRoute = true, signedOffset = -5.0)))
        assertEquals(RibbonLegend.OFF_ROUTE_BAND_LEFT, ribbonLegendFor(ribbon(offRoute = true, signedOffset = 5.0)))
        assertEquals(RibbonLegend.OFF_ROUTE_BAND_LEFT, ribbonLegendFor(ribbon(offRoute = true, signedOffset = 0.0)))
    }

    @Test
    fun endpointLabelsWinCollisionsWhileWaypointTicksRemain() {
        val marks = listOf(
            ProgressMark(0.0, "Starting waypoint"),
            ProgressMark(500.0, "Middle"),
            ProgressMark(1_000.0, "Destination waypoint"),
        )

        val placed = layoutProgressMarksWithEndpoints(
            marks = marks,
            widthPx = 300f,
            labelWidthPx = { it.length * 7f },
            gapPx = 8f,
            totalMeters = 1_000.0,
            startLabelWidthPx = 35f,
            endLabelWidthPx = 35f,
        )

        assertEquals(listOf(0f, 150f, 300f), placed.map { it.x })
        assertEquals(listOf(null, "Middle", null), placed.map { it.nameOrNull })
    }

    private fun ribbon(offRoute: Boolean, signedOffset: Double) = RouteRibbonState(
        perpendicularDistanceMeters = 45.0,
        signedOffsetMeters = signedOffset,
        direction = ProgressDirection.FORWARD,
        offRoute = offRoute,
        enterBandMeters = 25.0,
        exitBandMeters = 15.0,
        accuracyRadiusMeters = 5.0,
        remainingDistanceMeters = 1_000.0,
    )
}
