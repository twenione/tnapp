package com.trailnav.app

import kotlin.test.Test
import kotlin.test.assertEquals

class RibbonPointTest {
    @Test
    fun onRoutePointKeepsItsCurrentPosition() {
        assertEquals(
            120f,
            ribbonPointX(
                centerX = 100f,
                signedOffsetMeters = 2f,
                scale = 10f,
                bandHalfWidth = 20f,
                dotRadius = 5f,
                offRoute = false,
                left = 0f,
                right = 200f,
            ),
        )
    }

    @Test
    fun offRoutePointIsPushedOutsideBandOnItsSignedSide() {
        val right = ribbonPointX(100f, 1f, 10f, 25f, 5f, true, 0f, 200f)
        val left = ribbonPointX(100f, -1f, 10f, 25f, 5f, true, 0f, 200f)

        assertEquals(130f, right)
        assertEquals(70f, left)
    }

    @Test
    fun zeroOffsetUsesTheRightSideForOffRoutePoint() {
        assertEquals(130f, ribbonPointX(100f, 0f, 10f, 25f, 5f, true, 0f, 200f))
    }

    @Test
    fun pushedPointIsClampedToBothViewEdges() {
        val left = ribbonPointX(100f, 0f, 10f, 25f, 5f, true, 90f, 200f)
        val right = ribbonPointX(100f, 0f, 10f, 25f, 5f, true, 0f, 110f)

        assertEquals(130f.coerceIn(90f, 200f), left)
        assertEquals(110f, right)
    }
}
