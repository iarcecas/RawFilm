package com.example.rawfilm.pipeline

import com.example.rawfilm.camera.RawFrameMetadata
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Pure-Kotlin coarse-to-fine per-tile sub-pixel aligner operating directly on 16-bit Bayer green
 * pairs (zero Android dependencies so it can run directly in local JVM unit tests).
 *
 * Sign convention: if a feature at reference `(x, y)` moves to `(x + dx, y + dy)` in an alternate
 * frame, `offsetsUv` stores `(+dx / width, +dy / height)` so `alt(uv + duv)` aligns to `ref(uv)`.
 */
object RawBurstAligner {

    const val TILE_COLS = 16
    const val TILE_ROWS = 12

    private const val LOW_TEXTURE_THRESHOLD = 6f
    private const val LOCAL_GAIN_THRESHOLD = 0.98f

    data class AlignmentField(
        val cols: Int,
        val rows: Int,
        val offsetsUv: FloatArray,
        val meanShiftPx: Float,
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is AlignmentField) return false
            return cols == other.cols &&
                rows == other.rows &&
                offsetsUv.contentEquals(other.offsetsUv) &&
                meanShiftPx == other.meanShiftPx
        }

        override fun hashCode(): Int {
            var result = cols
            result = 31 * result + rows
            result = 31 * result + offsetsUv.contentHashCode()
            result = 31 * result + meanShiftPx.hashCode()
            return result
        }
    }

    class ReferencePyramid(
        val width: Int,
        val height: Int,
        val rowStrideBytes: Int,
        val bayerPattern: Int,
        val rawBytes: ByteBuffer,
        val w0: Int,
        val h0: Int,
        val l0: IntArray,
        val w1: Int,
        val h1: Int,
        val l1: IntArray,
        val w2: Int,
        val h2: Int,
        val l2: IntArray,
        val tileTextureEnergy: FloatArray,
    )

    fun computeExposureScale(ref: RawFrameMetadata, alt: RawFrameMetadata): Float {
        val refEv = ref.iso.toDouble() * ref.exposureTimeNs.toDouble()
        val altEv = alt.iso.toDouble() * alt.exposureTimeNs.toDouble()
        if (refEv <= 0.0 || altEv <= 0.0 || !refEv.isFinite() || !altEv.isFinite()) {
            return 1f
        }
        return (refEv / altEv).toFloat().coerceIn(0.25f, 4.0f)
    }

    fun buildReferencePyramid(
        rawBytes: ByteBuffer,
        width: Int,
        height: Int,
        rowStrideBytes: Int,
        bayerPattern: Int,
    ): ReferencePyramid {
        val dup = rawBytes.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val w0 = (width / 4).coerceAtLeast(1)
        val h0 = (height / 4).coerceAtLeast(1)
        val l0 = buildL0GreenPyramid(dup, width, height, rowStrideBytes, bayerPattern, w0, h0, exposureScale = 1f)
        val (w1, h1, l1) = downsample2x(l0, w0, h0)
        val (w2, h2, l2) = downsample2x(l1, w1, h1)
        val energy = computeTileTextureEnergy(l0, w0, h0)
        return ReferencePyramid(
            width = width,
            height = height,
            rowStrideBytes = rowStrideBytes,
            bayerPattern = bayerPattern,
            rawBytes = rawBytes,
            w0 = w0,
            h0 = h0,
            l0 = l0,
            w1 = w1,
            h1 = h1,
            l1 = l1,
            w2 = w2,
            h2 = h2,
            l2 = l2,
            tileTextureEnergy = energy,
        )
    }

    fun alignFrame(
        ref: ReferencePyramid,
        altBytes: ByteBuffer,
        altRowStrideBytes: Int,
        exposureScale: Float = 1f,
    ): AlignmentField {
        val safeScale = if (exposureScale.isFinite() && exposureScale > 0f) {
            exposureScale.coerceIn(0.25f, 4.0f)
        } else {
            1f
        }
        val refDup = ref.rawBytes.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val altDup = altBytes.duplicate().order(ByteOrder.LITTLE_ENDIAN)

        val altL0 = buildL0GreenPyramid(
            altDup,
            ref.width,
            ref.height,
            altRowStrideBytes,
            ref.bayerPattern,
            ref.w0,
            ref.h0,
            safeScale,
        )
        val (_, _, altL1) = downsample2x(altL0, ref.w0, ref.h0)
        val (_, _, altL2) = downsample2x(altL1, ref.w1, ref.h1)

        // 1. Coarse global search on l2 (1/16 res, +/-8 => +/-128 full-res px)
        val globalSearchRadius = 8.coerceAtMost(minOf(ref.w2, ref.h2) / 4).coerceAtLeast(1)
        val (gDx2, gDy2) = searchGlobalSad(
            ref.l2,
            altL2,
            ref.w2,
            ref.h2,
            centerDx = 0,
            centerDy = 0,
            radius = globalSearchRadius,
            stride = 2,
        )
        // Refine global shift on l1 and l0 for accurate low-texture tile fallback
        val (gDx1, gDy1) = searchGlobalSad(
            ref.l1,
            altL1,
            ref.w1,
            ref.h1,
            centerDx = gDx2 * 2,
            centerDy = gDy2 * 2,
            radius = 2,
            stride = 4,
        )
        val (gDx0, gDy0) = searchGlobalSad(
            ref.l0,
            altL0,
            ref.w0,
            ref.h0,
            centerDx = gDx1 * 2,
            centerDy = gDy1 * 2,
            radius = 2,
            stride = 8,
        )
        val globalFullDx = (gDx0 * 4).toFloat()
        val globalFullDy = (gDy0 * 4).toFloat()
        val globalHalfDx = gDx0 * 2
        val globalHalfDy = gDy0 * 2

        val tileCount = TILE_COLS * TILE_ROWS
        val rawDx = FloatArray(tileCount)
        val rawDy = FloatArray(tileCount)
        val wHalf = ref.width / 2
        val hHalf = ref.height / 2
        val costs5x5 = FloatArray(25)

        for (ty in 0 until TILE_ROWS) {
            for (tx in 0 until TILE_COLS) {
                val idx = ty * TILE_COLS + tx
                if (ref.tileTextureEnergy[idx] < LOW_TEXTURE_THRESHOLD) {
                    rawDx[idx] = globalFullDx
                    rawDy[idx] = globalFullDy
                    continue
                }

                // 2. Per-tile l1 refinement
                val (dx1, dy1) = searchTileSad(
                    ref.l1, altL1, ref.w1, ref.h1, tx, ty,
                    centerDx = gDx2 * 2, centerDy = gDy2 * 2, radius = 2,
                )
                // 3. Per-tile l0 refinement
                val (dx0, dy0) = searchTileSad(
                    ref.l0, altL0, ref.w0, ref.h0, tx, ty,
                    centerDx = dx1 * 2, centerDy = dy1 * 2, radius = 2,
                )

                // 4. Fine 1/2-res green-quad 5x5 refinement directly on raw Bayer bytes
                val baseHalfDx = dx0 * 2
                val baseHalfDy = dy0 * 2
                var bestOx = 0
                var bestOy = 0
                var bestCost = Float.MAX_VALUE

                for (oy in -2..2) {
                    val candDy = baseHalfDy + oy
                    for (ox in -2..2) {
                        val candDx = baseHalfDx + ox
                        val cost = tileHalfResSad(
                            refDup = refDup,
                            altDup = altDup,
                            refStride = ref.rowStrideBytes,
                            altStride = altRowStrideBytes,
                            bayerPattern = ref.bayerPattern,
                            wHalf = wHalf,
                            hHalf = hHalf,
                            tx = tx,
                            ty = ty,
                            dxHalf = candDx,
                            dyHalf = candDy,
                            exposureScale = safeScale,
                        )
                        costs5x5[(oy + 2) * 5 + (ox + 2)] = cost
                        if (cost < bestCost) {
                            bestCost = cost
                            bestOx = ox
                            bestOy = oy
                        }
                    }
                }

                val globalCost = tileHalfResSad(
                    refDup = refDup,
                    altDup = altDup,
                    refStride = ref.rowStrideBytes,
                    altStride = altRowStrideBytes,
                    bayerPattern = ref.bayerPattern,
                    wHalf = wHalf,
                    hHalf = hHalf,
                    tx = tx,
                    ty = ty,
                    dxHalf = globalHalfDx,
                    dyHalf = globalHalfDy,
                    exposureScale = safeScale,
                )

                if (globalCost <= bestCost || bestCost > globalCost * LOCAL_GAIN_THRESHOLD) {
                    // Local refinement did not beat global shift meaningfully — use global shift
                    rawDx[idx] = globalFullDx
                    rawDy[idx] = globalFullDy
                } else {
                    val bxIdx = bestOx + 2
                    val byIdx = bestOy + 2
                    val cCenter = costs5x5[byIdx * 5 + bxIdx]

                    val subX = if (bxIdx in 1..3) {
                        parabolicSubPixel(
                            cLeft = costs5x5[byIdx * 5 + (bxIdx - 1)],
                            cCenter = cCenter,
                            cRight = costs5x5[byIdx * 5 + (bxIdx + 1)],
                        )
                    } else {
                        0f
                    }
                    val subY = if (byIdx in 1..3) {
                        parabolicSubPixel(
                            cLeft = costs5x5[(byIdx - 1) * 5 + bxIdx],
                            cCenter = cCenter,
                            cRight = costs5x5[(byIdx + 1) * 5 + bxIdx],
                        )
                    } else {
                        0f
                    }

                    rawDx[idx] = (baseHalfDx + bestOx + subX) * 2f
                    rawDy[idx] = (baseHalfDy + bestOy + subY) * 2f
                }
            }
        }

        // 5. Spatial 3x3 component-wise median filter to eliminate isolated outlier tiles
        val filteredDx = medianFilter3x3(rawDx, TILE_COLS, TILE_ROWS)
        val filteredDy = medianFilter3x3(rawDy, TILE_COLS, TILE_ROWS)

        val offsetsUv = FloatArray(tileCount * 2)
        val invW = 1f / ref.width.coerceAtLeast(1)
        val invH = 1f / ref.height.coerceAtLeast(1)
        var shiftSum = 0.0
        for (i in 0 until tileCount) {
            val dx = filteredDx[i]
            val dy = filteredDy[i]
            offsetsUv[i * 2] = dx * invW
            offsetsUv[i * 2 + 1] = dy * invH
            shiftSum += hypot(dx.toDouble(), dy.toDouble())
        }

        return AlignmentField(
            cols = TILE_COLS,
            rows = TILE_ROWS,
            offsetsUv = offsetsUv,
            meanShiftPx = (shiftSum / tileCount).toFloat(),
        )
    }

    private fun parabolicSubPixel(cLeft: Float, cCenter: Float, cRight: Float): Float {
        val denom = cLeft - 2f * cCenter + cRight
        if (denom <= 1e-3f || !denom.isFinite()) return 0f
        return (0.5f * (cLeft - cRight) / denom).coerceIn(-0.5f, 0.5f)
    }

    private fun buildL0GreenPyramid(
        buf: ByteBuffer,
        width: Int,
        height: Int,
        rowStrideBytes: Int,
        bayerPattern: Int,
        w0: Int,
        h0: Int,
        exposureScale: Float,
    ): IntArray {
        val out = IntArray(w0 * h0)
        val limit = buf.limit()
        val isRggbOrBggr = bayerPattern == 0 || bayerPattern == 3
        val scaleByHalf = exposureScale * 0.5f
        for (y0 in 0 until h0) {
            val y = y0 * 4
            val rowOff0 = y * rowStrideBytes
            val rowOff1 = (y + 1) * rowStrideBytes
            val outRow = y0 * w0
            for (x0 in 0 until w0) {
                val xBytes = x0 * 8 // 4 pixels * 2 bytes
                val g1Off: Int
                val g2Off: Int
                if (isRggbOrBggr) {
                    g1Off = rowOff0 + xBytes + 2
                    g2Off = rowOff1 + xBytes
                } else {
                    g1Off = rowOff0 + xBytes
                    g2Off = rowOff1 + xBytes + 2
                }
                val g1 = if (g1Off + 1 < limit) buf.getShort(g1Off).toInt() and 0xFFFF else 0
                val g2 = if (g2Off + 1 < limit) buf.getShort(g2Off).toInt() and 0xFFFF else 0
                out[outRow + x0] = ((g1 + g2) * scaleByHalf).roundToInt().coerceIn(0, 65535)
            }
        }
        return out
    }

    private fun downsample2x(src: IntArray, w: Int, h: Int): Triple<Int, Int, IntArray> {
        val nw = (w / 2).coerceAtLeast(1)
        val nh = (h / 2).coerceAtLeast(1)
        val out = IntArray(nw * nh)
        for (ny in 0 until nh) {
            val sy = (ny * 2).coerceAtMost(h - 1)
            val sy1 = (sy + 1).coerceAtMost(h - 1)
            val row0 = sy * w
            val row1 = sy1 * w
            val outRow = ny * nw
            for (nx in 0 until nw) {
                val sx = (nx * 2).coerceAtMost(w - 1)
                val sx1 = (sx + 1).coerceAtMost(w - 1)
                out[outRow + nx] = (src[row0 + sx] + src[row0 + sx1] + src[row1 + sx] + src[row1 + sx1] + 2) ushr 2
            }
        }
        return Triple(nw, nh, out)
    }

    private fun computeTileTextureEnergy(l0: IntArray, w0: Int, h0: Int): FloatArray {
        val energy = FloatArray(TILE_COLS * TILE_ROWS)
        for (ty in 0 until TILE_ROWS) {
            val yStart = (ty * h0 / TILE_ROWS).coerceIn(0, (h0 - 2).coerceAtLeast(0))
            val yEnd = (((ty + 1) * h0) / TILE_ROWS).coerceIn(yStart + 1, (h0 - 1).coerceAtLeast(yStart + 1))
            val stepY = maxOf(1, (yEnd - yStart) / 16)
            for (tx in 0 until TILE_COLS) {
                val xStart = (tx * w0 / TILE_COLS).coerceIn(0, (w0 - 2).coerceAtLeast(0))
                val xEnd = (((tx + 1) * w0) / TILE_COLS).coerceIn(xStart + 1, (w0 - 1).coerceAtLeast(xStart + 1))
                val stepX = maxOf(1, (xEnd - xStart) / 16)
                var sum = 0L
                var count = 0
                var y = yStart
                while (y < yEnd) {
                    val row = y * w0
                    val rowDown = (y + 1).coerceAtMost(h0 - 1) * w0
                    var x = xStart
                    while (x < xEnd) {
                        val c = l0[row + x]
                        val xr = (x + 1).coerceAtMost(w0 - 1)
                        sum += abs(l0[row + xr] - c) + abs(l0[rowDown + x] - c)
                        count += 1
                        x += stepX
                    }
                    y += stepY
                }
                energy[ty * TILE_COLS + tx] = if (count > 0) sum.toFloat() / count else 0f
            }
        }
        return energy
    }

    private fun searchGlobalSad(
        ref: IntArray,
        alt: IntArray,
        w: Int,
        h: Int,
        centerDx: Int,
        centerDy: Int,
        radius: Int,
        stride: Int,
    ): Pair<Int, Int> {
        val marginX = (abs(centerDx) + radius + 1).coerceAtMost((w / 4).coerceAtLeast(1))
        val marginY = (abs(centerDy) + radius + 1).coerceAtMost((h / 4).coerceAtLeast(1))
        val xEnd = (w - marginX).coerceAtLeast(marginX + 1)
        val yEnd = (h - marginY).coerceAtLeast(marginY + 1)

        var bestDx = centerDx
        var bestDy = centerDy
        var bestCost = Long.MAX_VALUE
        for (dy in (centerDy - radius)..(centerDy + radius)) {
            for (dx in (centerDx - radius)..(centerDx + radius)) {
                var sum = 0L
                var count = 0
                var y = marginY
                while (y < yEnd) {
                    val ay = y + dy
                    if (ay in 0 until h) {
                        val rRow = y * w
                        val aRow = ay * w
                        var x = marginX
                        while (x < xEnd) {
                            val ax = x + dx
                            if (ax in 0 until w) {
                                sum += abs(ref[rRow + x] - alt[aRow + ax])
                                count += 1
                            }
                            x += stride
                        }
                    }
                    y += stride
                }
                val avg = if (count > 0) (sum * 1024L) / count else Long.MAX_VALUE
                if (avg < bestCost) {
                    bestCost = avg
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return Pair(bestDx, bestDy)
    }

    private fun searchTileSad(
        ref: IntArray,
        alt: IntArray,
        w: Int,
        h: Int,
        tx: Int,
        ty: Int,
        centerDx: Int,
        centerDy: Int,
        radius: Int,
    ): Pair<Int, Int> {
        val x0 = tx * w / TILE_COLS
        val x1 = ((tx + 1) * w / TILE_COLS).coerceAtLeast(x0 + 1)
        val y0 = ty * h / TILE_ROWS
        val y1 = ((ty + 1) * h / TILE_ROWS).coerceAtLeast(y0 + 1)
        val stepX = maxOf(1, (x1 - x0) / 16)
        val stepY = maxOf(1, (y1 - y0) / 16)

        var bestDx = centerDx
        var bestDy = centerDy
        var bestCost = Long.MAX_VALUE
        for (dy in (centerDy - radius)..(centerDy + radius)) {
            for (dx in (centerDx - radius)..(centerDx + radius)) {
                var sum = 0L
                var count = 0
                var y = y0
                while (y < y1) {
                    val ay = y + dy
                    if (ay in 0 until h) {
                        val rRow = y * w
                        val aRow = ay * w
                        var x = x0
                        while (x < x1) {
                            val ax = x + dx
                            if (ax in 0 until w) {
                                sum += abs(ref[rRow + x] - alt[aRow + ax])
                                count += 1
                            }
                            x += stepX
                        }
                    }
                    y += stepY
                }
                val avg = if (count > 0) (sum * 1024L) / count else Long.MAX_VALUE
                if (avg < bestCost) {
                    bestCost = avg
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return Pair(bestDx, bestDy)
    }

    private fun tileHalfResSad(
        refDup: ByteBuffer,
        altDup: ByteBuffer,
        refStride: Int,
        altStride: Int,
        bayerPattern: Int,
        wHalf: Int,
        hHalf: Int,
        tx: Int,
        ty: Int,
        dxHalf: Int,
        dyHalf: Int,
        exposureScale: Float,
    ): Float {
        val x0 = tx * wHalf / TILE_COLS
        val x1 = ((tx + 1) * wHalf / TILE_COLS).coerceAtLeast(x0 + 1)
        val y0 = ty * hHalf / TILE_ROWS
        val y1 = ((ty + 1) * hHalf / TILE_ROWS).coerceAtLeast(y0 + 1)
        val stepX = maxOf(1, (x1 - x0) / 16)
        val stepY = maxOf(1, (y1 - y0) / 16)

        val isRggbOrBggr = bayerPattern == 0 || bayerPattern == 3
        val refLimit = refDup.limit()
        val altLimit = altDup.limit()
        val scaleByHalf = exposureScale * 0.5f

        var sum = 0.0
        var count = 0
        var qy = y0
        while (qy < y1) {
            val aqy = qy + dyHalf
            if (aqy in 0 until hHalf) {
                val rRow0 = (qy * 2) * refStride
                val rRow1 = rRow0 + refStride
                val aRow0 = (aqy * 2) * altStride
                val aRow1 = aRow0 + altStride
                var qx = x0
                while (qx < x1) {
                    val aqx = qx + dxHalf
                    if (aqx in 0 until wHalf) {
                        val rxB = qx * 4
                        val axB = aqx * 4
                        val rg1Off: Int
                        val rg2Off: Int
                        val ag1Off: Int
                        val ag2Off: Int
                        if (isRggbOrBggr) {
                            rg1Off = rRow0 + rxB + 2
                            rg2Off = rRow1 + rxB
                            ag1Off = aRow0 + axB + 2
                            ag2Off = aRow1 + axB
                        } else {
                            rg1Off = rRow0 + rxB
                            rg2Off = rRow1 + rxB + 2
                            ag1Off = aRow0 + axB
                            ag2Off = aRow1 + axB + 2
                        }
                        if (rg1Off + 1 < refLimit && rg2Off + 1 < refLimit &&
                            ag1Off + 1 < altLimit && ag2Off + 1 < altLimit
                        ) {
                            val refG = ((refDup.getShort(rg1Off).toInt() and 0xFFFF) +
                                (refDup.getShort(rg2Off).toInt() and 0xFFFF)) * 0.5f
                            val altG = ((altDup.getShort(ag1Off).toInt() and 0xFFFF) +
                                (altDup.getShort(ag2Off).toInt() and 0xFFFF)) * scaleByHalf
                            sum += abs(refG - altG).toDouble()
                            count += 1
                        }
                    }
                    qx += stepX
                }
            }
            qy += stepY
        }
        return if (count > 0) (sum / count).toFloat() else Float.MAX_VALUE
    }

    private fun medianFilter3x3(src: FloatArray, cols: Int, rows: Int): FloatArray {
        val out = FloatArray(src.size)
        val window = FloatArray(9)
        for (y in 0 until rows) {
            for (x in 0 until cols) {
                var n = 0
                for (oy in -1..1) {
                    val ny = y + oy
                    if (ny !in 0 until rows) continue
                    for (ox in -1..1) {
                        val nx = x + ox
                        if (nx !in 0 until cols) continue
                        window[n++] = src[ny * cols + nx]
                    }
                }
                window.sort(0, n)
                out[y * cols + x] = window[n / 2]
            }
        }
        return out
    }
}
