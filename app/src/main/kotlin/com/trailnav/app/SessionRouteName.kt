package com.trailnav.app

internal fun gpxHashFromManifest(text: String): String? =
    Regex("\"gpx_hash\"\\s*:\\s*\"sha256:([^\"]+)\"")
        .find(text)
        ?.groupValues
        ?.getOrNull(1)

internal sealed interface SessionRoute {
    data class Known(val name: String) : SessionRoute
    object Deleted : SessionRoute
    object Unknown : SessionRoute
}

internal fun resolveSessionRoute(routeHash: String?, routes: List<SavedRoute>): SessionRoute {
    if (routeHash == null) return SessionRoute.Unknown
    val route = routes.firstOrNull { it.sha256 == routeHash } ?: return SessionRoute.Deleted
    return SessionRoute.Known(route.displayName)
}
