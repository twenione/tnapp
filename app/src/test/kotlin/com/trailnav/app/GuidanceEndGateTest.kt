package com.trailnav.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GuidanceEndGateTest {
    @Test
    fun T1_interleavedCommandDoesNotPreventServiceStop() {
        val host = FakeServiceHost(latestStartId = 4)
        val gate = GuidanceEndGate(host)

        assertEquals(GuidanceEndGate.Request.BEGIN, gate.onEndRequested(host.command()))
        gate.onOtherCommand(host.command())
        gate.onVoiceFinished()

        assertFalse(host.isRunning, "service remains running when a newer start command precedes voice completion")
    }

    @Test
    fun T2_repeatEndRequestStopsImmediately() {
        val host = FakeServiceHost()
        val gate = GuidanceEndGate(host)

        gate.onEndRequested(host.command())
        assertEquals(GuidanceEndGate.Request.STOP_NOW, gate.onEndRequested(host.command()))

        assertFalse(host.isRunning)
        assertEquals(1, host.stopCalls)
    }

    @Test
    fun T3_timeoutStopsWhenVoiceCompletionNeverArrives() {
        val host = FakeServiceHost()
        val gate = GuidanceEndGate(host)

        gate.onEndRequested(host.command())
        gate.onTimeout()

        assertFalse(host.isRunning)
    }

    @Test
    fun T4_voiceCompletionStopsWithoutInterleavedCommands() {
        val host = FakeServiceHost()
        val gate = GuidanceEndGate(host)

        gate.onEndRequested(host.command())
        gate.onVoiceFinished()

        assertFalse(host.isRunning)
    }

    @Test
    fun T5_completionSignalsWithoutEndRequestDoNotStop() {
        val host = FakeServiceHost()
        val gate = GuidanceEndGate(host)

        gate.onVoiceFinished()
        gate.onTimeout()

        assertTrue(host.isRunning)
        assertEquals(0, host.stopCalls)
    }

    @Test
    fun T6_voiceCompletionAndTimeoutRequestStopOnlyOnce() {
        val host = FakeServiceHost()
        val gate = GuidanceEndGate(host)

        gate.onEndRequested(host.command())
        gate.onVoiceFinished()
        gate.onTimeout()

        assertFalse(host.isRunning)
        assertEquals(1, host.stopCalls)
    }

    @Test
    fun T7_resetClearsEndStateForNextSession() {
        val host = FakeServiceHost()
        val gate = GuidanceEndGate(host)

        gate.onEndRequested(host.command())
        gate.reset()

        assertFalse(gate.ending)
        assertEquals(GuidanceEndGate.Request.BEGIN, gate.onEndRequested(host.command()))
    }
}

private class FakeServiceHost(
    var latestStartId: Int = 0,
) : ServiceStopper {
    var isRunning = true
        private set
    var stopCalls = 0
        private set

    fun command(): Int {
        latestStartId += 1
        return latestStartId
    }

    override fun stopSelf() {
        stopCalls += 1
        isRunning = false
    }

    fun stopSelfResult(startId: Int): Boolean {
        stopCalls += 1
        if (startId != latestStartId) return false
        isRunning = false
        return true
    }
}
