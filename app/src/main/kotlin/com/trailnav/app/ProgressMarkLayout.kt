package com.trailnav.app

import kotlin.math.abs

internal data class PlacedMark(
    val x: Float,
    val nameOrNull: String?,
)

internal fun layoutProgressMarks(
    marks: List<ProgressMark>,
    widthPx: Float,
    labelWidthPx: (String) -> Float,
    gapPx: Float,
    totalMeters: Double,
    turnaroundMeters: Double? = null,
): List<PlacedMark> {
    if (!totalMeters.isFinite() || totalMeters <= 0.0 || !widthPx.isFinite() || widthPx <= 0f) return emptyList()
    val valid = marks
        .withIndex()
        .filter { (_, mark) -> mark.meters.isFinite() && mark.meters in 0.0..totalMeters }
        .sortedWith(compareBy<IndexedValue<ProgressMark>> { it.value.meters }.thenBy { it.index })
    if (valid.isEmpty()) return emptyList()

    val priority = turnaroundMeters?.let { turnaround ->
        valid.firstOrNull { abs(it.value.meters - turnaround) <= TURNAROUND_POSITION_EPSILON_METERS }
    }
    val selectedNames = mutableMapOf<Int, Pair<Float, Float>>()
    if (priority != null) {
        val width = labelWidthPx(priority.value.name).coerceAtLeast(0f)
        val x = (priority.value.meters / totalMeters * widthPx).toFloat()
        if (x + width <= widthPx) selectedNames[priority.index] = x to width
    }

    var previousEnd = Float.NEGATIVE_INFINITY
    for (entry in valid) {
        if (entry.index == priority?.index) continue
        val x = (entry.value.meters / totalMeters * widthPx).toFloat()
        val labelWidth = labelWidthPx(entry.value.name).coerceAtLeast(0f)
        if (x + labelWidth > widthPx || x < previousEnd + gapPx) continue
        val priorityLabel = priority?.let { selectedNames[it.index] }
        if (priorityLabel != null && intervalsOverlap(x, x + labelWidth, priorityLabel.first, priorityLabel.first + priorityLabel.second, gapPx)) {
            continue
        }
        selectedNames[entry.index] = x to labelWidth
        previousEnd = x + labelWidth
    }

    return valid.map { entry ->
        val x = (entry.value.meters / totalMeters * widthPx).toFloat()
        PlacedMark(x, selectedNames[entry.index]?.let { entry.value.name })
    }
}

private fun intervalsOverlap(
    firstStart: Float,
    firstEnd: Float,
    secondStart: Float,
    secondEnd: Float,
    gap: Float,
): Boolean = firstStart < secondEnd + gap && secondStart < firstEnd + gap

private const val TURNAROUND_POSITION_EPSILON_METERS = 1e-6
