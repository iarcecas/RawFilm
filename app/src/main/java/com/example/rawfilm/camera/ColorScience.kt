package com.example.rawfilm.camera

import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.RggbChannelVector
import android.util.Rational
import kotlin.math.abs
import kotlin.math.max

object ColorScience {

    /**
     * Bradford chromatic-adaptation matrix converting CIE XYZ (D50) to linear sRGB (D65),
     * stored in row-major order.
     */
    private val XYZ_D50_TO_LINEAR_SRGB = floatArrayOf(
        3.1338561f, -1.6168667f, -0.4906146f,
        -0.9787684f, 1.9161415f, 0.0334540f,
        0.0719453f, -0.2289914f, 1.4052427f,
    )

    private val IDENTITY_3X3 = floatArrayOf(
        1f, 0f, 0f,
        0f, 1f, 0f,
        0f, 0f, 1f,
    )

    fun illuminantToKelvin(illuminant: Int): Float = when (illuminant) {
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_STANDARD_A,
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_TUNGSTEN -> 2856f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_STANDARD_B -> 4874f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_STANDARD_C -> 6774f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D50 -> 5003f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D55 -> 5503f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D65 -> 6504f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D75 -> 7504f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_DAYLIGHT -> 5500f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_FLUORESCENT -> 4200f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_FINE_WEATHER -> 5200f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_CLOUDY_WEATHER -> 6500f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_SHADE -> 7500f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_DAYLIGHT_FLUORESCENT -> 6430f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_DAY_WHITE_FLUORESCENT -> 5000f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_COOL_WHITE_FLUORESCENT -> 4200f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_WHITE_FLUORESCENT -> 3450f
        CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_ISO_STUDIO_TUNGSTEN -> 3200f
        else -> 5500f
    }

    /**
     * Converts Camera2 As-Shot neutral color point (or fallback RGGB gains) into RGB multipliers
     * normalized so `min(r, g, b) == 1.0f`. This prevents magenta highlight tinting when the
     * shader clamps WB-multiplied camera values to 1.0.
     */
    fun computeWbGains(
        neutralColorPoint: Array<Rational>?,
        fallbackGains: RggbChannelVector?,
    ): FloatArray {
        val rawGains = when {
            neutralColorPoint != null && neutralColorPoint.size >= 3 -> {
                val r = neutralColorPoint[0].toFloat()
                val g = neutralColorPoint[1].toFloat()
                val b = neutralColorPoint[2].toFloat()
                if (r > 1e-4f && g > 1e-4f && b > 1e-4f && r.isFinite() && g.isFinite() && b.isFinite()) {
                    floatArrayOf(1f / r, 1f / g, 1f / b)
                } else {
                    null
                }
            }
            else -> null
        } ?: fallbackGains?.let {
            val gAvg = 0.5f * (it.greenEven + it.greenOdd)
            if (it.red > 1e-4f && gAvg > 1e-4f && it.blue > 1e-4f) {
                floatArrayOf(it.red, gAvg, it.blue)
            } else {
                null
            }
        } ?: floatArrayOf(1f, 1f, 1f)

        return normalizeWbGains(rawGains[0], rawGains[1], rawGains[2])
    }

    fun computeWbGainsFromNeutral(neutralR: Float, neutralG: Float, neutralB: Float): FloatArray {
        if (neutralR <= 1e-4f || neutralG <= 1e-4f || neutralB <= 1e-4f ||
            !neutralR.isFinite() || !neutralG.isFinite() || !neutralB.isFinite()
        ) {
            return floatArrayOf(1f, 1f, 1f)
        }
        return normalizeWbGains(1f / neutralR, 1f / neutralG, 1f / neutralB)
    }

    private fun normalizeWbGains(r: Float, g: Float, b: Float): FloatArray {
        val minGain = minOf(r, g, b)
        if (minGain <= 1e-4f || !minGain.isFinite()) {
            return floatArrayOf(1f, 1f, 1f)
        }
        return floatArrayOf(r / minGain, g / minGain, b / minGain)
    }

    /**
     * Estimates correlated color temperature (Kelvin) from the camera's neutral point using
     * inverse-mired interpolation of `colorTransform1`/`colorTransform2` and McCamy's approximation.
     */
    fun estimateCctKelvin(
        neutralColorPoint: Array<Rational>?,
        lens: RawLensInfo,
    ): Float {
        if (neutralColorPoint == null || neutralColorPoint.size < 3) return 5500f
        val nr = neutralColorPoint[0].toFloat()
        val ng = neutralColorPoint[1].toFloat()
        val nb = neutralColorPoint[2].toFloat()
        if (nr <= 1e-4f || ng <= 1e-4f || nb <= 1e-4f) return 5500f

        val ct1 = lens.colorTransform1
        val ct2 = lens.colorTransform2
        if (ct1 == null && ct2 == null) return 5500f

        val t1 = illuminantToKelvin(lens.referenceIlluminant1)
        val t2 = illuminantToKelvin(lens.referenceIlluminant2)
        val neutral = floatArrayOf(nr, ng, nb)

        var cct = 5500f
        repeat(6) {
            val ct = interpolateMatrixInverseMired(ct1, t1, ct2, t2, cct) ?: return 5500f
            val invCt = invert3x3(ct) ?: return 5500f
            val xyz = multiplyMat3Vec3(invCt, neutral)
            val sum = xyz[0] + xyz[1] + xyz[2]
            if (sum <= 1e-5f || !sum.isFinite()) return 5500f
            val x = xyz[0] / sum
            val y = xyz[1] / sum
            val denom = 0.1858f - y
            if (abs(denom) < 1e-5f) return 5500f
            val n = (x - 0.3320f) / denom
            val next = 449f * n * n * n + 3525f * n * n + 6823.3f * n + 5520.33f
            if (!next.isFinite()) return 5500f
            cct = next.coerceIn(2000f, 12000f)
        }
        return cct
    }

