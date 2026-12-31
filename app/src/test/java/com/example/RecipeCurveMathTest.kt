package com.example

import com.example.modbus.RecipeCurveMath
import com.example.modbus.RecipeStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipeCurveMathTest {

    @Test
    fun cumulativeWaypoints_step1At100s_step2At200s_rampsBy0Point6PerSecond() {
        val steps = listOf(
            RecipeStep(stepNumber = 1, sv = 100, timeSeconds = 100, airPercent = 40),
            RecipeStep(stepNumber = 2, sv = 160, timeSeconds = 100, airPercent = 70),
            RecipeStep(stepNumber = 3, sv = 0, timeSeconds = 0, airPercent = 0)
        )

        val ramps = RecipeCurveMath.buildRamps(steps)
        assertEquals(2, ramps.size)

        // Step 1 dot is at t=100s (NOT 0s)
        val seg1 = ramps[0]
        assertNull(seg1.fromStepNumber)
        assertEquals(1, seg1.toStepNumber)
        assertEquals(0, seg1.startSecond)
        assertEquals(100, seg1.endSecond)
        assertEquals(100, seg1.startSv)
        assertEquals(100, seg1.endSv)
        assertEquals(0.0, seg1.ratePerSecond, 1e-9)

        // Step 2 ramps from t=100s (100°C) to t=200s (160°C) => +0.60°C/s
        val seg2 = ramps[1]
        assertEquals(1, seg2.fromStepNumber)
        assertEquals(2, seg2.toStepNumber)
        assertEquals(100, seg2.startSecond)
        assertEquals(200, seg2.endSecond)
        assertEquals(100, seg2.startSv)
        assertEquals(160, seg2.endSv)
        assertEquals(100, seg2.durationSeconds)
        assertEquals(0.6, seg2.ratePerSecond, 1e-9)
        assertEquals(36.0, seg2.ratePerMinute, 1e-9)

        val p0 = RecipeCurveMath.interpolateAt(steps, 0)
        val p50 = RecipeCurveMath.interpolateAt(steps, 50)
        val p100 = RecipeCurveMath.interpolateAt(steps, 100)
        val p101 = RecipeCurveMath.interpolateAt(steps, 101)
        val p150 = RecipeCurveMath.interpolateAt(steps, 150)
        val p200 = RecipeCurveMath.interpolateAt(steps, 200)
        val p201 = RecipeCurveMath.interpolateAt(steps, 201)

        assertNotNull(p0)
        assertNotNull(p50)
        assertNotNull(p100)
        assertNotNull(p101)
        assertNotNull(p150)
        assertNotNull(p200)
        assertNotNull(p201)

        assertEquals(100.0, p0!!.targetSv, 1e-9)
        assertEquals(100.0, p50!!.targetSv, 1e-9)
        assertEquals(100.0, p100!!.targetSv, 1e-9)
        assertEquals(1, p100.stepNumber)
        assertEquals(100.6, p101!!.targetSv, 1e-9)
        assertEquals(2, p101.stepNumber)
        assertEquals(130.0, p150!!.targetSv, 1e-9)
        assertEquals(70.0, p150.targetAir, 1e-9)
        assertEquals(160.0, p200!!.targetSv, 1e-9)
        assertFalse(p200.isCompleted)
        assertEquals(160.0, p201!!.targetSv, 1e-9)
        assertTrue(p201.isCompleted)
    }

    @Test
    fun sampleEverySecond_step1ToStep2_stepsByExactly0Point6() {
        val steps = listOf(
            RecipeStep(stepNumber = 1, sv = 100, timeSeconds = 100, airPercent = 50),
            RecipeStep(stepNumber = 2, sv = 160, timeSeconds = 100, airPercent = 50)
        )
        val points = RecipeCurveMath.sampleEverySecond(steps)
        assertEquals(201, points.size)
        for (sec in 100 until 200) {
            val delta = points[sec + 1].targetSv - points[sec].targetSv
            assertEquals(0.6, delta, 1e-9)
        }
    }

    @Test
    fun formatRate_returnsReadableChineseUnits() {
        assertEquals("+0.60°C/秒", RecipeCurveMath.formatRatePerSecond(0.6))
        assertEquals("-0.25°C/秒", RecipeCurveMath.formatRatePerSecond(-0.25))
        assertEquals("恆溫保持", RecipeCurveMath.formatRatePerSecond(0.0))
        assertEquals("+36.0°C/分", RecipeCurveMath.formatRatePerMinute(0.6))
    }
}
