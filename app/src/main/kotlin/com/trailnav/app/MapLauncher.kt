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
    val queryUri = sourceUris.first()
    val actualType = runCatching { activity.contentResolver.getType(queryUri) }.getOrNull()
    val shapes = fallbackIntentShapes(actualType)
    val counts = shapes.map { shape ->
        val count = runCatching {
            activity.packageManager.queryIntentActivities(mapViewIntent(queryUri, shape.mimeType), 0)
                .mapNotNull { it.activityInfo?.packageName }
                .filter { it != activity.packageName }
                .distinct()
                .size
        }.getOrDefault(0)
        shape to count
    }
    val picked = pickBestMapShape(counts)
    val attemptShapes = if (picked == null) shapes else listOf(picked) + shapes.filterNot { it == picked }
    val outcome = runFallbackAttempts(sourceUris.map(Uri::toString), attemptShapes) { uriKey, shape ->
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
    val shapeCounts = counts.joinToString(",") { (shape, count) -> "${shapeLogName(shape)}:$count" }
    Log.d("MapLauncher", "shapes=$shapeCounts picked=${picked?.let(::shapeLogName) ?: "none"} attempts=${outcome.attempts} not_found=${outcome.notFound} security_rejected=${outcome.securityRejected}")
    return if (outcome.successShape != null) MapOpenResult.OPENED else MapOpenResult.NO_APP
}

internal fun pickBestMapShape(counts: List<Pair<MapFallbackShape, Int>>): MapFallbackShape? {
    var best: MapFallbackShape? = null
    var bestCount = 0
    for ((shape, count) in counts) {
        if (count > bestCount) {
            best = shape
            bestCount = count
        }
    }
    return best
}

private fun shapeLogName(shape: MapFallbackShape): String = when (shape.mimeType) {
    null -> "untyped"
    "application/gpx+xml" -> "gpx"
    "application/octet-stream" -> "octet"
    else -> "actual"
}

internal fun routeCacheFileName(displayName: String): String {
    val cleaned = displayName.substringAfterLast('/').substringAfterLast('\\')
        .map { if (Character.isISOControl(it) || it in ":*?\"<>|") '_' else it }
        .joinToString("").trim()
    val hasExtension = cleaned.endsWith(".gpx", ignoreCase = true)
    val extension = if (hasExtension) cleaned.takeLast(4) else ".gpx"
    val stem = (if (hasExtension) cleaned.dropLast(4) else cleaned).ifBlank { "route" }.take(80)
    return stem + extension
}

private fun mapViewIntent(uri: Uri, type: String?): Intent = Intent(Intent.ACTION_VIEW).apply {
    if (type == null) data = uri else setDataAndType(uri, type)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    clipData = ClipData.newRawUri("", uri)
}

private fun copyRouteToMapCache(activity: Activity, route: SavedRoute, uri: Uri): Uri? {
    return try {
        val shared = File(activity.cacheDir, "exports/map").apply { mkdirs() }
        val target = File(shared, routeCacheFileName(route.displayName))
        val input = activity.contentResolver.openInputStream(uri) ?: return null
        input.use { source ->
            target.outputStream().use { output -> source.copyTo(output) }
        }
        FileProvider.getUriForFile(activity, "${BuildConfig.APPLICATION_ID}.fileprovider", target)
    } catch (_: Exception) {
        null
    }
}
