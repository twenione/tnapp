package com.trailnav.app

import com.trailnav.core.Engine
import com.trailnav.core.GeoPoint
import com.trailnav.core.GuideConfig
import com.trailnav.core.GuideResult
import com.trailnav.core.GuideState
import com.trailnav.core.Guidance
import com.trailnav.core.RouteModel
import com.trailnav.core.SensorFrame
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArrivalStatusTest {
    @Test
    fun actualEngineOneWayAndRoundTripArrivalsRemainArrivedForThreeLaterFrames() {
        listOf(false, true).forEach { roundTrip ->
            val trace = actualArrival(roundTrip)
            val arrivalIndex = trace.indexOfFirst { it.result.nextState.arrived }
            assertTrue(arrivalIndex > 0, "roundTrip=$roundTrip did not reach an arrival frame")
            val arrival = trace[arrivalIndex]
            assertEquals(if (roundTrip) Guidance.ArrivedAtStart else Guidance.Arrived, arrival.result.guidance)
            assertTrue(trace.take(arrivalIndex).none { it.result.nextState.arrived })

            var elapsedAtFirstArrival: Long? = null
            val arrivalAndLater = trace.drop(arrivalIndex)
            val presentations = arrivalAndLater.map { observed ->
                if (elapsedAtFirstArrival == null) {
                    elapsedAtFirstArrival = arrivalElapsedMillis(
                        observed.result.nextState.sessionStartTimestamp,
                        observed.timestampMillis,
                    )
                }
                GuideStatusText.present(
                    GuideStatusValues(
                        ribbon = null,
                        arrived = observed.result.nextState.arrived,
                        arrivedAtStart = observed.result.nextState.arrived &&
                            observed.result.nextState.route.roundTripTurnaroundMeters != null,
                        elapsedMillis = elapsedAtFirstArrival,
                    ),
                )
            }
            assertEquals(4, presentations.size, "arrival frame plus three later engine frames")
            presentations.forEach { assertEquals(GuideStatusKind.ARRIVED, it.kind) }
            val expectedSummary = if (roundTrip) "출발지에 도착했어요" else "도착했어요"
            assertEquals(expectedSummary, render(presentations.first().summary))
            assertTrue(presentations.all { render(it.summary) == expectedSummary })
            assertEquals(
                TestStrings.text("guide_arrived_notification_content"),
                render(presentations.first().notificationContent),
            )
            assertTrue(presentations.all { render(it.summary) == render(presentations.first().summary) })
            assertTrue(
                GuideStatusText.shouldUpdateNotification(
                    previousTitle = expectedSummary,
                    previousContent = render(presentations.first().notificationContent),
                    title = render(presentations.last().summary),
                    content = render(presentations.last().notificationContent),
                    previousStatusKind = GuideStatusKind.ARRIVED,
                    statusKind = GuideStatusKind.ARRIVED,
                ).not(),
            )
        }
    }

    @Test
    fun arrivalHasPriorityAndNamesElapsedTimeAtMinuteGranularity() {
        val presentation = GuideStatusText.present(
            GuideStatusValues(
                ribbon = ribbon(offRoute = true),
                waiting = true,
                startupPending = true,
                arrived = true,
                arrivedAtStart = false,
                elapsedMillis = 12 * 60_000L,
            ),
        )
        assertEquals(GuideStatusKind.ARRIVED, presentation.kind)
        assertEquals("도착했어요", render(presentation.summary))
        assertEquals("12분", render(presentation.arrivedElapsed!!))
        assertEquals("1분 미만", render(arrivedElapsed(59_999L)))
        assertEquals("1분", render(arrivedElapsed(60_000L)))
        assertEquals("1시간", render(arrivedElapsed(60 * 60_000L)))
        assertEquals("1시간 52분", render(arrivedElapsed(112 * 60_000L)))
        assertEquals("출발지에 도착했어요", render(GuideStatusText.present(
            GuideStatusValues(ribbon = null, arrived = true, arrivedAtStart = true),
        ).summary))
    }

    @Test
    fun arrivalCarriesWalkedDistanceAndActiveRouteName() {
        val presentation = GuideStatusText.present(
            GuideStatusValues(
                ribbon = null,
                arrived = true,
                walkedMeters = 1_234.0,
                elapsedMillis = 60_000L,
                routeName = "강변 코스",
            ),
        )
        assertEquals("1.2 km", render(assertNotNull(presentation.arrivedWalked)))
        assertEquals("강변 코스", presentation.arrivedRouteName)
        assertEquals("1분", render(assertNotNull(presentation.arrivedElapsed)))
    }

    @Test
    fun elapsedFunctionHandlesMissingAndNegativeDurationsAndWalkedDistanceIsShared() {
        assertEquals(4_000L, arrivalElapsedMillis(1_000L, 5_000L))
        assertNull(arrivalElapsedMillis(null, 5_000L))
        assertEquals(0L, arrivalElapsedMillis(5_000L, 1_000L))

        val progress = RouteProgressState(
            totalMeters = 1_000.0,
            progressMeters = 600.0,
            startMeters = 400.0,
            turnaroundMeters = null,
            marks = emptyList(),
        )
        assertEquals(200.0, walkedMeters(progress))
        assertEquals(GuideStatusText.formatDistance(walkedMeters(progress)), progressWalkedText(progress).arguments.first())
    }

    @Test
    fun notificationKindChangeInvalidatesAnOtherwiseIdenticalNotification() {
        assertTrue(
            GuideStatusText.shouldUpdateNotification(
                previousTitle = "같은 제목",
                previousContent = "같은 내용",
                title = "같은 제목",
                content = "같은 내용",
                previousStatusKind = GuideStatusKind.ON_ROUTE,
                statusKind = GuideStatusKind.ARRIVED,
            ),
        )
        assertFalse(
            GuideStatusText.shouldUpdateNotification(
                previousTitle = "같은 제목",
                previousContent = "같은 내용",
                title = "같은 제목",
                content = "같은 내용",
                previousStatusKind = GuideStatusKind.ARRIVED,
                statusKind = GuideStatusKind.ARRIVED,
            ),
        )
    }

    private data class ObservedFrame(val result: GuideResult, val timestampMillis: Long)

    private fun actualArrival(roundTrip: Boolean): List<ObservedFrame> {
        val xml = """<gpx><trk><trkseg><trkpt lat="37.0" lon="127.0"/><trkpt lat="37.0" lon="127.004"/></trkseg></trk></gpx>"""
        val config = GuideConfig(
            roundTripEnabled = roundTrip,
            minimumSessionSecondsBeforeArrival = 0.0,
            sunsetEnabled = false,
            sunriseEnabled = false,
        )
        val imported = RouteModel.fromGpx(xml, config)
        val reference = if (roundTrip) imported.roundTrip(config) else imported
        var state = GuideState.starting(imported, config)
        val frames = mutableListOf<ObservedFrame>()
        val sampleCount = ceil(reference.totalLengthMeters / 2.0).toInt()
        var arrivalLocation: SensorFrame? = null
        for (index in 0..sampleCount) {
            val progress = min(index * 2.0, reference.totalLengthMeters)
            val sensorFrame = frameAt(reference, progress, index * 1_000L)
            val result = Engine.guide(state, sensorFrame, config)
            state = result.nextState
            frames += ObservedFrame(result, sensorFrame.timestamp)
            if (result.nextState.arrived) {
                arrivalLocation = sensorFrame
                break
            }
        }
        val endpoint = assertNotNull(arrivalLocation, "roundTrip=$roundTrip engine did not arrive")
        repeat(3) { offset ->
            val repeated = endpoint.copy(timestamp = endpoint.timestamp + (offset + 1L) * 1_000L)
            val result = Engine.guide(state, repeated, config)
            state = result.nextState
            frames += ObservedFrame(result, repeated.timestamp)
        }
        return frames
    }

    private fun frameAt(route: RouteModel, progressMeters: Double, timestampMillis: Long): SensorFrame {
        val index = route.cumulativeMeters.indexOfLast { it <= progressMeters }
            .coerceIn(0, route.points.lastIndex - 1)
        val startMeters = route.cumulativeMeters[index]
        val endMeters = route.cumulativeMeters[index + 1]
        val fraction = ((progressMeters - startMeters) / (endMeters - startMeters)).coerceIn(0.0, 1.0)
        val start = route.points[index]
        val end = route.points[index + 1]
        val east = start.east + (end.east - start.east) * fraction
        val north = start.north + (end.north - start.north) * fraction
        val origin: GeoPoint = route.sourcePoints.first()
        return SensorFrame(
            timestamp = timestampMillis,
            lat = origin.lat + Math.toDegrees(north / EARTH_RADIUS_METERS),
            lon = origin.lon + Math.toDegrees(east / (EARTH_RADIUS_METERS * cos(Math.toRadians(origin.lat)))),
            accuracy = 3f,
            speed = 2f,
            gpsBearing = null,
        )
    }

    private fun arrivedElapsed(millis: Long): GuideText = GuideStatusText.present(
        GuideStatusValues(ribbon = null, arrived = true, elapsedMillis = millis),
    ).arrivedElapsed!!

    private fun ribbon(offRoute: Boolean) = RouteRibbonState(
        perpendicularDistanceMeters = 45.0,
        signedOffsetMeters = -45.0,
        direction = com.trailnav.core.ProgressDirection.FORWARD,
        offRoute = offRoute,
        enterBandMeters = 25.0,
        exitBandMeters = 15.0,
        accuracyRadiusMeters = 5.0,
        remainingDistanceMeters = 1_000.0,
    )

    private fun render(value: GuideText): String = TestStrings.text(
        resourceName(value.resourceId),
        *value.arguments.map { argument -> if (argument is GuideText) render(argument) else argument }.toTypedArray(),
    )

    private fun resourceName(resourceId: Int): String = when (resourceId) {
        R.string.guide_arrived -> "guide_arrived"
        R.string.guide_arrived_at_start -> "guide_arrived_at_start"
        R.string.guide_arrived_notification_content -> "guide_arrived_notification_content"
        R.string.guide_eta_under_minute -> "guide_eta_under_minute"
        R.string.guide_eta_minutes -> "guide_eta_minutes"
        R.string.guide_eta_hours -> "guide_eta_hours"
        R.string.guide_eta_hours_minutes -> "guide_eta_hours_minutes"
        R.string.guide_distance_meters -> "guide_distance_meters"
        R.string.guide_distance_kilometers -> "guide_distance_kilometers"
        else -> error("Unknown Android string resource: $resourceId")
    }

    private companion object {
        const val EARTH_RADIUS_METERS = 6_371_008.8
    }
}
