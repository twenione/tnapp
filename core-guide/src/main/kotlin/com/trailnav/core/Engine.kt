package com.trailnav.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val SUNSET_LATE_START_WINDOW_MINUTES = 30.0
private const val WAITING_DISTANCE_EPSILON_METERS = 1e-9
private const val RETURN_TRAJECTORY_SAMPLE_METERS = 5.0
private const val RETURN_TRAJECTORY_MAX_METERS = 2_000.0
private const val RETURN_TRAJECTORY_MAX_MILLIS = 60L * 60L * 1_000L

/** Pure Phase 1 guidance engine. It reads no clock, random source, or I/O. */
object Engine {
    fun guide(state: GuideState, frame: SensorFrame, config: GuideConfig = GuideConfig()): GuideResult =
        guideFrame(state, frame, config)

    fun returnGuidance(state: GuideState, config: GuideConfig = GuideConfig()): GuideResult? =
        calculateReturnGuidance(state, config)

    fun finish(state: GuideState): GuideState = finishGuideSession(state)
}

/** Kotlin-friendly top-level entry point matching the roadmap interface. */
fun guide(state: GuideState, frame: SensorFrame, config: GuideConfig = GuideConfig()): GuideResult =
    Engine.guide(state, frame, config)

internal fun interpolateElevation(route: RouteModel, projectedMeters: Double): Double? {
    return interpolateLinearProfile(route.cumulativeMeters, route.smoothedElevationMeters, projectedMeters)
}

