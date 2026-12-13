package com.trailnav.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServiceEndSourceTest {
    @Test
    fun S1_gateDoesNotUseStartIdConditionalStopping() {
        val gate = File("src/main/kotlin/com/trailnav/app/GuidanceEndGate.kt").readText()

        assertFalse(gate.contains("stopSelfResult"))
    }

    @Test
    fun S2_serviceKeepsEndStateInGate() {
        val service = serviceSource()

        assertFalse(service.contains("finishUserEnd"))
        assertFalse(service.contains("endStartId"))
    }

    @Test
    fun S3_endActionPassesThroughGate() {
        val service = serviceSource()
        val branch = service
            .substringAfter("ACTION_END_GUIDANCE -> {")
            .substringBefore("\n            ACTION_NOTIFICATION_MARK ->")

        assertTrue(branch.contains("endGate.onEndRequested(startId)"))
    }

    @Test
    fun S4_emptyServiceQueryPublishesIdleAndGuideCloses() {
        val service = serviceSource()
        val queryBranch = service
            .substringAfter("ACTION_QUERY_SERVICE_STATE -> {")
            .substringBefore("\n            ACTION_UPDATE_ON_ROUTE_VOICE ->")
        val guide = File("src/main/kotlin/com/trailnav/app/GuideActivity.kt").readText()
        val applyState = guide
            .substringAfter("private fun applyServiceState(state: String) {")
            .substringBefore("\n    private fun renderGuideStatus()")

        assertTrue(queryBranch.contains("NavigationPreferences.STATE_IDLE"))
        assertTrue(queryBranch.contains("stopSelfResult(startId)"))
        assertTrue(applyState.contains("if (state != NavigationPreferences.STATE_RUNNING)"))
        assertTrue(applyState.contains("finish()"))
    }

    @Test
    fun S5_serviceLogsEndAndStopRequestsOnceEach() {
        val service = serviceSource()

        assertEquals(1, service.countOccurrences("\"service.end-requested\""))
        assertEquals(1, service.countOccurrences("\"service.stop-requested\""))
    }

    private fun serviceSource(): String =
        File("src/main/kotlin/com/trailnav/app/TrailForegroundService.kt").readText()
}

private fun String.countOccurrences(needle: String): Int {
    var count = 0
    var offset = 0
    while (true) {
        val found = indexOf(needle, offset)
        if (found < 0) return count
        count += 1
        offset = found + needle.length
    }
}
