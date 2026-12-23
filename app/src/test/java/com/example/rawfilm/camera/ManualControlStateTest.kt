package com.example.rawfilm.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualControlStateTest {

    @Test
    fun buildIsoSteps_filtersStrictlyWithinS25UltraBounds() {
        val steps = ManualControlUtils.buildIsoSteps(12, 3200)
        assertTrue(steps.isNotEmpty())
        assertEquals(12, steps.first())
        assertEquals(3200, steps.last())
        assertTrue(steps.all { it in 12..3200 })
        assertTrue(steps.zipWithNext().all { (a, b) -> a < b })
    }

    @Test
    fun buildShutterStepsNs_filtersStrictlyWithinS25UltraBounds() {
        val lowerNs = 83_490L
        val upperNs = 176_037_266L
        val steps = ManualControlUtils.buildShutterStepsNs(lowerNs, upperNs)
        assertTrue(steps.isNotEmpty())
        assertTrue(steps.all { it in lowerNs..upperNs })
        assertTrue(steps.zipWithNext().all { (a, b) -> a < b })
    }

    @Test
    fun focusFractionAndDiopters_roundTrip() {
        val minFocus = 10f
        for (frac in listOf(0f, 0.25f, 0.5f, 0.75f, 1.0f)) {
            val diopters = ManualControlUtils.focusFractionToDiopters(frac, minFocus)
            val roundTrip = ManualControlUtils.dioptersToFocusFraction(diopters, minFocus)
            assertEquals("Round-trip at frac=$frac", frac, roundTrip, 0.001f)
        }
    }

    @Test
    fun formatters_produceExpectedReadouts() {
        assertEquals("--", ManualControlUtils.formatShutterSpeed(0L))
        assertEquals("1/125", ManualControlUtils.formatShutterSpeed(8_000_000L))
        assertEquals("0.5s", ManualControlUtils.formatShutterSpeed(500_000_000L))
        assertEquals("1.5s", ManualControlUtils.formatShutterSpeed(1_500_000_000L))

        assertEquals("AF", ManualControlUtils.formatFocusDistance(null))
        assertEquals("∞", ManualControlUtils.formatFocusDistance(0.02f))
        assertEquals("2.0m", ManualControlUtils.formatFocusDistance(0.5f))
        assertEquals("25cm", ManualControlUtils.formatFocusDistance(4.0f))

        assertEquals("+0.0", ManualControlUtils.formatEv(0, 0.1f))
        assertEquals("-0.7", ManualControlUtils.formatEv(-7, 0.1f))
        assertEquals("+1.3", ManualControlUtils.formatEv(13, 0.1f))
    }

    @Test
    fun meteringMode_cyclesThroughAllModes() {
        assertEquals(MeteringMode.CENTER, MeteringMode.MULTI.next())
        assertEquals(MeteringMode.SPOT, MeteringMode.CENTER.next())
        assertEquals(MeteringMode.MULTI, MeteringMode.SPOT.next())
    }

    @Test
    fun computeMeteringRectCoords_supportsCenterSpotAndEdgeClamping() {
        val center = ManualControlUtils.computeMeteringRectCoords(
            left = 0,
            top = 0,
            width = 4080,
            height = 3060,
            centerNormX = 0.5f,
            centerNormY = 0.5f,
            boxFraction = 0.42f,
        )
        assertEquals(1714, center[2])
        assertEquals(1285, center[3])
        assertEquals(2040, center[0] + center[2] / 2)
        assertEquals(1530, center[1] + center[3] / 2)

        val spotEdge = ManualControlUtils.computeMeteringRectCoords(
            left = 0,
            top = 0,
            width = 4080,
            height = 3060,
            centerNormX = 0.99f,
            centerNormY = 0.01f,
            boxFraction = 0.08f,
        )
        assertEquals(326, spotEdge[2])
        assertEquals(245, spotEdge[3])
        assertEquals(4080, spotEdge[0] + spotEdge[2])
        assertEquals(0, spotEdge[1])
    }

    @Test
    fun focusMode_defaultsToMultiAfAndSupportsAllModes() {
        val state = ManualControlState()
        assertEquals(FocusMode.MULTI_AF, state.focusMode)
        assertEquals("MULTI", FocusMode.MULTI_AF.shortLabel)
        assertEquals("POINT", FocusMode.TAP_AF.shortLabel)
        assertEquals("MF", FocusMode.MANUAL.shortLabel)
    }

    @Test
    fun cameraMode_fromNameHandlesAllValuesAndDefaultsToPro() {
        assertEquals(CameraMode.SIMPLE, CameraMode.fromName("SIMPLE"))
        assertEquals(CameraMode.SIMPLE, CameraMode.fromName("simple"))
        assertEquals(CameraMode.PRO, CameraMode.fromName("PRO"))
        assertEquals(CameraMode.PRO, CameraMode.fromName("pro"))
        assertEquals(CameraMode.PRO, CameraMode.fromName(null))
        assertEquals(CameraMode.PRO, CameraMode.fromName("unknown"))
    }
}
