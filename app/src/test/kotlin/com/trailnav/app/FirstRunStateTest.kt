package com.trailnav.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FirstRunStateTest {
    @Test
    fun firstRunStartRequiresLocationPermission() {
        assertTrue(firstRunStartEnabled(locationGranted = true))
        assertFalse(firstRunStartEnabled(locationGranted = false))
    }

    @Test
    fun permissionRowStateDistinguishesGrantedRequestableAndPermanentDenial() {
        assertEquals(PermissionRowState.GRANTED, permissionRowState(true, false, false))
        assertEquals(PermissionRowState.CAN_REQUEST, permissionRowState(false, false, false))
        assertEquals(PermissionRowState.CAN_REQUEST, permissionRowState(false, true, true))
        assertEquals(PermissionRowState.NEEDS_SETTINGS, permissionRowState(false, true, false))
    }

    @Test
    fun firstRunOnlyShowsBeforeCompletionWhileHomeIsActive() {
        assertTrue(shouldShowFirstRun(firstRunDone = false, serviceState = NavigationPreferences.STATE_IDLE))
        assertTrue(shouldShowFirstRun(firstRunDone = false, serviceState = null))
        assertFalse(shouldShowFirstRun(firstRunDone = false, serviceState = NavigationPreferences.STATE_RUNNING))
        assertFalse(shouldShowFirstRun(firstRunDone = true, serviceState = NavigationPreferences.STATE_IDLE))
    }

    @Test
    fun manifestDoesNotRequestBatteryExemptionOrBackgroundLocation() {
        val manifest = File("src/main/AndroidManifest.xml").readText()

        assertFalse(manifest.contains("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"))
        assertFalse(manifest.contains("android.permission.ACCESS_BACKGROUND_LOCATION"))
    }
}
