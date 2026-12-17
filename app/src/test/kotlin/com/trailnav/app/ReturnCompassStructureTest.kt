package com.trailnav.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReturnCompassStructureTest {
    @Test
    fun rotationVectorIsRegisteredOnlyByTheCompassSheetAndReleasedAcrossDismissalAndLifecycle() {
        val sheet = sheetSource()
        val activity = guideSource()
        assertEquals(1, Regex("\\.registerListener\\(").findAll(sheet).count())
        assertTrue(sheet.contains("getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)"))
        assertTrue(sheet.contains("dialog.setOnDismissListener"))
        assertTrue(sheet.contains("stopSensor()"))
        assertTrue(sheet.contains("setOnClickListener { dialog.dismiss() }"))

        val onStop = activity.substringAfter("override fun onStop()").substringBefore("override fun onDestroy()")
        val onDestroy = activity.substringAfter("override fun onDestroy()").substringBefore("override fun onSaveInstanceState")
        assertTrue(onStop.contains("returnCompassSheet?.onHostStop()"))
        assertTrue(onDestroy.contains("returnCompassSheet?.onHostDestroy()"))
    }

    @Test
    fun statusUpdatesDoNotSpeakAndUnavailableReturnClosesTheSheet() {
        val sheet = sheetSource()
        val activity = guideSource()
        val service = serviceSource()
        assertFalse(sheet.contains("enqueueVoice"))
        assertTrue(activity.contains("if (!lastStatusReturnAvailable)"))
        assertTrue(activity.contains("returnCompassSheet?.dismiss()"))
        assertTrue(activity.contains("sendServiceAction(TrailForegroundService.ACTION_RETURN_GUIDANCE)"))
        assertTrue(activity.contains("openReturnCompassSheet()"))
        assertTrue(activity.contains("STATE_RETURN_COMPASS_SHEET_OPEN"))
        assertTrue(service.contains("lastGuideStatus?.let { values ->"))
        assertTrue(service.contains("publishGuideStatusValues(values, values.waitingDistanceMeters)"))
        listOf(
            "EXTRA_STATUS_RETURN_GUIDE_BEARING_DEGREES",
            "EXTRA_STATUS_RETURN_GUIDE_STRAIGHT_METERS",
            "EXTRA_STATUS_RETURN_GUIDE_COMPASS",
            "EXTRA_STATUS_MAGNETIC_DECLINATION_DEGREES",
        ).forEach { extra ->
            assertTrue(service.contains("putExtra($extra"), "Service does not write $extra")
            assertTrue(activity.contains("$extra"), "Activity does not read $extra")
        }
    }

    @Test
    fun compassCopyIsKoreanOnlyAndEnglishResourceTableStaysMinimal() {
        val korean = File("src/main/res/values/strings.xml").readText()
        val english = File("src/main/res/values-en/strings.xml").readText()
        val names = listOf(
            "return_compass_title",
            "return_compass_normal_subtitle",
            "return_compass_low_accuracy_subtitle",
            "return_compass_north_marker",
            "return_compass_calibration_label",
            "return_compass_distance_label",
            "return_compass_distance_meters",
            "return_compass_value",
            "return_compass_warning",
            "return_compass_accuracy_notice",
            "return_compass_close",
            "return_compass_accessibility",
            "return_compass_direction_north",
            "return_compass_direction_northeast",
            "return_compass_direction_east",
            "return_compass_direction_southeast",
            "return_compass_direction_south",
            "return_compass_direction_southwest",
            "return_compass_direction_west",
            "return_compass_direction_northwest",
        )
        for (name in names) {
            assertTrue(korean.contains("name=\"$name\""), "Korean resource missing: $name")
            assertFalse(english.contains("name=\"$name\""), "Compass copy must not be added to English resources: $name")
        }
        val englishNames = Regex("<string\\s+name=\"([^\"]+)\"").findAll(english).map { it.groupValues[1] }.toList()
        assertEquals(5, englishNames.size)
        assertTrue(englishNames.none { it.startsWith("return_compass_") })
        assertTrue(resourceValue(korean, "return_compass_distance_meters").contains("%1\$d"))
        assertTrue(resourceValue(korean, "return_compass_value").contains("%1\$s") && resourceValue(korean, "return_compass_value").contains("%2\$s"))
        assertTrue(resourceValue(korean, "return_compass_accessibility").contains("%1\$s") && resourceValue(korean, "return_compass_accessibility").contains("%2\$d"))
        assertFalse(Regex("[\\p{IsHangul}]" ).containsMatchIn(sheetSource()), "Compass UI copy must come from resources")
    }

    private fun resourceValue(xml: String, name: String): String =
        Regex("<string\\s+name=\"$name\">([^<]*)</string>").find(xml)?.groupValues?.get(1)
            ?: error("Korean resource missing: $name")

    private fun sheetSource() = File("src/main/kotlin/com/trailnav/app/ReturnCompassSheet.kt").readText().replace("\r\n", "\n")
    private fun guideSource() = File("src/main/kotlin/com/trailnav/app/GuideActivity.kt").readText().replace("\r\n", "\n")
    private fun serviceSource() = File("src/main/kotlin/com/trailnav/app/TrailForegroundService.kt").readText().replace("\r\n", "\n")
}
