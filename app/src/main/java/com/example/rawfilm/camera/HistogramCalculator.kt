package com.example.rawfilm.camera

import android.hardware.camera2.CameraMetadata
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.pow

data class HistogramData(
    val bins: FloatArray,
    val highlightClipRatio: Float,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HistogramData) return false
        return highlightClipRatio == other.highlightClipRatio && bins.contentEquals(other.bins)
    }

    override fun hashCode(): Int {
        var result = bins.contentHashCode()
        result = 31 * result + highlightClipRatio.hashCode()
        return result
    }
}

object HistogramCalculator {

    private const val BIN_COUNT = 64
    private const val TARGET_GRID_X = 64
    private const val TARGET_GRID_Y = 48
    private const val INV_GAMMA = 1.0 / 2.2

    fun compute(rawBuffer: ByteBuffer, metadata: RawFrameMetadata): HistogramData {
        val counts = IntArray(BIN_COUNT)
        val dup = rawBuffer.duplicate().apply {
            clear()
            order(ByteOrder.LITTLE_ENDIAN)
        }
        val limit = dup.limit()
        val w = metadata.sensorWidth
        val h = metadata.sensorHeight
        val stride = metadata.rowStrideBytes
        val wl = metadata.whiteLevel
        val bl = metadata.blackLevel
        val wbR = metadata.wbGains[0]
        val wbG = metadata.wbGains[1]
        val wbB = metadata.wbGains[2]

        val shiftX = if (
            metadata.bayerPattern == CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG ||
            metadata.bayerPattern == CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR
        ) 1 else 0
        val shiftY = if (
            metadata.bayerPattern == CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG ||
            metadata.bayerPattern == CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR
        ) 1 else 0

        val stepX = max(2, (w / TARGET_GRID_X) and 1.inv())
        val stepY = max(2, (h / TARGET_GRID_Y) and 1.inv())

        fun readNorm(x: Int, y: Int): Float {
            val offset = y * stride + x * 2
            if (offset + 1 >= limit) return 0f
            val raw = dup.getShort(offset).toInt() and 0xFFFF
            val idx = ((y and 1) shl 1) or (x and 1)
            val b = bl[idx]
            return ((raw - b) / max(wl - b, 1f)).coerceAtLeast(0f)
        }

        var totalSamples = 0
        var clippedSamples = 0

        var y = 0
        while (y + 1 < h) {
            var x = 0
            while (x + 1 < w) {
                var r = 0f
                var g = 0f
                var b = 0f
                var gCount = 0

                for (dy in 0..1) {
                    for (dx in 0..1) {
                        val px = x + dx
                        val py = y + dy
                        val v = readNorm(px, py)
                        val rx = (px + shiftX) and 1
                        val ry = (py + shiftY) and 1
                        when {
                            rx == 0 && ry == 0 -> r = v
                            rx == 1 && ry == 1 -> b = v
                            else -> {
                                g += v
                                gCount++
                            }
                        }
                    }
                }
                if (gCount > 0) g /= gCount.toFloat()

                val rWb = (r * wbR).coerceAtMost(1f)
                val gWb = (g * wbG).coerceAtMost(1f)
                val bWb = (b * wbB).coerceAtMost(1f)
                val maxCh = max(rWb, max(gWb, bWb))
                if (maxCh >= 0.96f) clippedSamples++

                val lumaLin = (0.2126f * rWb + 0.7152f * gWb + 0.0722f * bWb).coerceIn(0f, 1f)
                val lumaGamma = lumaLin.toDouble().pow(INV_GAMMA).toFloat().coerceIn(0f, 1f)
                val bin = (lumaGamma * (BIN_COUNT - 1)).toInt().coerceIn(0, BIN_COUNT - 1)
                counts[bin]++
                totalSamples++
                x += stepX
            }
            y += stepY
        }

        if (totalSamples == 0) {
            return HistogramData(FloatArray(BIN_COUNT), 0f)
        }

        // Ignore a single extreme wall/clipping spike when scaling display bars for readability.
        val sorted = counts.sortedArray()
        val robustMax = max(1, sorted[BIN_COUNT - 2]).toFloat()
        val bins = FloatArray(BIN_COUNT) { i ->
            (counts[i] / robustMax).coerceIn(0f, 1f)
        }
        return HistogramData(
            bins = bins,
            highlightClipRatio = clippedSamples.toFloat() / totalSamples.toFloat(),
        )
    }
}
