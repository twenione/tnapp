package com.trailnav.app

import com.trailnav.core.GuideConfig
import com.trailnav.core.GuideResult
import com.trailnav.core.ProgressDirection
import com.trailnav.core.RouteTargetEstimate
import com.trailnav.core.RouteModel
import com.trailnav.core.Side
import com.trailnav.core.TargetLabelKind
import com.trailnav.core.TargetKind
import com.trailnav.core.isClosedRoute
import kotlin.math.hypot

/**
 * Values needed by the route-relative ribbon.  The state is deliberately
 * independent from Android views so that the geometry can be verified on the
 * JVM and reused by the future Phase 3 voice consistency layer.
 */
data class RouteRibbonState(
    val perpendicularDistanceMeters: Double,
    val signedOffsetMeters: Double,
    val direction: ProgressDirection,
    val offRoute: Boolean,
    val enterBandMeters: Double,
    val exitBandMeters: Double,
    val accuracyRadiusMeters: Double,
    val remainingDistanceMeters: Double,
    val nextTurn: RibbonNextTurn? = null,
    val targetKind: TargetKind? = null,
    val targetRemainingMeters: Double? = null,
    val targetRemainingSeconds: Double? = null,
    val targetLabelKind: TargetLabelKind? = null,
    val targetName: String? = null,
    val roundTripLeg: RibbonRoundTripLeg? = null,
    val closedRoute: Boolean = false,
) {
    val side: RibbonSide
        get() = when {
            signedOffsetMeters > 0.01 -> RibbonSide.RIGHT
            signedOffsetMeters < -0.01 -> RibbonSide.LEFT
            else -> RibbonSide.CENTER
        }
}

data class RibbonNextTurn(val distanceMeters: Double, val side: RibbonTurnSide)

enum class RibbonTurnSide { LEFT, RIGHT }

enum class RibbonRoundTripLeg { OUTBOUND, RETURN }

enum class RibbonSide { LEFT, RIGHT, CENTER }

/** Formats the destination or segment target label shown on the route ribbon. */
fun ribbonDistanceLabel(state: RouteRibbonState): String = when {
    state.targetKind != null && state.targetRemainingMeters != null -> {
        val labelKind = state.targetLabelKind ?: when (state.targetKind) {
            TargetKind.NEXT_SUMMIT -> TargetLabelKind.ELEVATION_PEAK
            TargetKind.DESTINATION -> TargetLabelKind.DESTINATION
        }
        "${GuidancePhrases.targetSubject(labelKind, state.targetName)}까지 ${formatMeters(state.targetRemainingMeters)}"
    }
    state.roundTripLeg == RibbonRoundTripLeg.RETURN -> "출발지까지 ${formatMeters(state.remainingDistanceMeters)}"
    else -> "도착지까지 ${formatMeters(state.remainingDistanceMeters)}"
}

fun roundTripLegLabel(state: RouteRibbonState): String? = when (state.roundTripLeg) {
    RibbonRoundTripLeg.OUTBOUND -> "왕복 · 가는 길"
    RibbonRoundTripLeg.RETURN -> "왕복 · 오는 길"
    null -> null
}

internal fun formatMeters(value: Double): String =
    if (value >= 100.0) "%.0fm".format(value) else "%.1fm".format(value)

/** Pure adapter from a compiled guide result to the UI-facing ribbon state. */
object RouteRibbonCalculator {
    fun calculate(
        location: TrailLocation,
        result: GuideResult,
        route: RouteModel,
        config: GuideConfig,
        target: RouteTargetEstimate? = null,
    ): RouteRibbonState? {
        val match = result.nextState.lastMatch ?: return null
        val signed = signedOffsetMeters(location, route, match.segmentIndex, match.projectedPoint)
        val travelRelativeSigned = if (match.direction == ProgressDirection.REVERSE) -signed else signed
        val nextTurn = com.trailnav.core.routeStatus(result.nextState, config)?.nextTurn?.let { turn ->
            RibbonNextTurn(
                distanceMeters = turn.distanceMeters,
                side = if (turn.side == Side.LEFT) RibbonTurnSide.LEFT else RibbonTurnSide.RIGHT,
            )
        }
        return RouteRibbonState(
            perpendicularDistanceMeters = match.distanceMeters,
            signedOffsetMeters = travelRelativeSigned,
            direction = match.direction,
            offRoute = result.nextState.offRoute,
            enterBandMeters = config.offRouteEnterDistMeters,
            exitBandMeters = config.offRouteExitDistMeters,
            accuracyRadiusMeters = location.accuracyMeters.toDouble().coerceAtLeast(0.0),
            remainingDistanceMeters = (route.totalLengthMeters - match.projectedMeters).coerceAtLeast(0.0),
            nextTurn = nextTurn,
            targetKind = target?.kind,
            targetRemainingMeters = target?.remainingMeters,
            targetRemainingSeconds = target?.remainingSeconds,
            targetLabelKind = target?.labelKind,
            targetName = target?.name,
            closedRoute = isClosedRoute(route, config),
            roundTripLeg = when {
                result.nextState.route.roundTripTurnaroundMeters == null -> null
                result.nextState.roundTripOnReturnLeg -> RibbonRoundTripLeg.RETURN
                else -> RibbonRoundTripLeg.OUTBOUND
            },
        )
    }

    // Positive values mean the point is right of travel along this route segment.
    private fun signedOffsetMeters(
        location: TrailLocation,
        route: RouteModel,
        segmentIndex: Int,
        projectedPoint: com.trailnav.core.EnuPoint,
    ): Double {
        if (route.points.size < 2) return 0.0
        val user = route.toEnu(com.trailnav.core.GeoPoint(location.latitude, location.longitude))
        val index = segmentIndex.coerceIn(0, route.points.lastIndex - 1)
        val start = route.points[index]
        val end = route.points[index + 1]
        val east = end.east - start.east
        val north = end.north - start.north
        val cross = east * (user.north - projectedPoint.north) - north * (user.east - projectedPoint.east)
        val length = hypot(east, north)
        return if (length <= 0.0) 0.0 else -cross / length
    }
}
