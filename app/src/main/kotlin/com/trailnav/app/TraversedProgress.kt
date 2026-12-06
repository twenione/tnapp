package com.trailnav.app

import com.trailnav.core.GuideState
import com.trailnav.core.RouteModel
import kotlin.math.abs

internal data class TraversedInterval(
    val startMeters: Double,
    val endMeters: Double,
) {
    val lengthMeters: Double get() = (endMeters - startMeters).coerceAtLeast(0.0)
}

/** Tracks the route-axis intervals that the current session has actually crossed. */
internal class TraversedProgressTracker {
    private data class Sample(
        val progressMeters: Double,
        val totalMeters: Double,
        val offRoute: Boolean,
        val route: RouteModel,
        val routeReversed: Boolean,
        val returnLeg: Boolean,
    )

    private data class Backtrack(val lowMeters: Double, val highMeters: Double) {
        val lengthMeters: Double get() = highMeters - lowMeters

        fun extend(first: Double, second: Double) = Backtrack(
            lowMeters = minOf(lowMeters, first, second),
            highMeters = maxOf(highMeters, first, second),
        )
    }

    private val intervals = mutableListOf<TraversedInterval>()
    private var previous: Sample? = null
    private var pendingBacktrack: Backtrack? = null

    fun reset() {
        intervals.clear()
        previous = null
        pendingBacktrack = null
    }

    fun snapshot(): List<TraversedInterval> = intervals.toList()

    internal fun observe(state: GuideState, progress: RouteProgressState): List<TraversedInterval> {
        val next = Sample(
            progressMeters = progress.progressMeters,
            totalMeters = progress.totalMeters,
            offRoute = state.offRoute,
            route = state.route,
            routeReversed = state.routeReversed,
            returnLeg = state.roundTripOnReturnLeg,
        )
        val prior = previous
        if (prior == null) {
            if (!next.offRoute) addInterval(next.progressMeters, next.progressMeters, next.totalMeters)
            previous = next
            return snapshot()
        }

        val returnLegChanged = prior.returnLeg != next.returnLeg
        val routeChanged = prior.route !== next.route
        val axisChanged = prior.routeReversed != next.routeReversed || routeChanged
        val sameLength = abs(prior.totalMeters - next.totalMeters) <= MERGE_GAP_METERS
        if (next.offRoute) {
            if (axisChanged && !returnLegChanged && sameLength) mirrorIntervals(prior.totalMeters)
            pendingBacktrack = null
            previous = next
            return snapshot()
        }
        if (prior.offRoute) {
            if (axisChanged && !returnLegChanged && sameLength) mirrorIntervals(prior.totalMeters)
            pendingBacktrack = null
            addInterval(next.progressMeters, next.progressMeters, next.totalMeters)
            previous = next
            return snapshot()
        }

        when {
            returnLegChanged && sameLength -> {
                val backtrack = pendingBacktrack
                if (backtrack == null) {
                    addAdjacentOrRestart(prior.progressMeters, next.progressMeters, next.totalMeters)
                } else {
                    if (backtrack.lengthMeters >= MIN_BACKTRACK_METERS) {
                        addInterval(
                            prior.totalMeters - backtrack.highMeters,
                            prior.totalMeters - backtrack.lowMeters,
                            next.totalMeters,
                        )
                    }
                    val remappedPrior = prior.totalMeters - prior.progressMeters
                    addAdjacentOrRestart(remappedPrior, next.progressMeters, next.totalMeters)
                }
                pendingBacktrack = null
            }
            axisChanged && !returnLegChanged && sameLength -> {
                mirrorIntervals(prior.totalMeters)
                val remappedPrior = prior.totalMeters - prior.progressMeters
                addAdjacentOrRestart(remappedPrior, next.progressMeters, next.totalMeters)
                pendingBacktrack = null
            }
            else -> {
                addAdjacentOrRestart(prior.progressMeters, next.progressMeters, next.totalMeters)
                val delta = next.progressMeters - prior.progressMeters
                pendingBacktrack = when {
                    delta < 0.0 && abs(delta) <= MAX_STEP_METERS -> {
                        val existing = pendingBacktrack
                        if (existing == null) {
                            Backtrack(minOf(prior.progressMeters, next.progressMeters), maxOf(prior.progressMeters, next.progressMeters))
                        } else {
                            existing.extend(prior.progressMeters, next.progressMeters)
                        }
                    }
                    else -> null
                }
            }
        }

        previous = next
        return snapshot()
    }

    private fun addAdjacentOrRestart(from: Double, to: Double, totalMeters: Double) {
        if (!from.isFinite() || !to.isFinite() || abs(to - from) > MAX_STEP_METERS) {
            addInterval(to, to, totalMeters)
        } else {
            addInterval(from, to, totalMeters)
        }
    }

    private fun addInterval(first: Double, second: Double, totalMeters: Double) {
        if (!first.isFinite() || !second.isFinite() || !totalMeters.isFinite() || totalMeters <= 0.0) return
        val low = minOf(first, second).coerceIn(0.0, totalMeters)
        val high = maxOf(first, second).coerceIn(0.0, totalMeters)
        val merged = (intervals + TraversedInterval(low, high)).sortedBy { it.startMeters }
        intervals.clear()
        merged.forEach { candidate ->
            val last = intervals.lastOrNull()
            if (last != null && candidate.startMeters - last.endMeters <= MERGE_GAP_METERS) {
                intervals[intervals.lastIndex] = TraversedInterval(
                    last.startMeters,
                    maxOf(last.endMeters, candidate.endMeters),
                )
            } else {
                intervals += candidate
            }
        }
        while (intervals.size > MAX_INTERVALS) mergeSmallestGap()
    }

    private fun mirrorIntervals(totalMeters: Double) {
        if (!totalMeters.isFinite() || totalMeters <= 0.0) return
        val mirrored = intervals.map { interval ->
            TraversedInterval(
                startMeters = totalMeters - interval.endMeters,
                endMeters = totalMeters - interval.startMeters,
            )
        }
        intervals.clear()
        mirrored.forEach { addInterval(it.startMeters, it.endMeters, totalMeters) }
    }

    private fun mergeSmallestGap() {
        if (intervals.size <= 1) return
        val index = (0 until intervals.lastIndex).minBy { gapIndex ->
            intervals[gapIndex + 1].startMeters - intervals[gapIndex].endMeters
        }
        val first = intervals[index]
        val second = intervals[index + 1]
        intervals[index] = TraversedInterval(first.startMeters, second.endMeters)
        intervals.removeAt(index + 1)
    }

    internal companion object {
        const val MAX_STEP_METERS = 100.0
        const val MERGE_GAP_METERS = 1.0
        const val MIN_BACKTRACK_METERS = 5.0
        const val MAX_INTERVALS = 100
    }
}
