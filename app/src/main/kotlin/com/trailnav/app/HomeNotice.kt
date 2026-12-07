package com.trailnav.app

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

internal object HomeNotice {
    fun durationMillis(text: CharSequence?): Long = when {
        text.isNullOrEmpty() -> 0L
        text.contains('\n') -> MULTILINE_DURATION_MILLIS
        else -> SINGLE_LINE_DURATION_MILLIS
    }

    const val SINGLE_LINE_DURATION_MILLIS = 4_000L
    const val MULTILINE_DURATION_MILLIS = 8_000L
}

internal class HomeNoticeBar(context: Context) : FrameLayout(context) {
    private val messageView = TextView(context).apply {
        UiKit.applyText(this, UiKit.TextRole.DESCRIPTION, R.color.tn_surface)
        gravity = Gravity.CENTER_VERTICAL
        setHorizontallyScrolling(false)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private val hideRunnable = Runnable { hide() }

    init {
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = GradientDrawable().apply {
            setColor(ContextCompat.getColor(context, R.color.tn_text))
            cornerRadius = dp(UiMetrics.RADIUS_BUTTON_SMALL_DP).toFloat()
        }
        addView(
            messageView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL),
        )
        visibility = View.GONE
    }

    fun show(text: CharSequence?) {
        removeCallbacks(hideRunnable)
        val duration = HomeNotice.durationMillis(text)
        if (duration == 0L) {
            hide()
            return
        }
        messageView.text = text
        visibility = View.VISIBLE
        postDelayed(hideRunnable, duration)
    }

    fun hide() {
        removeCallbacks(hideRunnable)
        messageView.text = ""
        visibility = View.GONE
    }

    fun cancelPendingRemoval() {
        removeCallbacks(hideRunnable)
    }

    private fun dp(value: Int): Int = UiKit.dp(context, value)
}
