package com.openfit3.ui.chart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChartMathTest {
    @Test
    fun roundsStepAxisToReadableIncrementsWithHeadroom() {
        val scale = niceAxisScale(1_094f)
        assertEquals(300f, scale.step)
        assertEquals(1_200f, scale.max)
        assertTrue(scale.max > 1_094f)
    }

    @Test
    fun roundsSmallDistanceAxisToDistinctTicks() {
        val scale = niceAxisScale(0.15f)
        assertEquals(0.05f, scale.step, 1e-6f)
        assertEquals(0.2f, scale.max, 1e-6f)
    }

    @Test
    fun zeroAndInvalidValuesUseSafeDefaultScale() {
        assertEquals(AxisScale(1f, 4f), niceAxisScale(0f))
        assertEquals(AxisScale(1f, 4f), niceAxisScale(Float.NaN))
        assertEquals(AxisScale(1f, 4f), niceAxisScale(-5f))
    }

    @Test
    fun heartRateFractionIsLogarithmicAroundCenterWithTwentyFloor() {
        val axisMax = 160f
        assertEquals(0f, logarithmicHeartRateFraction(10f, axisMax), 1e-4f)
        assertEquals(0f, logarithmicHeartRateFraction(20f, axisMax), 1e-4f)
        assertEquals(0.25f, logarithmicHeartRateFraction(40f, axisMax), 1e-4f)
        assertEquals(0.5f, logarithmicHeartRateFraction(80f, axisMax), 1e-4f)
        assertEquals(1f, logarithmicHeartRateFraction(160f, axisMax), 1e-4f)
        assertEquals(1f, logarithmicHeartRateFraction(200f, axisMax), 1e-4f)
        assertTrue(
            logarithmicHeartRateFraction(100f, axisMax) <
                logarithmicHeartRateFraction(120f, axisMax),
        )
    }

    @Test
    fun tickValuesCoverZeroThroughAxisMax() {
        val scale = AxisScale(step = 2.5f, max = 10f)
        assertEquals(listOf(0f, 2.5f, 5f, 7.5f, 10f), scale.tickValues())
    }
}
