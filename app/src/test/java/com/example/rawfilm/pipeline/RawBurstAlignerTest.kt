package com.example.rawfilm.pipeline

import com.example.rawfilm.camera.RawFrameMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random

class RawBurstAlignerTest {

    private fun dummyMeta(iso: Int, exposureNs: Long): RawFrameMetadata = RawFrameMetadata(
        sensorWidth = 640,
        sensorHeight = 480,
        rowStrideBytes = 640 * 2,
        bayerPattern = 0,
        blackLevel = floatArrayOf(64f, 64f, 64f, 64f),
        whiteLevel = 1023f,
        wbGains = floatArrayOf(1f, 1f, 1f),
        camToLinearSrgbColMajor = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
        sensorOrientation = 90,
        isFrontCamera = false,
        exposureTimeNs = exposureNs,
        iso = iso,
        focalLengthMm = 6.3f,
        aperture = 1.7f,
        estimatedCctKelvin = 5500f,
        timestampNs = 0L,
        lensId = "0",
        lensLabel = "1x",
    )

    private val syntheticBlobs: List<FloatArray> = run {
        val rng = Random(2026)
        List(140) {
            floatArrayOf(
                rng.nextFloat() * 700f - 30f, // cx
                rng.nextFloat() * 540f - 30f, // cy
                10f + rng.nextFloat() * 34f,  // radius
                (rng.nextFloat() - 0.5f) * 320f, // amplitude
            )
        }
    }

    private fun syntheticBayerFrame(
        width: Int,
        height: Int,
        shiftX: Float,
        shiftY: Float,
        gain: Float = 1f,
        noiseStd: Float = 0f,
        seed: Int = 42,
    ): ByteBuffer {
        val rng = Random(seed)
        val buf = ByteBuffer.allocateDirect(width * height * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (y in 0 until height) {
            val sy = y - shiftY
            for (x in 0 until width) {
                val sx = x - shiftX
                // Non-periodic scene of overlapping Gaussian blobs + smooth background gradient
                var v = 340.0 + sx * 0.25 + sy * 0.20
                for (blob in syntheticBlobs) {
                    val dx = sx - blob[0]
                    val dy = sy - blob[1]
                    val r = blob[2]
                    val inv2r2 = 0.5f / (r * r)
                    val d2 = dx * dx + dy * dy
                    if (d2 < r * r * 6f) {
                        v += blob[3] * exp(-d2 * inv2r2)
                    }
                }
                val noisy = v * gain + if (noiseStd > 0f) {
                    (rng.nextFloat() + rng.nextFloat() - 1f) * noiseStd * 1.7f
                } else {
                    0f
                }
                val sample = noisy.toInt().coerceIn(0, 1023)
                buf.putShort((y * width + x) * 2, sample.toShort())
            }
        }
        buf.position(0)
        return buf
    }

    @Test
    fun computeExposureScale_handlesMatchingDoubledHalvedAndInvalidInputs() {
        assertEquals(1.0f, RawBurstAligner.computeExposureScale(dummyMeta(200, 10_000_000L), dummyMeta(200, 10_000_000L)), 0.001f)
        assertEquals(2.0f, RawBurstAligner.computeExposureScale(dummyMeta(400, 10_000_000L), dummyMeta(200, 10_000_000L)), 0.001f)
        assertEquals(0.5f, RawBurstAligner.computeExposureScale(dummyMeta(100, 10_000_000L), dummyMeta(100, 20_000_000L)), 0.001f)
        assertEquals(1.0f, RawBurstAligner.computeExposureScale(dummyMeta(0, 10_000_000L), dummyMeta(200, 10_000_000L)), 0.001f)
        assertEquals(1.0f, RawBurstAligner.computeExposureScale(dummyMeta(200, 0L), dummyMeta(200, 10_000_000L)), 0.001f)
        assertEquals(4.0f, RawBurstAligner.computeExposureScale(dummyMeta(3200, 10_000_000L), dummyMeta(100, 10_000_000L)), 0.001f)
    }

    @Test
    fun alignFrame_recoversPositiveAndNegativeShiftsWithinOnePixel() {
        val w = 640
        val h = 480
        val refBuf = syntheticBayerFrame(w, h, shiftX = 0f, shiftY = 0f, gain = 1f, noiseStd = 4f, seed = 1)
        val refPyramid = RawBurstAligner.buildReferencePyramid(refBuf, w, h, w * 2, bayerPattern = 0)

        // Case 1: +10, -6 shift with identical exposure
        val alt1 = syntheticBayerFrame(w, h, shiftX = 10f, shiftY = -6f, gain = 1f, noiseStd = 4f, seed = 2)
        val field1 = RawBurstAligner.alignFrame(refPyramid, alt1, w * 2, exposureScale = 1f)
        assertInteriorShiftMatches(field1, w, h, expectedDx = 10f, expectedDy = -6f, maxErrPx = 1.0f)

        // Case 2: -14, +8 shift with 0.8x exposure (exposureScale = 1.25f) and heavier noise
        val alt2 = syntheticBayerFrame(w, h, shiftX = -14f, shiftY = 8f, gain = 0.8f, noiseStd = 8f, seed = 3)
        val field2 = RawBurstAligner.alignFrame(refPyramid, alt2, w * 2, exposureScale = 1.25f)
        assertInteriorShiftMatches(field2, w, h, expectedDx = -14f, expectedDy = 8f, maxErrPx = 1.0f)
    }

    @Test
    fun estimateNoiseProfileFromIso_scalesMonotonically() {
        val low = RawFrameMetadata.estimateNoiseProfileFromIso(100)
        val mid = RawFrameMetadata.estimateNoiseProfileFromIso(800)
        val high = RawFrameMetadata.estimateNoiseProfileFromIso(3200)
        assertTrue(low.first > 0f && low.second > 0f)
        assertTrue(low.first < mid.first && mid.first < high.first)
        assertTrue(low.second < mid.second && mid.second < high.second)
    }

    private fun assertInteriorShiftMatches(
        field: RawBurstAligner.AlignmentField,
        width: Int,
        height: Int,
        expectedDx: Float,
        expectedDy: Float,
        maxErrPx: Float,
    ) {
        var checked = 0
        var maxErrX = 0f
        var maxErrY = 0f
        for (ty in 2 until field.rows - 2) {
            for (tx in 2 until field.cols - 2) {
                val idx = (ty * field.cols + tx) * 2
                val gotDx = field.offsetsUv[idx] * width
                val gotDy = field.offsetsUv[idx + 1] * height
                val ex = abs(gotDx - expectedDx)
                val ey = abs(gotDy - expectedDy)
                if (ex > maxErrX) maxErrX = ex
                if (ey > maxErrY) maxErrY = ey
                checked += 1
            }
        }
        assertTrue(checked > 0)
        assertTrue(
            "Expected shift ($expectedDx, $expectedDy) within ${maxErrPx}px, got maxErr=($maxErrX, $maxErrY)",
            maxErrX <= maxErrPx && maxErrY <= maxErrPx,
        )
    }
}
