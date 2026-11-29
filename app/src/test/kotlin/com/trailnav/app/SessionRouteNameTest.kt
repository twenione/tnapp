package com.trailnav.app

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SessionRouteNameTest {
    @Test
    fun manifestGpxHashIsReadOnlyWhenSha256PrefixIsPresent() {
        val manifest = """{"route":{"gpx_hash":"sha256:abc123","elevation_used":true}}"""

        assertEquals("abc123", gpxHashFromManifest(manifest))
        assertNull(gpxHashFromManifest("""{"route":{"gpx_hash":"abc123"}}"""))
        assertNull(gpxHashFromManifest("""{"route":{"elevation_used":true}}"""))
    }

    @Test
    fun routeHashResolvesKnownDeletedUnknownAndCurrentRenamedRoutes() {
        val storedRoute = savedRoute(hash = "route-hash", name = "현재 경로 이름")

        assertEquals(SessionRoute.Known("현재 경로 이름"), resolveSessionRoute("route-hash", listOf(storedRoute)))
        assertEquals(SessionRoute.Deleted, resolveSessionRoute("missing-hash", listOf(storedRoute)))
        assertEquals(SessionRoute.Unknown, resolveSessionRoute(null, listOf(storedRoute)))
        assertEquals(SessionRoute.Deleted, resolveSessionRoute("route-hash", emptyList()))
        assertEquals(SessionRoute.Known("새 이름"), resolveSessionRoute("route-hash", listOf(storedRoute.copy(displayName = "새 이름"))))
    }

    @Test
    fun koreanGpxNameHashesMatchImportedBytesAndServiceUtf8Hash() {
        val gpx = """<?xml version="1.0" encoding="UTF-8"?><gpx><trk><name>한글 경로</name></trk></gpx>"""
        val importedBytes = gpx.toByteArray(StandardCharsets.UTF_8)
        val importedHash = MessageDigest.getInstance("SHA-256")
            .digest(importedBytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

        assertEquals(importedHash, JsonlSessionLogger.sha256(gpx))
    }

    private fun savedRoute(hash: String, name: String) = SavedRoute(
        uri = "content://routes/test.gpx",
        displayName = name,
        sha256 = hash,
        lengthMeters = 100.0,
        addedAt = 1L,
    )
}