private fun guideFrame(state: GuideState, frame: SensorFrame, config: GuideConfig): GuideResult {
    var initializedState = if (state.sessionStartTimestamp == null) {
        state.copy(sessionStartTimestamp = frame.timestamp)
    } else {
        state
    }
    if (initializedState.arrived) {
        return GuideResult(null, initializedState, Reason("arrived.already-complete"))
    }
    if (frame.accuracy.toDouble() > config.accuracyRejectMeters) {
        if (initializedState.waitingForRoute) {
            return GuideResult(
                null,
                initializedState,
                Reason("waiting.accuracy-filter", thresholds = mapOf("accuracyRejectMeters" to config.accuracyRejectMeters)),
            )
        }
        val sunset = evaluateSunsetStandalone(initializedState, frame, config, higherPriority = false)
        if (sunset.guidance != null) {
            return GuideResult(sunset.guidance, sunset.state, sunset.reason.copy(rule = "input.accuracy-filter"))
        }
        return GuideResult(
            null,
            sunset.state,
            Reason(
                rule = "input.accuracy-filter",
                thresholds = mapOf("accuracyRejectMeters" to config.accuracyRejectMeters),
                details = mapOf("accuracy" to frame.accuracy.toString())
            )
        )
    }
    if (
        initializedState.startupEnabled && !initializedState.startupResolved && config.roundTripEnabled &&
        !initializedState.roundTripLoopIgnored
    ) {
        val gapMeters = routeEndpointGapMeters(initializedState.route)
        if (isClosedRoute(initializedState.route, config)) {
            initializedState = initializedState.copy(
                roundTripLoopIgnored = true,
                systemEvents = initializedState.systemEvents + EngineSystemEvent(
                    "route.round_trip.ignored",
                    mapOf("reason" to "loop", "gap_m" to gapMeters.toString()),
                ),
            )
        }
    }
    var startupPending = initializedState.startupEnabled && !initializedState.startupResolved
    val walkedBeforeFrame = initializedState.trajectoryWalkedMeters
    val elapsedSincePreviousFrame = initializedState.lastTimestamp?.let {
        (frame.timestamp - it).coerceAtLeast(0L) / 1_000.0
    }
    val sustainedOffRoute = initializedState.offRoute && initializedState.offRouteSince?.let {
        elapsedSeconds(frame.timestamp, it) >= config.taggingOffRouteDwellSeconds
    } == true
    val gapDistanceMeters = initializedState.lastTrajectoryPoint?.let { previousPoint ->
        RouteMath.distance(
            initializedState.route.toEnu(previousPoint),
            initializedState.route.toEnu(GeoPoint(frame.lat, frame.lon)),
        )
    }
    val gapRematch = elapsedSincePreviousFrame != null &&
        elapsedSincePreviousFrame >= config.positionGapRematchSeconds &&
        gapDistanceMeters != null &&
        gapDistanceMeters > config.gapMaxWalkSpeedMps * elapsedSincePreviousFrame
    val rematchReason = initializedState.rematchPendingReason ?: when {
        gapRematch -> "location-gap"
        sustainedOffRoute -> "off-route-dwell"
        else -> null
    }
    if (rematchReason != null && !initializedState.rematchPending) {
        initializedState = initializedState.copy(rematchPending = true, rematchPendingReason = rematchReason)
    }
    var match = RouteMatcher.nearest(
        initializedState.route,
        frame,
        if (startupPending) null else initializedState.lastMatch?.projectedMeters,
        config,
    )
    if (initializedState.waitingForRoute) {
        if (match == null) {
            return GuideResult(null, initializedState, Reason("waiting.match-unavailable"))
        }
        if (match.distanceMeters < config.waitingExitMeters - WAITING_DISTANCE_EPSILON_METERS) {
            val waitingStartedAt = initializedState.waitingStartedAtMillis ?: frame.timestamp
            initializedState = initializedState.copy(
                waitingForRoute = false,
                waitingStartedAtMillis = null,
                sessionStartTimestamp = frame.timestamp,
                lastTimestamp = frame.timestamp,
                systemEvents = initializedState.systemEvents + EngineSystemEvent(
                    "waiting.exit",
                    mapOf(
                        "distance_m" to match.distanceMeters.toString(),
                        "waited_seconds" to ((frame.timestamp - waitingStartedAt).coerceAtLeast(0L) / 1_000.0).toString(),
                    ),
                ),
            )
        } else {
            return GuideResult(
                null,
                initializedState.copy(lastTimestamp = frame.timestamp),
                Reason(
                    "waiting.for-route",
                    thresholds = mapOf("waitingExitMeters" to config.waitingExitMeters),
                    details = mapOf("distanceMeters" to match.distanceMeters.toString()),
                ),
            )
        }
    } else if (!initializedState.waitingDecisionEvaluated && match != null) {
        initializedState = initializedState.copy(waitingDecisionEvaluated = true)
        if (match.distanceMeters >= config.waitingEnterMeters - WAITING_DISTANCE_EPSILON_METERS) {
            initializedState = initializedState.copy(
                waitingForRoute = true,
                waitingStartedAtMillis = frame.timestamp,
                lastTimestamp = frame.timestamp,
                systemEvents = initializedState.systemEvents + EngineSystemEvent(
                    "waiting.enter",
                    mapOf("distance_m" to match.distanceMeters.toString()),
                ),
            )
            return GuideResult(
                Guidance.WaitingStart(match.distanceMeters),
                initializedState,
                Reason(
                    "waiting.enter",
                    thresholds = mapOf("waitingEnterMeters" to config.waitingEnterMeters),
                    details = mapOf("distanceMeters" to match.distanceMeters.toString()),
                ),
            )
        }
    }
    if (match == null) {
        if (roundTripStartEligible(initializedState, config)) {
            return GuideResult(
                Guidance.RoundTripStart,
                initializedState.copy(roundTripStartAnnounced = true, lastTimestamp = frame.timestamp),
                Reason("route.round-trip.start"),
            )
        }
        val sunset = evaluateSunsetStandalone(initializedState, frame, config, higherPriority = false)
        val sunriseState = evaluateSunriseStandalone(sunset.state, frame, config)
        if (sunset.guidance != null) {
            return GuideResult(sunset.guidance, sunriseState, sunset.reason.copy(rule = "matching.no-route-segment"))
        }
        return GuideResult(null, sunriseState, Reason("matching.no-route-segment"))
    }

    var startupResolvedThisFrame = false
    if (startupPending || initializedState.startupResolved) {
        initializedState = updateStartTrajectory(initializedState, match, frame, config)
    }
    if (startupPending) {
        val trajectoryMatch = StartTrajectoryMatcher.match(
            initializedState.route,
            initializedState.trajectorySamples,
            config,
        )
        if (trajectoryMatch != null) {
            val originalRoute = initializedState.route
            val reverse = trajectoryMatch.direction == ProgressDirection.REVERSE
            val orientedOneWayRoute = if (reverse) originalRoute.reversed(config) else originalRoute
            val expectedProgress = if (reverse) {
                (orientedOneWayRoute.totalLengthMeters - trajectoryMatch.currentProgressMeters).coerceIn(0.0, orientedOneWayRoute.totalLengthMeters)
            } else {
                trajectoryMatch.currentProgressMeters.coerceIn(0.0, orientedOneWayRoute.totalLengthMeters)
            }
            val loopGapMeters = routeEndpointGapMeters(orientedOneWayRoute)
            val buildRoundTrip = config.roundTripEnabled && !initializedState.roundTripLoopIgnored &&
                loopGapMeters != null && !isClosedRoute(orientedOneWayRoute, config)
            val orientedRoute = if (buildRoundTrip) orientedOneWayRoute.roundTrip(config) else orientedOneWayRoute
            val oneWayMatch = RouteMatcher.nearest(orientedOneWayRoute, frame, expectedProgress, config) ?: match
            val orientedMatch = RouteMatcher.nearest(orientedRoute, frame, expectedProgress, config) ?: oneWayMatch
            val orientedMatchForward = orientedMatch.copy(direction = ProgressDirection.FORWARD)
            val previousBaseline = initializedState.arrivalBaselineRemainingMeters
            val newBaseline = (orientedRoute.totalLengthMeters - orientedMatchForward.projectedMeters).coerceAtLeast(0.0)
            val decisionElapsed = initializedState.trajectoryStartTimestampMillis?.let {
                (frame.timestamp - it).coerceAtLeast(0L) / 1_000.0
            } ?: 0.0
            val routeOrientation = EngineSystemEvent(
                kind = "route.orientation",
                fields = mapOf(
                    "reversed" to reverse.toString(),
                    "reason" to "trajectory-match",
                    "observed_net_displacement_m" to abs(trajectoryMatch.netDisplacementMeters).toString(),
                    "observation_elapsed_seconds" to decisionElapsed.toString(),
                ),
            )
            val directionDecided = EngineSystemEvent(
                kind = "direction.decided",
                fields = mapOf(
                    "frames_before_decision" to initializedState.trajectoryFrameCount.toString(),
                    "seconds_before_decision" to decisionElapsed.toString(),
                    "walked_meters" to initializedState.trajectoryWalkedMeters.toString(),
                    "trajectory_meters_config" to config.startTrajectoryMeters.toString(),
                ),
            )
            val baselineReset = EngineSystemEvent(
                kind = "arrival.baseline-reset",
                fields = mapOf(
                    "previous_baseline_remaining_m" to (previousBaseline?.toString() ?: "none"),
                    "new_baseline_remaining_m" to newBaseline.toString(),
                    "reason" to if (buildRoundTrip) "round-trip-build" else "trajectory-first-match",
                ),
            )
            val roundTripEvent = if (buildRoundTrip) EngineSystemEvent(
                kind = "route.round_trip",
                fields = mapOf(
                    "turnaround_m" to orientedRoute.roundTripTurnaroundMeters.toString(),
                    "total_m" to orientedRoute.totalLengthMeters.toString(),
                    "source_point_count" to orientedOneWayRoute.sourceTrackPoints.size.toString(),
                ),
            ) else null
            val outboundRemaining = orientedRoute.roundTripTurnaroundMeters?.let {
                (it - orientedMatchForward.projectedMeters).coerceAtLeast(0.0)
            }
            val skippedOutboundRemaining = if (buildRoundTrip && outboundRemaining != null) {
                config.remainingAnnounceMeters.filter { it > outboundRemaining }
            } else emptyList()
            val startupDiscardedRemaining = skippedOutboundRemaining.map { threshold ->
                DiscardedEvent("E3", threshold.toBigDecimal().stripTrailingZeros().toPlainString(), "jump", orientedMatchForward.projectedMeters)
            }
            val startupPassedWaypoints = if (buildRoundTrip) {
                orientedRoute.waypoints.indices.filter { orientedRoute.waypoints[it].s < orientedMatchForward.projectedMeters }
            } else emptyList()
            val startupDiscardedWaypoints = startupPassedWaypoints.map { index ->
                val waypoint = orientedRoute.waypoints[index]
                DiscardedWaypoint(index, waypoint.s, waypoint.s - orientedMatchForward.projectedMeters, "start")
            }
            val originalStart = if (reverse) {
                (originalRoute.totalLengthMeters - trajectoryMatch.startProgressMeters).coerceAtLeast(0.0)
            } else {
                trajectoryMatch.startProgressMeters
            }
            initializedState = initializedState.copy(
                route = orientedRoute,
                startupResolved = true,
                direction = ProgressDirection.FORWARD,
                lastMatch = null,
                firstMatchProgressMeters = originalStart,
                routeReversed = reverse,
                consumedWaypointIndices = if (buildRoundTrip) startupPassedWaypoints.toSet() else if (reverse) emptySet() else initializedState.consumedWaypointIndices,
                discardedWaypoints = initializedState.discardedWaypoints + startupDiscardedWaypoints,
                discardedEvents = initializedState.discardedEvents + startupDiscardedRemaining,
                consumedRemainingThresholds = if (buildRoundTrip) skippedOutboundRemaining.toSet() else initializedState.consumedRemainingThresholds,
                pendingRemainingThresholds = if (buildRoundTrip) emptySet() else initializedState.pendingRemainingThresholds,
                pendingRemainingDelayReason = if (buildRoundTrip) null else initializedState.pendingRemainingDelayReason,
                directionDecidedAtMillis = frame.timestamp,
                decidedDirection = trajectoryMatch.direction,
                arrivalBaselineRemainingMeters = newBaseline,
                advanceHighWaterMeters = orientedMatchForward.projectedMeters,
                advanceCreditedMeters = 0.0,
                roundTripOnReturnLeg = false,
                systemEvents = initializedState.systemEvents + listOfNotNull(routeOrientation, directionDecided, baselineReset, roundTripEvent),
            )
            match = orientedMatchForward
            startupPending = false
            startupResolvedThisFrame = true
        }
    }

    var rematchedThisFrame = false
    var turnaroundGuidance: Guidance? = null
    var pendingReverseDirection = false
    if (!startupPending && !startupResolvedThisFrame) {
        val recentSamples = initializedState.trajectorySamples
        val fit = StartTrajectoryMatcher.match(initializedState.route, recentSamples, config)
            ?.takeIf { it.rootMeanSquareErrorMeters <= config.offRouteExitDistMeters }
        val walkedThisFrame = (initializedState.trajectoryWalkedMeters - walkedBeforeFrame).coerceAtLeast(0.0)
        val reverseDistance = when (fit?.direction) {
            ProgressDirection.REVERSE -> if (initializedState.reverseWalkedMeters > 0.0) {
                initializedState.reverseWalkedMeters + walkedThisFrame
            } else {
                (recentSamples.lastOrNull()?.walkedMeters ?: 0.0) -
                    (recentSamples.firstOrNull()?.walkedMeters ?: 0.0)
            }
            ProgressDirection.FORWARD -> 0.0
            else -> 0.0
        }.coerceAtLeast(0.0)
        initializedState = initializedState.copy(reverseWalkedMeters = reverseDistance)

        val branchFit = fit != null && (
            abs(fit.currentProgressMeters - match.projectedMeters) > config.searchWindowMeters ||
                match.distanceMeters >= config.offRouteEnterDistMeters
            )
        val turnaroundReady = fit?.direction == ProgressDirection.REVERSE &&
            reverseDistance >= config.directionSwitchDistanceMeters
        val shouldSwitch = fit?.direction == ProgressDirection.REVERSE && (branchFit || turnaroundReady)
        val shouldRematch = rematchReason != null || branchFit || turnaroundReady

        if (fit?.direction == ProgressDirection.REVERSE && !shouldSwitch) {
            pendingReverseDirection = true
        } else if (fit != null && shouldRematch) {
            val previousRoute = initializedState.route
            val previousProgress = initializedState.lastMatch?.projectedMeters ?: match.projectedMeters
            val switching = fit.direction == ProgressDirection.REVERSE
            val roundTripRoute = previousRoute.roundTripTurnaroundMeters != null
            val condition = if (branchFit) "branch" else "turnaround"
            val directionSwitch = switching && !roundTripRoute
            val newRoute = if (directionSwitch) previousRoute.reversed(config) else previousRoute
            val newProgress = if (switching) {
                (previousRoute.totalLengthMeters - fit.currentProgressMeters)
                    .coerceIn(0.0, newRoute.totalLengthMeters)
            } else {
                fit.currentProgressMeters.coerceIn(0.0, newRoute.totalLengthMeters)
            }
            val rematch = projectNearProgress(newRoute, frame, newProgress, config.startTrajectoryMeters)
            if (rematch != null && rematch.distanceMeters < config.offRouteEnterDistMeters) {
                val oldRemaining = initializedState.arrivalBaselineRemainingMeters
                val newBaseline = (newRoute.totalLengthMeters - rematch.projectedMeters).coerceAtLeast(0.0)
                val resetReason = if (directionSwitch) "direction-switch" else "trajectory-rematch"
                val baselineEvent = EngineSystemEvent(
                    kind = "arrival.baseline-reset",
                    fields = mapOf(
                        "previous_baseline_remaining_m" to (oldRemaining?.toString() ?: "none"),
                        "new_baseline_remaining_m" to newBaseline.toString(),
                        "reason" to resetReason,
                    ),
                )
                val rematchEvent = EngineSystemEvent(
                    kind = "route.rematched",
                    fields = mapOf(
                        "reason" to (rematchReason ?: if (branchFit) "branch-fit" else "reverse-distance"),
                        "previous_progress_m" to previousProgress.toString(),
                        "new_progress_m" to rematch.projectedMeters.toString(),
                        "fit_direction" to fit.direction.name,
                        "fit_rmse_m" to fit.rootMeanSquareErrorMeters.toString(),
                    ),
                )
                val directionEvent = if (directionSwitch) {
                    EngineSystemEvent(
                        kind = "direction.switched",
                        fields = mapOf(
                            "previous_direction" to ProgressDirection.FORWARD.name,
                            "previous_progress_m" to previousProgress.toString(),
                            "new_direction" to ProgressDirection.REVERSE.name,
                            "new_progress_m" to rematch.projectedMeters.toString(),
                            "condition" to condition,
                        ),
                    )
                } else null
                val resetEvents = recordRematchJumps(
                    state = initializedState,
                    previousRoute = previousRoute,
                    previousProgress = previousProgress,
                    newRoute = newRoute,
                    newProgress = rematch.projectedMeters,
                    config = config,
                )
                val nextReturnLeg = if (roundTripRoute) {
                    roundTripReturnLegAtProgress(newRoute, rematch.projectedMeters, initializedState.roundTripOnReturnLeg, config)
                } else false
                val turnaroundIndex = if (roundTripRoute) newRoute.turns.indexOfFirst { it.isTurnaround } else -1
                val completedAhead = if (turnaroundIndex >= 0 && initializedState.roundTripOnReturnLeg && !nextReturnLeg) {
                    resetEvents.completedTurnAheadIndices - turnaroundIndex
                } else resetEvents.completedTurnAheadIndices
                val completedNow = if (turnaroundIndex >= 0 && initializedState.roundTripOnReturnLeg && !nextReturnLeg) {
                    resetEvents.completedTurnNowIndices - turnaroundIndex
                } else resetEvents.completedTurnNowIndices
                val returnCleared = returnClearedEvent(initializedState, "rematch", rematch.distanceMeters)
                initializedState = resetEvents.copy(
                    route = newRoute,
                    routeReversed = if (directionSwitch) !initializedState.routeReversed else initializedState.routeReversed,
                    decidedDirection = if (directionSwitch) {
                        if (initializedState.decidedDirection == ProgressDirection.REVERSE) {
                            ProgressDirection.FORWARD
                        } else {
                            ProgressDirection.REVERSE
                        }
                    } else initializedState.decidedDirection,
                    directionDecidedAtMillis = if (directionSwitch) frame.timestamp else initializedState.directionDecidedAtMillis,
                    lastMatch = rematch.copy(direction = ProgressDirection.FORWARD),
                    firstMatchProgressMeters = rematch.projectedMeters,
                    arrivalBaselineRemainingMeters = newBaseline,
                    advanceHighWaterMeters = rematch.projectedMeters,
                    advanceCreditedMeters = 0.0,
                    offRoute = false,
                    offRouteSince = null,
                    candidateOffRouteSince = null,
                    candidateOffRouteRecoverySince = null,
                    exitCandidateSince = null,
                    returnButtonActive = false,
                    returnAvailableEmitted = false,
                    returnHintPending = false,
                    returnHintConsumed = false,
                    returnAnchor = null,
                    returnTrajectory = emptyList(),
                    returnTrajectoryTruncated = false,
                    returnTrajectoryUnavailableReason = null,
                    returnCurrentLocation = GeoPoint(frame.lat, frame.lon),
                    rematchPending = false,
                    rematchPendingReason = null,
                    reverseWalkedMeters = 0.0,
                    roundTripOnReturnLeg = nextReturnLeg,
                    completedTurnAheadIndices = completedAhead,
                    completedTurnNowIndices = completedNow,
                    systemEvents = initializedState.systemEvents + listOfNotNull(rematchEvent, directionEvent, baselineEvent, returnCleared),
                )
                match = rematch
                rematchedThisFrame = true
                if (directionSwitch && !branchFit) {
                    turnaroundGuidance = Guidance.Status(
                        "되돌아가는 방향으로 안내합니다",
                        rematch.distanceMeters,
                        ProgressDirection.FORWARD.name.lowercase(),
                    )
                }
            }
        }
        if (fit == null || fit.direction == ProgressDirection.FORWARD) {
            if (rematchReason != null && !rematchedThisFrame) {
                initializedState = initializedState.copy(rematchPending = true, rematchPendingReason = rematchReason)
            }
        }
    }

    val directedMatch = when {
        startupPending -> match.copy(direction = ProgressDirection.UNKNOWN)
        startupResolvedThisFrame -> match.copy(direction = ProgressDirection.FORWARD)
        else -> match.copy(
            direction = when {
                pendingReverseDirection -> ProgressDirection.UNKNOWN
                initializedState.lastMatch == null -> ProgressDirection.UNKNOWN
                initializedState.direction == ProgressDirection.STATIONARY &&
                    frame.speed?.toDouble()?.let { it < config.stationarySpeedMps } == true -> ProgressDirection.STATIONARY
                initializedState.direction == ProgressDirection.REVERSE -> ProgressDirection.REVERSE
                else -> ProgressDirection.FORWARD
            },
        )
    }
    val stationary = frame.speed != null && frame.speed.toDouble() < config.stationarySpeedMps
    val direction = when {
        stationary -> ProgressDirection.STATIONARY
        startupPending || pendingReverseDirection -> ProgressDirection.UNKNOWN
        else -> directedMatch.direction
    }
    var next = initializedState.copy(
        lastMatch = directedMatch.copy(direction = direction),
        firstMatchProgressMeters = initializedState.firstMatchProgressMeters ?: directedMatch.projectedMeters,
        lastTimestamp = frame.timestamp,
        direction = direction,
        stationary = stationary,
        returnCurrentLocation = GeoPoint(frame.lat, frame.lon),
    )

    val turnaroundMeters = next.route.roundTripTurnaroundMeters
    val previousProgressForTurnaround = initializedState.lastMatch?.projectedMeters
    val walkedAcrossTurnaround = turnaroundMeters != null && !next.roundTripOnReturnLeg &&
        !rematchedThisFrame && direction == ProgressDirection.FORWARD &&
        previousProgressForTurnaround != null && previousProgressForTurnaround < turnaroundMeters &&
        directedMatch.projectedMeters >= turnaroundMeters
    if (walkedAcrossTurnaround) {
        val previousBaseline = next.arrivalBaselineRemainingMeters
        val newBaseline = (next.route.totalLengthMeters - directedMatch.projectedMeters).coerceAtLeast(0.0)
        next = resetRoundTripRemainingEvents(next, directedMatch.projectedMeters, config).copy(
            roundTripOnReturnLeg = true,
            arrivalBaselineRemainingMeters = newBaseline,
            advanceHighWaterMeters = directedMatch.projectedMeters,
            advanceCreditedMeters = 0.0,
            systemEvents = next.systemEvents + EngineSystemEvent(
                "arrival.baseline-reset",
                mapOf(
                    "previous_baseline_remaining_m" to (previousBaseline?.toString() ?: "none"),
                    "new_baseline_remaining_m" to newBaseline.toString(),
                    "reason" to "round-trip-turnaround",
                ),
            ),
        )
    }

    if (
        !startupPending && !rematchedThisFrame &&
        (direction in setOf(ProgressDirection.FORWARD, ProgressDirection.STATIONARY) || next.arrivalBaselineRemainingMeters == null)
    ) {
        val creditedBefore = next.advanceCreditedMeters
        next = updateArrivalAdvance(
            state = next,
            match = directedMatch,
            previousMatch = if (startupResolvedThisFrame) null else initializedState.lastMatch,
            previousTimestamp = if (startupResolvedThisFrame) null else initializedState.lastTimestamp,
            timestamp = frame.timestamp,
            config = config,
        )
        next = next.copy(
            milestoneWalkedMeters = next.milestoneWalkedMeters + (next.advanceCreditedMeters - creditedBefore),
        )
    }
    if (roundTripStartEligible(initializedState, config) && !next.roundTripStartAnnounced) {
        return GuideResult(
            Guidance.RoundTripStart,
            next.copy(roundTripStartAnnounced = true),
            Reason("route.round-trip.start"),
        )
    }
    val arrivalCandidate = isArrivalCandidate(next.route, directedMatch, frame.timestamp, next.sessionStartTimestamp, config)
    val requiredArrivalAdvance = requiredArrivalAdvance(next.route, next.arrivalBaselineRemainingMeters, config)
    val arrivalHasAdvance = next.arrivalBaselineRemainingMeters != null &&
        next.advanceCreditedMeters >= requiredArrivalAdvance
    val arrivalBlockReason = when {
        startupPending -> "direction-unknown"
        !arrivalHasAdvance -> "insufficient-advance"
        else -> null
    }
    if (
        arrivalCandidate && arrivalBlockReason != null &&
        next.arrivalBlockedRecords.none { it.reason == arrivalBlockReason }
    ) {
        next = next.copy(
            arrivalBlockedRecords = next.arrivalBlockedRecords + ArrivalBlockedRecord(
                creditedMeters = next.advanceCreditedMeters,
                requiredMeters = requiredArrivalAdvance,
                baselineRemainingMeters = next.arrivalBaselineRemainingMeters,
                projectedMeters = directedMatch.projectedMeters,
                reason = arrivalBlockReason,
            ),
        )
    }

    if (arrivalCandidate && !startupPending && arrivalHasAdvance) {
        val returnCleared = returnClearedEvent(next, "arrived", directedMatch.distanceMeters)
        next = next.copy(
            arrived = true,
            offRoute = false,
            candidateOffRouteSince = null,
            candidateOffRouteRecoverySince = null,
            exitCandidateSince = null,
            returnButtonActive = false,
            returnAvailableEmitted = false,
            returnHintPending = false,
            returnHintConsumed = false,
            returnAnchor = null,
            returnTrajectory = emptyList(),
            returnTrajectoryTruncated = false,
            returnTrajectoryUnavailableReason = null,
            systemEvents = next.systemEvents + listOfNotNull(returnCleared),
        )
        return GuideResult(
            if (next.route.roundTripTurnaroundMeters != null) Guidance.ArrivedAtStart else Guidance.Arrived,
            next,
            Reason(
                rule = "arrival.radius-and-progress",
                thresholds = mapOf(
                    "arriveRadiusMeters" to config.arriveRadiusMeters,
                    "arriveProgressFraction" to config.arriveProgressFraction,
                    "minimumSessionSecondsBeforeArrival" to config.minimumSessionSecondsBeforeArrival
                ),
                details = mapOf("projectedMeters" to directedMatch.projectedMeters.toString())
            )
        )
    }

    if (turnaroundGuidance != null) {
        return GuideResult(turnaroundGuidance, next, Reason("direction.switched.turnaround"))
    }

    if (!next.hasEnteredRoute) {
        if (directedMatch.distanceMeters < config.offRouteExitDistMeters) {
            next = next.copy(hasEnteredRoute = true)
            // First entry is one-way; after this point the existing off-route hysteresis applies.
        } else {
            val shouldAnnounce = next.lastAnnouncementAt == null ||
                elapsedSeconds(frame.timestamp, next.lastAnnouncementAt) >= config.reannounceIntervalSeconds
            if (shouldAnnounce) {
                val userPoint = state.route.toEnu(GeoPoint(frame.lat, frame.lon))
                val bearing = bearingDegrees(userPoint, directedMatch.projectedPoint)
                val sunset = evaluateSunsetStandalone(initializedState, next, frame, config, higherPriority = true)
                next = sunset.state.copy(
                    lastAnnouncementAt = frame.timestamp,
                    lastAnnouncementDistance = directedMatch.distanceMeters
                )
                if (sunset.guidance != null) {
                    return GuideResult(sunset.guidance, next, sunset.reason)
                }
                return GuideResult(
                    Guidance.Approach(directedMatch.distanceMeters, bearing),
                    next,
                    Reason(
                        rule = "approach.pre-entry",
                        thresholds = mapOf(
                            "entryDistMeters" to config.offRouteExitDistMeters,
                            "reannounceIntervalSeconds" to config.reannounceIntervalSeconds
                        ),
                        details = mapOf(
                            "distanceMeters" to directedMatch.distanceMeters.toString(),
                            "bearingDegrees" to bearing.toString()
                        )
                    )
                )
            }
            val sunset = evaluateSunsetStandalone(initializedState, next, frame, config, higherPriority = false)
            if (sunset.guidance != null) return sunset.toResult("approach.holding")
            return GuideResult(
                null,
                sunset.state,
                Reason("approach.holding", details = mapOf("distanceMeters" to directedMatch.distanceMeters.toString()))
            )
        }
    }
    val beforeOffRouteUpdate = next
    next = updateOffRouteState(next, directedMatch, frame.timestamp, config)
    next = updateReturnGuidanceState(
        beforeOffRouteUpdate,
        next,
        frame,
        config,
        returnTrajectoryGap = elapsedSincePreviousFrame != null && elapsedSincePreviousFrame >= config.positionGapRematchSeconds,
        rematchedThisFrame = rematchedThisFrame,
    )
    if (next.offRoute) {
        if (!next.returnHintConsumed && directedMatch.distanceMeters >= config.returnGuideTriggerMeters) {
            next = next.copy(returnHintPending = true)
        }
        // Advance and consume ordinary event thresholds while off-route, but
        // keep E7 pending for a later safety announcement.
        val dynamic = evaluateDynamicGuidance(
            initializedState,
            next,
            directedMatch,
            frame,
            config,
            suppressAnnouncements = true,
            startupPending = startupPending,
        )
        next = dynamic.state
        if (dynamic.guidance != null) {
            return GuideResult(dynamic.guidance, dynamic.state, dynamic.reason)
        }
        val shouldAnnounce = next.lastAnnouncementAt == null ||
            elapsedSeconds(frame.timestamp, next.lastAnnouncementAt) >= config.reannounceIntervalSeconds ||
            (next.lastAnnouncementDistance != null && (
                directedMatch.distanceMeters > next.lastAnnouncementDistance * 2.0 ||
                    directedMatch.distanceMeters < next.lastAnnouncementDistance * 0.5
                ))
        if (shouldAnnounce) {
            val sunset = evaluateSunsetStandalone(next, frame, config, higherPriority = true)
            val attachReturnHint = next.returnHintPending
            next = sunset.state.copy(
                lastAnnouncementAt = frame.timestamp,
                lastAnnouncementDistance = directedMatch.distanceMeters,
                returnHintPending = false,
                returnHintConsumed = next.returnHintConsumed || attachReturnHint,
            )
            val announcement = GuideResult(
                Guidance.OffRoute(directedMatch.distanceMeters, direction.name.lowercase()),
                next,
                Reason(
                    rule = if (initializedState.offRoute) "off-route.reannounce" else "off-route.enter",
                    thresholds = mapOf(
                        "enterDistMeters" to config.offRouteEnterDistMeters,
                        "enterDwellSeconds" to config.offRouteEnterDwellSeconds,
                        "exitDistMeters" to config.offRouteExitDistMeters,
                        "exitDwellSeconds" to config.offRouteExitDwellSeconds,
                        "reannounceIntervalSeconds" to config.reannounceIntervalSeconds
                    ),
                    details = mapOf("distanceMeters" to directedMatch.distanceMeters.toString())
                )
            )
            return if (attachReturnHint) {
                announcement.copy(
                    guidance = (announcement.guidance as Guidance.OffRoute).copy(returnHint = true),
                    reason = announcement.reason.copy(details = announcement.reason.details + ("returnHint" to "true")),
                )
            } else {
                announcement
            }
        }
        if (next.returnHintPending) {
            next = next.copy(returnHintPending = false, returnHintConsumed = true)
            return GuideResult(
                Guidance.ReturnHint,
                next,
                Reason(
                    "off-route.return-hint",
                    thresholds = mapOf("returnGuideTriggerMeters" to config.returnGuideTriggerMeters),
                    details = mapOf("returnHint" to "true", "distanceMeters" to directedMatch.distanceMeters.toString()),
                ),
            )
        }
        val sunset = evaluateSunsetStandalone(next, frame, config, higherPriority = false)
        if (sunset.guidance != null) return sunset.toResult("off-route.holding")
        return GuideResult(
            null,
            sunset.state,
            Reason("off-route.holding", details = mapOf("distanceMeters" to directedMatch.distanceMeters.toString()))
        )
    }

    if (startupPending) {
        val dynamic = evaluateDynamicGuidance(
            initializedState,
            next,
            directedMatch,
            frame,
            config,
            startupPending = true,
        )
        return GuideResult(
            dynamic.guidance,
            dynamic.state,
            if (dynamic.guidance == null) Reason("startup.direction-pending") else dynamic.reason,
        )
    }

    val turnEvaluation = evaluateTurnGuidance(next, directedMatch, direction, config)
    next = turnEvaluation.state
    turnEvaluation.guidance?.let { guidance ->
        next = evaluateDynamicGuidance(initializedState, next, directedMatch, frame, config, suppressAnnouncements = true, suppressionReason = "priority-${turnEvaluation.reason.rule}").state
        val sunset = evaluateSunsetStandalone(next, frame, config, higherPriority = true)
        return GuideResult(guidance, sunset.state, turnEvaluation.reason)
    }
    val dynamic = evaluateDynamicGuidance(initializedState, next, directedMatch, frame, config)
    if (dynamic.guidance != null) {
        return GuideResult(dynamic.guidance, dynamic.state, dynamic.reason)
    }
    next = dynamic.state
    return GuideResult(
        null,
        next,
        Reason(
            rule = if (stationary) "matching.stationary" else "matching.on-route",
            details = mapOf(
                "distanceMeters" to directedMatch.distanceMeters.toString(),
                "projectedMeters" to directedMatch.projectedMeters.toString()
            )
        )
    )
}

