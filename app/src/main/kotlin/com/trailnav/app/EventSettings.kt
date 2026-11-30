package com.trailnav.app

import androidx.annotation.StringRes

import com.trailnav.core.GuideConfig

/** User-facing guidance events. Defaults are fixed by D-062. */
internal enum class GuideEvent(
    val id: String,
    @param:StringRes val labelRes: Int,
    val defaultEnabled: Boolean,
) {
    MILESTONE("E1", R.string.event_milestone, false),
    ELAPSED("E2", R.string.event_elapsed, false),
    REMAINING("E3", R.string.event_remaining, true),
    SLOPE("E4", R.string.event_slope, true),
    ELEVATION("E5", R.string.event_elevation, false),
    WAYPOINT("E6", R.string.event_waypoint, true),
    SUNSET("E7", R.string.event_sunset, true),
    SUNRISE("E8", R.string.event_sunrise, true),
}

internal data class EventRow(@StringRes val labelRes: Int, val events: List<GuideEvent>)

/** Immutable E1–E8 selection, independent of Android preferences and views. */
internal class EventSettings private constructor(
    private val enabledByEvent: Map<GuideEvent, Boolean>,
) {
    operator fun get(event: GuideEvent): Boolean = enabledByEvent.getValue(event)

    fun withEnabled(event: GuideEvent, enabled: Boolean): EventSettings =
        EventSettings(enabledByEvent.toMutableMap().apply { put(event, enabled) }.toMap())

    fun toPreferenceValues(): Map<String, Boolean> = GuideEvent.values().associate { event ->
        preferenceKey(event) to this[event]
    }

    fun toWireMap(): Map<String, Boolean> = GuideEvent.values().associate { event ->
        event.id to this[event]
    }

    fun toGuideConfig(base: GuideConfig = GuideConfig()): GuideConfig = base.copy(
        milestoneEnabled = this[GuideEvent.MILESTONE],
        elapsedEnabled = this[GuideEvent.ELAPSED],
        remainingEnabled = this[GuideEvent.REMAINING],
        slopeEnabled = this[GuideEvent.SLOPE],
        elevationEnabled = this[GuideEvent.ELEVATION],
        waypointEnabled = this[GuideEvent.WAYPOINT],
        sunsetEnabled = this[GuideEvent.SUNSET],
        sunriseEnabled = this[GuideEvent.SUNRISE],
    )

    fun toCheckedItems(): BooleanArray = GuideEvent.values().map(::get).toBooleanArray()

    override fun equals(other: Any?): Boolean =
        other is EventSettings && enabledByEvent == other.enabledByEvent

    override fun hashCode(): Int = enabledByEvent.hashCode()

    override fun toString(): String = enabledByEvent.toString()

    companion object {
        fun defaults(): EventSettings = EventSettings(
            GuideEvent.values().associateWith { it.defaultEnabled },
        )

        /** Missing, null, or invalid stored values fall back to D-062. */
        fun fromPreferenceValues(values: Map<String, Boolean?>): EventSettings = EventSettings(
            GuideEvent.values().associateWith { event ->
                values[preferenceKey(event)] ?: event.defaultEnabled
            },
        )

        fun fromCheckedItems(checked: BooleanArray): EventSettings {
            require(checked.size == GuideEvent.values().size) { "Exactly eight event selections are required" }
            return EventSettings(GuideEvent.values().mapIndexed { index, event -> event to checked[index] }.toMap())
        }

        private fun preferenceKey(event: GuideEvent): String = "event_${event.id.lowercase()}"
    }
}

internal fun guideConfigFor(eventSettings: EventSettings, roundTripEnabled: Boolean): GuideConfig =
    eventSettings.toGuideConfig().copy(roundTripEnabled = roundTripEnabled)

/** Pure dialog mapping keeps the Android multi-choice UI easy to verify. */
internal object EventSettingsUi {
    // E8 event_sunrise remains part of GuideEvent identity, while the UI combines it with sunset.
    val rows: List<EventRow> = listOf(
        EventRow(R.string.event_remaining, listOf(GuideEvent.REMAINING)),
        EventRow(R.string.event_slope, listOf(GuideEvent.SLOPE)),
        EventRow(R.string.event_waypoint, listOf(GuideEvent.WAYPOINT)),
        EventRow(R.string.event_sunset, listOf(GuideEvent.SUNSET, GuideEvent.SUNRISE)),
        EventRow(R.string.event_milestone, listOf(GuideEvent.MILESTONE)),
        EventRow(R.string.event_elapsed, listOf(GuideEvent.ELAPSED)),
        EventRow(R.string.event_elevation, listOf(GuideEvent.ELEVATION)),
    )

    fun rowChecked(settings: EventSettings, row: EventRow): Boolean =
        row.events.any { settings[it] }

    fun withRowEnabled(settings: EventSettings, row: EventRow, enabled: Boolean): EventSettings =
        row.events.fold(settings) { updated, event -> updated.withEnabled(event, enabled) }

    fun labels(resolve: (Int) -> String): List<String> = GuideEvent.values().map { event -> resolve(event.labelRes) }

    fun checkedItems(settings: EventSettings): BooleanArray = settings.toCheckedItems()

    fun settingsFromCheckedItems(checked: BooleanArray): EventSettings =
        EventSettings.fromCheckedItems(checked)

    fun defaultCheckedItems(): BooleanArray = checkedItems(EventSettings.defaults())

    fun resetToDefaults(checked: BooleanArray) {
        val defaults = defaultCheckedItems()
        require(checked.size == defaults.size) { "Exactly eight event selections are required" }
        defaults.copyInto(checked)
    }

    /** A cancelled dialog yields no value, so callers cannot persist its draft. */
    fun resolveDialogSelection(
        checked: BooleanArray,
        accepted: Boolean,
    ): EventSettings? = if (accepted) settingsFromCheckedItems(checked) else null
}

internal data class NavigationSettingsSelection(
    val eventSettings: EventSettings,
    val onDemandEnabled: Boolean,
    val imuCollectEnabled: Boolean,
    val onDemandResponseMode: DistanceTimeMode = DistanceTimeMode.Both,
)

internal data class NavigationSettingsDefaults(
    val onDemandEnabled: Boolean = true,
    val imuCollectEnabled: Boolean = false,
    val onDemandResponseMode: DistanceTimeMode = DistanceTimeMode.Both,
)

/** Keeps independent navigation settings separate from the E1–E8 event selections. */
internal object NavigationSettingsUi {
    fun resetToDefaults(eventChecked: BooleanArray): NavigationSettingsDefaults {
        EventSettingsUi.resetToDefaults(eventChecked)
        return NavigationSettingsDefaults()
    }

    fun resolveDialogSelection(
        eventChecked: BooleanArray,
        onDemandEnabled: Boolean,
        imuCollectEnabled: Boolean,
        accepted: Boolean,
        onDemandResponseMode: DistanceTimeMode = DistanceTimeMode.Both,
    ): NavigationSettingsSelection? {
        val settings = EventSettingsUi.resolveDialogSelection(eventChecked, accepted) ?: return null
        return NavigationSettingsSelection(settings, onDemandEnabled, imuCollectEnabled, onDemandResponseMode)
    }
}
