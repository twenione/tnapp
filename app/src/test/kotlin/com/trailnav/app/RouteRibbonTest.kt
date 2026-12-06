package com.trailnav.app

import com.trailnav.core.GeoPoint
import com.trailnav.core.GuideConfig
import com.trailnav.core.GuideState
import com.trailnav.core.ProgressDirection
import com.trailnav.core.RouteModel
import com.trailnav.core.RouteTargetEstimate
import com.trailnav.core.TargetLabelKind
import com.trailnav.core.TargetKind
import com.trailnav.core.guide
import kotlin.math.cos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RouteRibbonTest {
    @Test
    fun snapshotCarriesDistanceDirectionOffRouteAccuracyAndRemainingDistance() {
        val route = route()
        val config = GuideConfig(offRouteEnterDwellSeconds = 0.0)
        val first = location(eastMeters = 0.0, accuracy = 7f, latitude = 10.00020)
        val current = location(eastMeters = 32.0, accuracy = 7f, latitude = 10.00035)
        val firstResult = guide(GuideState.initial(route), first.toSensorFrame(), config)
        val result = guide(
            firstResult.nextState,
            current.toSensorFrame(),
            config,
        )

        val ribbon = RouteRibbonCalculator.calculate(current, result, route, config)!!
        assertEquals(ProgressDirection.FORWARD, ribbon.direction)
        assertTrue(ribbon.offRoute)
        assertEquals(32.0, ribbon.perpendicularDistanceMeters, 1.0)
        assertEquals(32.0, kotlin.math.abs(ribbon.signedOffsetMeters), 1.0)
        assertEquals(7.0, ribbon.accuracyRadiusMeters, 0.001)
        assertEquals(config.offRouteEnterDistMeters, ribbon.enterBandMeters, 0.001)
        assertEquals(config.offRouteExitDistMeters, ribbon.exitBandMeters, 0.001)
        assertTrue(ribbon.remainingDistanceMeters in 40.0..80.0)
    }

    @Test
    fun calculatorCarriesAnOptionalRouteTargetWithoutChangingExistingCalls() {
        val route = route()
        val config = GuideConfig()
        val location = location(eastMeters = 5.0, accuracy = 4f)
        val result = guide(GuideState.initial(route), location.toSensorFrame(), config)
        val target = RouteTargetEstimate(
            kind = TargetKind.NEXT_SUMMIT,
            source = "test",
            remainingMeters = 850.0,
            remainingSeconds = 600.0,
            correction = 1.0,
            correctionActive = false,
            slopeSource = "flat",
            labelKind = TargetLabelKind.NAMED_WAYPOINT,
            name = "바라산",
        )

        val withTarget = RouteRibbonCalculator.calculate(location, result, route, config, target)!!
        assertEquals(TargetKind.NEXT_SUMMIT, withTarget.targetKind)
        assertEquals(850.0, withTarget.targetRemainingMeters)
        assertEquals(TargetLabelKind.NAMED_WAYPOINT, withTarget.targetLabelKind)
        assertEquals("바라산", withTarget.targetName)

        val withoutTarget = RouteRibbonCalculator.calculate(location, result, route, config)!!
        assertNull(withoutTarget.targetKind)
        assertNull(withoutTarget.targetRemainingMeters)
    }

    @Test
    fun calculatorDerivesRoundTripLegFromEngineStateAndKeepsInactiveRoutesNull() {
        val config = GuideConfig(roundTripEnabled = true)
        val roundTripRoute = route().copy(roundTripTurnaroundMeters = 100.0)
        val location = location(eastMeters = 5.0, accuracy = 4f)
        val outboundResult = guide(GuideState.initial(roundTripRoute), location.toSensorFrame(), config)
        val outbound = RouteRibbonCalculator.calculate(location, outboundResult, roundTripRoute, config)!!
        val returnResult = outboundResult.copy(
            nextState = outboundResult.nextState.copy(roundTripOnReturnLeg = true),
        )
        val returning = RouteRibbonCalculator.calculate(location, returnResult, roundTripRoute, config)!!
        val ordinaryRoute = route()
        val ordinaryResult = guide(GuideState.initial(ordinaryRoute), location.toSensorFrame(), GuideConfig())
        val ordinary = RouteRibbonCalculator.calculate(location, ordinaryResult, ordinaryRoute, GuideConfig())!!

        assertEquals(RibbonRoundTripLeg.OUTBOUND, outbound.roundTripLeg)
        assertEquals(RibbonRoundTripLeg.RETURN, returning.roundTripLeg)
        assertNull(ordinary.roundTripLeg)
    }

    @Test
    fun ribbonDistanceLabelUsesTargetSubjectAndFallsBackToDestinationDistance() {
        val state = RouteRibbonState(
            perpendicularDistanceMeters = 0.0,
            signedOffsetMeters = 0.0,
            direction = ProgressDirection.FORWARD,
            offRoute = false,
            enterBandMeters = 25.0,
            exitBandMeters = 15.0,
            accuracyRadiusMeters = 5.0,
            remainingDistanceMeters = 2_000.0,
        )

        assertEquals(
            "다음 정상까지 850m",
            ribbonDistanceLabel(state.copy(targetKind = TargetKind.NEXT_SUMMIT, targetRemainingMeters = 850.0)),
        )
        assertEquals(
            "도착지까지 1234m",
            ribbonDistanceLabel(state.copy(targetKind = TargetKind.DESTINATION, targetRemainingMeters = 1_234.4)),
        )
        assertEquals("도착지까지 2000m", ribbonDistanceLabel(state))
        assertEquals(
            "바라산까지 850m",
            ribbonDistanceLabel(state.copy(
                targetKind = TargetKind.NEXT_SUMMIT,
                targetRemainingMeters = 850.0,
                targetLabelKind = TargetLabelKind.NAMED_WAYPOINT,
                targetName = "바라산",
            )),
        )
        assertEquals(
            "다음 경유지까지 840m",
            ribbonDistanceLabel(state.copy(
                targetKind = TargetKind.NEXT_SUMMIT,
                targetRemainingMeters = 840.0,
                targetLabelKind = TargetLabelKind.UNNAMED_WAYPOINT,
            )),
        )
        assertEquals(
            "다음 정상까지 830m",
            ribbonDistanceLabel(state.copy(
                targetKind = TargetKind.NEXT_SUMMIT,
                targetRemainingMeters = 830.0,
                targetLabelKind = TargetLabelKind.ELEVATION_PEAK,
            )),
        )
        assertEquals(
            "출발지까지 2000m",
            ribbonDistanceLabel(state.copy(roundTripLeg = RibbonRoundTripLeg.RETURN)),
        )
        assertEquals("왕복 · 가는 길", roundTripLegLabel(state.copy(roundTripLeg = RibbonRoundTripLeg.OUTBOUND)))
        assertEquals("왕복 · 오는 길", roundTripLegLabel(state.copy(roundTripLeg = RibbonRoundTripLeg.RETURN)))
        assertNull(roundTripLegLabel(state))
    }

    @Test
    fun changingEnterAndExitConfigChangesRibbonBandWidths() {
        val route = route()
        val location = location(eastMeters = 8.0, accuracy = 4f)
        val baseConfig = GuideConfig(offRouteEnterDistMeters = 25.0, offRouteExitDistMeters = 15.0)
        val changedConfig = GuideConfig(offRouteEnterDistMeters = 40.0, offRouteExitDistMeters = 10.0)
        val baseResult = guide(GuideState.initial(route), location.toSensorFrame(), baseConfig)
        val changedResult = guide(GuideState.initial(route), location.toSensorFrame(), changedConfig)

        val base = RouteRibbonCalculator.calculate(location, baseResult, route, baseConfig)!!
        val changed = RouteRibbonCalculator.calculate(location, changedResult, route, changedConfig)!!
        assertEquals(25.0, base.enterBandMeters, 0.001)
        assertEquals(15.0, base.exitBandMeters, 0.001)
        assertEquals(40.0, changed.enterBandMeters, 0.001)
        assertEquals(10.0, changed.exitBandMeters, 0.001)
        assertEquals(base.perpendicularDistanceMeters, changed.perpendicularDistanceMeters, 0.5)
    }

    @Test
    fun inBandPointIsRepresentedAsCenterSideWithAccuracyRadius() {
        val route = route()
        val config = GuideConfig()
        val location = location(eastMeters = 5.0, accuracy = 18f)
        val result = guide(GuideState.initial(route), location.toSensorFrame(), config)
        val ribbon = RouteRibbonCalculator.calculate(location, result, route, config)!!

        // East is the right side of a northbound route.
        assertEquals(RibbonSide.RIGHT, ribbon.side)
        assertTrue(!ribbon.offRoute)
        assertTrue(ribbon.accuracyRadiusMeters > ribbon.perpendicularDistanceMeters)
    }

    @Test
    fun northboundForwardEastOffsetIsRight() {
        val config = GuideConfig(offRouteEnterDwellSeconds = 0.0)
        val ribbon = ribbonAfterTravel(
            route(),
            location(eastMeters = 0.0, accuracy = 18f, latitude = 10.00020),
            location(eastMeters = 5.0, accuracy = 18f, latitude = 10.00035),
            config,
        )
        assertEquals(ProgressDirection.FORWARD, ribbon.direction)
        assertTrue(ribbon.signedOffsetMeters > 0.0)
        assertEquals(RibbonSide.RIGHT, ribbon.side)
    }

    @Test
    fun northboundForwardWestOffsetIsLeft() {
        val ribbon = ribbonAfterTravel(
            route(),
            location(eastMeters = 0.0, accuracy = 18f, latitude = 10.00020),
            location(eastMeters = -5.0, accuracy = 18f, latitude = 10.00035),
            GuideConfig(offRouteEnterDwellSeconds = 0.0),
        )
        assertEquals(ProgressDirection.FORWARD, ribbon.direction)
        assertTrue(ribbon.signedOffsetMeters < 0.0)
        assertEquals(RibbonSide.LEFT, ribbon.side)
    }

    @Test
    fun northboundReverseEastOffsetIsLeft() {
        val ribbon = ribbonAfterTravel(
            route(),
            location(eastMeters = 0.0, accuracy = 18f, latitude = 10.00065),
            location(eastMeters = 5.0, accuracy = 18f, latitude = 10.00035),
            GuideConfig(offRouteEnterDwellSeconds = 0.0),
            reverse = true,
        )
        assertEquals(ProgressDirection.REVERSE, ribbon.direction)
        assertTrue(ribbon.signedOffsetMeters < 0.0)
        assertEquals(RibbonSide.LEFT, ribbon.side)
    }

    @Test
    fun northboundReverseWestOffsetIsRight() {
        val ribbon = ribbonAfterTravel(
            route(),
            location(eastMeters = 0.0, accuracy = 18f, latitude = 10.00065),
            location(eastMeters = -5.0, accuracy = 18f, latitude = 10.00035),
            GuideConfig(offRouteEnterDwellSeconds = 0.0),
            reverse = true,
        )
        assertEquals(ProgressDirection.REVERSE, ribbon.direction)
        assertTrue(ribbon.signedOffsetMeters > 0.0)
        assertEquals(RibbonSide.RIGHT, ribbon.side)
    }

    @Test
    fun eastboundNorthIsLeftAndSouthIsRight() {
        val config = GuideConfig(offRouteEnterDwellSeconds = 0.0)
        val eastbound = eastboundRoute()
        val eastboundFirst = location(eastMeters = 10.0, accuracy = 18f, latitude = 10.00035)
        val northOfEastbound = location(
            eastMeters = 30.0,
            accuracy = 18f,
            latitude = 10.00035 + Math.toDegrees(5.0 / EARTH_RADIUS_METERS),
        )
        val eastboundNorth = ribbonAfterTravel(eastbound, eastboundFirst, northOfEastbound, config)
        assertEquals(ProgressDirection.FORWARD, eastboundNorth.direction)
        assertTrue(eastboundNorth.signedOffsetMeters < 0.0)
        assertEquals(RibbonSide.LEFT, eastboundNorth.side)

        val southOfEastbound = location(
            eastMeters = 30.0,
            accuracy = 18f,
            latitude = 10.00035 - Math.toDegrees(5.0 / EARTH_RADIUS_METERS),
        )
        val eastboundSouth = ribbonAfterTravel(eastbound, eastboundFirst, southOfEastbound, config)
        assertEquals(ProgressDirection.FORWARD, eastboundSouth.direction)
        assertTrue(eastboundSouth.signedOffsetMeters > 0.0)
        assertEquals(RibbonSide.RIGHT, eastboundSouth.side)
    }

    @Test
    fun turnaroundBeforeNextOrdinaryTurnIsNotShownToRibbonOrOnDemandVoice() {
        val config = GuideConfig(offRouteEnterDwellSeconds = 0.0)
        val roundTrip = route().roundTrip(config)
        val current = location(eastMeters = 0.0, accuracy = 5f, latitude = 10.00080).copy(timestampMillis = 1_000L)
        val initial = location(eastMeters = 0.0, accuracy = 5f, latitude = 10.00075).copy(timestampMillis = 0L)
        val first = guide(GuideState.initial(roundTrip), initial.toSensorFrame(), config)
        val result = guide(first.nextState, current.toSensorFrame(), config)

        val ribbon = RouteRibbonCalculator.calculate(current, result, roundTrip, config)!!
        assertEquals(ProgressDirection.FORWARD, ribbon.direction)
        assertNull(ribbon.nextTurn)

        val status = com.trailnav.core.routeStatus(result.nextState, config)!!
        assertNull(status.nextTurn)
        val response = GuidancePhrases.onDemandResponse(status, DistanceTimeMode.Both, hasEnteredRoute = true)
        assertTrue(!response.contains("다음 꺾임은"), response)
        assertTrue(response.contains("다음 꺾임 정보가 없습니다"), response)
    }

    @Test
    fun signedOffsetAndPointScreenDirectionUseTheSameSideText() {
        val rightOfCenter = RouteRibbonState(
            perpendicularDistanceMeters = 10.0,
            signedOffsetMeters = 12.0,
            direction = ProgressDirection.FORWARD,
            offRoute = false,
            enterBandMeters = 25.0,
            exitBandMeters = 15.0,
            accuracyRadiusMeters = 5.0,
            remainingDistanceMeters = 100.0,
        )
        val leftOfCenter = rightOfCenter.copy(signedOffsetMeters = -12.0)

        // RouteRibbonView draws pointX = centerX + signedOffsetMeters * scale.
        assertEquals(RibbonSide.RIGHT, rightOfCenter.side)
        assertEquals(RibbonSide.LEFT, leftOfCenter.side)
    }

    @Test
    fun ribbonExposesNextTurnFromCompiledRouteStatus() {
        val route = RouteModel.fromGpx("""
            <gpx><trk><trkseg>
              <trkpt lat="10.000000" lon="20.000000"/>
              <trkpt lat="10.000000" lon="20.001000"/>
              <trkpt lat="10.001000" lon="20.001000"/>
            </trkseg></trk></gpx>
        """.trimIndent())
        val config = GuideConfig(offRouteEnterDwellSeconds = 0.0)
        val location = TrailLocation(0L, 10.000000, 20.0001, 5f, 1f, 90f, "test")
        val result = guide(GuideState.initial(route), location.toSensorFrame(), config)
        val ribbon = RouteRibbonCalculator.calculate(location, result, route, config)
        assertEquals(route.turns.firstOrNull()?.side?.name, ribbon?.nextTurn?.side?.name)
    }

    private fun route(): RouteModel = RouteModel.fromGpx(
        """<gpx><trk><trkseg>
            <trkpt lat="10.000000" lon="20.000000"/>
            <trkpt lat="10.000500" lon="20.000000"/>
            <trkpt lat="10.001000" lon="20.000000"/>
        </trkseg></trk></gpx>""".trimIndent(),
    )

    private fun location(eastMeters: Double, accuracy: Float, latitude: Double = 10.00035): TrailLocation {
        val lat = latitude
        val lon = 20.0 + Math.toDegrees(eastMeters / (EARTH_RADIUS_METERS * cos(Math.toRadians(lat))))
        return TrailLocation(40_000L, lat, lon, accuracy, 1f, 0f, "test")
    }

    private fun eastboundRoute(): RouteModel = RouteModel.fromGpx(
        """<gpx><trk><trkseg>
            <trkpt lat="10.000350" lon="20.000000"/>
            <trkpt lat="10.000350" lon="20.000500"/>
            <trkpt lat="10.000350" lon="20.001000"/>
        </trkseg></trk></gpx>""".trimIndent(),
    )

    private fun ribbonAfterTravel(
        route: RouteModel,
        firstLocation: TrailLocation,
        currentLocation: TrailLocation,
        config: GuideConfig,
        reverse: Boolean = false,
    ): RouteRibbonState {
        val first = guide(GuideState.initial(route), firstLocation.copy(timestampMillis = 0L).toSensorFrame(), config)
        val calculated = guide(first.nextState, currentLocation.copy(timestampMillis = 1_000L).toSensorFrame(), config)
        val result = if (reverse) {
            val match = calculated.nextState.lastMatch ?: error("Expected a route match for the reverse-direction probe")
            // Preserve the real calculator projection while selecting the reverse traversal branch.
            calculated.copy(
                nextState = calculated.nextState.copy(
                    direction = ProgressDirection.REVERSE,
                    lastMatch = match.copy(direction = ProgressDirection.REVERSE),
                ),
            )
        } else {
            calculated
        }
        return RouteRibbonCalculator.calculate(currentLocation, result, route, config)
            ?: error("Expected the ribbon calculator to return state")
    }

    private companion object {
        const val EARTH_RADIUS_METERS = 6_371_008.8
    }
}
