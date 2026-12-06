package com.trailnav.app

import com.trailnav.core.GeoPoint
import com.trailnav.core.GuideConfig
import com.trailnav.core.RouteModel
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RouteProgressTest {
    @Test
    fun routeProgressUsesActualGuideSessionForStartAndMiddleStarts() {
        val config = GuideConfig(minimumSessionSecondsBeforeArrival = 0.0)
        val route = routeWithWaypoints()
        val fromBeginning = GuideSession(route, config)
        fromBeginning.accept(locationAt(route, 0.0, 0L))
        fromBeginning.accept(locationAt(route, 250.0, 10_000L))
        val firstProgress = assertNotNull(RouteProgressCalculator.calculate(fromBeginning.snapshot()))

        assertEquals(1_000.0, firstProgress.totalMeters, 2.0)
        assertEquals(250.0, firstProgress.progressMeters, 3.0)
        assertEquals(0.0, firstProgress.startMeters, 2.0)
        assertEquals(listOf("A", "Turn"), firstProgress.marks.map { it.name })
        assertWalkedText(firstProgress, walkedMeters = 250.0, percent = 25)

        val fromMiddle = GuideSession(route, config)
        fromMiddle.accept(locationAt(route, 400.0, 0L))
        fromMiddle.accept(locationAt(route, 600.0, 20_000L))
        val middleProgress = assertNotNull(RouteProgressCalculator.calculate(fromMiddle.snapshot()))

        assertEquals(1_000.0, middleProgress.totalMeters, 2.0)
        assertEquals(600.0, middleProgress.progressMeters, 3.0)
        assertEquals(400.0, middleProgress.startMeters, 3.0)
        assertWalkedText(middleProgress, walkedMeters = 200.0, percent = 60)
    }

    @Test
    fun roundTripOutboundReturnAndTurnaroundWaypointUseTheJoinedRouteAxis() {
        val config = GuideConfig(
            roundTripEnabled = true,
            minimumSessionSecondsBeforeArrival = 0.0,
        )
        val source = routeWithWaypoints()
        val joined = source.roundTrip(config)
        val turnaround = assertNotNull(joined.roundTripTurnaroundMeters)
        assertEquals(1_000.0, turnaround, 2.0)
        val session = GuideSession(joined, config)

        for (step in 0..50) {
            val position = step * 20.0
            session.accept(locationAt(joined, position, step * 5_000L))
        }
        val outbound = assertNotNull(RouteProgressCalculator.calculate(session.snapshot()))
        assertEquals(1_000.0, outbound.turnaroundMeters!!, 2.0)
        assertEquals(2_000.0, outbound.totalMeters, 4.0)
        assertEquals(1_000.0, outbound.progressMeters, 3.0)
        assertEquals(0, outbound.marks.count { kotlin.math.abs(it.meters - turnaround) <= 1.0 })

        for (step in 51..60) {
            val position = step * 20.0
            session.accept(locationAt(joined, position, step * 5_000L))
        }
        val returning = assertNotNull(RouteProgressCalculator.calculate(session.snapshot()))
        assertEquals(1_200.0, returning.progressMeters, 4.0)
        assertEquals(1_000.0, returning.turnaroundMeters!!, 2.0)
        assertEquals(2, returning.marks.count { it.name == "A" }, returning.marks.toString())
    }

    @Test
    fun reverseOrientedStartupKeepsItsFirstMatchAsTheWalkedDistanceOrigin() {
        val route = routeWithWaypoints()
        val config = GuideConfig(
            startTrajectoryMeters = 100.0,
            minimumSessionSecondsBeforeArrival = 0.0,
        )
        val session = GuideSession(route, config, startupEnabled = true)
        var timestamp = 0L
        for (position in 900 downTo 500 step 20) {
            session.accept(locationAt(route, position.toDouble(), timestamp))
            timestamp += 10_000L
        }

        val state = session.snapshot()
        assertTrue(state.startupResolved)
        assertTrue(state.routeReversed)
        val progress = assertNotNull(RouteProgressCalculator.calculate(state))
        assertEquals(1_000.0, progress.totalMeters, 2.0)
        assertEquals(500.0, progress.progressMeters, 5.0)
        assertEquals(100.0, progress.startMeters, 5.0)
        assertWalkedText(progress, walkedMeters = 400.0, percent = 50)
        assertEquals(listOf("Turn", "A"), progress.marks.map { it.name })
        assertEquals(0.0, progress.marks[0].meters, 2.0)
        assertEquals(750.0, progress.marks[1].meters, 3.0)
    }

    @Test
    fun waitingAndUnresolvedStartupReturnNoProgress() {
        val route = routeWithWaypoints()
        val config = GuideConfig(waitingEnterMeters = 200.0, waitingExitMeters = 50.0)
        val waitingSession = GuideSession(route, config)
        val onRoute = locationAt(route, 500.0, 0L)
        val waitingDecision = waitingSession.accept(
            onRoute.copy(latitude = onRoute.latitude + Math.toDegrees(500.0 / EARTH_RADIUS_METERS)),
        )
        assertTrue(waitingDecision.result.nextState.waitingForRoute)
        assertNull(RouteProgressCalculator.calculate(waitingSession.snapshot()))

        val startupSession = GuideSession(route, config, startupEnabled = true)
        startupSession.accept(locationAt(route, 500.0, 0L))
        assertFalse(startupSession.snapshot().startupResolved)
        assertNull(RouteProgressCalculator.calculate(startupSession.snapshot()))
    }

    @Test
    fun arrivedGuideSessionReportsAFullProgressBar() {
        val route = routeWithWaypoints()
        val config = GuideConfig(
            minimumSessionSecondsBeforeArrival = 0.0,
            arrivalMinAdvanceMeters = 100.0,
            arriveRadiusMeters = 1.0,
        )
        val session = GuideSession(route, config)
        var timestamp = 0L
        for (position in 0..1_000 step 20) {
            session.accept(locationAt(route, position.toDouble(), timestamp))
            timestamp += 20_000L
        }

        val state = session.snapshot()
        assertTrue(state.arrived)
        val progress = assertNotNull(RouteProgressCalculator.calculate(state))
        assertEquals(1_000.0, progress.progressMeters, 3.0)
        assertEquals(1_000.0, progress.totalMeters, 2.0)
        assertWalkedText(progress, walkedMeters = 1_000.0, percent = 100)
    }

    @Test
    fun actualRoundTripReturnLegBackfillsTheOutboundBacktrackOnTheJoinedAxis() {
        val route = routeWithWaypoints()
        val config = GuideConfig(roundTripEnabled = true, minimumSessionSecondsBeforeArrival = 0.0)
        val session = GuideSession(route, config, startupEnabled = true)
        val tracker = TraversedProgressTracker()
        var timestamp = 0L
        var walkedHighWater = 0.0
        fun record(): RouteProgressState? {
            val progress = RouteProgressCalculator.calculate(session.snapshot(), tracker)
            if (progress != null) {
                val walked = walkedMeters(progress)
                assertTrue(walked + 0.001 >= walkedHighWater, "walked decreased from $walkedHighWater to $walked")
                walkedHighWater = maxOf(walkedHighWater, walked)
            }
            return progress
        }
        var atFiveHundred: RouteProgressState? = null
        for (position in 0..500 step 20) {
            session.accept(locationAt(route, position.toDouble(), timestamp))
            timestamp += 20_000L
            val progress = record()
            if (position == 500) atFiveHundred = progress
        }
        val beforeBacktrack = assertNotNull(atFiveHundred)
        val walkedBefore = walkedMeters(beforeBacktrack)

        var rematched = session.snapshot()
        var returning: RouteProgressState? = null
        for (position in 480 downTo 300 step 20) {
            rematched = session.accept(locationAt(route, position.toDouble(), timestamp)).result.nextState
            timestamp += 20_000L
            returning = record()
        }
        val finalReturning = assertNotNull(returning)

        assertTrue(rematched.roundTripOnReturnLeg)
        assertEquals(1_700.0, finalReturning.progressMeters, 8.0)
        assertTrue(finalReturning.traversed.any { it.startMeters <= 1_500.0 && it.endMeters >= 1_700.0 })
        assertTrue(walkedMeters(finalReturning) + 0.001 >= walkedBefore)
    }

    @Test
    fun actualOneWayDirectionSwitchMirrorsIntervalsWithoutReducingWalkedDistance() {
        val route = routeWithWaypoints()
        val config = GuideConfig(minimumSessionSecondsBeforeArrival = 0.0)
        val session = GuideSession(route, config, startupEnabled = true)
        val tracker = TraversedProgressTracker()
        var timestamp = 0L
        var walkedHighWater = 0.0
        fun record(state: com.trailnav.core.GuideState): RouteProgressState? {
            val progress = RouteProgressCalculator.calculate(state, tracker)
            if (progress != null) {
                val walked = walkedMeters(progress)
                assertTrue(walked + 0.001 >= walkedHighWater, "walked decreased from $walkedHighWater to $walked")
                walkedHighWater = maxOf(walkedHighWater, walked)
            }
            return progress
        }
        var beforeFlip: RouteProgressState? = null
        for (position in 400..700 step 20) {
            val state = session.accept(locationAt(route, position.toDouble(), timestamp)).result.nextState
            timestamp += 20_000L
            beforeFlip = record(state) ?: beforeFlip
        }
        val prior = assertNotNull(beforeFlip)
        val walkedBefore = walkedMeters(prior)
        var flippedState = session.snapshot()
        var afterFlip: RouteProgressState? = null
        for (position in 680 downTo 500 step 20) {
            flippedState = session.accept(locationAt(route, position.toDouble(), timestamp)).result.nextState
            timestamp += 20_000L
            afterFlip = record(flippedState) ?: afterFlip
            if (flippedState.routeReversed) break
        }
        val reversed = assertNotNull(afterFlip)

        assertTrue(flippedState.routeReversed)
        assertEquals(460.0, reversed.progressMeters, 12.0)
        assertTrue(
            walkedMeters(reversed) + 0.001 >= walkedBefore,
            "walked shrank: before=$walkedBefore ${prior.traversed}; after=${walkedMeters(reversed)} ${reversed.traversed}",
        )
        val mirroredPrior = prior.traversed.map {
            TraversedInterval(prior.totalMeters - it.endMeters, prior.totalMeters - it.startMeters)
        }
        mirroredPrior.forEach { expected ->
            assertTrue(reversed.traversed.any { it.startMeters <= expected.startMeters && it.endMeters >= expected.endMeters })
        }
    }

    private fun assertWalkedText(progress: RouteProgressState, walkedMeters: Double, percent: Int) {
        val text = progressWalkedText(progress)
        assertEquals(R.string.guide_progress_walked, text.resourceId)
        val distance = assertNotNull(text.arguments.getOrNull(0) as? GuideText)
        assertEquals(GuideStatusText.formatDistance(walkedMeters), distance)
        assertEquals(percent, text.arguments.getOrNull(1))
    }

    private fun routeWithWaypoints(): RouteModel {
        val points = (0..4).joinToString("") { index ->
            val longitude = Math.toDegrees(index * 250.0 / EARTH_RADIUS_METERS)
            "<trkpt lat=\"0.0\" lon=\"$longitude\"/>"
        }
        val waypoints = listOf(
            250.0 to "A",
            500.0 to "",
            1_000.0 to "Turn",
        ).joinToString("") { (meters, name) ->
            val longitude = Math.toDegrees(meters / EARTH_RADIUS_METERS)
            "<wpt lat=\"0.0\" lon=\"$longitude\"><name>$name</name></wpt>"
        }
        return RouteModel.fromGpx("<gpx>$waypoints<trk><trkseg>$points</trkseg></trk></gpx>")
    }

    private fun locationAt(route: RouteModel, meters: Double, timestamp: Long): TrailLocation {
        val bounded = meters.coerceIn(0.0, route.totalLengthMeters)
        val index = route.cumulativeMeters.indexOfLast { it <= bounded }.coerceIn(0, route.points.lastIndex - 1)
        val startS = route.cumulativeMeters[index]
        val endS = route.cumulativeMeters[index + 1]
        val fraction = if (endS <= startS) 0.0 else (bounded - startS) / (endS - startS)
        val start = route.points[index]
        val end = route.points[index + 1]
        val east = start.east + (end.east - start.east) * fraction
        val north = start.north + (end.north - start.north) * fraction
        val origin = route.sourcePoints.first()
        val latitude = origin.lat + Math.toDegrees(north / EARTH_RADIUS_METERS)
        val longitude = origin.lon + Math.toDegrees(
            east / (EARTH_RADIUS_METERS * cos(Math.toRadians(origin.lat))),
        )
        return TrailLocation(timestamp, latitude, longitude, 5f, 1f, null, "test")
    }

    private companion object {
        const val EARTH_RADIUS_METERS = 6_371_008.8
    }
}