private fun updateStartTrajectory(
    state: GuideState,
    match: MatchResult,
    frame: SensorFrame,
    config: GuideConfig,
): GuideState {
    val entered = state.hasEnteredRoute || match.distanceMeters < config.offRouteExitDistMeters
    var next = state.copy(
        startupHasMatch = state.startupHasMatch || entered,
        hasEnteredRoute = entered,
    )
    val eligible = entered && (state.startupResolved || match.distanceMeters < config.offRouteExitDistMeters)
    if (!eligible) return next

    val point = GeoPoint(frame.lat, frame.lon)
    val previousPoint = next.lastTrajectoryPoint
    val previousTimestamp = next.lastTrajectoryTimestampMillis
    val previousSpeed = next.lastTrajectorySpeedMps
    val previousAccuracy = next.lastTrajectoryAccuracyMeters
    val currentSpeed = frame.speed?.toDouble()
    val elapsedSeconds = previousTimestamp?.let { (frame.timestamp - it).coerceAtLeast(0L) / 1_000.0 } ?: 0.0
    val geographicDistance = previousPoint?.let { RouteMath.distance(next.route.toEnu(it), next.route.toEnu(point)) } ?: 0.0
    val stepMeters = when {
        previousTimestamp == null || elapsedSeconds <= 0.0 -> 0.0
        previousSpeed != null && currentSpeed != null -> {
            if (previousSpeed < config.stationarySpeedMps || currentSpeed < config.stationarySpeedMps) 0.0
            else minOf((previousSpeed + currentSpeed) / 2.0, config.arrivalWalkMaxSpeedMps) * elapsedSeconds
        }
        previousSpeed == null && currentSpeed == null && previousAccuracy != null &&
            geographicDistance > max(previousAccuracy, frame.accuracy.toDouble()) ->
            minOf(geographicDistance, config.arrivalWalkMaxSpeedMps * elapsedSeconds)
        else -> 0.0
    }
    val walked = next.trajectoryWalkedMeters + stepMeters
    val isFirst = next.trajectoryStartTimestampMillis == null
    var samples = if (isFirst || stepMeters > 0.0) {
        next.trajectorySamples + StartTrajectorySample(
            point = point,
            timestampMillis = frame.timestamp,
            walkedMeters = walked,
            accuracyMeters = frame.accuracy.toDouble(),
        )
    } else {
        next.trajectorySamples
    }
    if (state.startupResolved && samples.isNotEmpty()) {
        val cutoff = walked - config.startTrajectoryMeters
        val retainedIndex = samples.indexOfLast { it.walkedMeters <= cutoff }.coerceAtLeast(0)
        samples = samples.drop(retainedIndex)
    }
    next = next.copy(
        trajectorySamples = samples,
        trajectoryWalkedMeters = walked,
        trajectoryMetersConfig = config.startTrajectoryMeters,
        trajectoryFrameCount = next.trajectoryFrameCount + 1,
        trajectoryStartTimestampMillis = next.trajectoryStartTimestampMillis ?: frame.timestamp,
        lastTrajectoryTimestampMillis = frame.timestamp,
        lastTrajectoryPoint = point,
        lastTrajectorySpeedMps = currentSpeed,
        lastTrajectoryAccuracyMeters = frame.accuracy.toDouble(),
    )
    return next
}

private fun projectAtProgress(route: RouteModel, frame: SensorFrame, progressMeters: Double): MatchResult? {
    if (route.points.size < 2) return null
    val progress = progressMeters.coerceIn(0.0, route.totalLengthMeters)
    val found = route.cumulativeMeters.binarySearch(progress)
    val segment = if (found >= 0) found.coerceAtMost(route.points.lastIndex - 1)
    else (-found - 2).coerceIn(0, route.points.lastIndex - 1)
    val point = route.toEnu(GeoPoint(frame.lat, frame.lon))
    val projection = RouteMath.segmentProjection(point, route.points[segment], route.points[segment + 1])
    val span = route.cumulativeMeters[segment + 1] - route.cumulativeMeters[segment]
    val projected = route.cumulativeMeters[segment] + span * projection.fraction
    return MatchResult(projection.distanceMeters, projected, segment, projection.point)
}

