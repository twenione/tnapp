package com.trailnav.app

import com.trailnav.core.Compass8
import com.trailnav.core.GuideResult
import com.trailnav.core.ProgressDirection
import com.trailnav.core.TargetKind
import com.trailnav.core.TargetLabelKind
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

internal enum class GuideStatusKind {
    APPROACHING,
    DIRECTION_CONFIRMING,
    OFF_ROUTE,
    ON_ROUTE,
    ARRIVED,
}

internal enum class NotificationActionKind {
    ON_DEMAND,
    RETURN,
    SHAKE_MARK,
}

internal data class GuideStatusValues(
    val ribbon: RouteRibbonState?,
    val waiting: Boolean = false,
    val startupPending: Boolean = false,
    val waitingDistanceMeters: Double? = null,
    val enteredRoute: Boolean = true,
    val approachDistanceMeters: Double? = null,
    val approachBearingDegrees: Double? = null,
    val returnAvailable: Boolean = false,
    val returnGuideBearingDegrees: Double? = null,
    val returnGuideStraightMeters: Int? = null,
    val returnGuideCompass: Compass8? = null,
    val magneticDeclinationDegrees: Double? = null,
    val arrived: Boolean = false,
    val arrivedAtStart: Boolean = false,
    val elapsedMillis: Long? = null,
    val walkedMeters: Double? = null,
    val routeName: String? = null,
)

internal data class GuideText(
    val resourceId: Int,
    val arguments: List<Any> = emptyList(),
)

internal data class GuideStatusPresentation(
    val kind: GuideStatusKind,
    val summary: GuideText,
    val directionLabel: String? = null,
    val nextTurn: GuideText? = null,
    val offRouteDistance: GuideText? = null,
    val remaining: GuideText? = null,
    val auxiliary: GuideText? = null,
    val returnPrompt: GuideText? = null,
    val nextTurnValue: GuideText? = null,
    val nextTurnSide: RibbonTurnSide? = null,
    val offRouteValue: GuideText? = null,
    val remainingSubject: GuideText? = null,
    val remainingDistance: GuideText? = null,
    val remainingEta: GuideText? = null,
    val waitingDistance: GuideText? = null,
    val approachDistance: GuideText? = null,
    val approachDirection: GuideText? = null,
    val approachNotification: GuideText? = null,
    val nextTurnMissing: GuideText? = null,
    val arrivedAtStart: Boolean = false,
    val arrivedWalked: GuideText? = null,
    val arrivedElapsed: GuideText? = null,
    val arrivedRouteName: String? = null,
) {
    val notificationContent: GuideText
        get() = when (kind) {
            GuideStatusKind.ARRIVED -> GuideText(R.string.guide_arrived_notification_content)
            GuideStatusKind.APPROACHING -> requireNotNull(approachNotification)
            else -> returnPrompt ?: remaining ?: requireNotNull(auxiliary)
        }
}

internal data class PeriodicToneSelection(
    val enabled: Boolean,
    val intervalSeconds: Long,
    val mode: NavigationPreferences.PeriodicVoiceMode,
    val buttonLabel: GuideText,
)

