package com.trailnav.app

import android.content.Context
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout

/** One shared implementation of the periodic voice interval row on both screens. */
internal class OnRouteVoiceControls(
    context: Context,
    private val isGuidanceActive: () -> Boolean,
    private val onActiveSelectionChanged: () -> Unit,
) {
    val view = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val choices = VoiceSelectionUi.INTERVAL_CHOICES
    private val buttons = choices.mapIndexed { index, (seconds, label) ->
        Button(context).apply {
            text = context.getString(label)
            minWidth = 0
            minimumWidth = 0
            setOnClickListener {
                val enabled = seconds > 0L
                NavigationPreferences.saveVoice(
                    context,
                    enabled,
                    seconds,
                    if (enabled) NavigationPreferences.PeriodicVoiceMode.TONE else NavigationPreferences.PeriodicVoiceMode.OFF,
                )
                render()
                if (isGuidanceActive()) onActiveSelectionChanged()
            }
        }.also { button ->
            view.addView(
                button,
                LinearLayout.LayoutParams(0, UiKit.dp(context, UiMetrics.CHIP_HEIGHT_DP), 1f).apply {
                    if (index < choices.lastIndex) marginEnd = UiKit.dp(context, 8)
                },
            )
        } to seconds
    }

    fun render() {
        val selectedSeconds = NavigationPreferences.voice(view.context).intervalSeconds
        buttons.forEach { (button, seconds) ->
            val selected = VoiceSelectionUi.intervalSelected(selectedSeconds, seconds)
            val label = button.text.toString()
            UiKit.styleChip(button, selected)
            button.contentDescription = if (selected) view.context.getString(R.string.item_selected, label) else label
        }
    }
}
