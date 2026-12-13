package com.trailnav.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UiMetricsTest {
    @Test
    fun screenHeadersUseTheSharedGeometryAndBackTitleScale() {
        assertEquals(56, UiMetrics.SCREEN_HEADER_HEIGHT_DP)
        assertEquals(12, UiMetrics.SCREEN_HEADER_CONTENT_GAP_DP)
        assertEquals(24, UiMetrics.SCREEN_BOTTOM_PADDING_DP)
        assertEquals(22, UiMetrics.TEXT_SCREEN_TITLE_WITH_BACK_SP)
    }

    @Test
    fun minimumTouchSizeIsFortyEightDp() {
        assertEquals(48, UiMetrics.MIN_TOUCH_DP)
    }

    @Test
    fun buttonSizesMatchTheLookAndFeelTable() {
        assertButtonSize(UiMetrics.ButtonSize.RETURN, 84, 18, 24)
        assertButtonSize(UiMetrics.ButtonSize.LARGE, 64, 16, 20)
        assertButtonSize(UiMetrics.ButtonSize.REGULAR, 56, 16, 20)
        assertButtonSize(UiMetrics.ButtonSize.MEDIUM, 52, 16, 18)
        assertButtonSize(UiMetrics.ButtonSize.SMALL, 48, 10, 16)
        UiMetrics.ButtonSize.values().forEach { size ->
            assertTrue(size.heightDp >= UiMetrics.MIN_TOUCH_DP, "$size must meet the touch-height minimum")
        }
    }

    @Test
    fun chipsMeetTheMinimumTouchSize() {
        assertTrue(UiMetrics.CHIP_HEIGHT_DP >= UiMetrics.MIN_TOUCH_DP)
    }

    @Test
    fun textRolesMatchTheLookAndFeelTable() {
        assertEquals(26, UiMetrics.TEXT_SCREEN_TITLE_SP)
        assertEquals(22, UiMetrics.TEXT_SHEET_TITLE_SP)
        assertEquals(40, UiMetrics.TEXT_KEY_NUMBER_SP)
        assertEquals(30, UiMetrics.TEXT_REMAINING_SP)
        assertEquals(18, UiMetrics.TEXT_LIST_NAME_SP)
        assertEquals(16, UiMetrics.TEXT_BODY_SP)
        assertEquals(14, UiMetrics.TEXT_DESC_SP)
        assertEquals(13, UiMetrics.TEXT_SMALL_SP)
    }

    private fun assertButtonSize(size: UiMetrics.ButtonSize, height: Int, radius: Int, text: Int) {
        assertEquals(height, size.heightDp)
        assertEquals(radius, size.radiusDp)
        assertEquals(text, size.textSp)
    }
}
