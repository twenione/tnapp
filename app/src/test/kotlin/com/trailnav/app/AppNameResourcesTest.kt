package com.trailnav.app

import java.nio.file.Files
import java.nio.file.Path
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.w3c.dom.Element

class AppNameResourcesTest {
    private val defaultStringsPath = Path.of("src/main/res/values/strings.xml")
    private val englishStringsPath = Path.of("src/main/res/values-en/strings.xml")

    @Test
    fun defaultAppNameIsKoreanOnly() {
        val appName = strings(defaultStringsPath).single { it.first == "app_name" }.second
        assertEquals("트레일큐", appName)
        assertFalse(appName.contains('/'))
        assertFalse(appName.contains("TrailCue"))
    }

    @Test
    fun englishResourcesContainExactlyTheFiveSpecifiedNamesAndValues() {
        val english = strings(englishStringsPath)
        assertEquals(5, english.size)
        assertEquals(
            mapOf(
                "app_name" to "TrailCue",
                "main_home_title" to "TrailCue",
                "notification_channel_name" to "TrailCue guidance",
                "guide_sound_check_body" to "If you did not hear “Preparing guidance.”, raise the media volume.",
                "service_voice_preparing" to "Preparing guidance.",
            ),
            english.toMap(),
        )
    }

    @Test
    fun englishResourceNamesAlsoExistInTheDefaultTable() {
        val defaultNames = strings(defaultStringsPath).map { it.first }.toSet()
        val englishNames = strings(englishStringsPath).map { it.first }
        assertTrue(englishNames.all { it in defaultNames })
    }

    @Test
    fun manifestUsesTheAppNameResourceForItsLabel() {
        val manifest = parse(Path.of("src/main/AndroidManifest.xml"))
        val applications = manifest.getElementsByTagName("application")
        assertEquals(1, applications.length)
        val application = applications.item(0) as Element
        assertEquals("@string/app_name", application.getAttribute("android:label"))
    }

    private fun strings(path: Path): List<Pair<String, String>> {
        val nodes = parse(path).getElementsByTagName("string")
        return (0 until nodes.length).map { index ->
            val element = nodes.item(index) as Element
            element.getAttribute("name") to element.textContent.trim()
        }
    }

    private fun parse(path: Path) = Files.newInputStream(path).use { input ->
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        factory.newDocumentBuilder().parse(input)
    }
}
