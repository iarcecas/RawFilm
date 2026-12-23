package com.example.rawfilm.camera

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.util.Range
import android.util.Size

data class RawLensInfo(
    val id: String,
    val openCameraId: String,
    val physicalCameraId: String?,
    val displayLabel: String,
    val lensFacing: Int,
    val focalLengthMm: Float,
    val equiv35mmFocalLength: Float,
    val rawSize: Size,
    val activeArraySize: Rect,
    val colorFilterArrangement: Int,
    val bayerPatternName: String,
    val sensorOrientation: Int,
    val staticBlackLevel: FloatArray,
    val staticWhiteLevel: Int,
    val forwardMatrix1: FloatArray?,
    val forwardMatrix2: FloatArray?,
    val colorTransform1: FloatArray?,
    val colorTransform2: FloatArray?,
    val referenceIlluminant1: Int,
    val referenceIlluminant2: Int,
    val isoRange: Range<Int>?,
    val exposureTimeRangeNs: Range<Long>?,
    val aeCompensationRange: Range<Int>,
    val aeCompensationStep: Float,
    val aeLockAvailable: Boolean,
    val maxAfRegions: Int,
    val maxAeRegions: Int,
    val minFocusDistance: Float,
    val hyperfocalDistance: Float,
    val aperture: Float,
    val isLogicalMultiCamera: Boolean,
    val supportsManualSensor: Boolean,
) {
    val isFrontCamera: Boolean
        get() = lensFacing == CameraCharacteristics.LENS_FACING_FRONT

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RawLensInfo) return false
        return id == other.id &&
            openCameraId == other.openCameraId &&
            physicalCameraId == other.physicalCameraId &&
            displayLabel == other.displayLabel &&
            lensFacing == other.lensFacing &&
            focalLengthMm == other.focalLengthMm &&
            equiv35mmFocalLength == other.equiv35mmFocalLength &&
            rawSize == other.rawSize &&
            activeArraySize == other.activeArraySize &&
            colorFilterArrangement == other.colorFilterArrangement &&
            bayerPatternName == other.bayerPatternName &&
            sensorOrientation == other.sensorOrientation &&
            staticBlackLevel.contentEquals(other.staticBlackLevel) &&
            staticWhiteLevel == other.staticWhiteLevel &&
            forwardMatrix1.contentEqualsNullable(other.forwardMatrix1) &&
            forwardMatrix2.contentEqualsNullable(other.forwardMatrix2) &&
            colorTransform1.contentEqualsNullable(other.colorTransform1) &&
            colorTransform2.contentEqualsNullable(other.colorTransform2) &&
            referenceIlluminant1 == other.referenceIlluminant1 &&
            referenceIlluminant2 == other.referenceIlluminant2 &&
            isoRange == other.isoRange &&
            exposureTimeRangeNs == other.exposureTimeRangeNs &&
            aeCompensationRange == other.aeCompensationRange &&
            aeCompensationStep == other.aeCompensationStep &&
            aeLockAvailable == other.aeLockAvailable &&
            maxAfRegions == other.maxAfRegions &&
            maxAeRegions == other.maxAeRegions &&
            minFocusDistance == other.minFocusDistance &&
            hyperfocalDistance == other.hyperfocalDistance &&
            aperture == other.aperture &&
            isLogicalMultiCamera == other.isLogicalMultiCamera &&
            supportsManualSensor == other.supportsManualSensor
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + openCameraId.hashCode()
        result = 31 * result + (physicalCameraId?.hashCode() ?: 0)
        result = 31 * result + displayLabel.hashCode()
        result = 31 * result + lensFacing
        result = 31 * result + focalLengthMm.hashCode()
        result = 31 * result + equiv35mmFocalLength.hashCode()
        result = 31 * result + rawSize.hashCode()
        result = 31 * result + activeArraySize.hashCode()
        result = 31 * result + colorFilterArrangement
        result = 31 * result + bayerPatternName.hashCode()
        result = 31 * result + sensorOrientation
        result = 31 * result + staticBlackLevel.contentHashCode()
        result = 31 * result + staticWhiteLevel
        result = 31 * result + (forwardMatrix1?.contentHashCode() ?: 0)
        result = 31 * result + (forwardMatrix2?.contentHashCode() ?: 0)
        result = 31 * result + (colorTransform1?.contentHashCode() ?: 0)
        result = 31 * result + (colorTransform2?.contentHashCode() ?: 0)
        result = 31 * result + referenceIlluminant1
        result = 31 * result + referenceIlluminant2
        result = 31 * result + (isoRange?.hashCode() ?: 0)
        result = 31 * result + (exposureTimeRangeNs?.hashCode() ?: 0)
        result = 31 * result + aeCompensationRange.hashCode()
        result = 31 * result + aeCompensationStep.hashCode()
        result = 31 * result + aeLockAvailable.hashCode()
        result = 31 * result + maxAfRegions
        result = 31 * result + maxAeRegions
        result = 31 * result + minFocusDistance.hashCode()
        result = 31 * result + hyperfocalDistance.hashCode()
        result = 31 * result + aperture.hashCode()
        result = 31 * result + isLogicalMultiCamera.hashCode()
        result = 31 * result + supportsManualSensor.hashCode()
        return result
    }

    private fun FloatArray?.contentEqualsNullable(other: FloatArray?): Boolean =
        when {
            this === other -> true
            this == null || other == null -> false
            else -> contentEquals(other)
        }
}
