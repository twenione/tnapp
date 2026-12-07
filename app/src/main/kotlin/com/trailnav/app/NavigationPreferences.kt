package com.trailnav.app

import android.content.Context

/** Small process-independent store shared by the activity and foreground service. */
internal object NavigationPreferences {
    const val STATE_IDLE = "IDLE"
    const val STATE_RUNNING = "RUNNING"

    const val DEFAULT_VOICE_INTERVAL_SECONDS = 60L

    private const val PREFS = "trailnav.navigation"
    private const val KEY_VOICE_ENABLED = "voice_on_route_enabled"
    private const val KEY_VOICE_INTERVAL_SECONDS = "voice_on_route_interval_seconds"
    private const val KEY_VOICE_MODE = "voice_on_route_mode"
    private const val KEY_ON_DEMAND_ENABLED = "ondemand_enabled"
    private const val KEY_ON_DEMAND_RESPONSE_MODE = "ondemand_response_mode"
    private const val KEY_IMU_COLLECT_ENABLED = "imu_collect_enabled"
    private const val KEY_ROUND_TRIP_ENABLED = "round_trip_enabled"
    private const val KEY_SERVICE_STATE = "service_state"
    private const val KEY_ACTIVE_SESSION_ID = "active_session_id"
    private const val KEY_ACTIVE_ROUTE_NAME = "active_route_name"
    private const val KEY_FIRST_RUN_DONE = "first_run_done"
    private const val KEY_SOUND_CHECK_HIDDEN = "sound_check_hidden"
    private const val KEY_PERMISSION_ASKED_LOCATION = "permission_asked_location"
    private const val KEY_PERMISSION_ASKED_NOTIFICATION = "permission_asked_notification"

    enum class PermissionKind {
        LOCATION,
        NOTIFICATION,
    }

    enum class PeriodicVoiceMode {
        OFF,
        TONE;

        companion object {
            fun fromWire(value: String?): PeriodicVoiceMode =
                if (value == OFF.name) OFF else TONE
        }
    }

    data class VoiceConfig(
        val enabled: Boolean,
        val intervalSeconds: Long,
        val mode: PeriodicVoiceMode = if (enabled) PeriodicVoiceMode.TONE else PeriodicVoiceMode.OFF,
    )

    fun voice(context: Context): VoiceConfig {
        val values = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!values.contains(KEY_VOICE_INTERVAL_SECONDS)) {
            return VoiceConfig(true, DEFAULT_VOICE_INTERVAL_SECONDS, PeriodicVoiceMode.TONE)
        }
        val interval = values.getLong(KEY_VOICE_INTERVAL_SECONDS, 0L)
        val enabled = values.getBoolean(KEY_VOICE_ENABLED, false) && interval > 0L
        val mode = PeriodicVoiceMode.fromWire(values.getString(KEY_VOICE_MODE, null))
        return VoiceConfig(enabled, interval, if (enabled) mode else PeriodicVoiceMode.OFF)
    }

    fun saveVoice(
        context: Context,
        enabled: Boolean,
        intervalSeconds: Long,
        mode: PeriodicVoiceMode = if (enabled) PeriodicVoiceMode.TONE else PeriodicVoiceMode.OFF,
    ) {
        val active = enabled && intervalSeconds > 0L && mode != PeriodicVoiceMode.OFF
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_VOICE_ENABLED, active)
            .putLong(KEY_VOICE_INTERVAL_SECONDS, if (intervalSeconds > 0L) intervalSeconds else 0L)
            .putString(KEY_VOICE_MODE, if (active) mode.name else PeriodicVoiceMode.OFF.name)
            .apply()
    }

    fun onDemandEnabled(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_ON_DEMAND_ENABLED, true)

    fun saveOnDemandEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ON_DEMAND_ENABLED, enabled)
            .apply()
    }

    fun onDemandResponseMode(context: Context): DistanceTimeMode {
        val value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ON_DEMAND_RESPONSE_MODE, null)
        return when (value) {
            "distance" -> DistanceTimeMode.DistanceOnly
            "time" -> DistanceTimeMode.TimeOnly
            else -> DistanceTimeMode.Both
        }
    }

    fun saveOnDemandResponseMode(context: Context, mode: DistanceTimeMode) {
        val value = when (mode) {
            DistanceTimeMode.Both -> "both"
            DistanceTimeMode.DistanceOnly -> "distance"
            DistanceTimeMode.TimeOnly -> "time"
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ON_DEMAND_RESPONSE_MODE, value)
            .apply()
    }

    fun imuCollectEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_IMU_COLLECT_ENABLED, false)

    fun saveImuCollectEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_IMU_COLLECT_ENABLED, enabled)
            .apply()
    }

    fun roundTripEnabled(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_ROUND_TRIP_ENABLED, false)

    fun saveRoundTripEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ROUND_TRIP_ENABLED, enabled)
            .apply()
    }

    fun activeRouteName(context: Context): String? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_ACTIVE_ROUTE_NAME, null)

    fun saveActiveRouteName(context: Context, routeName: String?) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (routeName.isNullOrBlank()) editor.remove(KEY_ACTIVE_ROUTE_NAME)
        else editor.putString(KEY_ACTIVE_ROUTE_NAME, routeName)
        editor.apply()
    }

    fun eventSettings(context: Context): EventSettings {
        val storedValues = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
            .mapValues { (_, value) -> value as? Boolean }
        return EventSettings.fromPreferenceValues(storedValues)
    }

    fun saveEventSettings(context: Context, settings: EventSettings) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        settings.toPreferenceValues().forEach { (key, enabled) -> editor.putBoolean(key, enabled) }
        editor.apply()
    }

    fun firstRunDone(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_FIRST_RUN_DONE, false)

    fun saveFirstRunDone(context: Context, done: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_FIRST_RUN_DONE, done)
            .apply()
    }

    fun soundCheckHidden(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SOUND_CHECK_HIDDEN, false)

    fun saveSoundCheckHidden(context: Context, hidden: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_SOUND_CHECK_HIDDEN, hidden)
            .apply()
    }

    fun permissionAsked(context: Context, kind: PermissionKind): Boolean {
        val key = when (kind) {
            PermissionKind.LOCATION -> KEY_PERMISSION_ASKED_LOCATION
            PermissionKind.NOTIFICATION -> KEY_PERMISSION_ASKED_NOTIFICATION
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(key, false)
    }

    fun savePermissionAsked(context: Context, kind: PermissionKind) {
        val key = when (kind) {
            PermissionKind.LOCATION -> KEY_PERMISSION_ASKED_LOCATION
            PermissionKind.NOTIFICATION -> KEY_PERMISSION_ASKED_NOTIFICATION
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(key, true)
            .apply()
    }

    fun state(context: Context): String = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_SERVICE_STATE, STATE_IDLE) ?: STATE_IDLE

    fun setState(context: Context, state: String, activeSessionId: String? = null) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SERVICE_STATE, state)
            .apply {
                if (state == STATE_IDLE || activeSessionId == null) remove(KEY_ACTIVE_SESSION_ID)
                else putString(KEY_ACTIVE_SESSION_ID, activeSessionId)
                if (state == STATE_IDLE) remove(KEY_ACTIVE_ROUTE_NAME)
            }
            .apply()
    }

    fun activeSessionId(context: Context): String? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_ACTIVE_SESSION_ID, null)
}