    /**
     * Computes the final 3x3 transform mapping white-balanced camera RGB to linear sRGB (D65),
     * returned in **column-major** order for OpenGL ES `glUniformMatrix3fv(..., transpose=false)`.
     */
    fun computeCameraToLinearSrgbColumnMajor(
        lens: RawLensInfo,
        cctKelvin: Float,
        fallbackColorCorrectionTransform: ColorSpaceTransform?,
    ): FloatArray {
        val fm = interpolateMatrixInverseMired(
            lens.forwardMatrix1,
            illuminantToKelvin(lens.referenceIlluminant1),
            lens.forwardMatrix2,
            illuminantToKelvin(lens.referenceIlluminant2),
            cctKelvin,
        )
        val rowMajor = if (fm != null) {
            multiply3x3(XYZ_D50_TO_LINEAR_SRGB, fm)
        } else if (fallbackColorCorrectionTransform != null) {
            colorSpaceTransformToRowMajor(fallbackColorCorrectionTransform)
        } else {
            IDENTITY_3X3
        }
        return rowMajorToColumnMajor(rowMajor)
    }

    fun computeCameraToLinearSrgbColumnMajorFromMatrices(
        forwardMatrix1: FloatArray?,
        illuminant1Kelvin: Float,
        forwardMatrix2: FloatArray?,
        illuminant2Kelvin: Float,
        cctKelvin: Float,
    ): FloatArray {
        val fm = interpolateMatrixInverseMired(
            forwardMatrix1,
            illuminant1Kelvin,
            forwardMatrix2,
            illuminant2Kelvin,
            cctKelvin,
        ) ?: IDENTITY_3X3
        val rowMajor = multiply3x3(XYZ_D50_TO_LINEAR_SRGB, fm)
        return rowMajorToColumnMajor(rowMajor)
    }

    fun colorSpaceTransformToRowMajor(transform: ColorSpaceTransform): FloatArray {
        val rationals = Array(9) { Rational.ZERO }
        transform.copyElements(rationals, 0)
        return FloatArray(9) { i -> rationals[i].toFloat() }
    }

    fun interpolateMatrixInverseMired(
        m1: FloatArray?,
        t1Kelvin: Float,
        m2: FloatArray?,
        t2Kelvin: Float,
        cctKelvin: Float,
    ): FloatArray? {
        if (m1 == null && m2 == null) return null
        if (m1 != null && m2 == null) return m1
        if (m1 == null && m2 != null) return m2

        val a = m1!!
        val b = m2!!
        if (abs(t1Kelvin - t2Kelvin) < 1f || t1Kelvin <= 0f || t2Kelvin <= 0f) {
            return a
        }

        val invT = 1_000_000f / max(cctKelvin, 1000f)
        val invT1 = 1_000_000f / t1Kelvin
        val invT2 = 1_000_000f / t2Kelvin
        val weight1 = ((invT - invT2) / (invT1 - invT2)).coerceIn(0f, 1f)
        val weight2 = 1f - weight1
        return FloatArray(9) { i -> a[i] * weight1 + b[i] * weight2 }
    }

    fun multiply3x3(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(9)
        for (row in 0..2) {
            val r = row * 3
            for (col in 0..2) {
                out[r + col] =
                    a[r] * b[col] +
                        a[r + 1] * b[3 + col] +
                        a[r + 2] * b[6 + col]
            }
        }
        return out
    }

    fun multiplyMat3Vec3(m: FloatArray, v: FloatArray): FloatArray = floatArrayOf(
        m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
        m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
        m[6] * v[0] + m[7] * v[1] + m[8] * v[2],
    )

    fun invert3x3(m: FloatArray): FloatArray? {
        val a00 = m[0]; val a01 = m[1]; val a02 = m[2]
        val a10 = m[3]; val a11 = m[4]; val a12 = m[5]
        val a20 = m[6]; val a21 = m[7]; val a22 = m[8]

        val c00 = a11 * a22 - a12 * a21
        val c01 = -(a10 * a22 - a12 * a20)
        val c02 = a10 * a21 - a11 * a20
        val det = a00 * c00 + a01 * c01 + a02 * c02
        if (abs(det) < 1e-8f || !det.isFinite()) return null
        val invDet = 1f / det

        val c10 = -(a01 * a22 - a02 * a21)
        val c11 = a00 * a22 - a02 * a20
        val c12 = -(a00 * a21 - a01 * a20)
        val c20 = a01 * a12 - a02 * a11
        val c21 = -(a00 * a12 - a02 * a10)
        val c22 = a00 * a11 - a01 * a10

        return floatArrayOf(
            c00 * invDet, c10 * invDet, c20 * invDet,
            c01 * invDet, c11 * invDet, c21 * invDet,
            c02 * invDet, c12 * invDet, c22 * invDet,
        )
    }

    fun rowMajorToColumnMajor(m: FloatArray): FloatArray = floatArrayOf(
        m[0], m[3], m[6],
        m[1], m[4], m[7],
        m[2], m[5], m[8],
    )
}