private fun projectNearProgress(
    route: RouteModel,
    frame: SensorFrame,
    progressMeters: Double,
    radiusMeters: Double,
): MatchResult? {
    if (route.points.size < 2) return null
    val lowerProgress = (progressMeters - radiusMeters).coerceIn(0.0, route.totalLengthMeters)
    val upperProgress = (progressMeters + radiusMeters).coerceIn(0.0, route.totalLengthMeters)
    val point = route.toEnu(GeoPoint(frame.lat, frame.lon))
    val nearest = (0 until route.points.lastIndex)
        .asSequence()
        .filter { segment ->
            route.cumulativeMeters[segment] <= upperProgress &&
                route.cumulativeMeters[segment + 1] >= lowerProgress
        }
        .mapNotNull { segment ->
            val projection = RouteMath.segmentProjection(point, route.points[segment], route.points[segment + 1])
            val span = route.cumulativeMeters[segment + 1] - route.cumulativeMeters[segment]
            val projected = route.cumulativeMeters[segment] + span * projection.fraction
            MatchResult(projection.distanceMeters, projected, segment, projection.point)
        }
        .minByOrNull { it.distanceMeters }
    return nearest ?: projectAtProgress(route, frame, progressMeters)
}

private fun recordRematchJumps(
    state: GuideState,
    previousRoute: RouteModel,
    previousProgress: Double,
    newRoute: RouteModel,
    newProgress: Double,
    config: GuideConfig,
): GuideState {
    val routeChanged = previousRoute !== newRoute
    val lowerProgress = if (routeChanged) 0.0 else previousProgress
    val forwardJump = newProgress > lowerProgress
    val newReturnLeg = roundTripReturnLegAtProgress(newRoute, newProgress, state.roundTripOnReturnLeg, config)
    val legChanged = !routeChanged && newRoute.roundTripTurnaroundMeters != null && newReturnLeg != state.roundTripOnReturnLeg
    val newRemaining = remainingToRoundTripLegEnd(newRoute, newProgress, newReturnLeg)
    val previousRemaining = remainingToRoundTripLegEnd(previousRoute, previousProgress, state.roundTripOnReturnLeg)
    val discardedEvents = state.discardedEvents.toMutableList()
    val discardedWaypoints = state.discardedWaypoints.toMutableList()
    val discardedSlopePeaks = state.discardedSlopePeaks.toMutableList()
    val remainingBefore = if (routeChanged || legChanged) emptySet() else state.consumedRemainingThresholds
    val waypointsBefore = if (routeChanged) emptySet() else state.consumedWaypointIndices
    val slopesBefore = if (routeChanged) emptySet() else state.consumedSlopeIndices

    val skippedRemaining = config.remainingAnnounceMeters.filter { threshold ->
        if (routeChanged || legChanged) threshold > newRemaining
        else previousRemaining > threshold && newRemaining <= threshold
    }
    skippedRemaining.forEach { threshold ->
        discardedEvents += DiscardedEvent(
            "E3", threshold.toBigDecimal().stripTrailingZeros().toPlainString(), "jump", newProgress,
        )
    }

    val crossedWaypointIndices = newRoute.waypoints.indices.filter { index ->
        val waypoint = newRoute.waypoints[index]
        waypoint.s <= newProgress && index !in waypointsBefore && (routeChanged || waypoint.s > lowerProgress)
    }
    crossedWaypointIndices.forEach { index ->
        val waypoint = newRoute.waypoints[index]
        discardedWaypoints += DiscardedWaypoint(index, waypoint.s, waypoint.s - newProgress, "jump")
    }
    val crossedSlopeIndices = newRoute.peaks.indices.filter { index ->
        val peak = newRoute.peaks[index]
        peak.s <= newProgress && index !in slopesBefore && (routeChanged || peak.s > lowerProgress)
    }
    crossedSlopeIndices.forEach { index ->
        val peak = newRoute.peaks[index]
        discardedSlopePeaks += DiscardedSlopePeak(index, peak.s, newProgress, "none", "jump")
    }
    val passedTurns = newRoute.turns.indices.filter { newRoute.turns[it].s < newProgress }
    val previouslyCompletedTurns = if (routeChanged) {
        emptySet()
    } else {
        state.completedTurnAheadIndices + state.completedTurnNowIndices
    }
    val silentlyPassedTurns = passedTurns.filter { it !in previouslyCompletedTurns }.toSet()
    val consumedRemaining = remainingBefore + skippedRemaining
    val consumedWaypoints = waypointsBefore + newRoute.waypoints.indices.filter { newRoute.waypoints[it].s <= newProgress }
    val consumedSlopes = slopesBefore + newRoute.peaks.indices.filter { newRoute.peaks[it].s <= newProgress }

    return state.copy(
        consumedRemainingThresholds = consumedRemaining,
        pendingRemainingThresholds = emptySet(),
        pendingRemainingDelayReason = null,
        consumedWaypointIndices = consumedWaypoints,
        discardedWaypoints = discardedWaypoints,
        consumedSlopeIndices = consumedSlopes,
        pendingSlopePeaks = emptyMap(),
        discardedSlopePeaks = discardedSlopePeaks,
        discardedEvents = discardedEvents,
        completedTurnAheadIndices = (if (routeChanged) emptySet() else state.completedTurnAheadIndices) + passedTurns,
        completedTurnNowIndices = (if (routeChanged) emptySet() else state.completedTurnNowIndices) + passedTurns,
        silentlyPassedTurnIndices =
            (if (routeChanged) emptySet() else state.silentlyPassedTurnIndices) + silentlyPassedTurns,
        firstMatchProgressMeters = newProgress,
        elevationBand = null,
    )
}

/** Adds the required end diagnostic without consulting a clock or writing I/O. */
fun finishGuideSession(state: GuideState): GuideState {
    if (!state.startupEnabled || state.startupResolved || state.systemEvents.any { it.kind == "direction.undecided-at-end" }) {
        return state
    }
    val elapsedSeconds = if (state.sessionStartTimestamp != null && state.lastTimestamp != null) {
        (state.lastTimestamp - state.sessionStartTimestamp).coerceAtLeast(0L) / 1_000.0
    } else {
        0.0
    }
    return state.copy(
        systemEvents = state.systemEvents + EngineSystemEvent(
            kind = "direction.undecided-at-end",
            fields = mapOf(
                "frames_before_decision" to state.trajectoryFrameCount.toString(),
                "seconds_before_decision" to elapsedSeconds.toString(),
                "walked_meters" to state.trajectoryWalkedMeters.toString(),
                "trajectory_meters_config" to state.trajectoryMetersConfig.toString(),
            ),
        ),
    )
}

private data class DynamicEvaluation(
    val state: GuideState,
    val guidance: Guidance?,
    val reason: Reason,
)

private data class DynamicCandidate(
    val priority: Int,
    val kind: String,
    val guidance: Guidance,
    val reason: Reason,
    val sunsetThresholds: Set<Int> = emptySet(),
    val remainingThresholds: Set<Double> = emptySet(),
    val slopeIndices: Set<Int> = emptySet(),
    val waypointIndices: Set<Int> = emptySet(),
    val recordOnPriority: Set<Pair<String, String>> = emptySet(),
)

/** Single arbitration table for simultaneous periodic events (R14). */
internal object EventPriority {
    const val SUNSET = 600
    const val SUNRISE = 450
    const val REMAINING = 500
    const val SLOPE = 400
    const val ELEVATION = 250
    const val WAYPOINT = 300
    const val MILESTONE = 200
    const val ELAPSED = 100
}

