package com.trailnav.app

import com.trailnav.core.GuideState
import com.trailnav.core.EnuPoint
import com.trailnav.core.MatchResult
import com.trailnav.core.RouteModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TraversedProgressTest {
    @Test
    fun straightLineFromTheStartAddsFiveHundredMeters() {
        val route = route(2_000.0)
        val tracker = TraversedProgressTracker()

        for (position in 0..500 step 100) observe(tracker, route, position.toDouble())

        assertEquals(listOf(TraversedInterval(0.0, 500.0)), tracker.snapshot())
        assertEquals(500.0, tracker.snapshot().sumOf(TraversedInterval::lengthMeters))
    }

    @Test
    fun firstSampleStartsAtItsRoutePositionAndAdjacentSamplesAddIntervals() {
        val route = route()
        val tracker = TraversedProgressTracker()

        observe(tracker, route, 400.0)
        observe(tracker, route, 450.0)
        observe(tracker, route, 550.0)
        observe(tracker, route, 600.0)

        assertEquals(listOf(TraversedInterval(400.0, 600.0)), tracker.snapshot())
        assertEquals(200.0, tracker.snapshot().sumOf(TraversedInterval::lengthMeters))
    }

    @Test
    fun offRouteSamplesDisconnectAndReentryStartsANewInterval() {
        val route = route()
        val tracker = TraversedProgressTracker()

        observe(tracker, route, 100.0)
        observe(tracker, route, 200.0)
        observe(tracker, route, 500.0, offRoute = true)
        observe(tracker, route, 600.0, offRoute = true)
        observe(tracker, route, 700.0)
        observe(tracker, route, 800.0)

        assertEquals(
            listOf(TraversedInterval(100.0, 200.0), TraversedInterval(700.0, 800.0)),
            tracker.snapshot(),
        )
    }

    @Test
    fun axisFlipAfterOffRouteReentryMirrorsPriorIntervalsWithoutBridgingTheGap() {
        val route = route(1_000.0)
        val reversedRoute = route(1_000.0)
        val tracker = TraversedProgressTracker()

        observe(tracker, route, 100.0)
        observe(tracker, route, 200.0)
        observe(tracker, route, 300.0, offRoute = true)
        observe(tracker, reversedRoute, 800.0, routeReversed = true)

        assertEquals(listOf(TraversedInterval(800.0, 900.0)), tracker.snapshot())
    }

    @Test
    fun oneWayAxisFlipDuringOffRouteMirrorsPriorIntervalsBeforeReentry() {
        val route = route(1_000.0)
        val tracker = TraversedProgressTracker()

        observe(tracker, route, 100.0)
        observe(tracker, route, 200.0)
        observe(tracker, route, 300.0)
        observe(tracker, route, 320.0, offRoute = true)
        observe(tracker, route, 340.0, offRoute = true, routeReversed = true)

        assertEquals(listOf(TraversedInterval(700.0, 900.0)), tracker.snapshot())
        assertEquals(200.0, tracker.snapshot().sumOf(TraversedInterval::lengthMeters))

        observe(tracker, route, 800.0, routeReversed = true)

        assertEquals(listOf(TraversedInterval(700.0, 900.0)), tracker.snapshot())
        assertEquals(200.0, tracker.snapshot().sumOf(TraversedInterval::lengthMeters))
    }

    @Test
    fun stepsOverOneHundredMetersBreakTheInterval() {
        val route = route()
        val tracker = TraversedProgressTracker()

        observe(tracker, route, 100.0)
        observe(tracker, route, 400.0)
        observe(tracker, route, 450.0)

        assertEquals(
            listOf(TraversedInterval(100.0, 100.0), TraversedInterval(400.0, 450.0)),
            tracker.snapshot(),
        )
    }

    @Test
    fun overlappingBacktracksDoNotDoubleCountAlreadyTraversedMeters() {
        val route = route()
        val tracker = TraversedProgressTracker()

        observe(tracker, route, 400.0)
        observe(tracker, route, 500.0)
        val walkedAtHighPoint = walkedMeters(
            RouteProgressState(route.totalLengthMeters, 500.0, 400.0, null, emptyList(), tracker.snapshot()),
        )
        observe(tracker, route, 460.0)
        val walkedAfterBacktrack = walkedMeters(
            RouteProgressState(route.totalLengthMeters, 460.0, 400.0, null, emptyList(), tracker.snapshot()),
        )
        assertEquals(walkedAtHighPoint, walkedAfterBacktrack)
        observe(tracker, route, 540.0)

        assertEquals(listOf(TraversedInterval(400.0, 540.0)), tracker.snapshot())
        assertEquals(140.0, tracker.snapshot().sumOf(TraversedInterval::lengthMeters))
    }

    @Test
    fun gapsUpToOneMeterMergeAndLargerGapsRemainVisible() {
        val route = route()
        val tracker = TraversedProgressTracker()

        observe(tracker, route, 100.0)
        observe(tracker, route, 200.0)
        observe(tracker, route, 200.0, offRoute = true)
        observe(tracker, route, 201.0)
        observe(tracker, route, 201.0, offRoute = true)
        observe(tracker, route, 204.0)

        assertEquals(
            listOf(TraversedInterval(100.0, 201.0), TraversedInterval(204.0, 204.0)),
            tracker.snapshot(),
        )
    }

    @Test
    fun oneWayAxisFlipMirrorsVisitedIntervalsAndConnectsTheCurrentStep() {
        val route = route(1_000.0)
        val reversedRoute = route(1_000.0)
        val tracker = TraversedProgressTracker()

        observe(tracker, route, 100.0)
        observe(tracker, route, 200.0)
        observe(tracker, route, 300.0)
        observe(tracker, route, 400.0)
        observe(tracker, route, 500.0)
        observe(tracker, reversedRoute, 510.0, routeReversed = true)

        assertEquals(listOf(TraversedInterval(500.0, 900.0)), tracker.snapshot())
    }

    @Test
    fun returnLegBackfillsAConfirmedBacktrackAndConnectsTheRematch() {
        val route = route(2_000.0)
        val tracker = TraversedProgressTracker()

        observe(tracker, route, 400.0)
        observe(tracker, route, 500.0)
        observe(tracker, route, 480.0)
        observe(tracker, route, 1_540.0, returnLeg = true)

        assertEquals(
            listOf(TraversedInterval(400.0, 500.0), TraversedInterval(1_500.0, 1_540.0)),
            tracker.snapshot(),
        )
        assertEquals(140.0, tracker.snapshot().sumOf(TraversedInterval::lengthMeters))
    }

    @Test
    fun normalRoundTripTurnaroundConnectsWithoutABacktrackBundle() {
        val route = route(2_000.0)
        val tracker = TraversedProgressTracker()

        for (position in 0..1_000 step 100) {
            observe(tracker, route, position.toDouble(), returnLeg = position >= 1_000)
        }
        observe(tracker, route, 1_100.0, returnLeg = true)

        assertEquals(listOf(TraversedInterval(0.0, 1_100.0)), tracker.snapshot())
        assertEquals(1_100.0, tracker.snapshot().sumOf(TraversedInterval::lengthMeters))
    }

    @Test
    fun returnLegDiscardsBacktracksShorterThanFiveMeters() {
        val route = route(2_000.0)
        val tracker = TraversedProgressTracker()

        observe(tracker, route, 400.0)
        observe(tracker, route, 500.0)
        observe(tracker, route, 498.0)
        observe(tracker, route, 1_503.0, returnLeg = true)

        assertEquals(
            listOf(TraversedInterval(400.0, 500.0), TraversedInterval(1_502.0, 1_503.0)),
            tracker.snapshot(),
        )
    }

    @Test
    fun trackerCapsIntervalsByMergingTheSmallestGap() {
        val route = route(25_000.0)
        val tracker = TraversedProgressTracker()

        for (position in 0..100) observe(tracker, route, position * 200.0)

        assertEquals(TraversedProgressTracker.MAX_INTERVALS, tracker.snapshot().size)
        assertEquals(200.0, tracker.snapshot().sumOf(TraversedInterval::lengthMeters))
        assertTrue(tracker.snapshot().zipWithNext().all { (a, b) -> a.endMeters < b.startMeters })
    }

    @Test
    fun resetClearsSamplesBacktracksAndIntervals() {
        val route = route()
        val tracker = TraversedProgressTracker()
        observe(tracker, route, 100.0)
        observe(tracker, route, 200.0)
        observe(tracker, route, 180.0)

        tracker.reset()
        observe(tracker, route, 700.0)
        observe(tracker, route, 750.0)

        assertEquals(listOf(TraversedInterval(700.0, 750.0)), tracker.snapshot())
        assertFalse(tracker.snapshot().any { it.startMeters < 700.0 })
    }

    @Test
    fun calculatorUsesTrackerIntervalsAndDirectCallsKeepTheContiguousFallback() {
        val route = route()
        val tracker = TraversedProgressTracker()
        val firstState = state(route, 100.0)
        val secondState = state(route, 200.0)
        val trackedFirst = RouteProgressCalculator.calculate(firstState, tracker)!!
        val trackedSecond = RouteProgressCalculator.calculate(secondState, tracker)!!
        val direct = RouteProgressCalculator.calculate(secondState)!!

        assertEquals(listOf(TraversedInterval(100.0, 200.0)), trackedSecond.traversed)
        assertEquals(listOf(TraversedInterval(200.0, 200.0)), direct.traversed)
        assertEquals(0.0, walkedMeters(trackedFirst))
        assertEquals(100.0, walkedMeters(trackedSecond))
    }

    private fun observe(
        tracker: TraversedProgressTracker,
        route: RouteModel,
        meters: Double,
        offRoute: Boolean = false,
        routeReversed: Boolean = false,
        returnLeg: Boolean = false,
    ) {
        val walkedBefore = tracker.snapshot().sumOf(TraversedInterval::lengthMeters)
        tracker.observe(state(route, meters, offRoute, routeReversed, returnLeg), progress(route, meters))
        val walkedAfter = tracker.snapshot().sumOf(TraversedInterval::lengthMeters)
        assertTrue(
            walkedAfter + 0.001 >= walkedBefore,
            "walked decreased from $walkedBefore to $walkedAfter at $meters m",
        )
    }

    private fun state(
        route: RouteModel,
        meters: Double,
        offRoute: Boolean = false,
        routeReversed: Boolean = false,
        returnLeg: Boolean = false,
    ): GuideState = GuideState.initial(route).copy(
        offRoute = offRoute,
        routeReversed = routeReversed,
        roundTripOnReturnLeg = returnLeg,
        lastMatch = MatchResult(0.0, meters, 0, EnuPoint(0.0, 0.0)),
        firstMatchProgressMeters = meters,
    )

    private fun progress(route: RouteModel, meters: Double) = RouteProgressState(
        totalMeters = route.totalLengthMeters,
        progressMeters = meters,
        startMeters = meters,
        turnaroundMeters = null,
        marks = emptyList(),
    )

    private fun route(lengthMeters: Double = 2_224.0): RouteModel = RouteModel.fromGpx(
        """<gpx><trk><trkseg><trkpt lat="0.0" lon="0.0"/><trkpt lat="0.0" lon="${Math.toDegrees(lengthMeters / EARTH_RADIUS_METERS)}"/></trkseg></trk></gpx>""",
    )

    private companion object {
        const val EARTH_RADIUS_METERS = 6_371_008.8
    }
}
