package com.trailnav.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.math.cos

class RouteStatusTurnaroundTest {
    @Test
    fun turnaroundAsFirstUpcomingTurnSuppressesNextTurnWithoutSkippingAhead() {
        val (route, turnaroundIndex) = roundTripRoute()
        val turnaround = route.turns[turnaroundIndex]
        val progress = turnaround.s - 10.0
        val firstUpcoming = route.turns.withIndex().first { it.value.s > progress }

        assertEquals(turnaroundIndex, firstUpcoming.index)
        assertTrue(firstUpcoming.value.isTurnaround)
        assertNull(routeStatus(stateAt(route, progress))?.nextTurn)
    }

    @Test
    fun ordinaryTurnBeforeTurnaroundRemainsTheNextTurn() {
        val (route, turnaroundIndex) = roundTripRoute()
        val turnaround = route.turns[turnaroundIndex]
        val ordinary = route.turns.withIndex().lastOrNull {
            !it.value.isTurnaround && it.value.s < turnaround.s
        }
        assertNotNull(ordinary, "expected an ordinary turn before the turnaround")

        val status = assertNotNull(routeStatus(stateAt(route, ordinary.value.s - 1.0)))
        val nextTurn = assertNotNull(status.nextTurn)
        assertEquals(ordinary.index, nextTurn.index)
        assertFalse(route.turns[nextTurn.index].isTurnaround)
    }

    @Test
    fun ordinaryTurnAfterTurnaroundRemainsTheNextTurnOnReturnLeg() {
        val (route, turnaroundIndex) = roundTripRoute()
        val turnaround = route.turns[turnaroundIndex]
        val ordinary = route.turns.withIndex().firstOrNull {
            !it.value.isTurnaround && it.value.s > turnaround.s
        }
        assertNotNull(ordinary, "expected a mirrored ordinary turn on the return leg")
        val progress = turnaround.s + 1.0
        assertTrue(progress < ordinary.value.s)

        val state = stateAt(route, progress, onReturnLeg = true)
        assertTrue(state.roundTripOnReturnLeg)
        val nextTurn = assertNotNull(routeStatus(state)?.nextTurn)
        assertEquals(ordinary.index, nextTurn.index)
        assertFalse(route.turns[nextTurn.index].isTurnaround)
    }

    private fun roundTripRoute(): Pair<RouteModel, Int> {
        val config = GuideConfig(
            douglasPeuckerEpsilonMeters = 0.0,
            turnLookbackMeters = 5.0,
            turnLookaheadMeters = 5.0,
            turnAngleThresholdDegrees = 40.0,
            turnMergeGapMeters = 0.0,
        )
        val points = listOf(
            EnuPoint(0.0, 0.0),
            EnuPoint(400.0, 0.0),
            EnuPoint(800.0, 120.0),
            EnuPoint(1_200.0, 120.0),
            EnuPoint(1_500.0, 500.0),
            EnuPoint(1_500.0, 900.0),
        )
        val track = points.joinToString("") { point ->
            val geo = localToGeo(point)
            "<trkpt lat=\"${geo.lat}\" lon=\"${geo.lon}\"/>"
        }
        val imported = RouteModel.fromGpx("<gpx><trk><trkseg>$track</trkseg></trk></gpx>", config)
        val route = imported.roundTrip(config)
        val turnaroundIndex = route.turns.indexOfFirst { it.isTurnaround }
        assertTrue(turnaroundIndex >= 0, "round-trip route must mark a turnaround")
        assertEquals(route.roundTripTurnaroundMeters, route.turns[turnaroundIndex].s)
        return route to turnaroundIndex
    }

    private fun stateAt(route: RouteModel, progressMeters: Double, onReturnLeg: Boolean = false): GuideState {
        val segment = route.cumulativeMeters.indexOfLast { it <= progressMeters }
            .coerceIn(0, route.points.lastIndex - 1)
        val startS = route.cumulativeMeters[segment]
        val endS = route.cumulativeMeters[segment + 1]
        val fraction = ((progressMeters - startS) / (endS - startS)).coerceIn(0.0, 1.0)
        val start = route.points[segment]
        val end = route.points[segment + 1]
        val projectedPoint = EnuPoint(
            start.east + (end.east - start.east) * fraction,
            start.north + (end.north - start.north) * fraction,
        )
        val match = MatchResult(
            distanceMeters = 0.0,
            projectedMeters = progressMeters,
            segmentIndex = segment,
            projectedPoint = projectedPoint,
            direction = ProgressDirection.FORWARD,
        )
        return GuideState.initial(route).copy(
            lastMatch = match,
            direction = ProgressDirection.FORWARD,
            roundTripOnReturnLeg = onReturnLeg,
        )
    }

    private fun localToGeo(point: EnuPoint): GeoPoint = GeoPoint(
        ORIGIN_LAT + Math.toDegrees(point.north / EARTH_RADIUS_METERS),
        ORIGIN_LON + Math.toDegrees(point.east / (EARTH_RADIUS_METERS * cos(Math.toRadians(ORIGIN_LAT)))),
    )

    private companion object {
        const val EARTH_RADIUS_METERS = 6_371_008.8
        const val ORIGIN_LAT = 37.0
        const val ORIGIN_LON = 127.0
    }
}