/** Evaluate frame-derived Phase 3 events after arrival/off-route/turn gates. */
private fun evaluateDynamicGuidance(
    previous: GuideState,
    state: GuideState,
    match: MatchResult,
    frame: SensorFrame,
    config: GuideConfig,
    suppressAnnouncements: Boolean = false,
    suppressionReason: String? = null,
    startupPending: Boolean = false,
): DynamicEvaluation {
    var next = state
    val oldProgress = previous.lastMatch?.projectedMeters
    val oldRemaining = oldProgress?.let {
        remainingToRoundTripLegEnd(state.route, it, previous.roundTripOnReturnLeg)
    }
    val remaining = remainingToRoundTripLegEnd(state.route, match.projectedMeters, state.roundTripOnReturnLeg)
    val candidates = mutableListOf<DynamicCandidate>()
    val onRoute = !state.offRoute
    val forward = state.direction == ProgressDirection.FORWARD || state.direction == ProgressDirection.STATIONARY
    val eventIntervalOpen = state.lastPeriodicEventAt == null ||
        elapsedSeconds(frame.timestamp, state.lastPeriodicEventAt) >= config.eventMinIntervalSeconds

    fun reason(rule: String, kind: String, details: Map<String, String> = emptyMap()) =
        Reason(rule, thresholds = mapOf("eventMinIntervalSeconds" to config.eventMinIntervalSeconds), details = details + ("event" to kind))

    fun record(event: String, threshold: String, discardReason: String) {
        next = next.copy(
            discardedEvents = next.discardedEvents + DiscardedEvent(
                event = event,
                threshold = threshold,
                reason = discardReason,
                progressMeters = match.projectedMeters,
            ),
        )
    }

    // E1: distance milestones count the route distance walked since guidance start (D-158).
    val milestoneCount = floor(state.milestoneWalkedMeters / config.milestoneIntervalMeters).toInt()
    val oldMilestoneCount = floor(previous.milestoneWalkedMeters / config.milestoneIntervalMeters).toInt()
    if (milestoneCount > 0) {
        val crossed = (oldMilestoneCount + 1..milestoneCount).toList()
        next = next.copy(consumedMilestoneIndices = next.consumedMilestoneIndices + crossed)
        val freshCrossed = crossed.filterNot { it in previous.consumedMilestoneIndices }
        val discardReason = when {
            !config.milestoneEnabled -> "disabled"
            !onRoute -> "offroute"
            startupPending -> "direction-unknown"
            state.direction == ProgressDirection.REVERSE -> "reverse"
            state.direction == ProgressDirection.UNKNOWN -> "direction-unknown"
            else -> null
        }
        if (discardReason != null) {
            freshCrossed.forEach { record("E1", it.toString(), discardReason) }
        } else if (!eventIntervalOpen) {
            freshCrossed.forEach { record("E1", it.toString(), "interval") }
        } else if (config.milestoneEnabled && onRoute && forward && eventIntervalOpen && freshCrossed.isNotEmpty()) {
            val index = freshCrossed.maxOrNull()!!
            freshCrossed.filterNot { it == index }.forEach { record("E1", it.toString(), "jump") }
            candidates += DynamicCandidate(
                EventPriority.MILESTONE, "event.milestone", Guidance.Milestone(index * config.milestoneIntervalMeters),
                reason("event.milestone", "E1", mapOf("index" to index.toString(), "thresholdMeters" to (index * config.milestoneIntervalMeters).toString())),
                recordOnPriority = setOf("E1" to index.toString()),
            )
        }
    }

    // E2: elapsed time uses the first session frame as its origin.
    val start = state.sessionStartTimestamp
    if (start != null) {
        val elapsed = elapsedSeconds(frame.timestamp, start)
        val count = floor(elapsed / config.elapsedAnnounceIntervalSeconds).toInt()
        val oldCount = previous.lastTimestamp?.let { floor(elapsedSeconds(it, start) / config.elapsedAnnounceIntervalSeconds).toInt() } ?: count
        val crossed = (oldCount + 1..count).toList()
        next = next.copy(consumedElapsedIndices = next.consumedElapsedIndices + crossed)
        val freshCrossed = crossed.filterNot { it in previous.consumedElapsedIndices }
        val discardReason = when {
            !config.elapsedEnabled -> "disabled"
            !onRoute -> "offroute"
            !eventIntervalOpen -> "interval"
            else -> null
        }
        if (discardReason != null) {
            freshCrossed.forEach { record("E2", it.toString(), discardReason) }
        } else if (freshCrossed.isNotEmpty()) {
            val index = freshCrossed.maxOrNull()!!
            freshCrossed.filterNot { it == index }.forEach { record("E2", it.toString(), "jump") }
            candidates += DynamicCandidate(
                EventPriority.ELAPSED, "event.elapsed", Guidance.Elapsed(index),
                reason("event.elapsed", "E2", mapOf("hours" to index.toString())),
                recordOnPriority = setOf("E2" to index.toString()),
            )
        }
    }

    // E3: remaining-distance thresholds are consumed while moving forward.
    val oldRemainingValue = oldRemaining ?: remaining
    val crossedRemaining = config.remainingAnnounceMeters.filter { oldRemainingValue > it && remaining <= it }
    val newCrossedRemaining = crossedRemaining.filterNot { it in previous.consumedRemainingThresholds }
    val discardReason = when {
        !config.remainingEnabled -> "disabled"
        startupPending -> "direction-unknown"
        state.direction == ProgressDirection.REVERSE -> "reverse"
        state.direction == ProgressDirection.UNKNOWN -> "direction-unknown"
        else -> null
    }
    if (discardReason != null) {
        newCrossedRemaining.forEach { threshold ->
            record("E3", threshold.toBigDecimal().stripTrailingZeros().toPlainString(), discardReason)
        }
    }
    val retainCrossedRemaining = config.remainingEnabled && forward && !startupPending && crossedRemaining.isNotEmpty()
    val pendingRemainingBefore = next.pendingRemainingThresholds
    val pendingRemaining = if (retainCrossedRemaining) {
        pendingRemainingBefore + crossedRemaining
    } else {
        pendingRemainingBefore
    }
    val pendingRemainingDelayReason = when {
        pendingRemainingBefore.isNotEmpty() -> next.pendingRemainingDelayReason
        !retainCrossedRemaining -> next.pendingRemainingDelayReason
        !onRoute -> "off-route"
        !eventIntervalOpen -> "event-min-interval"
        else -> null
    }
    next = next.copy(
        consumedRemainingThresholds = next.consumedRemainingThresholds + crossedRemaining,
        pendingRemainingThresholds = pendingRemaining,
        pendingRemainingDelayReason = if (pendingRemaining.isEmpty()) null else pendingRemainingDelayReason,
    )
    if (
        config.remainingEnabled && onRoute && forward && eventIntervalOpen &&
        next.pendingRemainingThresholds.isNotEmpty()
    ) {
        val thresholds = next.pendingRemainingThresholds
        val threshold = thresholds.minOrNull()!!
        val delayed = previous.pendingRemainingThresholds.isNotEmpty()
        val details = linkedMapOf(
            "thresholdMeters" to threshold.toString(),
            "remainingMeters" to remaining.toString(),
        )
        if (delayed) {
            details["delayed"] = "true"
            details["delayReason"] = next.pendingRemainingDelayReason ?: "pending"
        }
        candidates += DynamicCandidate(
            EventPriority.REMAINING,
            "event.remaining",
            Guidance.Remaining(threshold, remaining, returnLeg = state.route.roundTripTurnaroundMeters != null && state.roundTripOnReturnLeg),
            reason("event.remaining", "E3", details),
            remainingThresholds = thresholds,
        )
    }

    // E4: retain a speakable peak until it is announced or passed.
    val pendingSlopePeaks = next.pendingSlopePeaks.toMutableMap()
    val consumedSlopeIndices = next.consumedSlopeIndices.toMutableSet()
    val discardedSlopePeaks = next.discardedSlopePeaks.toMutableList()
    state.route.peaks.forEachIndexed { index, peak ->
        if (index in consumedSlopeIndices) return@forEachIndexed
        if (next.firstMatchProgressMeters?.let { peak.s < it } == true) {
            pendingSlopePeaks.remove(index)
            consumedSlopeIndices += index
            return@forEachIndexed
        }
        val distance = peak.s - match.projectedMeters
        val previousDistance = previous.lastMatch?.let { peak.s - it.projectedMeters }
        val alreadyPending = index in pendingSlopePeaks
        if (!config.slopeEnabled || !forward) {
            if (distance < 0.0 || distance <= config.peakAnnounceLeadMeters || alreadyPending) {
                val pending = pendingSlopePeaks[index]
                if (pending != null) pendingSlopePeaks.remove(index)
                val skippedWithoutWindow = pending == null && distance < 0.0 &&
                    (previousDistance == null || previousDistance < 0.0 || previousDistance > config.peakAnnounceLeadMeters)
                if ((distance >= 0.0 && distance <= config.peakAnnounceLeadMeters) || pending != null) {
                    discardedSlopePeaks += DiscardedSlopePeak(
                        index = index,
                        peakS = peak.s,
                        passedProjectedMeters = match.projectedMeters,
                        delayReason = pending?.delayReason ?: "none",
                        reason = if (!config.slopeEnabled) "disabled" else if (state.direction == ProgressDirection.REVERSE) "reverse" else "direction-unknown",
                    )
                }
                if (skippedWithoutWindow) {
                    discardedSlopePeaks += DiscardedSlopePeak(
                        index = index,
                        peakS = peak.s,
                        passedProjectedMeters = match.projectedMeters,
                        delayReason = "none",
                        reason = "jump",
                    )
                }
                consumedSlopeIndices += index
            }
        } else if (distance < 0.0) {
            val pending = pendingSlopePeaks.remove(index)
            consumedSlopeIndices += index
            if (pending != null) {
                discardedSlopePeaks += DiscardedSlopePeak(
                    index = index,
                    peakS = pending.peakS,
                    passedProjectedMeters = match.projectedMeters,
                    delayReason = pending.delayReason,
                )
            } else if (previousDistance == null || previousDistance < 0.0 || previousDistance > config.peakAnnounceLeadMeters) {
                discardedSlopePeaks += DiscardedSlopePeak(
                    index = index,
                    peakS = peak.s,
                    passedProjectedMeters = match.projectedMeters,
                    delayReason = "none",
                    reason = "jump",
                )
            }
        } else if (distance <= config.peakAnnounceLeadMeters) {
            val pending = pendingSlopePeaks[index]
            when {
                !onRoute -> pendingSlopePeaks.putIfAbsent(index, PendingSlopePeak(index, peak.s, "off-route"))
                !eventIntervalOpen -> pendingSlopePeaks.putIfAbsent(index, PendingSlopePeak(index, peak.s, "event-min-interval"))
                startupPending -> {
                    pendingSlopePeaks.remove(index)
                    consumedSlopeIndices += index
                    discardedSlopePeaks += DiscardedSlopePeak(
                        index = index,
                        peakS = peak.s,
                        passedProjectedMeters = match.projectedMeters,
                        delayReason = pending?.delayReason ?: "none",
                        reason = "direction-unknown",
                    )
                }
                else -> {
                    val details = linkedMapOf(
                        "peakIndex" to index.toString(),
                        "peakS" to peak.s.toString(),
                        "elevationMeters" to peak.elevationMeters.toString(),
                        "climbMeters" to peak.climbMeters.toString(),
                    )
                    if (pending != null) {
                        details["delayed"] = "true"
                        details["delayReason"] = pending.delayReason
                    }
                    candidates += DynamicCandidate(
                        EventPriority.SLOPE,
                        "event.slope",
                        Guidance.Slope(SlopeKind.ASCENT, peak.climbMeters),
                        reason("event.slope", "E4", details),
                        slopeIndices = setOf(index),
                    )
                }
            }
        }
    }
    next = next.copy(
        consumedSlopeIndices = consumedSlopeIndices,
        pendingSlopePeaks = pendingSlopePeaks,
        discardedSlopePeaks = discardedSlopePeaks,
    )

    // E6: eligible waypoints are approached once; their names were sanitized at load time.
    val discardedWaypoints = next.discardedWaypoints.toMutableList()
    val consumedWaypointIndices = next.consumedWaypointIndices.toMutableSet()
    state.route.waypoints.forEachIndexed { index, waypoint ->
        if (index in consumedWaypointIndices) return@forEachIndexed
        if (next.firstMatchProgressMeters?.let { waypoint.s < it } == true) {
            consumedWaypointIndices += index
            return@forEachIndexed
        }
        val turnaround = state.route.roundTripTurnaroundMeters
        if (turnaround != null && abs(waypoint.s - turnaround) <= config.arriveRadiusMeters) {
            consumedWaypointIndices += index
            discardedWaypoints += DiscardedWaypoint(index, waypoint.s, waypoint.s - match.projectedMeters, "turnaround-coincident")
            return@forEachIndexed
        }
        val distance = waypoint.s - match.projectedMeters
        if (distance < 0.0) {
            consumedWaypointIndices += index
            val previousDistance = previous.lastMatch?.let { waypoint.s - it.projectedMeters }
            if (previousDistance == null || previousDistance < 0.0 || previousDistance > config.waypointAnnounceLeadMeters) {
                discardedWaypoints += DiscardedWaypoint(index, waypoint.s, distance, "jump")
            }
        } else if (distance <= config.waypointAnnounceLeadMeters) {
            consumedWaypointIndices += index
            if (config.waypointEnabled && onRoute && forward && eventIntervalOpen && !startupPending && index !in previous.consumedWaypointIndices) {
                candidates += DynamicCandidate(
                    EventPriority.WAYPOINT,
                    "event.waypoint",
                    Guidance.Waypoint(index, waypoint.name, distance),
                    reason("event.waypoint", "E6", mapOf("waypointIndex" to index.toString(), "name" to waypoint.name, "distanceMeters" to distance.toString())),
                    waypointIndices = setOf(index),
                )
            } else {
                val discardReason = when {
                    !config.waypointEnabled -> "disabled"
                    !onRoute -> "offroute"
                    startupPending -> "direction-unknown"
                    state.direction == ProgressDirection.REVERSE -> "reverse"
                    state.direction == ProgressDirection.UNKNOWN -> "direction-unknown"
                    !eventIntervalOpen -> "interval"
                    else -> null
                }
                if (discardReason != null) {
                    discardedWaypoints += DiscardedWaypoint(index, waypoint.s, distance, discardReason)
                }
            }
        }
    }
    next = next.copy(
        consumedWaypointIndices = consumedWaypointIndices,
        discardedWaypoints = discardedWaypoints,
    )

    // E7 is evaluated before the new E5/E8 candidates so it can retain its
    // existing higher-priority/deferred semantics.
    val sunsetEvaluation = evaluateSunset(previous, next, frame, config, eventIntervalOpen, candidates.isNotEmpty())
    next = sunsetEvaluation.state
    sunsetEvaluation.candidate?.let { candidates += it }

    // E5: announce a crossed elevation boundary.  The band state advances
    // even when the event is disabled, off-route, or inside the min interval.
    val elevationEvaluation = evaluateElevationBoundary(
        next,
        match,
        config,
        onRoute = onRoute,
        eventIntervalOpen = eventIntervalOpen,
        suppressAnnouncement = startupPending,
    )
    next = elevationEvaluation.state
    elevationEvaluation.candidate?.let { candidates += it }

    // E8: sunrise thresholds are consumed once per local day.  The event is
    // direction-independent and never re-fires after a threshold is consumed.
    val sunriseEvaluation = evaluateSunrise(
        previous,
        next,
        frame,
        config,
        onRoute = onRoute,
        eventIntervalOpen = eventIntervalOpen,
        progressMeters = match.projectedMeters,
    )
    next = sunriseEvaluation.state
    sunriseEvaluation.candidate?.let { candidates += it }

    val selected = candidates.maxByOrNull { it.priority }
    if (selected == null) {
        return DynamicEvaluation(next, null, reason("event.none", "none"))
    }
    val slopeCandidateIndices = candidates.flatMap { it.slopeIndices }.toSet()
    val waypointCandidateIndices = candidates.flatMap { it.waypointIndices }.toSet()
    if (suppressAnnouncements) {
        val suppressedRecords = candidates.flatMap { it.recordOnPriority }.map { (event, threshold) ->
            DiscardedEvent(event, threshold, "priority", match.projectedMeters)
        }
        if (suppressedRecords.isNotEmpty()) {
            next = next.copy(discardedEvents = next.discardedEvents + suppressedRecords)
        }
        slopeCandidateIndices.forEach { index ->
            val peak = state.route.peaks[index]
            pendingSlopePeaks.putIfAbsent(
                index,
                PendingSlopePeak(index, peak.s, suppressionReason ?: "priority-higher"),
            )
        }
        waypointCandidateIndices.forEach { index ->
            val waypoint = state.route.waypoints[index]
            discardedWaypoints += DiscardedWaypoint(
                index = index,
                waypointS = waypoint.s,
                distanceMeters = waypoint.s - match.projectedMeters,
                reason = "priority",
            )
        }
        val directionIndependent = startupPending && selected.kind in setOf("event.sunset", "event.sunrise")
        return DynamicEvaluation(
            next.copy(pendingSlopePeaks = pendingSlopePeaks, discardedWaypoints = discardedWaypoints),
            if (directionIndependent) selected.guidance else null,
            selected.reason,
        )
    }
    val priorityRecords = candidates.asSequence()
        .filter { it !== selected }
        .flatMap { it.recordOnPriority.asSequence() }
        .map { (event, threshold) -> DiscardedEvent(event, threshold, "priority", match.projectedMeters) }
        .toList()
    if (priorityRecords.isNotEmpty()) {
        next = next.copy(discardedEvents = next.discardedEvents + priorityRecords)
    }
    val selectedSlopeIndices = selected.slopeIndices
    val selectedWaypointIndices = selected.waypointIndices
    (waypointCandidateIndices - selectedWaypointIndices).forEach { index ->
        val waypoint = state.route.waypoints[index]
        discardedWaypoints += DiscardedWaypoint(
            index = index,
            waypointS = waypoint.s,
            distanceMeters = waypoint.s - match.projectedMeters,
            reason = "priority",
        )
    }
    val slopeLosers = slopeCandidateIndices - selectedSlopeIndices
    slopeLosers.forEach { index ->
        val peak = state.route.peaks[index]
        pendingSlopePeaks.putIfAbsent(
            index,
            PendingSlopePeak(index, peak.s, "priority-${selected.kind.removePrefix("event.")}"),
        )
    }
    // E4 peaks that lose arbitration remain pending; the selected one is consumed.
    val remainingSlopePending = pendingSlopePeaks - selectedSlopeIndices
    val consumedSlope = next.consumedSlopeIndices + selectedSlopeIndices
    val pending = next.pendingSunsetThresholds - selected.sunsetThresholds
    val remainingPendingAfterSelection = next.pendingRemainingThresholds - selected.remainingThresholds
    next = next.copy(
        pendingSunsetThresholds = pending,
        pendingSunsetDelayReason = if (selected.sunsetThresholds.isNotEmpty()) null else next.pendingSunsetDelayReason,
        pendingRemainingThresholds = remainingPendingAfterSelection,
        pendingRemainingDelayReason = if (selected.remainingThresholds.isNotEmpty()) null else next.pendingRemainingDelayReason,
        consumedSlopeIndices = consumedSlope,
        pendingSlopePeaks = remainingSlopePending,
        discardedWaypoints = discardedWaypoints,
        lastPeriodicEventAt = frame.timestamp,
    )
    return DynamicEvaluation(next, selected.guidance, selected.reason)
}

private data class ElevationEvaluation(
    val state: GuideState,
    val candidate: DynamicCandidate?,
)

