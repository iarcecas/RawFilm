package com.example.rawfilm.pipeline

import com.example.rawfilm.camera.AspectRatioMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ViewfinderGeometryTest {

    @Test
    fun computeFrameLayout_cropMatchesRequestedAspectRatio() {
        val sensorW = 4080f
        val sensorH = 3060f
        for (mode in AspectRatioMode.entries) {
            val layout = ViewfinderGeometry.computeFrameLayout(
                viewportWidth = 1440f,
                viewportHeight = 3120f,
                sensorWidth = sensorW,
                sensorHeight = sensorH,
                sensorOrientation = 90,
                displayRotationDeg = 0,
                isFrontCamera = false,
                aspectRatio = mode,
            )
            val cropW = (layout.cropU1 - layout.cropU0) * sensorW
            val cropH = (layout.cropV1 - layout.cropV0) * sensorH
            val ratio = maxOf(cropW, cropH) / minOf(cropW, cropH)
            assertEquals("Aspect ratio for ${mode.label}", mode.longOverShort, ratio, 0.002f)
        }
    }

    @Test
    fun screenTapToSensorNormalized_returnsNullOutsideFrameRect() {
        val layout = ViewfinderGeometry.computeFrameLayout(
            viewportWidth = 1440f,
            viewportHeight = 3120f,
            sensorWidth = 4080f,
            sensorHeight = 3060f,
            sensorOrientation = 90,
            displayRotationDeg = 0,
            isFrontCamera = false,
            aspectRatio = AspectRatioMode.RATIO_4_3,
        )
        assertNull(ViewfinderGeometry.screenTapToSensorNormalized(0.5f, 0.01f, layout))
        assertNull(ViewfinderGeometry.screenTapToSensorNormalized(0.5f, 0.99f, layout))
    }

    @Test
    fun screenTapToSensorNormalized_mapsCenterAndCornersForBackPortrait() {
        val layout = ViewfinderGeometry.computeFrameLayout(
            viewportWidth = 1440f,
            viewportHeight = 3120f,
            sensorWidth = 4080f,
            sensorHeight = 3060f,
            sensorOrientation = 90,
            displayRotationDeg = 0,
            isFrontCamera = false,
            aspectRatio = AspectRatioMode.RATIO_4_3,
        )
        val center = ViewfinderGeometry.screenTapToSensorNormalized(
            0.5f,
            0.5f * (layout.frameTop + layout.frameBottom),
            layout,
        )
        assertNotNull(center)
        assertEquals(0.5f, center!!.first, 0.001f)
        assertEquals(0.5f, center.second, 0.001f)

        // Portrait back camera (90° CW): top-right corner of displayed frame maps to sensor (u0, v0).
        val topRight = ViewfinderGeometry.screenTapToSensorNormalized(
            layout.frameRight,
            layout.frameTop,
            layout,
        )
        assertNotNull(topRight)
        assertEquals(layout.cropU0, topRight!!.first, 0.001f)
        assertEquals(layout.cropV0, topRight.second, 0.001f)
    }

    @Test
    fun screenTapToSensorNormalized_mirrorsFrontCameraHorizontally() {
        val layout = ViewfinderGeometry.computeFrameLayout(
            viewportWidth = 1440f,
            viewportHeight = 3120f,
            sensorWidth = 4000f,
            sensorHeight = 3000f,
            sensorOrientation = 270,
            displayRotationDeg = 0,
            isFrontCamera = true,
            aspectRatio = AspectRatioMode.RATIO_3_2,
        )
        assertEquals(270, layout.rotationCw)
        assertEquals(true, layout.mirrorHorizontal)

        val topLeft = ViewfinderGeometry.screenTapToSensorNormalized(
            layout.frameLeft,
            layout.frameTop,
            layout,
        )
        val topRight = ViewfinderGeometry.screenTapToSensorNormalized(
            layout.frameRight,
            layout.frameTop,
            layout,
        )
        assertNotNull(topLeft)
        assertNotNull(topRight)
        // Front 270° + horizontal mirror: top-left samples sensor (u1, v1), top-right samples (u1, v0).
        assertEquals(layout.cropU1, topLeft!!.first, 0.001f)
        assertEquals(layout.cropV1, topLeft.second, 0.001f)
        assertEquals(layout.cropU1, topRight!!.first, 0.001f)
        assertEquals(layout.cropV0, topRight.second, 0.001f)
    }

    @Test
    fun computeFrameLayout_centersVerticallyInsideDedicatedViewfinderSlot() {
        val layout = ViewfinderGeometry.computeFrameLayout(
            viewportWidth = 1440f,
            viewportHeight = 2100f,
            sensorWidth = 4080f,
            sensorHeight = 3060f,
            sensorOrientation = 90,
            displayRotationDeg = 0,
            isFrontCamera = false,
            aspectRatio = AspectRatioMode.RATIO_4_3,
        )
        val topMargin = layout.frameTop
        val bottomMargin = 1f - layout.frameBottom
        assertEquals(topMargin, bottomMargin, 0.001f)
    }
}
