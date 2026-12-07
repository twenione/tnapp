package com.trailnav.app

internal enum class PermissionRowState {
    GRANTED,
    CAN_REQUEST,
    NEEDS_SETTINGS,
}

internal fun permissionRowState(
    granted: Boolean,
    askedBefore: Boolean,
    shouldShowRationale: Boolean,
): PermissionRowState = when {
    granted -> PermissionRowState.GRANTED
    !askedBefore -> PermissionRowState.CAN_REQUEST
    shouldShowRationale -> PermissionRowState.CAN_REQUEST
    else -> PermissionRowState.NEEDS_SETTINGS
}

internal fun shouldShowFirstRun(firstRunDone: Boolean, serviceState: String?): Boolean =
    !firstRunDone && screenFor(serviceState) == AppScreen.HOME

internal fun firstRunStartEnabled(locationGranted: Boolean): Boolean = locationGranted

internal fun firstRunHighlightIndex(locationGranted: Boolean): Int? =
    if (locationGranted) null else 0
