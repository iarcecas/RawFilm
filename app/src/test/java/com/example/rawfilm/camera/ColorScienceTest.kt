package com.example.rawfilm.camera

import android.hardware.camera2.CameraMetadata
import org.junit.Assert.assertEquals
import org.junit.Test

class ColorScienceTest {

    // Real Galaxy S25 Ultra (SM-S938W) camera 0 forward matrices (row-major).
    private val s25ForwardMatrix1D65 = floatArrayOf(
        633f / 1024f, 133f / 1024f, 221f / 1024f,
        170f / 1024f, 822f / 1024f, 32f / 1024f,
        16f / 1024f, -474f / 1024f, 1303f / 1024f,
    )

    private val s25ForwardMatrix2StdA = floatArrayOf(
        371f / 1024f, 238f / 1024f, 379f / 1024f,
        -80f / 1024f, 899f / 1024f, 206f / 1024f,
        -168f / 1024f, -1059f / 1024f, 2072f / 1024f,
    )

    @Test
    fun illuminantToKelvin_mapsStandardIlluminants() {
        assertEquals(6504f, ColorScience.illuminantToKelvin(CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D65), 0.1f)
        assertEquals(2856f, ColorScience.illuminantToKelvin(CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_STANDARD_A), 0.1f)
        assertEquals(5003f, ColorScience.illuminantToKelvin(CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D50), 0.1f)
    }

    @Test
    fun computeWbGainsFromNeutral_normalizesMinimumGainToOne() {
        val gains = ColorScience.computeWbGainsFromNeutral(0.5f, 1.0f, 0.625f)
        assertEquals(2.0f, gains[0], 0.001f)
        assertEquals(1.0f, gains[1], 0.001f)
        assertEquals(1.6f, gains[2], 0.001f)
    }

    @Test
    fun s25UltraForwardMatrices_mapNeutralWhiteToUnitLinearSrgb() {
        for (cct in listOf(2856f, 4200f, 5003f, 6504f)) {
            val colMajor = ColorScience.computeCameraToLinearSrgbColumnMajorFromMatrices(
                forwardMatrix1 = s25ForwardMatrix1D65,
                illuminant1Kelvin = 6504f,
                forwardMatrix2 = s25ForwardMatrix2StdA,
                illuminant2Kelvin = 2856f,
                cctKelvin = cct,
            )
            // Apply column-major 3x3 matrix to [1, 1, 1].
            val r = colMajor[0] + colMajor[3] + colMajor[6]
            val g = colMajor[1] + colMajor[4] + colMajor[7]
            val b = colMajor[2] + colMajor[5] + colMajor[8]
            assertEquals("R at ${cct}K", 1.0f, r, 0.01f)
            assertEquals("G at ${cct}K", 1.0f, g, 0.01f)
            assertEquals("B at ${cct}K", 1.0f, b, 0.01f)
        }
    }
}
