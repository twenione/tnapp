package com.trailnav.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenHeaderStructureTest {
    private fun source(fileName: String): String =
        File("src/main/kotlin/com/trailnav/app/$fileName").readText()

    @Test
    fun homeAndSubpageHeadersShareHeightTitleScaleAndContentGap() {
        val uiKit = source("UiKit.kt")
        val home = source("MainActivity.kt")
        assertTrue(uiKit.contains("UiMetrics.SCREEN_HEADER_HEIGHT_DP"))
        assertTrue(uiKit.contains("TextRole.SCREEN_TITLE_WITH_BACK"))
        assertTrue(home.contains("minimumHeight = dp(UiMetrics.SCREEN_HEADER_HEIGHT_DP.toFloat())"))
        assertTrue(home.contains("UiKit.TextRole.SCREEN_TITLE"))
        assertTrue(home.contains("SCREEN_HEADER_CONTENT_GAP_DP"))

        listOf("SettingsActivity.kt", "SessionExportActivity.kt", "DeveloperActivity.kt").forEach { name ->
            val screen = source(name)
            assertTrue(screen.contains("UiKit.backHeader"), "$name must use the shared back header")
            assertTrue(screen.contains("SCREEN_HEADER_CONTENT_GAP_DP"), "$name must leave the shared content gap")
        }
        val settings = source("SettingsActivity.kt")
        assertTrue(settings.contains("topMargin = dp(if (first) UiMetrics.SCREEN_HEADER_CONTENT_GAP_DP else 20)"))
        val developer = source("DeveloperActivity.kt")
        assertTrue(developer.contains("WindowCompat.setDecorFitsSystemWindows(window, false)"))
        assertTrue(developer.contains("safeInsets.top"))
        assertTrue(developer.contains("SCREEN_BOTTOM_PADDING_DP"))
    }

    @Test
    fun guidanceAndHomeBottomControlsUseTheSameInsetPadding() {
        listOf("MainActivity.kt", "SettingsActivity.kt", "SessionExportActivity.kt", "DeveloperActivity.kt", "GuideActivity.kt")
            .forEach { name ->
                assertTrue(source(name).contains("SCREEN_BOTTOM_PADDING_DP"), "$name must use the shared bottom inset")
            }
    }

    @Test
    fun largeTextElementsCanGrowAndKeepTheControlLabelsVisible() {
        val guide = source("GuideActivity.kt")
        val legend = guide.substringAfter("ribbonLegend = TextView(this).apply {").substringBefore("lastSpokenPanel =")
        assertFalse(legend.contains("maxLines"))
        assertTrue(legend.contains("minimumHeight = dp(GuideCardLayout.RIBBON_LEGEND_MIN_HEIGHT_DP)"))
        assertTrue(guide.contains("LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {"))
        assertTrue(guide.contains("label = getString(R.string.guide_on_demand_short)"))
        assertTrue(guide.contains("label = resolveGuideText(GuideStatusText.toneSelection(interval).buttonLabel)"))
        val controls = guide.substringAfter("private fun createStandardControls(): LinearLayout {").substringBefore("private fun textView(")
        assertTrue(controls.contains("setHorizontallyScrolling(false)"))
        assertTrue(controls.contains("gravity = Gravity.CENTER"))
        assertTrue(controls.contains("maxLines = 1"))
        assertFalse(controls.contains("setCompoundDrawablesRelative"))
        assertFalse(controls.contains("compoundDrawablePadding"))
        assertTrue(guide.contains("LeadingIconSpan(icon, dp(CONTROL_BUTTON_ICON_GAP_DP))"))
        assertTrue(guide.contains("CONTROL_BUTTON_MIN_TEXT_SP"))

        val progress = source("RouteProgressBarView.kt")
        assertTrue(progress.contains("override fun onMeasure"))
        assertTrue(progress.contains("PROGRESS_LABEL_GAP_DP"))
        val sound = source("SoundCheckSheet.kt")
        assertTrue(sound.contains("ScrollView"))
        assertFalse(sound.contains("maxLines = 2"))
        assertFalse(sound.contains("TtsController"))
    }
}