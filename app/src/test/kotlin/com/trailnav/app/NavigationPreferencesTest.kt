package com.trailnav.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavigationPreferencesTest {
    @Test
    fun onDemandResponseModeDefaultsToBothAndSavedValuesRoundTripIndependently() {
        val context = InMemoryPreferencesContext()

        assertEquals(DistanceTimeMode.Both, NavigationPreferences.onDemandResponseMode(context))
        assertEquals(null, context.preferences.getAll()["ondemand_response_mode"])

        NavigationPreferences.saveOnDemandEnabled(context, false)
        NavigationPreferences.saveOnDemandResponseMode(context, DistanceTimeMode.TimeOnly)
        assertEquals(DistanceTimeMode.TimeOnly, NavigationPreferences.onDemandResponseMode(context))
        assertEquals(false, NavigationPreferences.onDemandEnabled(context))

        NavigationPreferences.saveOnDemandResponseMode(context, DistanceTimeMode.DistanceOnly)
        assertEquals(DistanceTimeMode.DistanceOnly, NavigationPreferences.onDemandResponseMode(context))
        assertEquals(false, NavigationPreferences.onDemandEnabled(context))
        assertEquals("distance", context.preferences.getAll()["ondemand_response_mode"])
    }

    @Test
    fun imuCollectionDefaultsOffAndSavedValuesRoundTrip() {
        val context = InMemoryPreferencesContext()

        assertFalse(NavigationPreferences.imuCollectEnabled(context))
        NavigationPreferences.saveImuCollectEnabled(context, true)
        assertTrue(NavigationPreferences.imuCollectEnabled(context))
        assertEquals(true, context.preferences.getAll()["imu_collect_enabled"])

        NavigationPreferences.saveImuCollectEnabled(context, false)
        assertFalse(NavigationPreferences.imuCollectEnabled(context))
    }

    @Test
    fun roundTripSettingDefaultsOffAndSavedValueRoundTrips() {
        val context = InMemoryPreferencesContext()

        assertFalse(NavigationPreferences.roundTripEnabled(context))
        assertEquals(null, context.preferences.getAll()["round_trip_enabled"])
        NavigationPreferences.saveRoundTripEnabled(context, true)
        assertTrue(NavigationPreferences.roundTripEnabled(context))
        assertEquals(true, context.preferences.getAll()["round_trip_enabled"])
        NavigationPreferences.saveRoundTripEnabled(context, false)
        assertFalse(NavigationPreferences.roundTripEnabled(context))
    }

    @Test
    fun resetDefaultsDraftTurnsImuCollectionOffOnlyWhenSaved() {
        val context = InMemoryPreferencesContext()
        NavigationPreferences.saveImuCollectEnabled(context, true)
        NavigationPreferences.saveOnDemandResponseMode(context, DistanceTimeMode.TimeOnly)
        val eventDraft = BooleanArray(GuideEvent.values().size) { true }

        val defaults = NavigationSettingsUi.resetToDefaults(eventDraft)
        assertTrue(NavigationPreferences.imuCollectEnabled(context))
        assertEquals(DistanceTimeMode.TimeOnly, NavigationPreferences.onDemandResponseMode(context))

        val cancelled = NavigationSettingsUi.resolveDialogSelection(
            eventChecked = eventDraft,
            onDemandEnabled = defaults.onDemandEnabled,
            imuCollectEnabled = defaults.imuCollectEnabled,
            accepted = false,
        )
        assertNull(cancelled)
        assertTrue(NavigationPreferences.imuCollectEnabled(context))
        assertEquals(DistanceTimeMode.TimeOnly, NavigationPreferences.onDemandResponseMode(context))

        val accepted = requireNotNull(
            NavigationSettingsUi.resolveDialogSelection(
                eventChecked = eventDraft,
                onDemandEnabled = defaults.onDemandEnabled,
                imuCollectEnabled = defaults.imuCollectEnabled,
                accepted = true,
                onDemandResponseMode = defaults.onDemandResponseMode,
            ),
        )
        NavigationPreferences.saveImuCollectEnabled(context, accepted.imuCollectEnabled)
        NavigationPreferences.saveOnDemandResponseMode(context, accepted.onDemandResponseMode)

        assertFalse(NavigationPreferences.imuCollectEnabled(context))
        assertEquals(DistanceTimeMode.Both, NavigationPreferences.onDemandResponseMode(context))
        assertEquals("both", context.preferences.getAll()["ondemand_response_mode"])
    }

    @Test
    fun missingVoiceIntervalDefaultsToOneMinuteWithoutWritingPreference() {
        val context = InMemoryPreferencesContext()

        assertEquals(
            NavigationPreferences.VoiceConfig(true, 60L, NavigationPreferences.PeriodicVoiceMode.TONE),
            NavigationPreferences.voice(context),
        )
        assertFalse(context.preferences.contains("voice_on_route_interval_seconds"))
    }

    @Test
    fun savedVoiceOffRemainsOffWhenReadAgain() {
        val context = InMemoryPreferencesContext()

        NavigationPreferences.saveVoice(context, enabled = false, intervalSeconds = 0L)

        assertEquals(
            NavigationPreferences.VoiceConfig(false, 0L, NavigationPreferences.PeriodicVoiceMode.OFF),
            NavigationPreferences.voice(context),
        )
        assertTrue(context.preferences.contains("voice_on_route_interval_seconds"))
    }

    @Test
    fun savedVoiceIntervalIsReadWithToneMode() {
        val context = InMemoryPreferencesContext()

        NavigationPreferences.saveVoice(context, enabled = true, intervalSeconds = 300L)

        assertEquals(
            NavigationPreferences.VoiceConfig(true, 300L, NavigationPreferences.PeriodicVoiceMode.TONE),
            NavigationPreferences.voice(context),
        )
    }

    @Test
    fun legacySavedVoiceDisabledWithPositiveIntervalRemainsOff() {
        val context = InMemoryPreferencesContext()
        context.preferences.edit()
            .putBoolean("voice_on_route_enabled", false)
            .putLong("voice_on_route_interval_seconds", 180L)
            .apply()

        assertEquals(
            NavigationPreferences.VoiceConfig(false, 180L, NavigationPreferences.PeriodicVoiceMode.OFF),
            NavigationPreferences.voice(context),
        )
    }
    @Test
    fun firstRunAndPermissionAskedDefaultFalseWithoutWritingPreferences() {
        val context = InMemoryPreferencesContext()

        assertFalse(NavigationPreferences.firstRunDone(context))
        assertFalse(NavigationPreferences.permissionAsked(context, NavigationPreferences.PermissionKind.LOCATION))
        assertFalse(NavigationPreferences.permissionAsked(context, NavigationPreferences.PermissionKind.NOTIFICATION))
        assertTrue(context.preferences.all.isEmpty())
    }

    @Test
    fun firstRunCompletionCanBeSaved() {
        val context = InMemoryPreferencesContext()

        NavigationPreferences.saveFirstRunDone(context, true)

        assertTrue(NavigationPreferences.firstRunDone(context))
        assertEquals(true, context.preferences.all["first_run_done"])
    }

    @Test
    fun askedPermissionStateIsSavedIndependentlyByKind() {
        val context = InMemoryPreferencesContext()

        NavigationPreferences.savePermissionAsked(context, NavigationPreferences.PermissionKind.LOCATION)

        assertTrue(NavigationPreferences.permissionAsked(context, NavigationPreferences.PermissionKind.LOCATION))
        assertFalse(NavigationPreferences.permissionAsked(context, NavigationPreferences.PermissionKind.NOTIFICATION))
        NavigationPreferences.savePermissionAsked(context, NavigationPreferences.PermissionKind.NOTIFICATION)
        assertTrue(NavigationPreferences.permissionAsked(context, NavigationPreferences.PermissionKind.NOTIFICATION))
    }

    @Test
    fun firstRunKeysDoNotChangeEventSettings() {
        val context = InMemoryPreferencesContext()
        val defaults = NavigationPreferences.eventSettings(context)

        NavigationPreferences.saveFirstRunDone(context, true)
        NavigationPreferences.savePermissionAsked(context, NavigationPreferences.PermissionKind.LOCATION)
        NavigationPreferences.savePermissionAsked(context, NavigationPreferences.PermissionKind.NOTIFICATION)

        assertEquals(defaults, NavigationPreferences.eventSettings(context))
    }

    @Test
    fun soundCheckHiddenDefaultsFalseAndPersistsIndependently() {
        val context = InMemoryPreferencesContext()
        val eventDefaults = NavigationPreferences.eventSettings(context)

        assertFalse(NavigationPreferences.soundCheckHidden(context))
        assertFalse(context.preferences.contains("sound_check_hidden"))

        NavigationPreferences.saveSoundCheckHidden(context, true)
        assertTrue(NavigationPreferences.soundCheckHidden(context))
        assertEquals(true, context.preferences.all["sound_check_hidden"])

        val eventDraft = EventSettingsUi.checkedItems(NavigationPreferences.eventSettings(context))
        val resetDefaults = NavigationSettingsUi.resetToDefaults(eventDraft)
        NavigationPreferences.saveEventSettings(context, EventSettingsUi.settingsFromCheckedItems(eventDraft))
        NavigationPreferences.saveOnDemandEnabled(context, resetDefaults.onDemandEnabled)
        NavigationPreferences.saveOnDemandResponseMode(context, resetDefaults.onDemandResponseMode)
        assertTrue(NavigationPreferences.soundCheckHidden(context))

        NavigationPreferences.saveSoundCheckHidden(context, false)
        assertFalse(NavigationPreferences.soundCheckHidden(context))
        assertEquals(false, context.preferences.all["sound_check_hidden"])
        assertEquals(eventDefaults, NavigationPreferences.eventSettings(context))
    }
}

