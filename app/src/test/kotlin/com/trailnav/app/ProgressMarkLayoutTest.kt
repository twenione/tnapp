package com.trailnav.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProgressMarkLayoutTest {
    @Test
    fun overlappingNamesAreSkippedWhileTheirTicksRemain() {
        val marks = listOf(
            ProgressMark(100.0, "First"),
            ProgressMark(110.0, "Overlap"),
            ProgressMark(300.0, "Later"),
        )

        val placed = layoutProgressMarks(
            marks = marks,
            widthPx = 1_000f,
            labelWidthPx = { 80f },
            gapPx = 8f,
            totalMeters = 1_000.0,
        )

        assertEquals(3, placed.size)
        assertEquals(listOf("First", null, "Later"), placed.map { it.nameOrNull })
        assertEquals(listOf(100f, 110f, 300f), placed.map { it.x })
    }

    @Test
    fun namesPastTheRightEdgeAreSkipped() {
        val placed = layoutProgressMarks(
            marks = listOf(ProgressMark(200.0, "Visible"), ProgressMark(950.0, "Too wide")),
            widthPx = 1_000f,
            labelWidthPx = { 80f },
            gapPx = 8f,
            totalMeters = 1_000.0,
        )

        assertEquals(listOf("Visible", null), placed.map { it.nameOrNull })
        assertTrue(placed.last().x + 80f > 1_000f)
    }

    @Test
    fun turnaroundNameWinsOverOverlappingWaypointNames() {
        val placed = layoutProgressMarks(
            marks = listOf(
                ProgressMark(90.0, "Before"),
                ProgressMark(100.0, "Turnaround"),
                ProgressMark(110.0, "After"),
                ProgressMark(300.0, "Far"),
            ),
            widthPx = 1_000f,
            labelWidthPx = { 80f },
            gapPx = 8f,
            totalMeters = 1_000.0,
            turnaroundMeters = 100.0,
        )

        assertEquals(listOf(null, "Turnaround", null, "Far"), placed.map { it.nameOrNull })
    }

    @Test
    fun emptyMarkListProducesNoTicks() {
        assertTrue(
            layoutProgressMarks(
                marks = emptyList(),
                widthPx = 1_000f,
                labelWidthPx = { 0f },
                gapPx = 8f,
                totalMeters = 1_000.0,
            ).isEmpty(),
        )
    }
}
