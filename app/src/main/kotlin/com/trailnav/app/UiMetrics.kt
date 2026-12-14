package com.trailnav.app

internal object UiMetrics {
    const val MIN_TOUCH_DP = 48
    const val SCREEN_SIDE_MARGIN_DP = 20
    const val SCREEN_HEADER_HEIGHT_DP = 56
    const val SCREEN_HEADER_CONTENT_GAP_DP = 12
    const val SCREEN_BOTTOM_PADDING_DP = 24
    const val GAP_DP = 12
    const val GUIDANCE_END_HOLD_DURATION_MILLIS = 1_500L

    const val RADIUS_CARD_DP = 14
    const val RADIUS_BUTTON_LARGE_DP = 16
    const val RADIUS_STATUS_CARD_DP = 20
    const val RADIUS_SHEET_TOP_DP = 24
    const val RADIUS_BUTTON_SMALL_DP = 10
    const val RADIUS_DIALOG_DP = 20

    const val BORDER_DP = 1
    const val BORDER_ACCENT_DP_F = 1.5f
    const val BORDER_SELECTED_DP = 2

    const val TEXT_SCREEN_TITLE_SP = 26
    const val TEXT_SCREEN_TITLE_WITH_BACK_SP = 22
    const val TEXT_SHEET_TITLE_SP = 22
    const val TEXT_KEY_NUMBER_SP = 40
    const val TEXT_REMAINING_SP = 30
    const val TEXT_LIST_NAME_SP = 18
    const val TEXT_BODY_SP = 16
    const val TEXT_DESC_SP = 14
    const val TEXT_SMALL_SP = 13

    const val CHIP_HEIGHT_DP = 48

    enum class ButtonSize(val heightDp: Int, val radiusDp: Int, val textSp: Int) {
        RETURN(84, 18, 24),
        LARGE(64, 16, 20),
        REGULAR(56, 16, 20),
        MEDIUM(52, 16, 18),
        SMALL(48, 10, 16),
    }
}
