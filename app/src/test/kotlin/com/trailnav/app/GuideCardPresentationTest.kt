package com.trailnav.app

import com.trailnav.core.ProgressDirection
import com.trailnav.core.GuideConfig
import com.trailnav.core.GuideState
import com.trailnav.core.SensorFrame
import com.trailnav.core.RouteModel
import com.trailnav.core.TargetKind
import com.trailnav.core.TargetLabelKind
import com.trailnav.core.guide
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuideCardPresentationTest {
    @Test
    fun actualEngineRouteFramePopulatesTheTurnAndRemainingRows() {
        val route = RouteModel.fromGpx(
            """<gpx><trk><trkseg>
                <trkpt lat="37.0" lon="127.0"/>
                <trkpt lat="37.0" lon="127.001"/>
                <trkpt lat="37.001" lon="127.001"/>
            </trkseg></trk></gpx>""".trimIndent(),
        )
        val config = GuideConfig(offRouteEnterDwellSeconds = 0.0)
        val start = TrailLocation(0L, 37.0, 127.0, 3f, 1f, 90f, "test")
        val current = TrailLocation(1_000L, 37.0, 127.00037, 3f, 1f, 90f, "test")
        var state = GuideState.initial(route)
        val startResult = guide(state, start.toSensorFrame(), config)
        state = startResult.nextState
        val currentResult = guide(state, current.toSensorFrame(), config)
        val ribbon = RouteRibbonCalculator.calculate(current, currentResult, route, config)!!
        val presentation = GuideStatusText.present(GuideStatusValues(ribbon = ribbon))

        assertEquals(GuideStatusKind.ON_ROUTE, presentation.kind)
        assertEquals(RibbonTurnSide.LEFT, presentation.nextTurnSide)
        assertEquals("60m 왼쪽", render(presentation.nextTurnValue!!))
        assertEquals("도착지까지", render(presentation.remainingSubject!!))
        assertEquals("170m", render(presentation.remainingDistance!!))
        assertEquals(render(presentation.remaining!!), "도착지까지 ${render(presentation.remainingDistance!!)}")
        assertNull(presentation.remainingEta)
    }

    @Test
    fun onRouteSplitsTurnAndRemainingValuesWithoutChangingExistingRenderedText() {
        val presentation = GuideStatusText.present(
            GuideStatusValues(
                ribbon = ribbon(
                    nextTurn = RibbonNextTurn(64.0, RibbonTurnSide.LEFT),
                    targetRemainingMeters = 5_249.0,
                    targetRemainingSeconds = 6_200.0,
                ),
            ),
        )

        assertEquals("60m 왼쪽", render(presentation.nextTurnValue!!))
        assertEquals(RibbonTurnSide.LEFT, presentation.nextTurnSide)
        assertEquals(
            render(presentation.remaining!!),
            "${render(presentation.remainingSubject!!)} ${render(presentation.remainingDistance!!)} · " +
                "${TestStrings.text("guide_remaining_eta_label")} ${render(presentation.remainingEta!!)}",
        )
        assertEquals(TestStrings.text("guide_status_on_route_turn", "60m", "왼쪽"), render(presentation.summary))
        assertEquals(presentation.remaining, presentation.notificationContent)
    }

    @Test
    fun noTurnAndNamedWaypointWithoutEtaKeepTheIndependentRowsOptional() {
        val presentation = GuideStatusText.present(
            GuideStatusValues(
                ribbon = ribbon(
                    nextTurn = null,
                    targetKind = TargetKind.NEXT_SUMMIT,
                    targetLabelKind = TargetLabelKind.NAMED_WAYPOINT,
                    targetName = "바라산",
                    targetRemainingMeters = 850.0,
                    targetRemainingSeconds = null,
                ),
            ),
        )

        assertNull(presentation.nextTurnValue)
        assertNull(presentation.nextTurnSide)
        assertEquals("바라산까지", render(presentation.remainingSubject!!))
        assertEquals("850m", render(presentation.remainingDistance!!))
        assertNull(presentation.remainingEta)
        assertEquals(render(presentation.remaining!!), "바라산까지 850m")
    }

    @Test
    fun offRouteAndWaitingExposeValuesForTheirMiddleRows() {
        val offRoute = GuideStatusText.present(
            GuideStatusValues(ribbon = ribbon(offRoute = true, distance = 45.4)),
        )
        val waiting = GuideStatusText.present(
            GuideStatusValues(ribbon = null, waiting = true, waitingDistanceMeters = 450.0),
        )

        assertEquals("45m 벗어남", render(offRoute.offRouteValue!!))
        assertEquals(TestStrings.text("guide_off_route_distance", 45), render(offRoute.offRouteDistance!!))
        assertTrue(offRoute.remaining != null)
        assertEquals("450m", render(waiting.approachDistance!!))
        assertEquals(TestStrings.text("guide_status_approaching"), render(waiting.summary))
    }

    @Test
    fun firstEngineFrameAboutFiveHundredTenMetersAwayIsPresentedAsApproaching() {
        val route = RouteModel.fromGpx(
            """<gpx><trk><trkseg><trkpt lat="37.0" lon="127.0"/><trkpt lat="37.0" lon="127.01"/></trkseg></trk></gpx>""",
        )
        val config = GuideConfig(sunsetEnabled = false)
        val result = guide(
            GuideState.initial(route),
            SensorFrame(
                timestamp = 1_000L,
                lat = 37.004587,
                lon = 127.0,
                accuracy = 5f,
                speed = 0f,
                gpsBearing = null,
            ),
            config,
        )
        assertEquals(false, result.nextState.hasEnteredRoute)
        val distance = assertNotNull(result.nextState.lastMatch).distanceMeters
        assertTrue(kotlin.math.abs(distance - 510.0) < 1.0, "distance=$distance")

        val presentation = GuideStatusText.present(
            GuideStatusValues(
                ribbon = null,
                enteredRoute = result.nextState.hasEnteredRoute,
                approachDistanceMeters = distance,
                approachBearingDegrees = 180.0,
            ),
        )
        assertEquals(GuideStatusKind.APPROACHING, presentation.kind)
        assertEquals("510m", render(presentation.approachDistance!!))
        assertEquals("남쪽", render(presentation.approachDirection!!))
    }

    private fun render(value: GuideText): String = TestStrings.text(
        resourceName(value.resourceId),
        *value.arguments.map { argument -> if (argument is GuideText) render(argument) else argument }.toTypedArray(),
    )

    private fun resourceName(resourceId: Int): String = when (resourceId) {
        R.string.guide_status_waiting_distance -> "guide_status_waiting_distance"
        R.string.guide_status_approaching -> "guide_status_approaching"
        R.string.guide_approach_notification_content -> "guide_approach_notification_content"
        R.string.guide_status_on_route_turn -> "guide_status_on_route_turn"
        R.string.guide_status_off_route -> "guide_status_off_route"
        R.string.guide_off_route_distance -> "guide_off_route_distance"
        R.string.guide_next_turn_value -> "guide_next_turn_value"
        R.string.guide_remaining_subject -> "guide_remaining_subject"
        R.string.guide_remaining_distance -> "guide_remaining_distance"
        R.string.guide_remaining_distance_eta -> "guide_remaining_distance_eta"
        R.string.guide_off_route_value -> "guide_off_route_value"
        R.string.guide_distance_meters -> "guide_distance_meters"
        R.string.guide_distance_kilometers -> "guide_distance_kilometers"
        R.string.guide_eta_under_minute -> "guide_eta_under_minute"
        R.string.guide_eta_minutes -> "guide_eta_minutes"
        R.string.guide_eta_hours -> "guide_eta_hours"
        R.string.guide_eta_hours_minutes -> "guide_eta_hours_minutes"
        R.string.guide_direction_left -> "guide_direction_left"
        R.string.guide_direction_right -> "guide_direction_right"
        R.string.guide_status_on_route -> "guide_status_on_route"
        R.string.guide_approach_north -> "guide_approach_north"
        R.string.guide_approach_northeast -> "guide_approach_northeast"
        R.string.guide_approach_east -> "guide_approach_east"
        R.string.guide_approach_southeast -> "guide_approach_southeast"
        R.string.guide_approach_south -> "guide_approach_south"
        R.string.guide_approach_southwest -> "guide_approach_southwest"
        R.string.guide_approach_west -> "guide_approach_west"
        R.string.guide_approach_northwest -> "guide_approach_northwest"
        R.string.guide_value_unavailable -> "guide_value_unavailable"
        else -> error("Unknown Android string resource: $resourceId")
    }

    private fun ribbon(
        offRoute: Boolean = false,
        distance: Double = 45.0,
        nextTurn: RibbonNextTurn? = RibbonNextTurn(64.0, RibbonTurnSide.LEFT),
        targetKind: TargetKind? = TargetKind.DESTINATION,
        targetLabelKind: TargetLabelKind? = TargetLabelKind.DESTINATION,
        targetName: String? = null,
        targetRemainingMeters: Double? = 5_249.0,
        targetRemainingSeconds: Double? = 6_200.0,
    ) = RouteRibbonState(
        perpendicularDistanceMeters = distance,
        signedOffsetMeters = 0.0,
        direction = ProgressDirection.FORWARD,
        offRoute = offRoute,
        enterBandMeters = 25.0,
        exitBandMeters = 15.0,
        accuracyRadiusMeters = 5.0,
        remainingDistanceMeters = 5_249.0,
        nextTurn = nextTurn,
        targetKind = targetKind,
        targetRemainingMeters = targetRemainingMeters,
        targetRemainingSeconds = targetRemainingSeconds,
        targetLabelKind = targetLabelKind,
        targetName = targetName,
    )
}
