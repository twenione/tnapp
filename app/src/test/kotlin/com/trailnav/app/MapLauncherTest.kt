package com.trailnav.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MapLauncherTest {
    @Test
    fun mapOpenDoesNotExposeDeveloperDiagnosticsInUserNotice() {
        val main = mainSource()
        val launcher = launcherSource()
        assertFalse(main.contains("mapFallbackDiagnostic("))
        assertFalse(launcher.contains("mapFallbackDiagnostic("))
        assertFalse(main.contains("homeNotice.show(discoveryLine"))
    }

    @Test
    fun mapOpenLeavesApplicationChoiceToTheSystemResolver() {
        val main = mainSource()
        val launcher = launcherSource()
        assertFalse(main.contains("showMapChoiceDialog("))
        assertFalse(main.contains("discoverMapCandidates("))
        assertFalse(main.contains("launchMapCandidate("))
        assertFalse(main.contains("queryResolvedApps("))
        assertFalse(launcher.contains("Intent.createChooser"))
        assertFalse(launcher.contains("setPackage("))
        val mapHandler = main.substringAfter("private fun openRouteInMap(route: SavedRoute)").substringBefore("private fun sendServiceAction")
        assertFalse(mapHandler.contains("AlertDialog"))
        assertFalse(launcher.contains("AlertDialog"))
        assertTrue(launcher.contains("Intent.ACTION_VIEW"))
    }

    @Test
    fun successfulMapOpenDoesNotShowAnAppMessage() {
        val openRoute = mainSource()
            .substringAfter("private fun openRouteInMap(route: SavedRoute)")
            .substringBefore("private fun sendServiceAction")
        assertTrue(openRoute.contains("MapOpenResult.OPENED -> Unit"))
    }

    @Test
    fun mapViewIntentsKeepReadPermissionAndClipData() {
        val launcher = launcherSource()
        assertTrue(launcher.contains("Intent.FLAG_GRANT_READ_URI_PERMISSION"))
        assertTrue(launcher.contains("ClipData.newRawUri"))
    }

    @Test
    fun mapOpenResultsAndUserStringsStayShortAndExplicit() {
        val launcher = launcherSource()
        val strings = File("src/main/res/values/strings.xml").readText()
        assertTrue(launcher.contains("OPENED, FILE_UNREADABLE, NO_APP"))
        assertTrue(strings.contains("name=\"map_app_unavailable\""))
        assertFalse(strings.contains("name=\"map_app_picker_title\""))
        assertFalse(strings.contains("name=\"map_open_success\""))
        assertFalse(strings.contains("name=\"map_open_failure\""))
        assertFalse(strings.contains("name=\"map_fallback_success\""))
    }

    @Test
    fun routeMenuAndDetailSheetUseTheSameMapEntryPoint() {
        val main = mainSource()
        assertTrue(main.contains("ROUTE_MENU_MAP -> openRouteInMap(route)"))
        assertTrue(main.contains("openRouteInMap(currentRoute)"))
    }

    @Test
    fun progressCardOpensTheCurrentSavedRouteAndReportsUnavailableCases() {
        val progress = guideSource()
            .substringAfter("private fun createProgressSection(): LinearLayout")
            .substringBefore("private fun createReturnButton(): Button")
        assertTrue(progress.contains("RouteCatalog.lastSelectedUri(this@GuideActivity)"))
        assertTrue(progress.contains("RouteCatalog.load(this@GuideActivity)"))
        assertTrue(progress.contains("openRouteInMapApp(this@GuideActivity, it)"))
        assertTrue(progress.contains("MapOpenResult.FILE_UNREADABLE"))
        assertTrue(progress.contains("MapOpenResult.NO_APP"))
        assertTrue(progress.contains("MapOpenResult.OPENED -> Unit"))
        assertTrue(progress.contains("R.string.saved_route_permission_missing"))
        assertTrue(progress.contains("R.string.map_app_unavailable"))
        assertTrue(progress.contains("Toast.LENGTH_SHORT"))
    }

    @Test
    fun progressCardIsClickableFocusableAndHasMapAccessibility() {
        val progress = guideSource()
            .substringAfter("private fun createProgressSection(): LinearLayout")
            .substringBefore("private fun createReturnButton(): Button")
        assertTrue(progress.contains("isClickable = true"))
        assertTrue(progress.contains("isFocusable = true"))
        assertTrue(progress.contains("setOnClickListener {"))
        assertTrue(progress.contains("contentDescription = mapDescription"))
        assertTrue(progress.contains("minimumHeight = dp(GuideCardLayout.PROGRESS_CARD_HEIGHT_DP)"))
    }

    @Test
    fun mapIconFitsTheHeadingAndHasItsOwnAccessibilityDescription() {
        val progress = guideSource()
            .substringAfter("private fun createProgressSection(): LinearLayout")
            .substringBefore("private fun createReturnButton(): Button")
        val icon = progress.substringAfter("iconView(R.drawable.ic_map, R.color.tn_primary_dark, 22).apply {")
            .substringBefore("},\n                LinearLayout.LayoutParams")
        assertTrue(icon.contains("contentDescription = mapDescription"))
        assertTrue(progress.contains("LinearLayout.LayoutParams(dp(22), dp(22))"))
    }
    @Test
    fun routeCacheFileNameSanitizesAndLimitsNames() {
        assertEquals("오서산.gpx", routeCacheFileName("오서산"))
        assertEquals("a.gpx", routeCacheFileName("a.gpx"))
        assertEquals("a.GPX", routeCacheFileName("a.GPX"))
        assertEquals("y.gpx", routeCacheFileName("x/y"))
        assertEquals("y.gpx", routeCacheFileName("x\\y"))
        assertEquals("a_b_c.gpx", routeCacheFileName("a:b*c"))
        assertEquals("route.gpx", routeCacheFileName(""))
        assertEquals("a".repeat(80) + ".gpx", routeCacheFileName("a".repeat(100)))
    }

    @Test
    fun pickBestMapShapePrefersMostVisiblePackagesAndKeepsOrderForTies() {
        val untyped = MapFallbackShape("untyped", null)
        val gpx = MapFallbackShape("gpx", "application/gpx+xml")
        val octet = MapFallbackShape("octet", "application/octet-stream")
        assertEquals(gpx, pickBestMapShape(listOf(untyped to 1, gpx to 3, octet to 1)))
        assertEquals(untyped, pickBestMapShape(listOf(untyped to 2, gpx to 2, octet to 1)))
        assertNull(pickBestMapShape(listOf(untyped to 0, gpx to 0, octet to 0)))
        assertNull(pickBestMapShape(emptyList()))
    }

    @Test
    fun mapLauncherQueriesHandlersWithoutAnAppPickerOrNotice() {
        val launcher = launcherSource()
        assertTrue(launcher.contains("queryIntentActivities"))
        assertTrue(launcher.contains("setDataAndType(uri, type)"))
        assertFalse(launcher.contains("createChooser"))
        assertFalse(launcher.contains("setPackage("))
        assertFalse(launcher.contains("AlertDialog"))
        assertFalse(launcher.contains("mapFallbackDiagnostic("))
        assertFalse(launcher.contains("homeNotice"))
        assertFalse(launcher.contains("Toast"))
    }
    private fun mainSource() = File("src/main/kotlin/com/trailnav/app/MainActivity.kt").readText().replace("\r\n", "\n")

    private fun launcherSource() = File("src/main/kotlin/com/trailnav/app/MapLauncher.kt").readText().replace("\r\n", "\n")

    private fun guideSource() = File("src/main/kotlin/com/trailnav/app/GuideActivity.kt").readText().replace("\r\n", "\n")
}