/** Pure status copy and formatting shared by the guide screen and notification. */
internal object GuideStatusText {
    fun present(values: GuideStatusValues): GuideStatusPresentation {
        val state = values.ribbon
        val kind = when {
            values.arrived -> GuideStatusKind.ARRIVED
            !values.enteredRoute || values.waiting -> GuideStatusKind.APPROACHING
            values.startupPending || state == null || state.direction == ProgressDirection.UNKNOWN ->
                GuideStatusKind.DIRECTION_CONFIRMING
            state.offRoute -> GuideStatusKind.OFF_ROUTE
            else -> GuideStatusKind.ON_ROUTE
        }

        if (kind == GuideStatusKind.ARRIVED) {
            return GuideStatusPresentation(
                kind = kind,
                summary = GuideText(
                    if (values.arrivedAtStart) R.string.guide_arrived_at_start else R.string.guide_arrived,
                ),
                arrivedAtStart = values.arrivedAtStart,
                arrivedWalked = values.walkedMeters
                    ?.takeIf { it.isFinite() && it >= 0.0 }
                    ?.let(::formatDistance),
                arrivedElapsed = values.elapsedMillis?.let(::formatElapsed),
                arrivedRouteName = values.routeName?.trim()?.takeIf(String::isNotEmpty),
            )
        }

        if (kind == GuideStatusKind.APPROACHING) {
            val availableDistance = (values.approachDistanceMeters ?: values.waitingDistanceMeters)
                ?.takeIf { it.isFinite() && it >= 0.0 }
                ?.let(::formatDistance)
            val distance = availableDistance ?: GuideText(R.string.guide_value_unavailable)
            val direction = values.approachBearingDegrees
                ?.let(::cardinalDirection)
                ?.takeIf { it.resourceId != 0 }
                ?: GuideText(R.string.guide_value_unavailable)
            return GuideStatusPresentation(
                kind = kind,
                summary = GuideText(R.string.guide_status_approaching),
                approachDistance = distance,
                approachDirection = direction,
                approachNotification = GuideText(R.string.guide_approach_notification_content, listOf(distance)),
                waitingDistance = availableDistance,
            )
        }
        if (kind == GuideStatusKind.DIRECTION_CONFIRMING) {
            val remaining = state?.let(::remainingParts)
            return GuideStatusPresentation(
                kind = kind,
                summary = GuideText(R.string.guide_status_direction_confirming),
                auxiliary = GuideText(R.string.guide_direction_confirming_hint),
                remaining = remaining?.line,
                remainingSubject = GuideText(R.string.guide_confirming_destination_label),
                remainingDistance = remaining?.distance ?: GuideText(R.string.guide_value_unavailable),
                remainingEta = remaining?.eta ?: GuideText(R.string.guide_value_unavailable),
            )
        }

        val ribbon = requireNotNull(state)
        val directionLabel = GuidancePhrases.routeDirectionLabel(
            ribbon.direction,
            ribbon.closedRoute,
            when (ribbon.roundTripLeg) {
                RibbonRoundTripLeg.RETURN -> true
                RibbonRoundTripLeg.OUTBOUND -> false
                null -> null
            },
        )
        val remaining = remainingParts(ribbon)
        if (kind == GuideStatusKind.OFF_ROUTE) {
            val distance = ribbon.perpendicularDistanceMeters.roundToInt()
            return GuideStatusPresentation(
                kind = kind,
                summary = GuideText(R.string.guide_status_off_route, listOf(distance)),
                offRouteDistance = GuideText(R.string.guide_off_route_distance, listOf(distance)),
                remaining = remaining.line,
                returnPrompt = if (values.returnAvailable) GuideText(R.string.guide_status_return_prompt) else null,
                offRouteValue = GuideText(R.string.guide_off_route_value, listOf(distance)),
                remainingSubject = remaining.subjectText,
                remainingDistance = remaining.distance,
                remainingEta = remaining.eta,
            )
        }

        val turn = ribbon.nextTurn
        return GuideStatusPresentation(
            kind = kind,
            summary = if (turn == null) {
                GuideText(R.string.guide_status_on_route)
            } else {
                GuideText(
                    R.string.guide_status_on_route_turn,
                    listOf(
                        formatDistance(turn.distanceMeters),
                        directionResource(turn.side),
                    ),
                )
            },
            directionLabel = directionLabel,
            nextTurn = turn?.let {
                GuideText(
                    R.string.guide_next_turn,
                    listOf(
                        if (it.side == RibbonTurnSide.LEFT) "←" else "→",
                        formatDistance(it.distanceMeters),
                        directionResource(it.side),
                    ),
                )
            },
            remaining = remaining.line,
            nextTurnValue = turn?.let {
                GuideText(
                    R.string.guide_next_turn_value,
                    listOf(formatDistance(it.distanceMeters), directionResource(it.side)),
                )
            },
            nextTurnSide = turn?.side,
            nextTurnMissing = if (turn == null) GuideText(R.string.guide_next_turn_none) else null,
            remainingSubject = remaining.subjectText,
            remainingDistance = remaining.distance,
            remainingEta = remaining.eta,
        )
    }

