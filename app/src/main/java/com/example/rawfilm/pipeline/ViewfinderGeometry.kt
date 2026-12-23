package com.example.rawfilm.pipeline

import com.example.rawfilm.camera.AspectRatioMode
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ViewfinderFrameLayout(
    val frameLeft: Float,
    val frameTop: Float,
    val frameRight: Float,
    val frameBottom: Float,
    val cropU0: Float,
    val cropV0: Float,
    val cropU1: Float,
    val cropV1: Float,
    val rotationCw: Int,
    val mirrorHorizontal: Boolean,
) {
    val frameWidth: Float get() = frameRight - frameLeft
    val frameHeight: Float get() = frameBottom - frameTop
}

data class SensorCropRect(
    val cropWidth: Float,
    val cropHeight: Float,
    val cropU0: Float,
    val cropV0: Float,
    val cropU1: Float,
    val cropV1: Float,
)

object ViewfinderGeometry {

    fun computeRotationCw(
        sensorOrientation: Int,
        displayRotationDeg: Int,
        isFrontCamera: Boolean,
    ): Int = if (isFrontCamera) {
        (sensorOrientation + displayRotationDeg) % 360
    } else {
        (sensorOrientation - displayRotationDeg + 360) % 360
    }

    fun computeCropRect(
        sensorWidth: Float,
        sensorHeight: Float,
        aspectRatio: AspectRatioMode,
    ): SensorCropRect {
        val safeSensW = max(sensorWidth, 1f)
        val safeSensH = max(sensorHeight, 1f)

        val sensorLong = max(safeSensW, safeSensH)
        val sensorShort = min(safeSensW, safeSensH)
        val targetShort = min(sensorShort, sensorLong / aspectRatio.longOverShort)

        val cropW: Float
        val cropH: Float
        if (safeSensW >= safeSensH) {
            cropW = safeSensW
            cropH = targetShort
        } else {
            cropW = targetShort
            cropH = safeSensH
        }

        val halfU = (cropW / safeSensW) * 0.5f
        val halfV = (cropH / safeSensH) * 0.5f
        return SensorCropRect(
            cropWidth = cropW,
            cropHeight = cropH,
            cropU0 = (0.5f - halfU).coerceIn(0f, 1f),
            cropV0 = (0.5f - halfV).coerceIn(0f, 1f),
            cropU1 = (0.5f + halfU).coerceIn(0f, 1f),
            cropV1 = (0.5f + halfV).coerceIn(0f, 1f),
        )
    }

    fun computeExportDimensions(
        sensorWidth: Int,
        sensorHeight: Int,
        sensorOrientation: Int,
        displayRotationDeg: Int,
        isFrontCamera: Boolean,
        aspectRatio: AspectRatioMode,
    ): Pair<Int, Int> {
        val crop = computeCropRect(sensorWidth.toFloat(), sensorHeight.toFloat(), aspectRatio)
        val rotationCw = computeRotationCw(sensorOrientation, displayRotationDeg, isFrontCamera)
        val rotated = (rotationCw == 90 || rotationCw == 270)
        val rawW = if (rotated) crop.cropHeight else crop.cropWidth
        val rawH = if (rotated) crop.cropWidth else crop.cropHeight
        val evenW = (rawW.roundToInt() and 1.inv()).coerceAtLeast(2)
        val evenH = (rawH.roundToInt() and 1.inv()).coerceAtLeast(2)
        return Pair(evenW, evenH)
    }

    fun computeFrameLayout(
        viewportWidth: Float,
        viewportHeight: Float,
        sensorWidth: Float,
        sensorHeight: Float,
        sensorOrientation: Int,
        displayRotationDeg: Int,
        isFrontCamera: Boolean,
        aspectRatio: AspectRatioMode,
        verticalCenterBias: Float = 0.5f,
    ): ViewfinderFrameLayout {
        val safeViewW = max(viewportWidth, 1f)
        val safeViewH = max(viewportHeight, 1f)
        val crop = computeCropRect(sensorWidth, sensorHeight, aspectRatio)
        val rotationCw = computeRotationCw(sensorOrientation, displayRotationDeg, isFrontCamera)
        val rotated90or270 = (rotationCw == 90 || rotationCw == 270)
        val dispW = if (rotated90or270) crop.cropHeight else crop.cropWidth
        val dispH = if (rotated90or270) crop.cropWidth else crop.cropHeight

        val viewAspect = safeViewW / safeViewH
        val dispAspect = dispW / max(dispH, 1f)

        val widthFrac: Float
        val heightFrac: Float
        if (viewAspect > dispAspect) {
            heightFrac = 1f
            widthFrac = (dispAspect / viewAspect).coerceIn(0f, 1f)
        } else {
            widthFrac = 1f
            heightFrac = (viewAspect / dispAspect).coerceIn(0f, 1f)
        }

        val frameLeft = (0.5f - widthFrac * 0.5f).coerceIn(0f, 1f)
        val frameRight = (frameLeft + widthFrac).coerceIn(0f, 1f)
        val unclampedTop = verticalCenterBias - heightFrac * 0.5f
        val frameTop = unclampedTop.coerceIn(0f, max(0f, 1f - heightFrac))
        val frameBottom = (frameTop + heightFrac).coerceIn(0f, 1f)

        return ViewfinderFrameLayout(
            frameLeft = frameLeft,
            frameTop = frameTop,
            frameRight = frameRight,
            frameBottom = frameBottom,
            cropU0 = crop.cropU0,
            cropV0 = crop.cropV0,
            cropU1 = crop.cropU1,
            cropV1 = crop.cropV1,
            rotationCw = rotationCw,
            mirrorHorizontal = isFrontCamera,
        )
    }

    /**
     * Converts a top-down normalized viewport tap `(tapNormX, tapNormY)` into normalized sensor
     * coordinates `[0, 1] x [0, 1]` matching the active crop, orientation, and front mirror.
     * Returns `null` if the tap falls outside the active viewfinder frame rectangle.
     */
    fun screenTapToSensorNormalized(
        tapNormX: Float,
        tapNormY: Float,
        layout: ViewfinderFrameLayout,
    ): Pair<Float, Float>? {
        if (tapNormX < layout.frameLeft || tapNormX > layout.frameRight ||
            tapNormY < layout.frameTop || tapNormY > layout.frameBottom
        ) {
            return null
        }

        var fx = (tapNormX - layout.frameLeft) / max(layout.frameWidth, 1e-5f)
        val fy = (tapNormY - layout.frameTop) / max(layout.frameHeight, 1e-5f)
        if (layout.mirrorHorizontal) {
            fx = 1f - fx
        }

        val cropLocalU: Float
        val cropLocalV: Float
        when (layout.rotationCw) {
            90 -> {
                cropLocalU = fy
                cropLocalV = 1f - fx
            }
            180 -> {
                cropLocalU = 1f - fx
                cropLocalV = 1f - fy
            }
            270 -> {
                cropLocalU = 1f - fy
                cropLocalV = fx
            }
            else -> {
                cropLocalU = fx
                cropLocalV = fy
            }
        }

        val sensorU = layout.cropU0 + (layout.cropU1 - layout.cropU0) * cropLocalU
        val sensorV = layout.cropV0 + (layout.cropV1 - layout.cropV0) * cropLocalV
        return Pair(sensorU.coerceIn(0f, 1f), sensorV.coerceIn(0f, 1f))
    }
}
