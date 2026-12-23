package com.example.rawfilm.camera

import android.util.Range
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class AspectRatioMode(
    val label: String,
    val longOverShort: Float,
) {
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_3_2("3:2", 3f / 2f),
    RATIO_16_9("16:9", 16f / 9f),
    ;

    fun next(): AspectRatioMode {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }
}

enum class SaveFormat(val label: String) {
    JPG("JPG"),
    JPG_DNG("JPG+DNG"),
    ;

    fun toggled(): SaveFormat = if (this == JPG) JPG_DNG else JPG
}

enum class CameraMode(val label: String) {
    SIMPLE("Simple"),
    PRO("Pro"),
    ;

    companion object {
        fun fromName(name: String?): CameraMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: PRO
    }
}

enum class BurstStackMode(
    val frameCount: Int,
    val shortLabel: String,
    val label: String,
) {
    OFF(1, "1×", "OFF"),
    BURST_4(4, "4×", "4 Frames"),
    BURST_6(6, "6×", "6 Frames"),
    BURST_8(8, "8×", "8 Frames"),
    ;

    companion object {
        fun fromFrameCount(count: Int): BurstStackMode =
            entries.firstOrNull { it.frameCount == count } ?: BURST_6
    }
}

enum class MeteringMode(
    val shortLabel: String,
    val fullLabel: String,
) {
    MULTI("MULTI", "Multi-Zone"),
    CENTER("CTR", "Center-Weighted"),
    SPOT("SPOT", "Spot Metering"),
    ;

    fun next(): MeteringMode {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }
}

enum class FocusMode(val shortLabel: String) {
    MULTI_AF("MULTI"),
    TAP_AF("POINT"),
    MANUAL("MF"),
}

enum class ManualDialTab(val label: String) {
    EV("EV"),
    ISO("ISO"),
    SHUTTER("SS"),
    FOCUS("MF"),
}

data class FocusIndicatorState(
    val normX: Float,
    val normY: Float,
    val isLocked: Boolean,
    val afState: Int,
    val triggerId: Long,
)

data class ManualControlState(
    val evSteps: Int = 0,
    val manualIso: Int? = null,
    val manualShutterNs: Long? = null,
    val manualFocusDiopters: Float? = null,
    val aeAfLocked: Boolean = false,
    val meteringMode: MeteringMode = MeteringMode.MULTI,
    val focusMode: FocusMode = FocusMode.MULTI_AF,
) {
    val isManualExposure: Boolean
        get() = manualIso != null || manualShutterNs != null
}

object ManualControlUtils {

    private val STANDARD_ISO_LADDER = listOf(
        12, 16, 20, 25, 32, 40, 50, 64, 80,
        100, 125, 160, 200, 250, 320, 400, 500, 640, 800,
        1000, 1250, 1600, 2000, 2500, 3200, 6400,
    )

    private val STANDARD_SHUTTER_DENOMINATORS = listOf(
        8000, 6400, 5000, 4000, 3200, 2500, 2000, 1600, 1250, 1000,
        800, 640, 500, 400, 320, 250, 200, 160, 125, 100,
        80, 60, 50, 40, 30, 25, 20, 15, 12, 10,
        8, 6, 5, 4, 3, 2, 1,
    )

    fun buildIsoSteps(range: Range<Int>?): List<Int> {
        if (range == null) return listOf(50, 100, 200, 400, 800, 1600, 3200)
        return buildIsoSteps(range.lower, range.upper)
    }

    fun buildIsoSteps(lower: Int, upper: Int): List<Int> {
        val filtered = STANDARD_ISO_LADDER.filter { it in lower..upper }
        return if (filtered.isNotEmpty()) filtered else listOf(lower, upper).distinct()
    }

    fun buildShutterStepsNs(range: Range<Long>?): List<Long> {
        if (range == null) {
            return STANDARD_SHUTTER_DENOMINATORS.map { 1_000_000_000L / it }
        }
        return buildShutterStepsNs(range.lower, range.upper)
    }

    fun buildShutterStepsNs(lowerNs: Long, upperNs: Long): List<Long> {
        val filtered = STANDARD_SHUTTER_DENOMINATORS
            .map { 1_000_000_000L / it }
            .filter { it in lowerNs..upperNs }
        return if (filtered.isNotEmpty()) filtered else listOf(lowerNs, upperNs).distinct()
    }

    fun nearestIndexInt(steps: List<Int>, value: Int): Int {
        if (steps.isEmpty()) return 0
        return steps.indices.minByOrNull { abs(steps[it] - value) } ?: 0
    }

    fun nearestIndexLong(steps: List<Long>, value: Long): Int {
        if (steps.isEmpty()) return 0
        return steps.indices.minByOrNull { abs(steps[it] - value) } ?: 0
    }

    fun focusFractionToDiopters(fraction: Float, minFocusDistance: Float): Float {
        if (minFocusDistance <= 0f) return 0f
        val t = fraction.coerceIn(0f, 1f)
        return minFocusDistance * t * t
    }

    fun dioptersToFocusFraction(diopters: Float, minFocusDistance: Float): Float {
        if (minFocusDistance <= 0f) return 0f
        val ratio = (diopters / minFocusDistance).coerceIn(0f, 1f)
        return sqrt(ratio)
    }

    /**
     * Computes clamped `[rectLeft, rectTop, rectWidth, rectHeight]` inside an active sensor array
     * rectangle for a metering/focus region centered at `(centerNormX, centerNormY)` spanning
     * `boxFraction` of the array's width and height.
     */
    fun computeMeteringRectCoords(
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        centerNormX: Float,
        centerNormY: Float,
        boxFraction: Float,
    ): IntArray {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val right = left + safeW
        val bottom = top + safeH

        val clampedFrac = boxFraction.coerceIn(0.01f, 1f)
        val rectW = (safeW * clampedFrac).roundToInt().coerceIn(32.coerceAtMost(safeW), safeW)
        val rectH = (safeH * clampedFrac).roundToInt().coerceIn(32.coerceAtMost(safeH), safeH)
        val halfW = rectW / 2
        val halfH = rectH / 2

        val cx = left + (centerNormX.coerceIn(0f, 1f) * safeW).roundToInt()
        val cy = top + (centerNormY.coerceIn(0f, 1f) * safeH).roundToInt()

        val rectLeft = (cx - halfW).coerceIn(left, right - rectW)
        val rectTop = (cy - halfH).coerceIn(top, bottom - rectH)
        return intArrayOf(rectLeft, rectTop, rectW, rectH)
    }

    fun formatShutterSpeed(ns: Long): String {
        if (ns <= 0L) return "--"
        return if (ns >= 250_000_000L) {
            String.format(Locale.US, "%.1fs", ns / 1_000_000_000.0)
        } else {
            val denom = (1_000_000_000.0 / ns).roundToInt().coerceAtLeast(1)
            "1/$denom"
        }
    }

    fun formatFocusDistance(diopters: Float?): String {
        if (diopters == null) return "AF"
        if (diopters < 0.08f) return "∞"
        val meters = 1f / diopters
        return if (meters >= 1f) {
            String.format(Locale.US, "%.1fm", meters)
        } else {
            "${(meters * 100f).roundToInt()}cm"
        }
    }

    fun formatEv(steps: Int, stepSize: Float): String {
        val ev = steps * stepSize
        return if (abs(ev) < 0.005f) {
            "+0.0"
        } else {
            String.format(Locale.US, "%+.1f", ev)
        }
    }
}
