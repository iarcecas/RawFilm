package com.example.rawfilm.camera

import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.util.Log
import android.util.Size
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

object RawCameraProbe {

    private const val TAG = "RawFilmProbe"
    private const val FULL_FRAME_DIAGONAL_MM = 43.266615f

    private data class Candidate(
        val id: String,
        val openCameraId: String,
        val physicalCameraId: String?,
        val logicalParentId: String?,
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
        val isoRange: android.util.Range<Int>?,
        val exposureTimeRangeNs: android.util.Range<Long>?,
        val aeCompensationRange: android.util.Range<Int>,
        val aeCompensationStep: Float,
        val aeLockAvailable: Boolean,
        val maxAfRegions: Int,
        val maxAeRegions: Int,
        val minFocusDistance: Float,
        val hyperfocalDistance: Float,
        val aperture: Float,
        val isLogicalMultiCamera: Boolean,
        val supportsManualSensor: Boolean,
    )

    fun scan(cameraManager: CameraManager): List<RawLensInfo> {
        val publicIds = try {
            cameraManager.cameraIdList.toList()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query cameraIdList", e)
            return emptyList()
        }

        Log.i(TAG, "=== RawFilm Camera2 RAW Probe Start (publicIds=$publicIds) ===")

        val publicIdSet = publicIds.toSet()
        val seenPhysicalIds = mutableSetOf<String>()
        val candidates = mutableListOf<Candidate>()

        for (cameraId in publicIds) {
            val chars = try {
                cameraManager.getCameraCharacteristics(cameraId)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read characteristics for cameraId=$cameraId", e)
                continue
            }

            val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
            val isLogical = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
            val candidate = inspectCamera(
                id = cameraId,
                openCameraId = cameraId,
                physicalCameraId = null,
                logicalParentId = null,
                chars = chars,
                isLogical = isLogical,
            )
            if (candidate != null) {
                candidates.add(candidate)
            }

            if (isLogical) {
                val physicalIds = chars.physicalCameraIds
                Log.i(TAG, "Camera $cameraId is LOGICAL_MULTI_CAMERA with physicalIds=$physicalIds")
                for (physId in physicalIds) {
                    if (physId in publicIdSet) {
                        Log.i(TAG, "  Physical $physId (parent=$cameraId) is already exposed as public cameraId=$physId")
                        continue
                    }
                    if (!seenPhysicalIds.add(physId)) {
                        continue
                    }
                    val physChars = try {
                        cameraManager.getCameraCharacteristics(physId)
                    } catch (e: Exception) {
                        Log.w(TAG, "  Failed to read characteristics for physical $physId (parent=$cameraId)", e)
                        continue
                    }
                    val physCandidate = inspectCamera(
                        id = "$cameraId:$physId",
                        openCameraId = cameraId,
                        physicalCameraId = physId,
                        logicalParentId = cameraId,
                        chars = physChars,
                        isLogical = false,
                    )
                    if (physCandidate != null) {
                        candidates.add(physCandidate)
                    }
                }
            }
        }

        val selected = selectDeduplicatedLenses(candidates, publicIdSet)
        Log.i(TAG, "=== Selected ${selected.size} RAW-capable lenses ===")
        selected.forEachIndexed { idx, lens ->
            Log.i(
                TAG,
                "[$idx] label=${lens.displayLabel} id=${lens.id} open=${lens.openCameraId} phys=${lens.physicalCameraId ?: "direct"} " +
                    "facing=${facingName(lens.lensFacing)} bayer=${lens.bayerPatternName} " +
                    "size=${lens.rawSize.width}x${lens.rawSize.height} orient=${lens.sensorOrientation} " +
                    "fl=${"%.2f".format(Locale.US, lens.focalLengthMm)}mm " +
                    "eq35=${"%.1f".format(Locale.US, lens.equiv35mmFocalLength)}mm"
            )
        }
        Log.i(TAG, "=== RawFilm Camera2 RAW Probe End ===")
        return selected
    }

    private fun inspectCamera(
        id: String,
        openCameraId: String,
        physicalCameraId: String?,
        logicalParentId: String?,
        chars: CameraCharacteristics,
        isLogical: Boolean,
    ): Candidate? {
        val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val hasRaw = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val hasManualSensor = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK
        val configMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val rawSizes = configMap?.getOutputSizes(ImageFormat.RAW_SENSOR)
        val maxRawSize = rawSizes?.maxByOrNull { it.width.toLong() * it.height.toLong() }

        val cfa = chars.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)
            ?: CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB
        val orientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val focalLength = focalLengths?.firstOrNull() ?: 0f
        val physSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val diagMm = if (physSize != null) hypot(physSize.width, physSize.height) else 0f
        val equiv35 = if (diagMm > 0.1f && focalLength > 0f) {
            focalLength * FULL_FRAME_DIAGONAL_MM / diagMm
        } else {
            0f
        }