private fun evaluateElevationBoundary(
    state: GuideState,
    match: MatchResult,
    config: GuideConfig,
    onRoute: Boolean,
    eventIntervalOpen: Boolean,
    suppressAnnouncement: Boolean = false,
): ElevationEvaluation {
    val route = state.route
    if (!route.elevationUse.used || route.smoothedElevationMeters.isEmpty()) {
        return ElevationEvaluation(state, null)
    }
    val elevation = interpolateElevation(route, match.projectedMeters)
        ?: return ElevationEvaluation(state, null)
    val previousBand = state.elevationBand
    if (previousBand == null) {
        return ElevationEvaluation(
            state.copy(elevationBand = floor(elevation / config.elevationBoundaryMeters).toInt()),
            null,
        )
    }
    var band = previousBand
    while (elevation >= (band + 1) * config.elevationBoundaryMeters + config.elevationHysteresisMeters) {
        band += 1
    }
    while (elevation < band * config.elevationBoundaryMeters - config.elevationHysteresisMeters) {
        band -= 1
    }
    val next = state.copy(elevationBand = band)
    if (band == previousBand || !config.elevationEnabled || !onRoute || !eventIntervalOpen || suppressAnnouncement) {
        return ElevationEvaluation(next, null)
    }
    val ascending = band > previousBand
    val boundary = if (ascending) band * config.elevationBoundaryMeters else (band + 1) * config.elevationBoundaryMeters
    val reason = Reason(
        rule = "event.elevation",
        thresholds = mapOf(
            "elevationBoundaryMeters" to config.elevationBoundaryMeters,
            "elevationHysteresisMeters" to config.elevationHysteresisMeters,
            "eventMinIntervalSeconds" to config.eventMinIntervalSeconds,
        ),
        details = mapOf(
            "event" to "E5",
            "boundaryMeters" to boundary.toString(),
            "direction" to if (ascending) "up" else "down",
            "elevationMeters" to elevation.toString(),
        ),
    )
    return ElevationEvaluation(
        next,
        DynamicCandidate(EventPriority.ELEVATION, "event.elevation", Guidance.Elevation(boundary), reason),
    )
}

private data class SunriseEvaluation(
    val state: GuideState,
    val candidate: DynamicCandidate?,
)

private fun evaluateSunrise(
    previous: GuideState,
    state: GuideState,
    frame: SensorFrame,
    config: GuideConfig,
    onRoute: Boolean,
    eventIntervalOpen: Boolean,
    progressMeters: Double,
): SunriseEvaluation {
    val localDate = sunriseLocalDate(frame.timestamp, frame.lon)
    val localDay = localDate.toEpochDay()
    val dayChanged = state.sunriseLocalDay != localDay
    val consumed = if (dayChanged) emptySet() else state.consumedSunriseThresholds
    val sunrise = sunriseEpochSeconds(frame.timestamp, frame.lat, frame.lon)
    if (sunrise == null) {
        return SunriseEvaluation(
            state.copy(
                sunriseLocalDay = localDay,
                sunriseEvaluated = true,
                consumedSunriseThresholds = consumed,
            ),
            null,
        )
    }
    val minutes = (sunrise - frame.timestamp / 1000.0) / 60.0
    val firstEvaluation = dayChanged || !state.sunriseEvaluated
    val oldMinutes = previous.lastTimestamp?.let { (sunrise - it / 1000.0) / 60.0 } ?: minutes
    val newlyCrossed = when {
        minutes <= 0.0 -> config.sunriseAnnounceMinutes.filter { it !in consumed }.toSet()
        firstEvaluation -> config.sunriseAnnounceMinutes.filter { minutes <= it && it !in consumed }.toSet()
        else -> config.sunriseAnnounceMinutes.filter {
            oldMinutes > it && minutes <= it && it !in consumed
        }.toSet()
    }
    val discardReason = when {
        minutes <= 0.0 || newlyCrossed.isEmpty() -> null
        !config.sunriseEnabled -> "disabled"
        !onRoute -> "offroute"
        !eventIntervalOpen -> "interval"
        else -> null
    }
    val discarded = if (discardReason == null) emptyList() else newlyCrossed.map { threshold ->
        DiscardedEvent("E8", threshold.toString(), discardReason, progressMeters)
    }
    val next = state.copy(
        sunriseLocalDay = localDay,
        sunriseEvaluated = true,
        consumedSunriseThresholds = consumed + newlyCrossed,
        discardedEvents = state.discardedEvents + discarded,
    )
    if (
        minutes <= 0.0 || newlyCrossed.isEmpty() || !config.sunriseEnabled ||
        !onRoute || !eventIntervalOpen
    ) {
        return SunriseEvaluation(next, null)
    }
    val minutesRemaining = minutes.roundToInt().coerceAtLeast(1)
    val reason = Reason(
        rule = "event.sunrise",
        thresholds = mapOf(
            "eventMinIntervalSeconds" to config.eventMinIntervalSeconds,
            "sunriseAnnounceMinutes" to newlyCrossed.maxOrNull()!!.toDouble(),
        ),
        details = mapOf(
            "event" to "E8",
            "thresholdMinutes" to newlyCrossed.sortedDescending().joinToString(","),
            "minutesRemaining" to minutesRemaining.toString(),
            "startAnnouncement" to firstEvaluation.toString(),
            "sunriseEpochSeconds" to sunrise.toString(),
        ),
    )
    return SunriseEvaluation(
        next,
        DynamicCandidate(
            EventPriority.SUNRISE,
            "event.sunrise",
            Guidance.Sunrise(minutesRemaining),
            reason,
            recordOnPriority = newlyCrossed.map { "E8" to it.toString() }.toSet(),
        ),
    )
}

private fun evaluateSunriseStandalone(
    state: GuideState,
    frame: SensorFrame,
    config: GuideConfig,
): GuideState {
    val intervalOpen = state.lastPeriodicEventAt == null ||
        elapsedSeconds(frame.timestamp, state.lastPeriodicEventAt) >= config.eventMinIntervalSeconds
    return evaluateSunrise(
        previous = state,
        state = state,
        frame = frame,
        config = config,
        onRoute = false,
        eventIntervalOpen = intervalOpen,
        progressMeters = state.lastMatch?.projectedMeters ?: 0.0,
    ).state
}

private fun sunriseLocalDate(timestamp: Long, longitude: Double): LocalDate =
    Instant.ofEpochMilli(timestamp)
        .atZone(ZoneOffset.UTC)
        .plusSeconds((longitude * 240.0).toLong())
        .toLocalDate()

private data class SunsetEvaluation(
    val state: GuideState,
    val candidate: DynamicCandidate?,
)

private data class StandaloneSunsetEvaluation(
    val state: GuideState,
    val guidance: Guidance?,
    val reason: Reason,
) {
    fun toResult(rule: String): GuideResult =
        GuideResult(guidance, state, reason.copy(rule = rule))
}

/** Evaluate E7 on every frame, including frames rejected by matching. */
private fun evaluateSunsetStandalone(
    state: GuideState,
    frame: SensorFrame,
    config: GuideConfig,
    higherPriority: Boolean,
): StandaloneSunsetEvaluation = evaluateSunsetStandalone(state, state, frame, config, higherPriority)

private fun evaluateSunsetStandalone(
    previous: GuideState,
    state: GuideState,
    frame: SensorFrame,
    config: GuideConfig,
    higherPriority: Boolean,
): StandaloneSunsetEvaluation {
    val intervalOpen = state.lastPeriodicEventAt == null ||
        elapsedSeconds(frame.timestamp, state.lastPeriodicEventAt) >= config.eventMinIntervalSeconds
    val evaluation = evaluateSunset(previous, state, frame, config, intervalOpen, higherPriority)
    val candidate = evaluation.candidate
    if (candidate == null) return StandaloneSunsetEvaluation(evaluation.state, null, Reason("event.none", details = mapOf("event" to "none")))
    val next = evaluation.state.copy(
        pendingSunsetThresholds = evaluation.state.pendingSunsetThresholds - candidate.sunsetThresholds,
        pendingSunsetDelayReason = if (candidate.sunsetThresholds.isNotEmpty()) null else evaluation.state.pendingSunsetDelayReason,
        lastPeriodicEventAt = frame.timestamp,
    )
    return StandaloneSunsetEvaluation(next, candidate.guidance, candidate.reason)
}

/** Build an E7 candidate, retaining pending thresholds until a frame can speak. */
private fun evaluateSunset(
    previous: GuideState,
    initialState: GuideState,
    frame: SensorFrame,
    config: GuideConfig,
    eventIntervalOpen: Boolean,
    higherPriority: Boolean,
): SunsetEvaluation {
    val sunset = sunsetEpochSeconds(frame.timestamp, frame.lat, frame.lon)
        ?: return SunsetEvaluation(initialState.copy(sunsetEvaluated = true), null)
    val minutes = (sunset - frame.timestamp / 1000.0) / 60.0
    val oldMinutes = previous.lastTimestamp?.let { (sunset - it / 1000.0) / 60.0 } ?: minutes
    val firstEvaluation = !previous.sunsetEvaluated
    val newlyCrossed = if (minutes <= 0.0) {
        if (0 !in previous.consumedSunsetThresholds) setOf(0) else emptySet()
    } else if (firstEvaluation) {
        config.sunsetAnnounceMinutes.filter { minutes <= it && it !in previous.consumedSunsetThresholds }.toSet()
    } else {
        config.sunsetAnnounceMinutes.filter { oldMinutes > it && minutes <= it && it !in previous.consumedSunsetThresholds }.toSet()
    }
    val lateStart = firstEvaluation && minutes < -SUNSET_LATE_START_WINDOW_MINUTES
    val retainedPending = if (lateStart) initialState.pendingSunsetThresholds - 0 else initialState.pendingSunsetThresholds
    val retainedPendingReason = when {
        !config.sunsetEnabled -> null
        lateStart && retainedPending.isEmpty() -> null
        else -> initialState.pendingSunsetDelayReason
    }
    val lateStartRecords = if (lateStart && config.sunsetEnabled) {
        listOf(DiscardedEvent("E7", "0", "late-start", initialState.lastMatch?.projectedMeters ?: 0.0))
    } else {
        emptyList()
    }
    val state = initialState.copy(
        sunsetEvaluated = true,
        consumedSunsetThresholds = initialState.consumedSunsetThresholds + newlyCrossed,
        pendingSunsetThresholds = if (config.sunsetEnabled) retainedPending else emptySet(),
        pendingSunsetDelayReason = retainedPendingReason,
        discardedEvents = initialState.discardedEvents + lateStartRecords,
    )
    if (!config.sunsetEnabled) return SunsetEvaluation(state, null)
    if (lateStart) return SunsetEvaluation(state, null)
    val pendingReason = when {
        state.pendingSunsetThresholds.isNotEmpty() -> state.pendingSunsetDelayReason
        higherPriority -> "higher-priority-event"
        !eventIntervalOpen -> "event-min-interval"
        else -> null
    }
    var next = state.copy(
        sunsetEvaluated = true,
        consumedSunsetThresholds = state.consumedSunsetThresholds + newlyCrossed,
        pendingSunsetThresholds = state.pendingSunsetThresholds + newlyCrossed,
        pendingSunsetDelayReason = pendingReason,
    )
    val pending = next.pendingSunsetThresholds
    if (pending.isEmpty() || higherPriority || !eventIntervalOpen) return SunsetEvaluation(next, null)
    val afterSunset = minutes <= 0.0 || pending.contains(0)
    val thresholds = pending.filter { it != 0 }.sortedDescending()
    val thresholdText = if (afterSunset) "after-sunset" else thresholds.joinToString(",")
    val delayed = previous.pendingSunsetThresholds.isNotEmpty()
    val delayReason = when {
        !delayed -> "none"
        else -> next.pendingSunsetDelayReason ?: "pending"
    }
    val details = mapOf(
        "event" to "E7",
        "thresholdMinutes" to thresholdText,
        "minutesRemaining" to if (afterSunset) "0" else max(0, minutes.toInt()).toString(),
        "startAnnouncement" to firstEvaluation.toString(),
        "delayed" to delayed.toString(),
        "delayReason" to delayReason,
        "afterSunset" to afterSunset.toString(),
        "sunsetEpochSeconds" to sunset.toString(),
    )
    val guidance = Guidance.Sunset(if (afterSunset) null else max(0, minutes.toInt()), afterSunset)
    val candidate = DynamicCandidate(
        priority = EventPriority.SUNSET,
        kind = "event.sunset",
        guidance = guidance,
        reason = Reason(
            rule = "event.sunset",
            thresholds = mapOf("eventMinIntervalSeconds" to config.eventMinIntervalSeconds),
            details = details,
        ),
        sunsetThresholds = pending,
    )
    return SunsetEvaluation(next, candidate)
}

