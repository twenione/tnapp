package com.trailnav.core

import kotlin.math.cos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurnGuidanceTest {
    private fun route(secondLon: Double = 20.0018): RouteModel = RouteModel.fromGpx(
        """<gpx><trk><trkseg>
            <trkpt lat="10.0" lon="20.0"/>
            <trkpt lat="10.0018" lon="20.0"/>
            <trkpt lat="10.0018" lon="$secondLon"/>
        </trkseg></trk></gpx>""".trimIndent()
    )

    @Test
    fun closedRoutePredicateUsesTheSharedHundredMeterBoundary() {
        val config = GuideConfig(roundTripLoopMaxGapMeters = 100.0)
        fun routeWithGap(meters: Double): RouteModel {
            val longitude = Math.toDegrees(meters / 6_371_008.8)
            return RouteModel.fromGpx(
                """<gpx><trk><trkseg><trkpt lat="0" lon="0"/><trkpt lat="0" lon="$longitude"/></trkseg></trk></gpx>""",
                config,
            )
        }

        listOf(0.0, 5.7, 100.0).forEach { gap ->
            assertTrue(isClosedRoute(routeWithGap(gap), config), "gap=$gap")
        }
        listOf(100.1, 840.8).forEach { gap ->
            assertFalse(isClosedRoute(routeWithGap(gap), config), "gap=$gap")
        }
        assertFalse(
            isClosedRoute(routeWithGap(840.8).copy(roundTripTurnaroundMeters = 840.8), config),
            "a constructed open round-trip route keeps its leg-aware wording",
        )
    }

    @Test
    fun defaultTurnNowDistanceIsTenMetersWithoutChangingTurnAheadDistance() {
        val config = GuideConfig()

        assertEquals(10.0, config.turnNowDistanceMeters)
        assertEquals(60.0, config.turnAheadDistanceMeters)
    }

    @Test
    fun rightTurnAheadThenNowIsAnnouncedOnce() {
        val route = route()
        assertTrue(route.turns.isNotEmpty(), "synthetic right-angle route must contain a turn")
        var state = GuideState.initial(route)
        state = guide(state, SensorFrame(0L, 10.0, 20.0, 5f, 1f, null)).nextState
        val ahead = guide(state, SensorFrame(1_000L, 10.0013, 20.0, 5f, 1f, null), GuideConfig())
        assertIs<Guidance.TurnAhead>(ahead.guidance)
        assertEquals(Side.RIGHT, (ahead.guidance as Guidance.TurnAhead).side)
        assertEquals(0, (ahead.guidance as Guidance.TurnAhead).turnIndex)
        assertEquals("turn.ahead", ahead.reason.rule)
        assertEquals((ahead.guidance as Guidance.TurnAhead).turnIndex.toString(), ahead.reason.details["turnIndex"])
        state = ahead.nextState
        val repeatedAhead = guide(state, SensorFrame(1_500L, 10.00135, 20.0, 5f, 1f, null), GuideConfig())
        assertNull(repeatedAhead.guidance, "a turn-ahead announcement is consumed per turn index")
        state = repeatedAhead.nextState
        val outsideNowDistance = guide(state, SensorFrame(1_750L, 10.0017, 20.0, 5f, 1f, null), GuideConfig())
        assertTrue(outsideNowDistance.guidance !is Guidance.TurnNow)
        state = outsideNowDistance.nextState
        val now = guide(state, SensorFrame(2_000L, 10.00175, 20.0, 5f, 1f, null), GuideConfig())
        assertIs<Guidance.TurnNow>(now.guidance)
        assertTrue(now.reason.details.getValue("remainingMeters").toDouble() <= GuideConfig().turnNowDistanceMeters)
        assertEquals(Side.RIGHT, (now.guidance as Guidance.TurnNow).side)
        assertEquals(0, (now.guidance as Guidance.TurnNow).turnIndex)
        assertEquals("turn.now", now.reason.rule)
        assertEquals((now.guidance as Guidance.TurnNow).turnIndex.toString(), now.reason.details["turnIndex"])
        val turnIndex = (now.guidance as Guidance.TurnNow).turnIndex
        assertFalse(turnPassed(now.nextState, turnIndex))
        val afterTurn = guide(now.nextState, SensorFrame(2_500L, 10.0018, 20.0001, 5f, 1f, null), GuideConfig())
        assertTrue(turnPassed(afterTurn.nextState, turnIndex))
        val repeated = guide(afterTurn.nextState, SensorFrame(3_000L, 10.0018, 20.0002, 5f, 1f, null), GuideConfig())
        assertNull(repeated.guidance)
    }

    @Test
    fun turnNowUsesTheExactTenMeterBoundaryAndDoesNotRepeatInsideIt() {
        val route = route()
        val config = GuideConfig(eventMinIntervalSeconds = 0.0)
        val turn = route.turns.first()
        val turnPoint = route.points[1]
        val origin = route.sourcePoints.first()
        fun frameAtRemaining(remainingMeters: Double, timestampMillis: Long): SensorFrame {
            val north = turnPoint.north - remainingMeters
            var latitude = origin.lat + Math.toDegrees(north / 6_371_008.8)
            while (turn.s - route.toEnu(GeoPoint(latitude, origin.lon)).north > remainingMeters) {
                latitude = Math.nextUp(latitude)
            }
            return SensorFrame(timestampMillis, latitude, origin.lon, 5f, 1f, null)
        }

        val starting = guide(GuideState.initial(route), frameAtRemaining(turn.s, 0L), config)
        val outside = guide(starting.nextState, frameAtRemaining(10.01, 1_000L), config)
        assertIs<Guidance.TurnAhead>(outside.guidance)
        assertTrue(outside.reason.details.getValue("remainingMeters").toDouble() > 10.0)

        val atBoundary = guide(outside.nextState, frameAtRemaining(10.0, 2_000L), config)
        assertIs<Guidance.TurnNow>(atBoundary.guidance)
        val remainingAtBoundary = atBoundary.reason.details.getValue("remainingMeters").toDouble()
        assertTrue(remainingAtBoundary <= 10.0)
        assertTrue(kotlin.math.abs(remainingAtBoundary - 10.0) < 1e-6)

        val justInside = guide(atBoundary.nextState, frameAtRemaining(9.99, 3_000L), config)
        assertNull(justInside.guidance, "turn-now is announced once even after crossing inside the boundary")
    }

    @Test
    fun leftTurnUsesIndependentIndexAndSide() {
        val route = route(19.9982)
        var state = GuideState.initial(route)
        state = guide(state, SensorFrame(0L, 10.0, 20.0, 5f, 1f, null)).nextState
        val result = guide(state, SensorFrame(1_000L, 10.0013, 20.0, 5f, 1f, null))
        assertIs<Guidance.TurnAhead>(result.guidance)
        assertEquals(Side.LEFT, (result.guidance as Guidance.TurnAhead).side)
    }

    @Test
    fun stationaryAndOffRouteFramesDoNotAnnounceTurns() {
        val route = route()
        val stationary = guide(
            GuideState.initial(route),
            SensorFrame(0L, 10.0012, 20.0, 5f, 0f, null),
        )
        assertTrue(stationary.guidance !is Guidance.TurnAhead && stationary.guidance !is Guidance.TurnNow)

        val metersPerDegreeLon = 6_371_008.8 * cos(Math.toRadians(10.0)) * Math.PI / 180.0
        val east20 = 20.0 / metersPerDegreeLon
        val offsetConfig = GuideConfig(offRouteEnterDwellSeconds = 100.0)
        var offsetState = GuideState.initial(route)
        offsetState = guide(offsetState, SensorFrame(0L, 10.0, 20.0, 5f, 1f, null), offsetConfig).nextState
        val offset = guide(offsetState, SensorFrame(1_000L, 10.0013, 20.0 + east20, 5f, 1f, null), offsetConfig)
        assertTrue(offset.guidance !is Guidance.TurnAhead && offset.guidance !is Guidance.TurnNow)

        val east30 = 30.0 / metersPerDegreeLon
        val offRouteConfig = GuideConfig(offRouteEnterDwellSeconds = 0.0)
        var offState = GuideState.initial(route)
        offState = guide(offState, SensorFrame(0L, 10.0, 20.0 + east30, 5f, 1f, null), offRouteConfig).nextState
        val off = guide(offState, SensorFrame(1_000L, 10.0013, 20.0 + east30, 5f, 1f, null), offRouteConfig)
        assertTrue(off.guidance !is Guidance.TurnAhead && off.guidance !is Guidance.TurnNow)
    }

    @Test
    fun routeStatusSharesNextTurnSelectionForCurrentRoute() {
        val route = route()
        var state = GuideState.initial(route)
        state = guide(state, SensorFrame(0L, 10.0, 20.0, 5f, 1f, null)).nextState
        state = guide(state, SensorFrame(1_000L, 10.0013, 20.0, 5f, 1f, null)).nextState
        val status = routeStatus(state)
        assertTrue(status != null && status.onRoute)
        assertEquals(ProgressDirection.FORWARD, status?.direction)
        assertTrue(status?.nextTurn?.distanceMeters ?: 0.0 > 0.0)
    }

    private fun adjacentTurnsConfig(mergeGapMeters: Double = GuideConfig().turnMergeGapMeters) = GuideConfig(
        sunsetEnabled = false,
        eventMinIntervalSeconds = 0.0,
        turnLookbackMeters = 5.0,
        turnLookaheadMeters = 5.0,
        turnAngleThresholdDegrees = 45.0,
        turnMergeGapMeters = mergeGapMeters,
        douglasPeuckerEpsilonMeters = 0.0,
    )

    private fun adjacentTurnsRoute(gapMeters: Double, config: GuideConfig): RouteModel {
        val metersPerDegreeLatitude = 111_195.0
        val metersPerDegreeLongitude = metersPerDegreeLatitude * cos(Math.toRadians(10.0))
        val startLat = 10.0
        val startLon = 20.0
        val points = listOf(
            GeoPoint(startLat, startLon),
            GeoPoint(startLat + 50.0 / metersPerDegreeLatitude, startLon),
            GeoPoint(startLat + 100.0 / metersPerDegreeLatitude, startLon),
            GeoPoint(startLat + 100.0 / metersPerDegreeLatitude, startLon + 15.0 / metersPerDegreeLongitude),
            GeoPoint(startLat + 100.0 / metersPerDegreeLatitude, startLon + gapMeters / metersPerDegreeLongitude),
            GeoPoint(startLat + 150.0 / metersPerDegreeLatitude, startLon + gapMeters / metersPerDegreeLongitude),
            GeoPoint(startLat + 200.0 / metersPerDegreeLatitude, startLon + gapMeters / metersPerDegreeLongitude),
        )
        val track = points.joinToString("") { point ->
            "<trkpt lat=\"${point.lat}\" lon=\"${point.lon}\"/>"
        }
        return RouteModel.fromGpx("<gpx><trk><trkseg>$track</trkseg></trk></gpx>", config)
    }

    private fun sameDirectionTurnsRoute(gapMeters: Double, config: GuideConfig): RouteModel {
        val metersPerDegreeLatitude = 111_195.0
        val metersPerDegreeLongitude = metersPerDegreeLatitude * cos(Math.toRadians(10.0))
        val startLat = 10.0
        val startLon = 20.0
        val points = listOf(
            GeoPoint(startLat, startLon),
            GeoPoint(startLat + 50.0 / metersPerDegreeLatitude, startLon),
            GeoPoint(startLat + 100.0 / metersPerDegreeLatitude, startLon),
            GeoPoint(startLat + 100.0 / metersPerDegreeLatitude, startLon + gapMeters / metersPerDegreeLongitude),
            GeoPoint(startLat + 50.0 / metersPerDegreeLatitude, startLon + gapMeters / metersPerDegreeLongitude),
            GeoPoint(startLat, startLon + gapMeters / metersPerDegreeLongitude),
        )
        val track = points.joinToString("") { point ->
            "<trkpt lat=\"${point.lat}\" lon=\"${point.lon}\"/>"
        }
        return RouteModel.fromGpx("<gpx><trk><trkseg>$track</trkseg></trk></gpx>", config)
    }

    private fun frameAt(route: RouteModel, pointIndex: Int, timestamp: Long) =
        SensorFrame(timestamp, route.sourcePoints[pointIndex].lat, route.sourcePoints[pointIndex].lon, 5f, 1f, null)

    private fun afterFirstTurn(route: RouteModel, config: GuideConfig, expectedGapMeters: Double = 27.0): GuideResult {
        assertTrue(route.turns.size >= 2, "synthetic route must contain both right-angle turns")
        assertTrue(kotlin.math.abs((route.turns[1].s - route.turns[0].s) - expectedGapMeters) < 2.0)
        var result = guide(GuideState.initial(route), frameAt(route, 0, 0L), config)
        result = guide(result.nextState, frameAt(route, 1, 1_000L), config)
        assertIs<Guidance.TurnAhead>(result.guidance)
        assertEquals("0", result.reason.details["turnIndex"])
        result = guide(result.nextState, frameAt(route, 2, 2_000L), config)
        assertIs<Guidance.TurnNow>(result.guidance)
        assertEquals("0", result.reason.details["turnIndex"])
        return guide(result.nextState, frameAt(route, 3, 3_000L), config)
    }

    private fun sameDirectionSecondTurnNow(route: RouteModel, config: GuideConfig): GuideResult {
        assertTrue(route.turns.size >= 2, "synthetic route must contain both right-angle turns")
        assertEquals(Side.RIGHT, route.turns[0].side)
        assertEquals(Side.RIGHT, route.turns[1].side)
        var result = guide(GuideState.initial(route), frameAt(route, 0, 0L), config)
        result = guide(result.nextState, frameAt(route, 1, 1_000L), config)
        assertIs<Guidance.TurnAhead>(result.guidance)
        assertEquals("0", result.reason.details["turnIndex"])
        result = guide(result.nextState, frameAt(route, 2, 2_000L), config)
        assertIs<Guidance.TurnNow>(result.guidance)
        assertEquals("0", result.reason.details["turnIndex"])
        return guide(result.nextState, frameAt(route, 3, 3_000L), config)
    }

    private fun rematchSeed(
        route: RouteModel,
        config: GuideConfig,
        previousProgress: Double,
        currentProgress: Double,
        baseState: GuideState = GuideState.initial(route),
    ): GuideState {
        val samples = (0..4).map { index ->
            val progress = currentProgress - 40.0 + index * 10.0
            StartTrajectorySample(pointAtProgress(route, progress), 1_000L + index * 1_000L, 960.0 + index * 10.0, 1.0)
        }
        val previousPoint = pointAtProgress(route, previousProgress)
        return baseState.copy(
            hasEnteredRoute = true,
            lastMatch = MatchResult(0.0, previousProgress, 0, route.toEnu(previousPoint), ProgressDirection.FORWARD),
            firstMatchProgressMeters = previousProgress,
            lastTimestamp = 5_000L,
            sessionStartTimestamp = 0L,
            direction = ProgressDirection.FORWARD,
            trajectorySamples = samples,
            trajectoryWalkedMeters = samples.last().walkedMeters,
            trajectoryMetersConfig = config.startTrajectoryMeters,
            trajectoryFrameCount = samples.size,
            trajectoryStartTimestampMillis = samples.first().timestampMillis,
            lastTrajectoryTimestampMillis = samples.last().timestampMillis,
            lastTrajectoryPoint = samples.last().point,
            lastTrajectorySpeedMps = 1.0,
            lastTrajectoryAccuracyMeters = 1.0,
            arrivalBaselineRemainingMeters = route.totalLengthMeters - previousProgress,
            advanceHighWaterMeters = previousProgress,
            rematchPending = true,
            rematchPendingReason = "test-rematch",
        )
    }

    private fun threeSameDirectionTurnsRoute(config: GuideConfig): RouteModel {
        val metersPerDegreeLatitude = 111_195.0
        val metersPerDegreeLongitude = metersPerDegreeLatitude * cos(Math.toRadians(10.0))
        val startLat = 10.0
        val startLon = 20.0
        val points = listOf(
            GeoPoint(startLat, startLon),
            GeoPoint(startLat + 50.0 / metersPerDegreeLatitude, startLon),
            GeoPoint(startLat + 100.0 / metersPerDegreeLatitude, startLon),
            GeoPoint(startLat + 100.0 / metersPerDegreeLatitude, startLon + 10.0 / metersPerDegreeLongitude),
            GeoPoint(startLat + 90.0 / metersPerDegreeLatitude, startLon + 10.0 / metersPerDegreeLongitude),
            GeoPoint(startLat + 90.0 / metersPerDegreeLatitude, startLon - 40.0 / metersPerDegreeLongitude),
        )
        val track = points.joinToString("") { point ->
            "<trkpt lat=\"" + point.lat + "\" lon=\"" + point.lon + "\"/>"
        }
        return RouteModel.fromGpx("<gpx><trk><trkseg>$track</trkseg></trk></gpx>", config)
    }

    private fun oppositeDirectionTurnsRoute(config: GuideConfig): RouteModel {
        val metersPerDegreeLatitude = 111_195.0
        val metersPerDegreeLongitude = metersPerDegreeLatitude * cos(Math.toRadians(10.0))
        val startLat = 10.0
        val startLon = 20.0
        val points = listOf(
            GeoPoint(startLat, startLon),
            GeoPoint(startLat + 50.0 / metersPerDegreeLatitude, startLon),
            GeoPoint(startLat + 100.0 / metersPerDegreeLatitude, startLon),
            GeoPoint(startLat + 100.0 / metersPerDegreeLatitude, startLon + 10.0 / metersPerDegreeLongitude),
            GeoPoint(startLat + 150.0 / metersPerDegreeLatitude, startLon + 10.0 / metersPerDegreeLongitude),
            GeoPoint(startLat + 200.0 / metersPerDegreeLatitude, startLon + 10.0 / metersPerDegreeLongitude),
        )
        val track = points.joinToString("") { point ->
            "<trkpt lat=\"" + point.lat + "\" lon=\"" + point.lon + "\"/>"
        }
        return RouteModel.fromGpx("<gpx><trk><trkseg>$track</trkseg></trk></gpx>", config)
    }

    private fun reverseRematchSeed(route: RouteModel, config: GuideConfig): GuideState {
        val samples = (0..4).map { index ->
            val progress = route.totalLengthMeters - 5.0 - index * 10.0
            StartTrajectorySample(pointAtProgress(route, progress), 1_000L + index * 1_000L, 960.0 + index * 10.0, 1.0)
        }
        val previousProgress = route.totalLengthMeters - 5.0
        return GuideState.initial(route).copy(
            hasEnteredRoute = true,
            silentlyPassedTurnIndices = setOf(0),
            lastMatch = MatchResult(
                0.0,
                previousProgress,
                route.cumulativeMeters.lastIndex - 1,
                route.toEnu(pointAtProgress(route, previousProgress)),
                ProgressDirection.FORWARD,
            ),
            firstMatchProgressMeters = previousProgress,
            lastTimestamp = 5_000L,
            sessionStartTimestamp = 0L,
            direction = ProgressDirection.FORWARD,
            trajectorySamples = samples,
            trajectoryWalkedMeters = samples.last().walkedMeters,
            trajectoryMetersConfig = config.startTrajectoryMeters,
            trajectoryFrameCount = samples.size,
            trajectoryStartTimestampMillis = samples.first().timestampMillis,
            lastTrajectoryTimestampMillis = samples.last().timestampMillis,
            lastTrajectoryPoint = samples.last().point,
            lastTrajectorySpeedMps = 1.0,
            lastTrajectoryAccuracyMeters = 1.0,
            arrivalBaselineRemainingMeters = 5.0,
            advanceHighWaterMeters = previousProgress,
            rematchPending = true,
            rematchPendingReason = "test-route-change",
        )
    }

    private fun pointAtProgress(route: RouteModel, progress: Double): GeoPoint {
        val segment = (0 until route.cumulativeMeters.lastIndex).first { progress <= route.cumulativeMeters[it + 1] }
        val start = route.cumulativeMeters[segment]
        val span = route.cumulativeMeters[segment + 1] - start
        val fraction = (progress - start) / span
        val from = route.sourcePoints[segment]
        val to = route.sourcePoints[segment + 1]
        return GeoPoint(
            from.lat + (to.lat - from.lat) * fraction,
            from.lon + (to.lon - from.lon) * fraction,
        )
    }

    @Test
    fun sameDirectionTurnAfterSilentRematchPassIsAnnouncedNow() {
        val config = adjacentTurnsConfig()
        val route = sameDirectionTurnsRoute(10.0, config)
        val firstTurn = route.turns.first()
        val firstTurnIndex = route.turns.indexOf(firstTurn)
        val currentPoint = pointAtProgress(route, firstTurn.s + 1.0)
        val rematched = guide(
            rematchSeed(route, config, firstTurn.s - 30.0, firstTurn.s + 1.0),
            SensorFrame(6_000L, currentPoint.lat, currentPoint.lon, 5f, 1f, null),
            config,
        )

        assertEquals(1, rematched.nextState.systemEvents.count { it.kind == "route.rematched" })
        assertTrue(firstTurnIndex in rematched.nextState.completedTurnNowIndices)
        assertTrue(firstTurnIndex in rematched.nextState.completedTurnAheadIndices)
        assertIs<Guidance.TurnNow>(rematched.guidance)
        assertEquals(1, (rematched.guidance as Guidance.TurnNow).turnIndex)
    }
    @Test
    fun rematchingAcrossAnAlreadyAnnouncedTurnDoesNotMakeItSilent() {
        val config = adjacentTurnsConfig()
        val route = sameDirectionTurnsRoute(10.0, config)
        var result = guide(GuideState.initial(route), frameAt(route, 0, 0L), config)
        result = guide(result.nextState, frameAt(route, 1, 1_000L), config)
        val spokenFirstTurn = guide(result.nextState, frameAt(route, 2, 2_000L), config)
        assertIs<Guidance.TurnNow>(spokenFirstTurn.guidance)

        val firstTurn = route.turns.first()
        val currentPoint = pointAtProgress(route, firstTurn.s + 1.0)
        val rematched = guide(
            rematchSeed(
                route,
                config,
                firstTurn.s - 30.0,
                firstTurn.s + 1.0,
                spokenFirstTurn.nextState,
            ),
            SensorFrame(6_000L, currentPoint.lat, currentPoint.lon, 5f, 1f, null),
            config,
        )

        assertEquals(1, rematched.nextState.systemEvents.count { it.kind == "route.rematched" })
        assertTrue(0 !in rematched.nextState.silentlyPassedTurnIndices)
        assertNull(rematched.guidance)
        assertEquals("merged-same-direction", rematched.nextState.discardedEvents.last().reason)
    }

    @Test
    fun mergedSameDirectionTurnChainRemainsMerged() {
        val config = adjacentTurnsConfig()
        val route = threeSameDirectionTurnsRoute(config)
        assertEquals(3, route.turns.size)
        assertTrue(kotlin.math.abs((route.turns[1].s - route.turns[0].s) - 10.0) < 2.0)
        assertTrue(kotlin.math.abs((route.turns[2].s - route.turns[1].s) - 10.0) < 2.0)

        var result = guide(GuideState.initial(route), frameAt(route, 0, 0L), config)
        result = guide(result.nextState, frameAt(route, 1, 1_000L), config)
        assertIs<Guidance.TurnAhead>(result.guidance)
        result = guide(result.nextState, frameAt(route, 2, 2_000L), config)
        assertIs<Guidance.TurnNow>(result.guidance)
        result = guide(result.nextState, frameAt(route, 3, 3_000L), config)
        assertNull(result.guidance)
        assertEquals("merged-same-direction", result.nextState.discardedEvents.last().reason)
        result = guide(result.nextState, frameAt(route, 4, 4_000L), config)
        assertNull(result.guidance)
        val mergedIndices = result.nextState.discardedEvents
            .filter { it.event == "TURN_NOW" && it.reason == "merged-same-direction" }
            .map { it.threshold }
        assertEquals(listOf("1", "2"), mergedIndices)
    }

    @Test
    fun mergeKeepsTheSixtyMeterBoundaryAndOppositeDirectionTurn() {
        val config = adjacentTurnsConfig()
        val belowBoundary = sameDirectionTurnsRoute(59.9, config)
        val belowGap = belowBoundary.turns[1].s - belowBoundary.turns[0].s
        assertTrue(belowGap < config.turnMergeGapMeters, "below-gap=$belowGap")
        assertNull(sameDirectionSecondTurnNow(belowBoundary, config).guidance)

        val atBoundary = sameDirectionTurnsRoute(60.0, config)
        val boundaryGap = atBoundary.turns[1].s - atBoundary.turns[0].s
        assertTrue(boundaryGap >= config.turnMergeGapMeters, "boundary-gap=$boundaryGap")
        assertIs<Guidance.TurnNow>(sameDirectionSecondTurnNow(atBoundary, config).guidance)

        val opposite = oppositeDirectionTurnsRoute(config)
        assertEquals(Side.RIGHT, opposite.turns[0].side)
        assertEquals(Side.LEFT, opposite.turns[1].side)
        assertTrue(opposite.turns[1].s - opposite.turns[0].s < config.turnMergeGapMeters)
        var result = guide(GuideState.initial(opposite), frameAt(opposite, 0, 0L), config)
        result = guide(result.nextState, frameAt(opposite, 1, 1_000L), config)
        result = guide(result.nextState, frameAt(opposite, 2, 2_000L), config)
        assertIs<Guidance.TurnNow>(guide(result.nextState, frameAt(opposite, 3, 3_000L), config).guidance)
    }

    @Test
    fun changedRouteClearsSilentTurnIndices() {
        val config = adjacentTurnsConfig().copy(directionSwitchDistanceMeters = 30.0)
        val route = sameDirectionTurnsRoute(10.0, config)
        val currentProgress = route.totalLengthMeters - 45.0
        val currentPoint = pointAtProgress(route, currentProgress)
        val changed = guide(
            reverseRematchSeed(route, config),
            SensorFrame(6_000L, currentPoint.lat, currentPoint.lon, 5f, 1f, null),
            config,
        )

        assertEquals(1, changed.nextState.systemEvents.count { it.kind == "route.rematched" })
        assertEquals(1, changed.nextState.systemEvents.count { it.kind == "direction.switched" })
        assertTrue(changed.nextState.routeReversed)
        assertTrue(changed.nextState.silentlyPassedTurnIndices.isEmpty())
    }
    @Test
    fun adjacentTurnsWithinMergeGapSuppressTheSecondAheadButNotTheSecondNow() {
        val config = adjacentTurnsConfig()
        val route = adjacentTurnsRoute(27.0, config)
        val onShortLeg = afterFirstTurn(route, config)
        assertNull(onShortLeg.guidance, "the second turn's ahead cue is merged into the first")
        val atSecondTurn = guide(onShortLeg.nextState, frameAt(route, 4, 4_000L), config)
        assertIs<Guidance.TurnNow>(atSecondTurn.guidance)
        assertEquals(1, (atSecondTurn.guidance as Guidance.TurnNow).turnIndex)
        assertEquals("1", atSecondTurn.reason.details["turnIndex"])
    }

    @Test
    fun turnsBeyondMergeGapBothAnnounceAhead() {
        val config = adjacentTurnsConfig()
        val route = adjacentTurnsRoute(70.0, config)
        val secondTurn = afterFirstTurn(route, config, expectedGapMeters = 70.0)
        assertIs<Guidance.TurnAhead>(secondTurn.guidance)
        assertEquals(1, (secondTurn.guidance as Guidance.TurnAhead).turnIndex)
        assertEquals("1", secondTurn.reason.details["turnIndex"])
    }

    @Test
    fun defaultMergeGapIs60MetersAndSuppresses47ButAllows70() {
        assertEquals(60.0, GuideConfig().turnMergeGapMeters)

        val config = adjacentTurnsConfig()
        val shortGapRoute = adjacentTurnsRoute(47.0, config)
        assertNull(
            afterFirstTurn(shortGapRoute, config, expectedGapMeters = 47.0).guidance,
            "the second ahead cue is merged at the observed 47 m gap",
        )

        val longGapRoute = adjacentTurnsRoute(70.0, config)
        val secondTurn = afterFirstTurn(longGapRoute, config, expectedGapMeters = 70.0)
        assertIs<Guidance.TurnAhead>(secondTurn.guidance)
        assertEquals(1, (secondTurn.guidance as Guidance.TurnAhead).turnIndex)
        assertEquals("1", secondTurn.reason.details["turnIndex"])
    }

    @Test
    fun mergeGapConfigChangesSuppression() {
        val defaultConfig = adjacentTurnsConfig()
        val defaultRoute = adjacentTurnsRoute(27.0, defaultConfig)
        assertNull(afterFirstTurn(defaultRoute, defaultConfig).guidance)

        val smallerGapConfig = adjacentTurnsConfig(20.0)
        val smallerGapRoute = adjacentTurnsRoute(27.0, smallerGapConfig)
        val secondTurn = afterFirstTurn(smallerGapRoute, smallerGapConfig)
        assertIs<Guidance.TurnAhead>(secondTurn.guidance)
        assertEquals("1", secondTurn.reason.details["turnIndex"])

        val sameDirectionDefault = adjacentTurnsConfig()
        val sameDirectionDefaultRoute = sameDirectionTurnsRoute(10.0, sameDirectionDefault)
        assertTrue(kotlin.math.abs((sameDirectionDefaultRoute.turns[1].s - sameDirectionDefaultRoute.turns[0].s) - 10.0) < 2.0)
        assertNull(sameDirectionSecondTurnNow(sameDirectionDefaultRoute, sameDirectionDefault).guidance)

        val sameDirectionNarrowGap = adjacentTurnsConfig(5.0)
        val sameDirectionNarrowGapRoute = sameDirectionTurnsRoute(10.0, sameDirectionNarrowGap)
        val sameDirectionNow = sameDirectionSecondTurnNow(sameDirectionNarrowGapRoute, sameDirectionNarrowGap)
        assertIs<Guidance.TurnNow>(sameDirectionNow.guidance)
        assertEquals(1, (sameDirectionNow.guidance as Guidance.TurnNow).turnIndex)
    }

    @Test
    fun sameDirectionTurnNowIsMergedConsumedAndRecorded() {
        val config = adjacentTurnsConfig()
        val route = sameDirectionTurnsRoute(10.0, config)
        assertTrue(kotlin.math.abs((route.turns[1].s - route.turns[0].s) - 10.0) < 2.0)

        val merged = sameDirectionSecondTurnNow(route, config)

        assertNull(merged.guidance, "the second same-direction turn-now cue is merged")
        assertTrue(1 in merged.nextState.completedTurnAheadIndices)
        assertTrue(1 in merged.nextState.completedTurnNowIndices)
        val discarded = merged.nextState.discardedEvents.last()
        assertEquals("TURN_NOW", discarded.event)
        assertEquals("1", discarded.threshold)
        assertEquals("merged-same-direction", discarded.reason)
        assertTrue(discarded.progressMeters.isFinite())

        val repeated = guide(merged.nextState, frameAt(route, 3, 4_000L), config)
        assertNull(repeated.guidance, "the merged turn-now target is consumed")
    }

    @Test
    fun sameDirectionTurnNowOutsideMergeGapStillAnnounces() {
        val config = adjacentTurnsConfig()
        val route = sameDirectionTurnsRoute(70.0, config)
        assertTrue(route.turns[1].s - route.turns[0].s >= config.turnMergeGapMeters)

        val secondNow = sameDirectionSecondTurnNow(route, config)

        assertIs<Guidance.TurnNow>(secondNow.guidance)
        assertEquals(1, (secondNow.guidance as Guidance.TurnNow).turnIndex)
    }

    @Test
    fun knownStraightBranchLimitationHasNoTurn() {
        val straight = RouteModel.fromGpx(
            """<gpx><trk><trkseg><trkpt lat="10.0" lon="20.0"/><trkpt lat="10.001" lon="20.0"/><trkpt lat="10.002" lon="20.0"/></trkseg></trk></gpx>"""
        )
        assertTrue(straight.turns.isEmpty(), "known limitation: a straight GPX has no geometric turn to announce")
    }
}