        val blPattern = chars.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN)
        val staticBlack = if (blPattern != null) {
            val out = IntArray(4)
            blPattern.copyTo(out, 0)
            FloatArray(4) { i -> out[i].toFloat() }
        } else {
            floatArrayOf(0f, 0f, 0f, 0f)
        }
        val staticWhite = chars.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL) ?: 1023
        val ref1 = chars.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1) ?: -1
        val ref2 = chars.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT2)?.toInt() ?: -1
        val fm1 = chars.get(CameraCharacteristics.SENSOR_FORWARD_MATRIX1)?.let(ColorScience::colorSpaceTransformToRowMajor)
        val fm2 = chars.get(CameraCharacteristics.SENSOR_FORWARD_MATRIX2)?.let(ColorScience::colorSpaceTransformToRowMajor)
        val ct1 = chars.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1)?.let(ColorScience::colorSpaceTransformToRowMajor)
        val ct2 = chars.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM2)?.let(ColorScience::colorSpaceTransformToRowMajor)
        val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val activeArraySize = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            ?: Rect(0, 0, maxRawSize?.width ?: 0, maxRawSize?.height ?: 0)
        val aeCompRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            ?: android.util.Range(0, 0)
        val aeCompStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat()
            ?.takeIf { it > 0f && it.isFinite() } ?: 0.1f
        val aeLockAvailable = chars.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) ?: false
        val maxAfRegions = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
        val maxAeRegions = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
        val minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val hyperfocal = chars.get(CameraCharacteristics.LENS_INFO_HYPERFOCAL_DISTANCE) ?: 0f
        val aperture = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 0f

        Log.i(
            TAG,
            "Cam id=$id parent=${logicalParentId ?: "-"} facing=${facingName(facing)} " +
                "logical=$isLogical RAW=$hasRaw MANUAL=$hasManualSensor " +
                "maxRaw=${maxRawSize?.let { "${it.width}x${it.height}" } ?: "none"} " +
                "bayer=${bayerName(cfa)} orient=$orientation " +
                "fl=${"%.2f".format(Locale.US, focalLength)}mm eq35=${"%.1f".format(Locale.US, equiv35)}mm " +
                "f/${"%.2f".format(Locale.US, aperture)} " +
                "BL=[${staticBlack.joinToString(",") { it.toInt().toString() }}] WL=$staticWhite " +
                "illum=($ref1/$ref2) FM1=${fm1 != null} FM2=${fm2 != null} CT1=${ct1 != null} CT2=${ct2 != null} " +
                "ISO=$isoRange EXP_NS=$expRange EV=$aeCompRange@${"%.2f".format(Locale.US, aeCompStep)} " +
                "AFreg=$maxAfRegions AEreg=$maxAeRegions AELock=$aeLockAvailable minFD=$minFocus"
        )

        if (!hasRaw || maxRawSize == null) {
            return null
        }

        return Candidate(
            id = id,
            openCameraId = openCameraId,
            physicalCameraId = physicalCameraId,
            logicalParentId = logicalParentId,
            lensFacing = facing,
            focalLengthMm = focalLength,
            equiv35mmFocalLength = equiv35,
            rawSize = maxRawSize,
            activeArraySize = activeArraySize,
            colorFilterArrangement = cfa,
            bayerPatternName = bayerName(cfa),
            sensorOrientation = orientation,
            staticBlackLevel = staticBlack,
            staticWhiteLevel = staticWhite,
            forwardMatrix1 = fm1,
            forwardMatrix2 = fm2,
            colorTransform1 = ct1,
            colorTransform2 = ct2,
            referenceIlluminant1 = ref1,
            referenceIlluminant2 = ref2,
            isoRange = isoRange,
            exposureTimeRangeNs = expRange,
            aeCompensationRange = aeCompRange,
            aeCompensationStep = aeCompStep,
            aeLockAvailable = aeLockAvailable,
            maxAfRegions = maxAfRegions,
            maxAeRegions = maxAeRegions,
            minFocusDistance = minFocus,
            hyperfocalDistance = hyperfocal,
            aperture = aperture,
            isLogicalMultiCamera = isLogical,
            supportsManualSensor = hasManualSensor,
        )
    }

    private fun selectDeduplicatedLenses(
        candidates: List<Candidate>,
        publicIdSet: Set<String>,
    ): List<RawLensInfo> {
        val directBack = candidates.filter {
            it.lensFacing == CameraCharacteristics.LENS_FACING_BACK && it.physicalCameraId == null
        }
        val physicalBack = candidates.filter {
            it.lensFacing == CameraCharacteristics.LENS_FACING_BACK && it.physicalCameraId != null
        }

        val keptBack = mutableListOf<Candidate>()
        keptBack.addAll(directBack)

        for (phys in physicalBack) {
            val isDuplicateOfDirect = directBack.any { direct ->
                direct.rawSize == phys.rawSize &&
                    abs(direct.focalLengthMm - phys.focalLengthMm) < 0.1f
            }
            if (!isDuplicateOfDirect && phys.physicalCameraId !in publicIdSet) {
                keptBack.add(phys)
            } else {
                Log.i(TAG, "Skipping duplicate physical lens ${phys.id} (covered by public camera)")
            }
        }

        // Deduplicate back candidates that share virtually identical focal length, preferring direct public IDs.
        val uniqueBack = keptBack
            .sortedWith(compareBy<Candidate> { it.equiv35mmFocalLength }.thenBy { if (it.physicalCameraId == null) 0 else 1 })
            .fold(mutableListOf<Candidate>()) { acc, cand ->
                val existingIdx = acc.indexOfFirst { abs(it.equiv35mmFocalLength - cand.equiv35mmFocalLength) < 1.5f }
                if (existingIdx < 0) {
                    acc.add(cand)
                } else {
                    val existing = acc[existingIdx]
                    if (existing.physicalCameraId != null && cand.physicalCameraId == null) {
                        acc[existingIdx] = cand
                    }
                }
                acc
            }

        val frontBest = candidates
            .filter { it.lensFacing == CameraCharacteristics.LENS_FACING_FRONT }
            .maxByOrNull { it.rawSize.width.toLong() * it.rawSize.height.toLong() }

        // Choose reference 1x back lens (logical back camera "0", or closest to ~24mm equiv).
        val ref1x = uniqueBack.firstOrNull { it.openCameraId == "0" && it.physicalCameraId == null }
            ?: uniqueBack.minByOrNull { abs(it.equiv35mmFocalLength - 24f) }
            ?: uniqueBack.firstOrNull()
        val refEquiv = ref1x?.equiv35mmFocalLength?.takeIf { it > 1f } ?: 24f

        val result = mutableListOf<RawLensInfo>()
        for (cand in uniqueBack) {
            val zoom = if (cand.equiv35mmFocalLength > 1f) cand.equiv35mmFocalLength / refEquiv else 1f
            result.add(cand.toLensInfo(formatZoomLabel(zoom)))
        }
        if (frontBest != null) {
            result.add(frontBest.toLensInfo("Front"))
        }
        return result
    }

    private fun Candidate.toLensInfo(label: String): RawLensInfo = RawLensInfo(
        id = id,
        openCameraId = openCameraId,
        physicalCameraId = physicalCameraId,
        displayLabel = label,
        lensFacing = lensFacing,
        focalLengthMm = focalLengthMm,
        equiv35mmFocalLength = equiv35mmFocalLength,
        rawSize = rawSize,
        activeArraySize = activeArraySize,
        colorFilterArrangement = colorFilterArrangement,
        bayerPatternName = bayerPatternName,
        sensorOrientation = sensorOrientation,
        staticBlackLevel = staticBlackLevel,
        staticWhiteLevel = staticWhiteLevel,
        forwardMatrix1 = forwardMatrix1,
        forwardMatrix2 = forwardMatrix2,
        colorTransform1 = colorTransform1,
        colorTransform2 = colorTransform2,
        referenceIlluminant1 = referenceIlluminant1,
        referenceIlluminant2 = referenceIlluminant2,
        isoRange = isoRange,
        exposureTimeRangeNs = exposureTimeRangeNs,
        aeCompensationRange = aeCompensationRange,
        aeCompensationStep = aeCompensationStep,
        aeLockAvailable = aeLockAvailable,
        maxAfRegions = maxAfRegions,
        maxAeRegions = maxAeRegions,
        minFocusDistance = minFocusDistance,
        hyperfocalDistance = hyperfocalDistance,
        aperture = aperture,
        isLogicalMultiCamera = isLogicalMultiCamera,
        supportsManualSensor = supportsManualSensor,
    )

    private fun formatZoomLabel(zoom: Float): String = when {
        zoom in 0.9f..1.15f -> "1x"
        zoom < 0.9f -> String.format(Locale.US, "%.1fx", zoom)
        abs(zoom - 3f) < 0.32f -> "3x"
        abs(zoom - zoom.roundToInt()) < 0.25f -> "${zoom.roundToInt()}x"
        else -> String.format(Locale.US, "%.1fx", zoom)
    }

    fun bayerName(cfa: Int): String = when (cfa) {
        CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB -> "RGGB"
        CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG -> "GRBG"
        CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG -> "GBRG"
        CameraMetadata.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR -> "BGGR"
        else -> "UNKNOWN($cfa)"
    }

    private fun facingName(facing: Int): String = when (facing) {
        CameraCharacteristics.LENS_FACING_BACK -> "BACK"
        CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
        CameraCharacteristics.LENS_FACING_EXTERNAL -> "EXTERNAL"
        else -> "UNKNOWN($facing)"
    }
}