/** Deterministic NOAA-style sunset approximation; null denotes polar no-sunset. */
private fun sunsetEpochSeconds(timestamp: Long, latitude: Double, longitude: Double): Double? {
    val instant = Instant.ofEpochMilli(timestamp)
    val localDate = instant.atZone(ZoneOffset.UTC).plusSeconds((longitude * 240.0).toLong()).toLocalDate()
    // NOAA's fractional year uses the local day-of-year, never days since
    // an arbitrary epoch (which introduces a multi-day seasonal drift).
    val dayOfYear = localDate.dayOfYear
    val gamma = 2.0 * Math.PI / 365.0 * (dayOfYear - 1 + 0.5)
    val declination = 0.006918 - 0.399912 * cos(gamma) + 0.070257 * sin(gamma) - 0.006758 * cos(2 * gamma) + 0.000907 * sin(2 * gamma)
    val equation = 229.18 * (0.000075 + 0.001868 * cos(gamma) - 0.032077 * sin(gamma) - 0.014615 * cos(2 * gamma) - 0.040849 * sin(2 * gamma))
    val zenith = Math.toRadians(90.833)
    val latitudeRadians = Math.toRadians(latitude)
    val cosHour = (cos(zenith) - sin(latitudeRadians) * sin(declination)) / (cos(latitudeRadians) * cos(declination))
    if (cosHour !in -1.0..1.0) return null
    val hourAngleMinutes = Math.toDegrees(kotlin.math.acos(cosHour)) * 4.0
    val sunsetMinutesUtc = 720.0 - 4.0 * longitude + hourAngleMinutes - equation
    val midnight = localDate.atStartOfDay(ZoneOffset.UTC).toEpochSecond()
    return midnight + sunsetMinutesUtc * 60.0
}

/** Deterministic NOAA-style sunrise approximation; null denotes polar no-sunrise. */
internal fun sunriseEpochSeconds(timestamp: Long, latitude: Double, longitude: Double): Double? {
    val localDate = sunriseLocalDate(timestamp, longitude)
    val dayOfYear = localDate.dayOfYear
    val gamma = 2.0 * Math.PI / 365.0 * (dayOfYear - 1 + 0.5)
    val declination = 0.006918 - 0.399912 * cos(gamma) + 0.070257 * sin(gamma) - 0.006758 * cos(2 * gamma) + 0.000907 * sin(2 * gamma)
    val equation = 229.18 * (0.000075 + 0.001868 * cos(gamma) - 0.032077 * sin(gamma) - 0.014615 * cos(2 * gamma) - 0.040849 * sin(2 * gamma))
    val zenith = Math.toRadians(90.833)
    val latitudeRadians = Math.toRadians(latitude)
    val cosHour = (cos(zenith) - sin(latitudeRadians) * sin(declination)) / (cos(latitudeRadians) * cos(declination))
    if (cosHour !in -1.0..1.0) return null
    val hourAngleMinutes = Math.toDegrees(kotlin.math.acos(cosHour)) * 4.0
    val sunriseMinutesUtc = 720.0 - 4.0 * longitude - hourAngleMinutes - equation
    val midnight = localDate.atStartOfDay(ZoneOffset.UTC).toEpochSecond()
    return midnight + sunriseMinutesUtc * 60.0
}

private data class TurnEvaluation(
    val state: GuideState,
    val guidance: Guidance?,
    val reason: Reason
)

private fun evaluateTurnGuidance(
    state: GuideState,
    match: MatchResult,
    direction: ProgressDirection,
    config: GuideConfig
): TurnEvaluation {
    var next = state
    // A turn already behind the projected position is consumed without a
    // voice. This also handles a session that starts after a turn.
    state.route.turns.forEachIndexed { index, turn ->
        if (turn.s < match.projectedMeters) {
            if (direction == ProgressDirection.UNKNOWN) {
                val records = buildList {
                    if (index !in next.completedTurnAheadIndices) add(if (turn.isTurnaround) "TURNAROUND_AHEAD" else "TURN_AHEAD")
                    if (index !in next.completedTurnNowIndices) add(if (turn.isTurnaround) "TURNAROUND" else "TURN_NOW")
                }.map { event ->
                    DiscardedEvent(event, index.toString(), "direction-unknown", match.projectedMeters)
                }
                if (records.isNotEmpty()) {
                    next = next.copy(discardedEvents = next.discardedEvents + records)
                }
            }
            next = next.copy(
                completedTurnAheadIndices = next.completedTurnAheadIndices + index,
                completedTurnNowIndices = next.completedTurnNowIndices + index
            )
        }
    }
    if (direction != ProgressDirection.FORWARD || match.distanceMeters >= config.turnOnRouteMaxOffsetMeters) {
        return TurnEvaluation(next, null, Reason("turn.ineligible", details = mapOf("direction" to direction.name.lowercase())))
    }
    val thresholds = mapOf(
        "turnAheadDistanceMeters" to config.turnAheadDistanceMeters,
        "turnNowDistanceMeters" to config.turnNowDistanceMeters,
        "turnOnRouteMaxOffsetMeters" to config.turnOnRouteMaxOffsetMeters
    )
    val eligible = state.route.turns.asSequence()
        .withIndex()
        .map { (index, turn) -> Triple(index, turn, turn.s - match.projectedMeters) }
        .filter { (_, _, remaining) -> remaining >= 0.0 && remaining <= config.turnAheadDistanceMeters }
        .filter { (index, turn, remaining) ->
            if (turn.isTurnaround) {
                remaining <= config.turnNowDistanceMeters && index !in next.completedTurnNowIndices ||
                    remaining > config.turnNowDistanceMeters && index !in next.completedTurnAheadIndices
            } else {
            val suppressAhead = index > 0 &&
                turn.s - state.route.turns[index - 1].s < config.turnMergeGapMeters
            remaining <= config.turnNowDistanceMeters && index !in next.completedTurnNowIndices ||
                remaining > config.turnNowDistanceMeters &&
                index !in next.completedTurnAheadIndices &&
                !suppressAhead
            }
        }
        .toList()
    val turnaround = eligible.firstOrNull { it.second.isTurnaround }
    if (turnaround != null) {
        val (index, turn, remaining) = turnaround
        val ordinary = state.route.turns.asSequence().withIndex()
            .map { (candidateIndex, candidateTurn) -> Triple(candidateIndex, candidateTurn, candidateTurn.s - match.projectedMeters) }
            .filter { (_, candidateTurn, distance) -> !candidateTurn.isTurnaround && distance >= 0.0 && distance <= config.turnAheadDistanceMeters }
            .firstOrNull { (candidateIndex, candidateTurn, distance) ->
                val suppressAhead = candidateIndex > 0 &&
                    candidateTurn.s - state.route.turns[candidateIndex - 1].s < config.turnMergeGapMeters
                distance <= config.turnNowDistanceMeters && candidateIndex !in next.completedTurnNowIndices ||
                    distance > config.turnNowDistanceMeters && candidateIndex !in next.completedTurnAheadIndices && !suppressAhead
            }
        if (ordinary != null) {
            val (ordinaryIndex, _, ordinaryDistance) = ordinary
            val event = if (ordinaryDistance <= config.turnNowDistanceMeters) "TURN_NOW" else "TURN_AHEAD"
            next = next.copy(
                discardedEvents = next.discardedEvents + DiscardedEvent(
                    event = event,
                    threshold = ordinaryIndex.toString(),
                    reason = "priority-turnaround",
                    progressMeters = match.projectedMeters,
                ),
                completedTurnAheadIndices = if (event == "TURN_AHEAD") next.completedTurnAheadIndices + ordinaryIndex else next.completedTurnAheadIndices,
                completedTurnNowIndices = if (event == "TURN_NOW") next.completedTurnNowIndices + ordinaryIndex else next.completedTurnNowIndices,
            )
        }
        val details = mapOf("turnIndex" to index.toString(), "turnS" to turn.s.toString(), "remainingMeters" to remaining.toString())
        return if (remaining <= config.turnNowDistanceMeters) {
            TurnEvaluation(
                next.copy(
                    completedTurnAheadIndices = next.completedTurnAheadIndices + index,
                    completedTurnNowIndices = next.completedTurnNowIndices + index,
                ),
                Guidance.Turnaround,
                Reason("turnaround.now", thresholds = thresholds, details = details),
            )
        } else {
            TurnEvaluation(
                next.copy(completedTurnAheadIndices = next.completedTurnAheadIndices + index),
                Guidance.TurnaroundAhead(remaining),
                Reason("turnaround.ahead", thresholds = thresholds, details = details),
            )
        }
    }

    val candidate = eligible.firstOrNull { !it.second.isTurnaround }
        ?: return TurnEvaluation(next, null, Reason("turn.none-eligible"))
    val index = candidate.first
    val turn = candidate.second
    val remaining = candidate.third
    val details = mapOf(
        "turnIndex" to index.toString(),
        "turnS" to turn.s.toString(),
        "remainingMeters" to remaining.toString(),
        "side" to turn.side.name,
        "angleDegrees" to turn.angleDegrees.toString()
    )
    if (remaining <= config.turnNowDistanceMeters && index > 0) {
        val previousTurn = state.route.turns[index - 1]
        val mergeSameDirectionNow =
            !previousTurn.isTurnaround &&
                !turn.isTurnaround &&
                previousTurn.side == turn.side &&
                turn.s - previousTurn.s < config.turnMergeGapMeters &&
                index - 1 in next.completedTurnNowIndices &&
                index - 1 !in next.silentlyPassedTurnIndices
        if (mergeSameDirectionNow) {
            return TurnEvaluation(
                next.copy(
                    completedTurnAheadIndices = next.completedTurnAheadIndices + index,
                    completedTurnNowIndices = next.completedTurnNowIndices + index,
                    discardedEvents = next.discardedEvents + DiscardedEvent(
                        event = "TURN_NOW",
                        threshold = index.toString(),
                        reason = "merged-same-direction",
                        progressMeters = match.projectedMeters,
                    ),
                ),
                null,
                Reason("turn.now-merged", thresholds, details = details),
            )
        }
    }
    return if (remaining <= config.turnNowDistanceMeters) {
        TurnEvaluation(
            next.copy(
                completedTurnAheadIndices = next.completedTurnAheadIndices + index,
                completedTurnNowIndices = next.completedTurnNowIndices + index
            ),
            Guidance.TurnNow(turn.side, index),
            Reason("turn.now", thresholds, details = details)
        )
    } else {
        TurnEvaluation(
            next.copy(completedTurnAheadIndices = next.completedTurnAheadIndices + index),
            Guidance.TurnAhead(remaining, turn.side, index),
            Reason("turn.ahead", thresholds, details = details)
        )
    }
}

private fun isArrivalCandidate(
    route: RouteModel,
    match: MatchResult,
    timestamp: Long,
    sessionStartTimestamp: Long?,
    config: GuideConfig,
): Boolean {
    if (route.points.isEmpty() || route.totalLengthMeters <= 0.0) return false
    val finalPoint = route.points.last()
    val distanceToEnd = RouteMath.distance(match.projectedPoint, finalPoint)
    val sessionElapsed = elapsedSeconds(timestamp, sessionStartTimestamp)
    // D-184: a geometric endpoint match outside the route is not an arrival candidate.
    return sessionElapsed >= config.minimumSessionSecondsBeforeArrival &&
        match.distanceMeters < config.offRouteEnterDistMeters &&
        distanceToEnd <= config.arriveRadiusMeters &&
        match.projectedMeters > route.totalLengthMeters * config.arriveProgressFraction
}

private fun routeEndpointGapMeters(route: RouteModel): Double? {
    val points = route.sourceTrackPoints.ifEmpty { route.sourcePoints }
    if (points.size < 2) return null
    return RouteMath.distance(route.toEnu(points.first()), route.toEnu(points.last()))
}

/** Shared D-161 predicate for routes whose endpoints identify one closed loop. */
fun isClosedRoute(route: RouteModel, config: GuideConfig = GuideConfig()): Boolean {
    if (route.roundTripTurnaroundMeters != null) return false
    return routeEndpointGapMeters(route)?.let { it <= config.roundTripLoopMaxGapMeters } == true
}

private fun remainingToRoundTripLegEnd(route: RouteModel, progressMeters: Double, returnLeg: Boolean): Double {
    val turnaround = route.roundTripTurnaroundMeters ?: return (route.totalLengthMeters - progressMeters).coerceAtLeast(0.0)
    val legEnd = if (returnLeg) route.totalLengthMeters else turnaround
    return (legEnd - progressMeters).coerceAtLeast(0.0)
}

private fun resetRoundTripRemainingEvents(state: GuideState, progressMeters: Double, config: GuideConfig): GuideState {
    val remaining = remainingToRoundTripLegEnd(state.route, progressMeters, returnLeg = true)
    val skipped = config.remainingAnnounceMeters.filter { it > remaining }
    return state.copy(
        consumedRemainingThresholds = skipped.toSet(),
        pendingRemainingThresholds = emptySet(),
        pendingRemainingDelayReason = null,
        discardedEvents = state.discardedEvents + skipped.map { threshold ->
            DiscardedEvent(
                "E3",
                threshold.toBigDecimal().stripTrailingZeros().toPlainString(),
                "jump",
                progressMeters,
            )
        },
    )
}

private fun roundTripReturnLegAtProgress(
    route: RouteModel,
    progressMeters: Double,
    previousReturnLeg: Boolean,
    config: GuideConfig,
): Boolean {
    val turnaround = route.roundTripTurnaroundMeters ?: return false
    return when {
        progressMeters >= turnaround -> true
        progressMeters < turnaround - config.arrivalMinAdvanceMeters -> false
        else -> previousReturnLeg
    }
}

private fun roundTripStartEligible(state: GuideState, config: GuideConfig): Boolean {
    if (!state.startupEnabled || !config.roundTripEnabled || state.roundTripStartAnnounced || state.roundTripLoopIgnored) return false
    if (state.route.roundTripTurnaroundMeters != null) return true
    return routeEndpointGapMeters(state.route)?.let { !isClosedRoute(state.route, config) } == true
}

