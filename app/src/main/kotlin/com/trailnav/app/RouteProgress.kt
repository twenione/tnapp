package com.trailnav.app

import com.trailnav.core.GuideState
import kotlin.math.roundToInt

internal data class RouteProgressState(
    val totalMeters: Double,
    val progressMeters: Double,
    val startMeters: Double,
    val turnaroundMeters: Double?,
    val marks: List<ProgressMark>,
    val traversed: List<TraversedInterval> = listOf(TraversedInterval(startMeters, progressMeters)),
)

internal data class ProgressMark(
    val meters: Double,
    val name: String,
)

internal object RouteProgressCalculator {
    fun calculate(state: GuideState, tracker: TraversedProgressTracker? = null): RouteProgressState? {
        val match = state.lastMatch ?: return null
        if (state.waitingForRoute) return null
        if (state.startupEnabled && !state.startupResolved) return null
        val total = state.route.totalLengthMeters
        if (!total.isFinite() || total <= 0.0) return null

        val progress = match.projectedMeters.coerceIn(0.0, total)
        var start = (state.firstMatchProgressMeters ?: progress).coerceIn(0.0, total)
        if (start > progress) start = progress
        val turnaround = state.route.roundTripTurnaroundMeters
        val marks = state.route.waypoints
            .asSequence()
            .filter { it.name.isNotBlank() && it.s.isFinite() && it.s in 0.0..total }
            .filter { waypoint ->
                turnaround == null || kotlin.math.abs(waypoint.s - turnaround) > TURNAROUND_MARK_EPSILON_METERS
            }
            .map { ProgressMark(it.s, it.name) }
            .sortedBy { it.meters }
            .toList()

        val baseProgress = RouteProgressState(
            totalMeters = total,
            progressMeters = progress,
            startMeters = start,
            turnaroundMeters = turnaround,
            marks = marks,
        )
        val traversed = tracker?.observe(state, baseProgress)?.takeIf { it.isNotEmpty() } ?: baseProgress.traversed
        return baseProgress.copy(traversed = traversed)
    }

    private const val TURNAROUND_MARK_EPSILON_METERS = 1.0
}

internal fun progressWalkedText(progress: RouteProgressState): GuideText {
    val percent = (progress.progressMeters / progress.totalMeters * 100.0).roundToInt().coerceIn(0, 100)
    return GuideText(
        R.string.guide_progress_walked,
        listOf(GuideStatusText.formatDistance(walkedMeters(progress)), percent),
    )
}

internal fun walkedMeters(progress: RouteProgressState): Double =
    progress.traversed.sumOf(TraversedInterval::lengthMeters)
