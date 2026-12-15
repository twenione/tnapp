package com.trailnav.app

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File

internal enum class MapOpenResult { OPENED, FILE_UNREADABLE, NO_APP }

internal fun openRouteInMapApp(activity: Activity, route: SavedRoute): MapOpenResult {
    if (!RouteCatalog.isReadable(activity, route)) return MapOpenResult.FILE_UNREADABLE

    val originalUri = Uri.parse(route.uri)
    val copyUri = copyRouteToMapCache(activity, route, originalUri)
    val sourceUris = buildList {
        copyUri?.takeIf { it != originalUri }?.let(::add)
        add(originalUri)
    }
    val actualType = sourceUris.firstOrNull()?.let { uri ->
        runCatching { activity.contentResolver.getType(uri) }.getOrNull()
    }
    val outcome = runFallbackAttempts(sourceUris.map(Uri::toString), fallbackIntentShapes(actualType)) { uriKey, shape ->
        val intent = mapViewIntent(Uri.parse(uriKey), shape.mimeType)
        try {
            activity.startActivity(intent)
            FallbackAttemptResult.SUCCESS
        } catch (_: android.content.ActivityNotFoundException) {
            FallbackAttemptResult.NOT_FOUND
        } catch (_: SecurityException) {
            FallbackAttemptResult.SECURITY_REJECTED
        }
    }
    Log.d("MapLauncher", "attempts=${outcome.attempts}, not_found=${outcome.notFound}, security_rejected=${outcome.securityRejected}")
    return if (outcome.successShape != null) MapOpenResult.OPENED else MapOpenResult.NO_APP
}

private fun mapViewIntent(uri: Uri, type: String?): Intent = Intent(Intent.ACTION_VIEW).apply {
    data = uri
    if (type != null) this.type = type
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    clipData = ClipData.newRawUri("", uri)
}

private fun copyRouteToMapCache(activity: Activity, route: SavedRoute, uri: Uri): Uri? {
    return try {
        val shared = File(activity.cacheDir, "exports/map").apply { mkdirs() }
        val safeName = route.displayName.substringAfterLast('/').ifBlank { "route.gpx" }
        val target = File(shared, safeName)
        val input = activity.contentResolver.openInputStream(uri) ?: return null
        input.use { source ->
            target.outputStream().use { output -> source.copyTo(output) }
        }
        FileProvider.getUriForFile(activity, "${BuildConfig.APPLICATION_ID}.fileprovider", target)
    } catch (_: Exception) {
        null
    }
}
