package com.trailnav.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsRowsTest {
    @Test
    fun rowsHaveTheSpecifiedSevenRowOrderAndMapping() {
        assertEquals(
            listOf(
                EventRow(R.string.event_remaining, listOf(GuideEvent.REMAINING)),
                EventRow(R.string.event_slope, listOf(GuideEvent.SLOPE)),
                EventRow(R.string.event_waypoint, listOf(GuideEvent.WAYPOINT)),
                EventRow(R.string.event_sunset, listOf(GuideEvent.SUNSET, GuideEvent.SUNRISE)),
                EventRow(R.string.event_milestone, listOf(GuideEvent.MILESTONE)),
                EventRow(R.string.event_elapsed, listOf(GuideEvent.ELAPSED)),
                EventRow(R.string.event_elevation, listOf(GuideEvent.ELEVATION)),
            ),
            EventSettingsUi.rows,
        )
    }

    @Test
    fun everyGuideEventAppearsInExactlyOneRow() {
        val counts = EventSettingsUi.rows.flatMap { it.events }.groupingBy { it }.eachCount()
        assertEquals(GuideEvent.values().toSet(), counts.keys)
        assertTrue(counts.values.all { it == 1 })
    }

    @Test
    fun combinedSunsetSunriseRowIsCheckedWhenEitherEventIsEnabled() {
        val combined = EventSettingsUi.rows[3]
        fun settings(sunset: Boolean, sunrise: Boolean): EventSettings =
            GuideEvent.values().fold(EventSettings.defaults()) { current, event ->
                current.withEnabled(event, false)
            }.withEnabled(GuideEvent.SUNSET, sunset)
                .withEnabled(GuideEvent.SUNRISE, sunrise)

        assertTrue(EventSettingsUi.rowChecked(settings(sunset = true, sunrise = false), combined))
        assertTrue(EventSettingsUi.rowChecked(settings(sunset = false, sunrise = true), combined))
        assertTrue(EventSettingsUi.rowChecked(settings(sunset = true, sunrise = true), combined))
        assertFalse(EventSettingsUi.rowChecked(settings(sunset = false, sunrise = false), combined))
    }

    @Test
    fun enablingAndDisablingCombinedRowChangesBothEventsAndPreservesOthers() {
        val initial = GuideEvent.values().fold(EventSettings.defaults()) { current, event ->
            current.withEnabled(event, event.ordinal % 2 == 0)
        }
        val combined = EventSettingsUi.rows[3]

        val enabled = EventSettingsUi.withRowEnabled(initial, combined, true)
        assertTrue(enabled[GuideEvent.SUNSET])
        assertTrue(enabled[GuideEvent.SUNRISE])
        GuideEvent.values().filterNot { it in combined.events }.forEach { event ->
            assertEquals(initial[event], enabled[event])
        }

        val disabled = EventSettingsUi.withRowEnabled(enabled, combined, false)
        assertFalse(disabled[GuideEvent.SUNSET])
        assertFalse(disabled[GuideEvent.SUNRISE])
        GuideEvent.values().filterNot { it in combined.events }.forEach { event ->
            assertEquals(initial[event], disabled[event])
        }
    }

    @Test
    fun aSingleEventRowChangesOnlyItsEvent() {
        val initial = EventSettings.defaults()
        val slopeRow = EventSettingsUi.rows[1]
        val changed = EventSettingsUi.withRowEnabled(initial, slopeRow, false)
        assertFalse(changed[GuideEvent.SLOPE])
        GuideEvent.values().filterNot { it in slopeRow.events }.forEach { event ->
            assertEquals(initial[event], changed[event])
        }
    }

    @Test
    fun defaultsShowFourEnabledRowsAndThreeDisabledRows() {
        assertEquals(
            listOf(true, true, true, true, false, false, false),
            EventSettingsUi.rows.map { EventSettingsUi.rowChecked(EventSettings.defaults(), it) },
        )
    }

    @Test
    fun rowChangesKeepPreferenceAndWireKeysAtE1ThroughE8() {
        val changed = EventSettingsUi.withRowEnabled(EventSettings.defaults(), EventSettingsUi.rows[3], false)
        assertEquals((1..8).map { "event_e$it" }.toSet(), changed.toPreferenceValues().keys)
        assertEquals((1..8).map { "E$it" }.toSet(), changed.toWireMap().keys)
    }

    @Test
    fun resetConfirmationPromisesToKeepVoiceInterval() {
        assertTrue(TestStrings.text("settings_reset_confirm_message").contains("신호음 간격은 바뀌지 않아요"))
    }
}
