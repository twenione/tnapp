package com.trailnav.app

import com.trailnav.core.RouteModel
import com.trailnav.core.isClosedRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

class GpxImportTest {
    @Test
    fun fileNameWinsAndInternalTrackNameIsPreserved() {
        val xml = """
            <gpx>
              <metadata><name>Metadata name</name></metadata>
              <rte><name>Route name</name></rte>
              <trk><name>  Morning
                ridge   walk </name></trk>
            </gpx>
        """.trimIndent()

        assertEquals("file", GpxImport.displayName(xml, "file.gpx", "fallback"))
        assertEquals("Morning ridge walk", GpxImport.gpxInternalName(xml))
    }

    @Test
    fun internalRouteNameFollowsMissingOrBlankTrackName() {
        val xml = "<gpx><trk><name>  </name></trk><rte><name>Route name</name></rte></gpx>"

        assertEquals("Route name", GpxImport.gpxInternalName(xml))
        assertEquals("Route name", GpxImport.displayName(xml, null, "fallback"))
    }

    @Test
    fun internalMetadataNameFollowsTrackAndRouteNames() {
        val xml = "<gpx><trk/><rte/><metadata><name>Metadata name</name></metadata></gpx>"

        assertEquals("Metadata name", GpxImport.gpxInternalName(xml))
        assertEquals("Metadata name", GpxImport.displayName(xml, null, "fallback"))
    }

    @Test
    fun fileNameFallbackRemovesOnlyTheLastExtension() {
        val xml = "<gpx/>"

        assertEquals("a.b", GpxImport.displayName(xml, "a.b.gpx", "fallback"))
        assertEquals("A", GpxImport.displayName(xml, "A.GPX", "fallback"))
        assertEquals("a", GpxImport.displayName(xml, "a.txt", "fallback"))
        assertEquals("a", GpxImport.displayName(xml, "a", "fallback"))
    }

    @Test
    fun fallbackResourceIsUsedWhenNamesAreUnavailable() {
        assertEquals(
            TestStrings.text("imported_route_fallback_name"),
            GpxImport.displayName("<gpx/>", null, TestStrings.text("imported_route_fallback_name")),
        )
    }

    @Test
    fun importUsesPathFallbackOnlyWhenLastSegmentEndsInGpx() {
        val xml = namedRouteGpx("Internal route")

        val namedFallback = GpxImport.importGpx(
            content = xml,
            fileName = null,
            fallbackFileName = "primary:Download/b.gpx",
            fallbackName = "GPX 경로",
        )
        val uppercaseExtension = GpxImport.importGpx(
            content = xml,
            fileName = null,
            fallbackFileName = "primary:Download/c.GPX",
            fallbackName = "GPX 경로",
        )
        val opaqueId = GpxImport.importGpx(
            content = xml,
            fileName = null,
            fallbackFileName = "msf:1234",
            fallbackName = "GPX 경로",
        )
        val textPath = GpxImport.importGpx(
            content = xml,
            fileName = null,
            fallbackFileName = "primary:Download/d.txt",
            fallbackName = "GPX 경로",
        )

        assertEquals("b", namedFallback.displayName)
        assertEquals("Internal route", namedFallback.gpxName)
        assertEquals("c", uppercaseExtension.displayName)
        assertEquals("Internal route", opaqueId.displayName)
        assertEquals("Internal route", textPath.displayName)
    }

    @Test
    fun blankFileNameFallsThroughToInternalNameAndMissingInternalNameUsesFallback() {
        val named = GpxImport.importGpx(namedRouteGpx("Internal route"), "  ", null, "GPX 경로")
        val unnamed = GpxImport.importGpx(routeGpx("37.0", "37.01"), null, "msf:1234", "GPX 경로")

        assertEquals("Internal route", named.displayName)
        assertEquals("Internal route", named.gpxName)
        assertEquals("GPX 경로", unnamed.displayName)
        assertEquals(null, unnamed.gpxName)
    }

    @Test
    fun namesAreLimitedToSixtyUnicodeCodePoints() {
        val xml = "<gpx><trk><name>${"A".repeat(59)}😀B</name></trk></gpx>"

        val name = GpxImport.displayName(xml, null, "fallback")

        assertEquals("A".repeat(59) + "😀", name)
        assertEquals(60, RouteNameRules.codePointCount(name))
    }

    @Test
    fun importUsesGpxContentRatherThanFileExtension() {
        val xml = routeGpx("37.0", "37.01")

        val textNamed = GpxImport.importGpx(xml, "route.txt", null, "fallback")
        val gpxNamed = GpxImport.importGpx(xml, "route.gpx", null, "fallback")

        assertEquals(textNamed.route.totalLengthMeters, gpxNamed.route.totalLengthMeters)
        assertEquals("route", textNamed.displayName)
        assertEquals("route", gpxNamed.displayName)
        assertFails { GpxImport.importGpx("<gpx/>", "not-a-route.gpx", null, "fallback") }
    }

    @Test
    fun importedClosedValueMatchesEngineDefaultConfiguration() {
        val closedXml = routeGpx("37.0", "37.0004")
        val openXml = routeGpx("37.0", "37.009")

        val closed = GpxImport.importGpx(closedXml, "closed.gpx", null, "fallback")
        val open = GpxImport.importGpx(openXml, "open.gpx", null, "fallback")

        assertEquals(isClosedRoute(RouteModel.fromGpx(closedXml)), closed.closed)
        assertEquals(isClosedRoute(RouteModel.fromGpx(openXml)), open.closed)
        assertEquals(true, closed.closed)
        assertEquals(false, open.closed)
    }

    @Test
    fun doctypeRouteImportsUsingFileNameWhenNameParsingIsRejected() {
        val xml = "<!DOCTYPE gpx>${routeGpx("37.0", "37.01")}"

        val imported = GpxImport.importGpx(xml, "doctype-route.gpx", null, "fallback")

        assertEquals("doctype-route", imported.displayName)
        assertEquals(true, imported.route.totalLengthMeters > 0.0)
    }

    private fun routeGpx(firstLatitude: String, lastLatitude: String): String =
        """<gpx><trk><trkseg><trkpt lat="$firstLatitude" lon="127.0"/><trkpt lat="$lastLatitude" lon="127.0"/></trkseg></trk></gpx>"""

    private fun namedRouteGpx(name: String): String =
        """<gpx><trk><name>$name</name><trkseg><trkpt lat="37.0" lon="127.0"/><trkpt lat="37.01" lon="127.0"/></trkseg></trk></gpx>"""
}
