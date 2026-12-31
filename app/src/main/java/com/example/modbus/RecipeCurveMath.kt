package com.example.modbus

import kotlin.math.roundToInt

/**
 * Represents one segment ending at a recipe step's cumulative elapsed time.
 *
 * Example:
 * - Step 1: sv = 100°C, timeSeconds = 100s => Waypoint 1 is at t = 100s (100°C), NOT t = 0s.
 *   Segment 0..100s holds at 100°C reaching the Step 1 anchor point.
 * - Step 2: sv = 160°C, timeSeconds = 100s => Waypoint 2 is at t = 200s (160°C).
 *   Segment 100..200s smoothly ramps temperature linearly from 100°C to 160°C (+0.60°C/s).
 *   Airflow stays stepped at each segment's configured value (not smoothed).
 */
data class RecipeSegmentRamp(
    val fromStepNumber: Int?,
    val toStepNumber: Int,
    val startSecond: Int,
    val endSecond: Int,
    val durationSeconds: Int,
    val startSv: Int,
    val endSv: Int,
    val startAir: Int,
    val endAir: Int
) {
    val isInitialSegment: Boolean get() = fromStepNumber == null
    val isRamp: Boolean get() = !isInitialSegment && durationSeconds > 0
    val deltaSv: Int get() = endSv - startSv
    val ratePerSecond: Double
        get() = if (durationSeconds > 0) deltaSv.toDouble() / durationSeconds.toDouble() else 0.0
    val ratePerMinute: Double
        get() = ratePerSecond * 60.0
}

/**
 * Interpolated target setpoint at a specific elapsed second along the recipe curve.
 */
data class InterpolatedRecipePoint(
    val elapsedSeconds: Int,
    val fromStepNumber: Int?,
    val stepNumber: Int,
    val stepElapsedSeconds: Int,
    val stepDurationSeconds: Int,
    val targetSv: Double,
    val targetAir: Double,
    val ratePerSecond: Double,
    val isCompleted: Boolean = false
)

object RecipeCurveMath {

    /**
     * Extracts active recipe steps that have a positive duration.
     * Each active step's dot sits at its cumulative endSecond (e.g., Step 1 = 100s -> plotted at 100s).
     */
    fun activeSteps(steps: List<RecipeStep>): List<RecipeStep> =
        steps.filter { it.timeSeconds > 0 }

    /**
     * Builds linear ramp segments ending at each active step's cumulative timestamp.
     * - Step 1 (duration 100s, sv 100°C): segment [0s..100s], waypoint dot at t=100s (100°C).
     * - Step 2 (duration 100s, sv 160°C): segment [100s..200s], linearly ramps 100°C -> 160°C (+0.60°C/s),
     *   waypoint dot at t=200s (160°C).
     */
    fun buildRamps(steps: List<RecipeStep>): List<RecipeSegmentRamp> {
        val active = activeSteps(steps)
        if (active.isEmpty()) return emptyList()

        val ramps = mutableListOf<RecipeSegmentRamp>()
        var elapsedCursor = 0
        var prevStep: RecipeStep? = null

        for (step in active) {
            val duration = step.timeSeconds.coerceAtLeast(1)
            val startSv = prevStep?.sv ?: step.sv
            val startAir = prevStep?.airPercent ?: step.airPercent

            ramps.add(
                RecipeSegmentRamp(
                    fromStepNumber = prevStep?.stepNumber,
                    toStepNumber = step.stepNumber,
                    startSecond = elapsedCursor,
                    endSecond = elapsedCursor + duration,
                    durationSeconds = duration,
                    startSv = startSv,
                    endSv = step.sv,
                    startAir = startAir,
                    endAir = step.airPercent
                )
            )
            elapsedCursor += duration
            prevStep = step
        }
        return ramps
    }

    /**
     * Computes the exact linearly interpolated target SV and AIR at [elapsedSeconds].
     */
    fun interpolateAt(steps: List<RecipeStep>, elapsedSeconds: Int): InterpolatedRecipePoint? {
        val ramps = buildRamps(steps)
        if (ramps.isEmpty()) return null

        val safeElapsed = elapsedSeconds.coerceAtLeast(0)
        val totalDuration = ramps.last().endSecond

        for (ramp in ramps) {
            if (safeElapsed <= ramp.endSecond) {
                val localSec = (safeElapsed - ramp.startSecond).coerceIn(0, ramp.durationSeconds)
                val fraction = localSec.toDouble() / ramp.durationSeconds.toDouble()
                val targetSv = ramp.startSv + (ramp.endSv - ramp.startSv) * fraction
                val targetAir = ramp.endAir.toDouble()
                return InterpolatedRecipePoint(
                    elapsedSeconds = safeElapsed,
                    fromStepNumber = ramp.fromStepNumber,
                    stepNumber = ramp.toStepNumber,
                    stepElapsedSeconds = localSec,
                    stepDurationSeconds = ramp.durationSeconds,
                    targetSv = targetSv,
                    targetAir = targetAir,
                    ratePerSecond = ramp.ratePerSecond,
                    isCompleted = false
                )
            }
        }

        val last = ramps.last()
        return InterpolatedRecipePoint(
            elapsedSeconds = totalDuration,
            fromStepNumber = last.fromStepNumber,
            stepNumber = last.toStepNumber,
            stepElapsedSeconds = last.durationSeconds,
            stepDurationSeconds = last.durationSeconds,
            targetSv = last.endSv.toDouble(),
            targetAir = last.endAir.toDouble(),
            ratePerSecond = 0.0,
            isCompleted = safeElapsed > totalDuration
        )
    }

    /**
     * Returns per-second target points across the entire recipe duration [0..totalDuration].
     */
    fun sampleEverySecond(steps: List<RecipeStep>): List<InterpolatedRecipePoint> {
        val ramps = buildRamps(steps)
        if (ramps.isEmpty()) return emptyList()
        val total = ramps.last().endSecond
        return (0..total).mapNotNull { sec -> interpolateAt(steps, sec) }
    }

    /**
     * Returns the ramp segment ending at [stepNumber], if any.
     */
    fun rampForStep(steps: List<RecipeStep>, stepNumber: Int): RecipeSegmentRamp? =
        buildRamps(steps).firstOrNull { it.toStepNumber == stepNumber }

    /**
     * Formats slope per second cleanly, e.g., "+0.60°C/秒", "-0.25°C/秒", or "恆溫".
     */
    fun formatRatePerSecond(ratePerSecond: Double): String {
        val rounded = (ratePerSecond * 100.0).roundToInt() / 100.0
        return when {
            rounded > 0.0 -> "+%.2f°C/秒".format(rounded)
            rounded < 0.0 -> "%.2f°C/秒".format(rounded)
            else -> "恆溫保持"
        }
    }

    /**
     * Formats slope per minute cleanly, e.g., "+36.0°C/分".
     */
    fun formatRatePerMinute(ratePerSecond: Double): String {
        val perMin = ratePerSecond * 60.0
        val rounded = (perMin * 10.0).roundToInt() / 10.0
        return when {
            rounded > 0.0 -> "+%.1f°C/分".format(rounded)
            rounded < 0.0 -> "%.1f°C/分".format(rounded)
            else -> "0.0°C/分"
        }
    }
}