private class InMemoryPreferencesContext : ContextWrapper(null) {
    val preferences = InMemorySharedPreferences()

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preferences
}

private class InMemorySharedPreferences : SharedPreferences {
    private val values = mutableMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()
    override fun getString(name: String, defValue: String?): String? = values[name] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(name: String, defValues: MutableSet<String>?): MutableSet<String>? =
        (values[name] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(name: String, defValue: Int): Int = values[name] as? Int ?: defValue
    override fun getLong(name: String, defValue: Long): Long = values[name] as? Long ?: defValue
    override fun getFloat(name: String, defValue: Float): Float = values[name] as? Float ?: defValue
    override fun getBoolean(name: String, defValue: Boolean): Boolean = values[name] as? Boolean ?: defValue
    override fun contains(name: String): Boolean = values.containsKey(name)
    override fun edit(): SharedPreferences.Editor = InMemoryEditor()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    private inner class InMemoryEditor : SharedPreferences.Editor {
        private val updates = mutableMapOf<String, Any?>()
        private val removals = mutableSetOf<String>()
        private var clearAll = false

        override fun putString(name: String, value: String?): SharedPreferences.Editor = update(name, value)
        override fun putStringSet(name: String, values: MutableSet<String>?): SharedPreferences.Editor =
            update(name, values?.toMutableSet())
        override fun putInt(name: String, value: Int): SharedPreferences.Editor = update(name, value)
        override fun putLong(name: String, value: Long): SharedPreferences.Editor = update(name, value)
        override fun putFloat(name: String, value: Float): SharedPreferences.Editor = update(name, value)
        override fun putBoolean(name: String, value: Boolean): SharedPreferences.Editor = update(name, value)
        override fun remove(name: String): SharedPreferences.Editor = apply {
            updates.remove(name)
            removals += name
        }
        override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
        override fun commit(): Boolean {
            if (clearAll) values.clear()
            removals.forEach(values::remove)
            values.putAll(updates)
            return true
        }
        override fun apply() {
            commit()
        }

        private fun update(name: String, value: Any?): SharedPreferences.Editor = apply {
            removals.remove(name)
            updates[name] = value
        }
    }
}