private fun requiredArrivalAdvance(
    route: RouteModel,
    baselineRemainingMeters: Double?,
    config: GuideConfig,
): Double {
    val proportional = baselineRemainingMeters?.let { config.arrivalAdvanceFraction * it } ?: 0.0
    val absoluteFloor = min(config.arrivalMinAdvanceMeters, config.arrivalAdvanceFraction * route.totalLengthMeters)
    return max(proportional, absoluteFloor)
}

private fun updateArrivalAdvance(
    state: GuideState,
    match: MatchResult,
    previousMatch: MatchResult?,
    previousTimestamp: Long?,
    timestamp: Long,
    config: GuideConfig,
): GuideState {
    if (state.arrivalBaselineRemainingMeters == null && match.distanceMeters < config.offRouteExitDistMeters) {
        return state.copy(
            arrivalBaselineRemainingMeters = state.route.totalLengthMeters - match.projectedMeters,
            advanceHighWaterMeters = match.projectedMeters,
        )
    }
    if (state.arrivalBaselineRemainingMeters == null || match.distanceMeters >= config.offRouteEnterDistMeters) {
        return state
    }
    val prior = previousMatch ?: return state
    val priorTimestamp = previousTimestamp ?: return state
    val previousProjected = prior.projectedMeters
    val projected = match.projectedMeters
    val highWater = state.advanceHighWaterMeters ?: previousProjected
    val deltaSeconds = (timestamp - priorTimestamp).coerceAtLeast(0L) / 1_000.0
    val allowed = config.arrivalWalkMaxSpeedMps * deltaSeconds + config.arrivalJumpToleranceMeters
    if (projected > highWater) {
        val jump = projected - previousProjected
        val credited = if (jump <= allowed) {
            state.advanceCreditedMeters + projected - highWater
        } else {
            state.advanceCreditedMeters
        }
        return state.copy(advanceHighWaterMeters = projected, advanceCreditedMeters = credited)
    }
    if (projected < previousProjected - allowed) {
        return state.copy(advanceHighWaterMeters = projected)
    }
    return state
}

private fun updateOffRouteState(
    state: GuideState,
    match: MatchResult,
    timestamp: Long,
    config: GuideConfig
): GuideState {
    if (!state.offRoute) {
        if (match.distanceMeters > config.offRouteEnterDistMeters) {
            val since = state.candidateOffRouteSince ?: timestamp
            return if (elapsedSeconds(timestamp, since) >= config.offRouteEnterDwellSeconds) {
                state.copy(
                    offRoute = true,
                    offRouteSince = since,
                    candidateOffRouteSince = null,
                    candidateOffRouteRecoverySince = null,
                    exitCandidateSince = null
                )
            } else {
                state.copy(candidateOffRouteSince = since, candidateOffRouteRecoverySince = null)
            }
        }
        val candidateSince = state.candidateOffRouteSince
        if (candidateSince == null) return state.copy(candidateOffRouteRecoverySince = null)
        // A brief recovery inside the enter band is absorbed while the
        // candidate's dwell window is still active.  Track the beginning of
        // the in-band recovery separately so an intermittent noisy sample
        // cannot cancel a departure that is about to complete its dwell.
        val recoverySince = state.candidateOffRouteRecoverySince ?: timestamp
        return if (
            elapsedSeconds(timestamp, candidateSince) < config.offRouteEnterDwellSeconds ||
            elapsedSeconds(timestamp, recoverySince) < config.offRouteEnterDwellSeconds
        ) {
            state.copy(candidateOffRouteRecoverySince = recoverySince)
        } else {
            state.copy(candidateOffRouteSince = null, candidateOffRouteRecoverySince = null)
        }
    }

    if (match.distanceMeters < config.offRouteExitDistMeters) {
        val since = state.exitCandidateSince ?: timestamp
        if (elapsedSeconds(timestamp, since) >= config.offRouteExitDwellSeconds) {
            return state.copy(
                offRoute = false,
                offRouteSince = null,
                exitCandidateSince = null,
                lastAnnouncementAt = null,
                lastAnnouncementDistance = null
            )
        }
        return state.copy(exitCandidateSince = since)
    }
    return state.copy(exitCandidateSince = null)
}

private fun updateReturnGuidanceState(
    previous: GuideState,
    updated: GuideState,
    frame: SensorFrame,
    config: GuideConfig,
    returnTrajectoryGap: Boolean,
    rematchedThisFrame: Boolean,
): GuideState {
    val point = ReturnTrajectoryPoint(GeoPoint(frame.lat, frame.lon), frame.timestamp)
    if (rematchedThisFrame) {
        return updated.copy(
            returnButtonActive = false,
            returnAvailableEmitted = false,
            returnHintPending = false,
            returnHintConsumed = false,
            returnAnchor = point,
            returnTrajectory = emptyList(),
            returnTrajectoryTruncated = false,
            returnTrajectoryUnavailableReason = null,
            returnCurrentLocation = point.location,
        )
    }
    if (previous.offRoute && !updated.offRoute) {
        val cleared = returnClearedEvent(previous, "returned", updated.lastMatch?.distanceMeters)
        return updated.copy(
            returnButtonActive = false,
            returnAvailableEmitted = false,
            returnHintPending = false,
            returnHintConsumed = false,
            returnAnchor = point,
            returnTrajectory = emptyList(),
            returnTrajectoryTruncated = false,
            returnTrajectoryUnavailableReason = null,
            returnCurrentLocation = point.location,
            systemEvents = updated.systemEvents + listOfNotNull(cleared),
        )
    }
    if (!updated.offRoute && updated.candidateOffRouteSince == null) {
        return updated.copy(
            returnButtonActive = false,
            returnAvailableEmitted = false,
            returnHintPending = false,
            returnHintConsumed = false,
            returnAnchor = point,
            returnTrajectory = emptyList(),
            returnTrajectoryTruncated = false,
            returnTrajectoryUnavailableReason = null,
            returnCurrentLocation = point.location,
        )
    }

    val segmentStarted = !previous.offRoute && previous.candidateOffRouteSince == null &&
        (updated.offRoute || updated.candidateOffRouteSince != null)
    val anchor = previous.returnAnchor
    var trajectory = if (segmentStarted) emptyList() else previous.returnTrajectory
    var truncated = if (segmentStarted) false else previous.returnTrajectoryTruncated
    var unavailableReason = if (segmentStarted) null else previous.returnTrajectoryUnavailableReason
    var hintPending = if (segmentStarted) false else previous.returnHintPending
    var hintConsumed = if (segmentStarted) false else previous.returnHintConsumed

    if (anchor == null) {
        unavailableReason = unavailableReason ?: "started-off-route"
    } else if (returnTrajectoryGap && unavailableReason == null) {
        unavailableReason = "position-gap"
        trajectory = emptyList()
    } else if (unavailableReason == null) {
        trajectory = appendReturnTrajectoryPoint(previous.route, anchor, trajectory, point)
        val path = returnTrajectoryPath(anchor, trajectory, point)
        val pathLength = returnTrajectoryLength(previous.route, path)
        if (pathLength > RETURN_TRAJECTORY_MAX_METERS ||
            frame.timestamp - anchor.timestampMillis > RETURN_TRAJECTORY_MAX_MILLIS
        ) {
            truncated = true
            unavailableReason = "truncated"
            trajectory = trimReturnTrajectory(previous.route, anchor, trajectory, point)
        }
    }

    val eligibleForButton = updated.offRoute && !updated.waitingForRoute &&
        !(updated.startupEnabled && !updated.startupResolved) &&
        updated.direction != ProgressDirection.UNKNOWN
    val available = eligibleForButton && !updated.returnAvailableEmitted
    val events = if (available) {
        updated.systemEvents + EngineSystemEvent(
            "return.available",
            mapOf("off_route_m" to (updated.lastMatch?.distanceMeters?.toString() ?: "0.0")),
        )
    } else {
        updated.systemEvents
    }

    return updated.copy(
        returnButtonActive = eligibleForButton,
        returnAvailableEmitted = updated.returnAvailableEmitted || available,
        returnHintPending = hintPending,
        returnHintConsumed = hintConsumed,
        returnAnchor = anchor,
        returnTrajectory = trajectory,
        returnTrajectoryTruncated = truncated,
        returnTrajectoryUnavailableReason = unavailableReason,
        returnCurrentLocation = point.location,
        systemEvents = events,
    )
}

private fun returnClearedEvent(state: GuideState, reason: String, offRouteMeters: Double?): EngineSystemEvent? =
    if (!state.returnAvailableEmitted) null else EngineSystemEvent(
        "return.cleared",
        mapOf(
            "reason" to reason,
            "off_route_m" to (offRouteMeters?.toString() ?: "0.0"),
        ),
    )

private fun appendReturnTrajectoryPoint(
    route: RouteModel,
    anchor: ReturnTrajectoryPoint,
    trajectory: List<ReturnTrajectoryPoint>,
    current: ReturnTrajectoryPoint,
): List<ReturnTrajectoryPoint> {
    val previous = trajectory.lastOrNull() ?: anchor
    val distance = RouteMath.distance(route.toEnu(previous.location), route.toEnu(current.location))
    return if (trajectory.isEmpty() || distance >= RETURN_TRAJECTORY_SAMPLE_METERS) {
        trajectory + current
    } else {
        trajectory
    }
}

private fun returnTrajectoryPath(
    anchor: ReturnTrajectoryPoint,
    trajectory: List<ReturnTrajectoryPoint>,
    current: ReturnTrajectoryPoint,
): List<ReturnTrajectoryPoint> = buildList {
    add(anchor)
    addAll(trajectory)
    if (lastOrNull()?.location != current.location) add(current)
}

private fun returnTrajectoryLength(route: RouteModel, points: List<ReturnTrajectoryPoint>): Double =
    points.zipWithNext().sumOf { (first, second) ->
        RouteMath.distance(route.toEnu(first.location), route.toEnu(second.location))
    }

private fun trimReturnTrajectory(
    route: RouteModel,
    anchor: ReturnTrajectoryPoint,
    trajectory: List<ReturnTrajectoryPoint>,
    current: ReturnTrajectoryPoint,
): List<ReturnTrajectoryPoint> {
    var retained = trajectory
    while (retained.size > 1 && (
            current.timestampMillis - retained.first().timestampMillis > RETURN_TRAJECTORY_MAX_MILLIS ||
                returnTrajectoryLength(route, returnTrajectoryPath(anchor, retained, current)) > RETURN_TRAJECTORY_MAX_METERS
            )
    ) {
        retained = retained.drop(1)
    }
    if (retained.size == 1 && current.timestampMillis - retained.single().timestampMillis > RETURN_TRAJECTORY_MAX_MILLIS) {
        retained = listOf(current)
    }
    return retained
}

private fun calculateReturnGuidance(state: GuideState, config: GuideConfig): GuideResult? {
    if (!state.returnButtonActive || !state.offRoute || state.waitingForRoute || state.arrived ||
        (state.startupEnabled && !state.startupResolved) || state.direction == ProgressDirection.UNKNOWN
    ) return null
    val current = state.returnCurrentLocation ?: return null
    val currentMatch = RouteMatcher.nearest(
        state.route,
        SensorFrame(
            timestamp = state.lastTimestamp ?: 0L,
            lat = current.lat,
            lon = current.lon,
            accuracy = 0f,
            speed = null,
            gpsBearing = null,
        ),
        previousS = null,
        config = config,
    ) ?: return null
    val currentEnu = state.route.toEnu(current)
    val straightDistance = RouteMath.distance(currentEnu, currentMatch.projectedPoint)
    val straightMeters = roundReturnMeters(straightDistance)
    val bearingToRouteDegrees = bearingDegrees(currentEnu, currentMatch.projectedPoint)
    val compass = compass8(bearingToRouteDegrees)

    val backtrackMeters = if (
        state.returnAnchor != null && !state.returnTrajectoryTruncated &&
        state.returnTrajectoryUnavailableReason == null
    ) {
        val path = returnTrajectoryPath(
            state.returnAnchor,
            state.returnTrajectory,
            ReturnTrajectoryPoint(current, state.lastTimestamp ?: 0L),
        )
        if (path.size >= 2) roundReturnMeters(returnTrajectoryLength(state.route, path)) else null
    } else null

    val guidance = Guidance.ReturnGuide(backtrackMeters, straightMeters, compass, bearingToRouteDegrees)
    val details = mapOf(
        "A_present" to (backtrackMeters != null).toString(),
        "N" to (backtrackMeters?.toString() ?: "none"),
        "M" to straightMeters.toString(),
        "compass" to compass.name,
        "off_route_m" to (state.lastMatch?.distanceMeters?.toString() ?: "0.0"),
    )
    return GuideResult(guidance, state, Reason("off-route.return-request", details = details))
}

private fun roundReturnMeters(distanceMeters: Double): Int =
    (distanceMeters / 10.0).roundToInt().times(10).coerceAtLeast(10)

private fun compass8(bearingDegrees: Double): Compass8 {
    val index = floor((bearingDegrees + 22.5 + 1e-9) / 45.0).toInt() % Compass8.values().size
    return Compass8.values()[index]
}

private fun elapsedSeconds(now: Long, then: Long?): Double {
    if (then == null || now < then) return 0.0
    return (now - then) / 1_000.0
}

private fun bearingDegrees(from: EnuPoint, to: EnuPoint): Double {
    val dEast = to.east - from.east
    val dNorth = to.north - from.north
    val degrees = Math.toDegrees(atan2(dEast, dNorth))
    return (degrees + 360.0) % 360.0
}