    private fun cardinalDirection(bearingDegrees: Double): GuideText? {
        if (!bearingDegrees.isFinite()) return null
        val labels = listOf(
            R.string.guide_approach_north,
            R.string.guide_approach_northeast,
            R.string.guide_approach_east,
            R.string.guide_approach_southeast,
            R.string.guide_approach_south,
            R.string.guide_approach_southwest,
            R.string.guide_approach_west,
            R.string.guide_approach_northwest,
        )
        val index = (((bearingDegrees + 22.5) / 45.0).toInt() % labels.size + labels.size) % labels.size
        return GuideText(labels[index])
    }

    fun waitingDistanceMeters(result: GuideResult): Double? {
        if (!result.nextState.waitingForRoute) return null
        if (result.reason.rule != "waiting.enter" && result.reason.rule != "waiting.for-route") return null
        return result.reason.details["distanceMeters"]
            ?.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it >= 0.0 }
    }

    fun retainWaitingDistance(
        previousMeters: Double?,
        waiting: Boolean,
        latestMeters: Double?,
    ): Double? = when {
        !waiting -> null
        latestMeters != null -> latestMeters
        else -> previousMeters
    }

    fun shouldUpdateNotification(
        previousTitle: String?,
        previousContent: String?,
        title: String,
        content: String,
        previousReturnAction: Boolean = false,
        returnAction: Boolean = false,
        previousStatusKind: GuideStatusKind? = null,
        statusKind: GuideStatusKind? = null,
    ): Boolean = previousTitle != title || previousContent != content ||
        previousReturnAction != returnAction || previousStatusKind != statusKind

    fun notificationActionKinds(returnAvailable: Boolean, imuEnabled: Boolean): List<NotificationActionKind> = buildList {
        add(NotificationActionKind.ON_DEMAND)
        if (returnAvailable) add(NotificationActionKind.RETURN)
        if (imuEnabled) add(NotificationActionKind.SHAKE_MARK)
    }

    fun toneSelection(intervalSeconds: Long): PeriodicToneSelection {
        val interval = intervalSeconds.takeIf { it in TONE_INTERVALS } ?: 0L
        val enabled = interval > 0L
        return PeriodicToneSelection(
            enabled = enabled,
            intervalSeconds = interval,
            mode = if (enabled) NavigationPreferences.PeriodicVoiceMode.TONE else NavigationPreferences.PeriodicVoiceMode.OFF,
            buttonLabel = if (enabled) {
                GuideText(R.string.guide_tone_button_enabled, listOf((interval / 60L).toInt()))
            } else {
                GuideText(R.string.guide_tone_button_disabled)
            },
        )
    }

    fun formatDistance(meters: Double): GuideText {
        val finiteMeters = meters.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
        val roundedMeters = (floor(finiteMeters / 10.0 + 0.5) * 10.0).coerceAtLeast(10.0)
        return if (roundedMeters < 1_000.0) {
            GuideText(R.string.guide_distance_meters, listOf(roundedMeters.toInt()))
        } else {
            val kilometerTenths = floor(roundedMeters / 100.0).toInt()
            GuideText(
                R.string.guide_distance_kilometers,
                listOf(String.format(Locale.US, "%.1f", kilometerTenths / 10.0)),
            )
        }
    }

    private fun remainingParts(ribbon: RouteRibbonState): RemainingParts {
        val subject = when {
            ribbon.targetKind != null -> {
                val kind = ribbon.targetLabelKind ?: when (ribbon.targetKind) {
                    TargetKind.NEXT_SUMMIT -> TargetLabelKind.ELEVATION_PEAK
                    TargetKind.DESTINATION -> TargetLabelKind.DESTINATION
                }
                GuidancePhrases.targetSubject(kind, ribbon.targetName)
            }
            ribbon.roundTripLeg == RibbonRoundTripLeg.RETURN -> GuidancePhrases.targetSubject(TargetLabelKind.START, null)
            else -> GuidancePhrases.targetSubject(TargetLabelKind.DESTINATION, null)
        }
        val distance = formatDistance(ribbon.targetRemainingMeters ?: ribbon.remainingDistanceMeters)
        val seconds = ribbon.targetRemainingSeconds
        val eta = formatEta(seconds)
        return RemainingParts(
            subject = subject,
            distance = distance,
            eta = eta,
        )
    }

    private fun formatEta(seconds: Double?): GuideText? {
        if (seconds == null || !seconds.isFinite()) return null
        if (seconds < 30.0) return GuideText(R.string.guide_eta_under_minute)
        val minutes = seconds / 60.0
        val roundedMinutes = floor(minutes + 0.5).toInt()
        if (minutes < 10.0) return GuideText(R.string.guide_eta_minutes, listOf(roundedMinutes))
        val roundedFiveMinutes = (floor(minutes / 5.0 + 0.5) * 5.0).toInt()
        val hours = roundedFiveMinutes / 60
        val remainder = roundedFiveMinutes % 60
        return when {
            hours <= 0 -> GuideText(R.string.guide_eta_minutes, listOf(roundedFiveMinutes))
            remainder == 0 -> GuideText(R.string.guide_eta_hours, listOf(hours))
            else -> GuideText(R.string.guide_eta_hours_minutes, listOf(hours, remainder))
        }
    }

    private fun formatElapsed(milliseconds: Long): GuideText {
        if (milliseconds < 60_000L) return GuideText(R.string.guide_eta_under_minute)
        val roundedMinutes = (milliseconds / 60_000.0 + 0.5).toInt().coerceAtLeast(1)
        val hours = roundedMinutes / 60
        val remainder = roundedMinutes % 60
        return when {
            hours <= 0 -> GuideText(R.string.guide_eta_minutes, listOf(roundedMinutes))
            remainder == 0 -> GuideText(R.string.guide_eta_hours, listOf(hours))
            else -> GuideText(R.string.guide_eta_hours_minutes, listOf(hours, remainder))
        }
    }

    private data class RemainingParts(
        val subject: String,
        val distance: GuideText,
        val eta: GuideText?,
    ) {
        val line: GuideText
            get() = if (eta == null) {
                GuideText(R.string.guide_remaining_distance, listOf(subject, distance))
            } else {
                GuideText(R.string.guide_remaining_distance_eta, listOf(subject, distance, eta))
            }

        val subjectText: GuideText
            get() = GuideText(R.string.guide_remaining_subject, listOf(subject))
    }

    private fun directionResource(side: RibbonTurnSide): GuideText = when (side) {
        RibbonTurnSide.LEFT -> GuideText(R.string.guide_direction_left)
        RibbonTurnSide.RIGHT -> GuideText(R.string.guide_direction_right)
    }

    private val TONE_INTERVALS = setOf(60L, 180L, 300L, 600L)
}

internal fun arrivalElapsedMillis(sessionStart: Long?, arrivalTimestamp: Long): Long? =
    sessionStart?.let { start -> (arrivalTimestamp - start).coerceAtLeast(0L) }

internal fun shouldAcceptReturnRequest(lastAcceptedAtMillis: Long?, nowMillis: Long): Boolean =
    lastAcceptedAtMillis == null ||
        (nowMillis >= lastAcceptedAtMillis && nowMillis - lastAcceptedAtMillis >= RETURN_REQUEST_DEBOUNCE_MILLIS)

private const val RETURN_REQUEST_DEBOUNCE_MILLIS = 1_500L
