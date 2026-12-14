package com.trailnav.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HoldToConfirmTest {
    @Test
    fun progressStartsAtZeroAndTracksInjectedElapsedTime() {
        val state = HoldToConfirmState()
        state.begin(10_000L)

        assertEquals(0f, state.progress)
        assertFalse(state.advance(10_000L).completedNow)
        assertEquals(0f, state.progress)
        assertFalse(state.advance(10_750L).completedNow)
        assertEquals(0.5f, state.progress)
        assertFalse(state.advance(11_499L).completedNow)
        assertTrue(state.progress in 0.99f..1f)
    }

    @Test
    fun holdCompletesAtDurationOnceAndKeepsProgressFull() {
        val state = HoldToConfirmState()
        state.begin(100L)

        assertTrue(state.advance(100L).let { !it.completedNow && it.progress == 0f })
        assertTrue(state.advance(1_600L).let { it.completedNow && it.progress == 1f })
        assertFalse(state.advance(1_700L).completedNow)
        assertEquals(1f, state.progress)
        assertTrue(state.isCompleted)
    }

    @Test
    fun cancelResetsProgressWithoutCompletion() {
        val state = HoldToConfirmState()
        state.begin(1_000L)
        state.advance(1_500L)

        val cancelled = state.cancel()
        assertEquals(0f, cancelled.progress)
        assertFalse(cancelled.completedNow)
        assertFalse(state.isActive)
        assertFalse(state.advance(3_000L).completedNow)
        assertEquals(0f, state.progress)
    }

    @Test
    fun fillBoundsAdvanceFromRightEdgeTowardLeft() {
        assertEquals(HoldFillBounds(100f, 100f), holdFillBounds(100f, 0f))
        assertEquals(HoldFillBounds(50f, 100f), holdFillBounds(100f, 0.5f))
        assertEquals(HoldFillBounds(0f, 100f), holdFillBounds(100f, 1f))
    }

    @Test
    fun controlLabelsRemainSingleLineAndContainNoSlash() {
        listOf("상태 듣기", "신호음 1분", "신호음 끔").forEach { original ->
            val renderedText = controlButtonLabel(original)
            assertEquals(original, renderedText)
            assertFalse(renderedText.contains('\n'))
            assertFalse(renderedText.contains('/'))
        }
    }

    @Test
    fun buttonsUseLeadingSpanSingleLineAutosizeAndAccessibleLabels() {
        val guide = File("src/main/kotlin/com/trailnav/app/GuideActivity.kt").readText()
        val controls = guide.substringAfter("private fun createStandardControls(): LinearLayout {")
            .substringBefore("private fun textView(")
        val iconLabel = guide.substringAfter("private fun Button.setIconAndLabel(")
            .substringBefore("private fun twoLineLabel(")

        assertTrue(controls.contains("setIconAndLabel("))
        assertTrue(controls.contains("maxLines = 1"))
        assertFalse(controls.contains("setCompoundDrawablesRelative"))
        assertFalse(controls.contains("compoundDrawablePadding"))
        assertTrue(iconLabel.contains("""SpannableString("\uFFFC${'$'}textLabel")"""))
        assertTrue(iconLabel.contains("LeadingIconSpan(icon, dp(CONTROL_BUTTON_ICON_GAP_DP))"))
        assertTrue(guide.contains("CONTROL_BUTTON_ICON_DP = 24"))
        assertTrue(guide.contains("CONTROL_BUTTON_ICON_GAP_DP = 6"))
        assertTrue(iconLabel.contains("TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration"))
        assertTrue(guide.contains("CONTROL_BUTTON_MIN_TEXT_SP = 12"))
        assertTrue(iconLabel.contains("contentDescription = textLabel"))
    }

    @Test
    fun endButtonUsesTimedTouchHoldAndTalkBackActionWithoutImmediateLongClick() {
        val guide = File("src/main/kotlin/com/trailnav/app/GuideActivity.kt").readText()
        val configure = guide.substringAfter("private fun configureArrivalEndButton(")
            .substringBefore("private fun onEndButtonTouch(")
        val touchHandler = guide.substringAfter("private fun onEndButtonTouch(")
            .substringBefore("private fun isInside(")

        assertTrue(configure.contains("if (arrived)"))
        assertTrue(configure.contains("setOnClickListener { sendServiceAction(TrailForegroundService.ACTION_END_GUIDANCE) }"))
        assertTrue(configure.contains("arrivalEndButton.setOnTouchListener(::onEndButtonTouch)"))
        assertTrue(configure.contains("ACTION_LONG_CLICK"))
        assertFalse(configure.contains("setOnLongClickListener"))
        assertTrue(configure.contains("HoldToConfirmBackgroundDrawable"))
        assertTrue(touchHandler.contains("MotionEvent.ACTION_CANCEL"))
        assertTrue(touchHandler.contains("isInside(view, event.x, event.y)"))
        assertTrue(touchHandler.contains("endHoldState.isCompleted"))
        val metrics = File("src/main/kotlin/com/trailnav/app/UiMetrics.kt").readText()
        assertTrue(metrics.contains("GUIDANCE_END_HOLD_DURATION_MILLIS = 1_500L"))
    }

    @Test
    fun serviceTracksPreparationStageAndRecordsSuppressedProviderError() {
        val service = File("src/main/kotlin/com/trailnav/app/TrailForegroundService.kt").readText()
        val providerCallback = service.substringAfter("onError = { error ->")
            .substringBefore("            ),\n        )")
        val publisher = service.substringAfter("private fun publishRoutePreparation(stage: RoutePreparationStage) {")
            .substringBefore("\n    }")

        assertTrue(providerCallback.contains("routePreparationStage == RoutePreparationStage.PREPARING"))
        assertTrue(providerCallback.contains("\"location.error-suppressed\""))
        assertTrue(providerCallback.contains("\"stage\" to RoutePreparationStage.PREPARING.wireName"))
        assertTrue(providerCallback.contains("onProviderError(routePreparationStage)"))
        assertTrue(publisher.contains("routePreparationStage = stage"))
    }
}
