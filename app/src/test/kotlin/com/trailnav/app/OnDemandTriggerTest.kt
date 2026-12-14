package com.trailnav.app

import com.trailnav.core.Guidance
import com.trailnav.core.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OnDemandTriggerTest {
    @Test
    fun oneFourSampleImpulseDoesNotTriggerShake() {
        val detector = ShakeDetector(OnDemandConfig())
        assertFalse(detector.onSample(0L, 9.0))
        assertFalse(detector.onSample(10L, 12.0))
        assertFalse(detector.onSample(20L, 11.0))
        assertFalse(detector.onSample(30L, 9.5))
    }

    @Test
    fun walkingLikeSamplesDoNotTriggerAndFourSeparatedPeaksDo() {
        val config = OnDemandConfig()
        assertEquals(true, config.shakeEnabled)
        assertEquals(60_000L, config.shakeCooldownMillis)
        assertEquals(8.0, config.shakeThresholdMetersPerSecondSquared)
        assertEquals(4, config.shakeHitsRequired)
        assertEquals(100L, config.shakePeakMinSeparationMillis)
        assertEquals(1_000L, config.shakeWindowMillis)
        val detector = ShakeDetector(config)
        assertFalse(detector.onSample(0L, 3.0))
        assertFalse(detector.onSample(250L, 6.5))
        assertFalse(detector.onSample(500L, 7.9))
        assertFalse(detector.onSample(750L, 8.0))
        assertFalse(detector.onSample(760L, 8.1))
        assertFalse(detector.onSample(770L, 3.0))
        assertFalse(detector.onSample(900L, 8.3))
        assertFalse(detector.onSample(910L, 3.0))
        assertFalse(detector.onSample(1_050L, 8.1))
        assertFalse(detector.onSample(1_060L, 3.0))
        assertTrue(detector.onSample(1_200L, 8.3))
    }

    @Test
    fun nonContiguousWalkingLikeSamplesDoNotTrigger() {
        val detector = ShakeDetector(OnDemandConfig())
        assertFalse(detector.onSample(0L, 8.0))
        assertFalse(detector.onSample(10L, 3.0))
        assertFalse(detector.onSample(1_001L, 8.0))
        assertFalse(detector.onSample(1_011L, 3.0))
        assertFalse(detector.onSample(2_002L, 8.0))
        assertFalse(detector.onSample(2_012L, 3.0))
        assertFalse(detector.onSample(3_003L, 8.0))
    }

    @Test
    fun onDemandResponseUsesNormalVoicePriority() {
        assertEquals(VoicePriority.NORMAL, onDemandVoicePriority(Guidance.Status("상태")))
    }

    @Test
    fun turnPrioritiesReplaceTheOldFlushPolicy() {
        assertEquals(VoicePriority.TIME_CRITICAL, priorityFor(Guidance.TurnNow(Side.RIGHT, 0), "turn.now", false))
        assertEquals(VoicePriority.NORMAL, priorityFor(Guidance.TurnAhead(20.0, Side.LEFT, 0), "turn.ahead", false))
    }

    @Test
    fun hitsOutsideWindowDoNotCombine() {
        val detector = ShakeDetector(OnDemandConfig(shakeWindowMillis = 700L))
        assertFalse(detector.onSample(0L, 9.0))
        assertFalse(detector.onSample(10L, 3.0))
        assertFalse(detector.onSample(701L, 9.0))
        assertFalse(detector.onSample(711L, 3.0))
        assertFalse(detector.onSample(1_402L, 9.0))
        assertFalse(detector.onSample(1_412L, 3.0))
        assertFalse(detector.onSample(2_103L, 9.0))
    }

    @Test
    fun fourSeparatedPeaksWithinSevenHundredMillisTrigger() {
        val detector = ShakeDetector(OnDemandConfig(shakeWindowMillis = 700L))
        assertFalse(recordPeak(detector, 0L))
        assertFalse(recordPeak(detector, 150L))
        assertFalse(recordPeak(detector, 300L))
        assertTrue(recordPeak(detector, 450L))
    }

    @Test
    fun fourPeaksWithinOneSecondTriggerButFourOverTwelveHundredMillisDoNot() {
        val withinWindow = ShakeDetector(OnDemandConfig())
        assertFalse(recordPeak(withinWindow, 0L))
        assertFalse(recordPeak(withinWindow, 300L))
        assertFalse(recordPeak(withinWindow, 600L))
        assertTrue(recordPeak(withinWindow, 900L))

        val outsideWindow = ShakeDetector(OnDemandConfig())
        assertFalse(recordPeak(outsideWindow, 0L))
        assertFalse(recordPeak(outsideWindow, 400L))
        assertFalse(recordPeak(outsideWindow, 800L))
        assertFalse(recordPeak(outsideWindow, 1_200L))
    }

    @Test
    fun peaksSixtyMillisApartDoNotTrigger() {
        val detector = ShakeDetector(OnDemandConfig())
        assertFalse(recordPeak(detector, 0L))
        assertFalse(recordPeak(detector, 60L))
        assertFalse(recordPeak(detector, 120L))
        assertFalse(recordPeak(detector, 180L))
    }

    @Test
    fun rejectedPeakDoesNotRefreshTheSeparationReference() {
        val detector = ShakeDetector(OnDemandConfig())
        assertFalse(recordPeak(detector, 0L))
        assertFalse(recordPeak(detector, 60L))
        assertFalse(recordPeak(detector, 120L))
        assertFalse(recordPeak(detector, 180L))
        assertFalse(recordPeak(detector, 240L))
        assertFalse(recordPeak(detector, 300L))
        assertTrue(recordPeak(detector, 360L))
    }

    @Test
    fun detectionClearsThePeakWindow() {
        val detector = ShakeDetector(OnDemandConfig())
        assertFalse(recordPeak(detector, 0L))
        assertFalse(recordPeak(detector, 150L))
        assertFalse(recordPeak(detector, 300L))
        assertTrue(recordPeak(detector, 450L))
        assertFalse(recordPeak(detector, 600L))
        assertFalse(recordPeak(detector, 750L))
        assertFalse(recordPeak(detector, 900L))
    }

    @Test
    fun debouncerSuppressesOnlyTheConfiguredWindow() {
        val debouncer = OnDemandDebouncer(1_500L)
        assertTrue(debouncer.accept(0L))
        assertFalse(debouncer.accept(1_499L))
        assertTrue(debouncer.accept(1_500L))
    }

    @Test
    fun requestRouterRejectsDisabledShakeAndDebouncesEnabledShake() {
        val disabled = OnDemandRequestRouter(OnDemandConfig(shakeEnabled = false))
        assertEquals(null, disabled.accept(OnDemandSource.SHAKE, 0L))

        val enabled = OnDemandRequestRouter(OnDemandConfig(shakeCooldownMillis = 0L))
        assertEquals(OnDemandSource.SHAKE, enabled.accept(OnDemandSource.SHAKE, 0L))
        assertEquals(null, enabled.accept(OnDemandSource.SHAKE, 1_000L))
        assertEquals(OnDemandSource.SHAKE, enabled.accept(OnDemandSource.SHAKE, 1_500L))
    }

    @Test
    fun shakeStatsEmitsOnlyAggregatesAtMinuteBoundary() {
        val stats = ShakeStats(thresholdMetersPerSecondSquared = 10.0)
        assertTrue(stats.record(0L, 3.0) == null)
        assertTrue(stats.record(10_000L, 12.0) == null)
        assertTrue(stats.record(20_000L, 8.0) == null)
        val completed = stats.record(60_000L, 4.0)
        assertTrue(completed != null)
        assertTrue(completed.sampleCount == 3)
        assertTrue(completed.maximumDeviation == 12.0)
        assertTrue(completed.p95Deviation == 12.0)
        assertTrue(completed.thresholdExceedances == 1)
        assertTrue(stats.flush()?.sampleCount == 1)
    }

    @Test
    fun shakeCooldownUsesInclusiveOneMinuteBoundary() {
        val router = OnDemandRequestRouter(OnDemandConfig())

        assertEquals(OnDemandSource.SHAKE, router.accept(OnDemandSource.SHAKE, 0L))
        assertEquals(null, router.accept(OnDemandSource.SHAKE, 1_500L))
        assertEquals(null, router.accept(OnDemandSource.SHAKE, 59_999L))
        assertEquals(OnDemandSource.SHAKE, router.accept(OnDemandSource.SHAKE, 60_000L))
    }

    @Test
    fun rejectedShakeDoesNotExtendCooldown() {
        val router = OnDemandRequestRouter(OnDemandConfig())

        assertEquals(OnDemandSource.SHAKE, router.accept(OnDemandSource.SHAKE, 0L))
        assertEquals(null, router.accept(OnDemandSource.SHAKE, 20_000L))
        assertEquals(OnDemandSource.SHAKE, router.accept(OnDemandSource.SHAKE, 60_000L))
    }

    @Test
    fun newRouterStartsWithAnEmptyShakeCooldown() {
        val firstSession = OnDemandRequestRouter(OnDemandConfig())
        assertEquals(OnDemandSource.SHAKE, firstSession.accept(OnDemandSource.SHAKE, 0L))

        val nextSession = OnDemandRequestRouter(OnDemandConfig())
        assertEquals(OnDemandSource.SHAKE, nextSession.accept(OnDemandSource.SHAKE, 0L))
    }

    @Test
    fun zeroShakeCooldownPreservesDebounceOnlyBehavior() {
        val router = OnDemandRequestRouter(OnDemandConfig(shakeCooldownMillis = 0L))

        assertEquals(OnDemandSource.SHAKE, router.accept(OnDemandSource.SHAKE, 0L))
        assertEquals(null, router.accept(OnDemandSource.SHAKE, 1_499L))
        assertEquals(OnDemandSource.SHAKE, router.accept(OnDemandSource.SHAKE, 1_500L))
    }

    @Test
    fun buttonIsEnabledWithoutShakeAndPassesStopGateAndShakeCooldown() {
        val router = OnDemandRequestRouter(OnDemandConfig(shakeEnabled = false))

        assertTrue(router.isEnabled(OnDemandSource.BUTTON))
        assertEquals(
            OnDemandSource.BUTTON,
            routeOnDemandRequest(OnDemandSource.BUTTON, 0L, StopGate(), router).acceptedSource,
        )
        assertEquals(
            null,
            routeOnDemandRequest(OnDemandSource.BUTTON, 1_499L, StopGate(), router).acceptedSource,
        )
        assertEquals(
            OnDemandSource.BUTTON,
            routeOnDemandRequest(OnDemandSource.BUTTON, 1_500L, StopGate(), router).acceptedSource,
        )
    }

    @Test
    fun buttonSkipsShakeCooldownButKeepsCommonDebounce() {
        val router = OnDemandRequestRouter(OnDemandConfig())
        assertEquals(OnDemandSource.SHAKE, router.accept(OnDemandSource.SHAKE, 0L))
        assertEquals(OnDemandSource.BUTTON, router.accept(OnDemandSource.BUTTON, 1_500L))
        assertEquals(OnDemandSource.BUTTON, router.accept(OnDemandSource.BUTTON, 3_000L))
    }

    @Test
    fun detectorAndStatsContinueDuringRouterCooldown() {
        val config = OnDemandConfig()
        val router = OnDemandRequestRouter(config)
        val detector = ShakeDetector(config)
        val stats = ShakeStats(config.shakeThresholdMetersPerSecondSquared)
        val samples = listOf(0L, 150L, 300L, 450L, 1_500L, 1_650L, 1_800L, 1_950L)
            .flatMap { peakAt ->
                listOf(peakAt to 8.0, peakAt + 10L to 8.1, peakAt + 20L to 8.2, peakAt + 30L to 3.0)
            }
        val routed = mutableListOf<OnDemandSource?>()
        var detections = 0
        for ((timestamp, deviation) in samples) {
            stats.record(timestamp, deviation)
            if (detector.onSample(timestamp, deviation)) {
                detections += 1
                routed += router.accept(OnDemandSource.SHAKE, timestamp)
            }
        }

        assertEquals(2, detections)
        assertEquals(listOf(OnDemandSource.SHAKE, null), routed)
        val completed = stats.record(60_000L, 6.0)
        assertEquals(32, completed?.sampleCount)
        assertEquals(24, completed?.thresholdExceedances)
    }

    @Test
    fun cooldownSuppressionsAggregateForOneMinuteAndRetainLastRemainingTime() {
        val aggregator = ShakeCooldownSuppressionAggregator()

        assertEquals(null, aggregator.record(10_000L, 290_000L))
        assertEquals(null, aggregator.record(30_000L, 270_000L))
        assertEquals(null, aggregator.record(69_999L, 230_001L))
        assertEquals(
            ShakeCooldownSuppression(count = 3, remainingMillis = 230_001L),
            aggregator.record(70_000L, 230_000L),
        )
        assertEquals(null, aggregator.record(129_999L, 170_001L))
        assertEquals(
            ShakeCooldownSuppression(count = 2, remainingMillis = 170_001L),
            aggregator.flush(),
        )
        assertEquals(null, aggregator.flush())
    }

    @Test
    fun onDemandConfigWireFieldsIncludeTemporaryStopGateAndOneMinuteCooldown() {
        val fields = OnDemandConfig().toWireMap()

        assertEquals("60000", fields["shake_cooldown_ms"])
        assertEquals("1500", fields["debounce_ms"])
        assertEquals("8.0", fields["shake_threshold"])
        assertEquals("4", fields["shake_hits"])
        assertEquals("1000", fields["shake_window_ms"])
        assertEquals("100", fields["shake_peak_separation_ms"])
        assertEquals("temporary", fields["stop_gate"])
        assertEquals("0.5", fields["stop_gate_speed_mps"])
        assertEquals("3000", fields["stop_gate_settle_ms"])
        assertEquals("5000", fields["stop_gate_stale_ms"])
        assertEquals("50.0", fields["stop_gate_min_accuracy_m"])
        assertEquals(
            setOf(
                "shake_enabled",
                "debounce_ms",
                "shake_threshold",
                "shake_hits",
                "shake_window_ms",
                "shake_peak_separation_ms",
                "shake_cooldown_ms",
                "stop_gate",
                "stop_gate_speed_mps",
                "stop_gate_settle_ms",
                "stop_gate_stale_ms",
                "stop_gate_min_accuracy_m",
            ),
            fields.keys,
        )
    }

    private fun recordPeak(detector: ShakeDetector, timestampMillis: Long): Boolean {
        val triggered = detector.onSample(timestampMillis, 9.0)
        detector.onSample(timestampMillis + 10L, 12.0)
        detector.onSample(timestampMillis + 20L, 11.0)
        detector.onSample(timestampMillis + 30L, 3.0)
        return triggered
    }

    @Test
    fun savedShakeToggleControlsConfigEventAndListenerRegistration() {
        val disabled = createOnDemandSessionPlan(shakeEnabled = false)
        assertEquals(false, disabled.config.shakeEnabled)
        assertEquals("false", disabled.configEventFields["shake_enabled"])
        assertEquals("disabled", disabled.configEventFields["shake_sampling"])
        assertEquals("disabled", disabled.configEventFields["shake_stats"])
        assertEquals(false, disabled.registerShakeListener)

        val enabled = createOnDemandSessionPlan(shakeEnabled = true)
        assertEquals(true, enabled.config.shakeEnabled)
        assertEquals("true", enabled.configEventFields["shake_enabled"])
        assertEquals("SENSOR_DELAY_GAME", enabled.configEventFields["shake_sampling"])
        assertEquals(true, enabled.registerShakeListener)
    }

    @Test
    fun stopGateUsesSpeedBoundaryAndThreeSecondDwell() {
        val gate = StopGate()
        gate.onLocation(0L, 0.49f, 50f)
        assertEquals(StopGateReason.SETTLING, gate.check(2_999L).reason)
        assertTrue(gate.check(3_000L).open)

        gate.onLocation(3_001L, 0.5f, 10f)
        assertEquals(StopGateReason.MOVING, gate.check(3_001L).reason)
        gate.onLocation(3_002L, 0.51f, 10f)
        assertEquals(StopGateReason.MOVING, gate.check(3_002L).reason)
    }

    @Test
    fun movementRestartsStopGateDwellAndUntrustedSamplesDoNotResetIt() {
        val gate = StopGate()
        gate.onLocation(0L, 0.1f, 10f)
        gate.onLocation(1_000L, 0.5f, 10f)
        gate.onLocation(2_000L, 0.1f, 10f)
        gate.onLocation(3_000L, null, 5f)
        assertEquals(StopGateReason.SETTLING, gate.check(4_999L).reason)
        assertTrue(gate.check(5_000L).open)
    }

    @Test
    fun stopGateFailsClosedWithoutTrustedSpeedAndExpiresStaleState() {
        val noFix = StopGate()
        assertEquals(StopGateReason.SPEED_UNAVAILABLE, noFix.check(0L).reason)
        noFix.onLocation(0L, Float.NaN, 1f)
        assertEquals(StopGateReason.SPEED_UNAVAILABLE, noFix.check(0L).reason)
        noFix.onLocation(1L, 0.1f, 50.1f)
        assertEquals(StopGateReason.SPEED_UNAVAILABLE, noFix.check(1L).reason)

        val stale = StopGate()
        stale.onLocation(0L, 0.1f, 10f)
        assertEquals(StopGateReason.SPEED_UNAVAILABLE, stale.check(5_001L).reason)
        stale.onLocation(6_000L, 0.1f, 10f)
        assertEquals(StopGateReason.SETTLING, stale.check(6_001L).reason)
    }

    @Test
    fun stopGateRestartsDwellAfterTrustedEvidenceGap() {
        val gate = StopGate()
        gate.onLocation(0L, 0.1f, 10f)
        gate.onLocation(5_001L, 0.1f, 10f)

        assertEquals(StopGateReason.SETTLING, gate.check(5_001L).reason)
        assertTrue(gate.check(8_001L).open)
    }

    @Test
    fun blockedShakeDoesNotConsumeCooldownOrDebounceAndDisabledShakeIsSilent() {
        val gate = StopGate()
        val router = OnDemandRequestRouter(OnDemandConfig())
        gate.onLocation(0L, 0.5f, 5f)
        assertEquals(
            StopGateReason.MOVING,
            routeOnDemandRequest(OnDemandSource.SHAKE, 1_000L, gate, router).stopGateReason,
        )

        gate.onLocation(2_000L, 0.1f, 5f)
        val accepted = routeOnDemandRequest(OnDemandSource.SHAKE, 5_000L, gate, router)
        assertEquals(OnDemandSource.SHAKE, accepted.acceptedSource)
        assertEquals(null, accepted.stopGateReason)

        val disabledRouter = OnDemandRequestRouter(OnDemandConfig(shakeEnabled = false))
        assertEquals(
            OnDemandRouteDecision(),
            routeOnDemandRequest(OnDemandSource.SHAKE, 6_000L, StopGate(), disabledRouter),
        )
    }

    @Test
    fun stopGateSuppressionsAggregateOneMinutePerReason() {
        val aggregator = StopGateSuppressionAggregator()
        assertEquals(null, aggregator.record(0L, StopGateReason.MOVING))
        assertEquals(null, aggregator.record(10_000L, StopGateReason.MOVING))
        assertEquals(null, aggregator.record(20_000L, StopGateReason.SETTLING))
        assertEquals(
            StopGateSuppression(StopGateReason.MOVING, count = 2),
            aggregator.record(60_000L, StopGateReason.MOVING),
        )
        assertEquals(
            listOf(
                StopGateSuppression(StopGateReason.MOVING, count = 1),
                StopGateSuppression(StopGateReason.SETTLING, count = 1),
            ),
            aggregator.flush(),
        )
        assertEquals(
            mapOf("source" to "shake", "reason" to "stop-gate-speed-unavailable", "count" to "3"),
            StopGateSuppression(StopGateReason.SPEED_UNAVAILABLE, count = 3).toWireMap(),
        )
    }
}
