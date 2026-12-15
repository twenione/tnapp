package com.trailnav.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapOpenFallbackTest {
    @Test
    fun fallbackShapesDeduplicateActualTypeInRequiredOrder() {
        assertEquals(
            listOf(null, "application/gpx+xml", "application/octet-stream"),
            fallbackIntentShapes("application/octet-stream").map { it.mimeType },
        )
        assertEquals(
            listOf(null, "application/gpx+xml", "text/xml", "application/octet-stream"),
            fallbackIntentShapes("text/xml").map { it.mimeType },
        )
        assertEquals(
            listOf(null, "application/gpx+xml", "application/octet-stream"),
            fallbackIntentShapes("application/gpx+xml").map { it.mimeType },
        )
        assertEquals(
            listOf(null, "application/gpx+xml", "application/octet-stream"),
            fallbackIntentShapes(null).map { it.mimeType },
        )
        assertEquals(
            listOf(null, "application/gpx+xml", "application/octet-stream"),
            fallbackIntentShapes("  ").map { it.mimeType },
        )
    }

    @Test
    fun attemptsContinueAfterFailuresAndStopAtFirstSuccess() {
        val calls = mutableListOf<String>()
        val shapes = fallbackIntentShapes(null)
        val outcome = runFallbackAttempts(listOf("cache", "original"), shapes) { uri, shape ->
            calls += "$uri:${shape.label}"
            if (uri == "original" && shape.mimeType == "application/gpx+xml") {
                FallbackAttemptResult.SUCCESS
            } else if (uri == "cache" && shape.mimeType == null) {
                FallbackAttemptResult.SECURITY_REJECTED
            } else {
                FallbackAttemptResult.NOT_FOUND
            }
        }
        assertEquals(5, outcome.attempts)
        assertEquals(3, outcome.notFound)
        assertEquals(1, outcome.securityRejected)
        assertEquals("application/gpx+xml", outcome.successShape?.mimeType)
        assertEquals(5, calls.size)
        assertTrue(calls.last().startsWith("original:"))
        assertNull(FallbackOutcome(null, 0, 0, 0).successShape)
    }
}
