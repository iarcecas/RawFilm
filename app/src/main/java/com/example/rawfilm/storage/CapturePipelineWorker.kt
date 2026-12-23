package com.example.rawfilm.storage

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.example.rawfilm.camera.AspectRatioMode
import com.example.rawfilm.camera.SaveFormat
import com.example.rawfilm.camera.StillCaptureData
import com.example.rawfilm.pipeline.OffscreenPhotoEditor
import com.example.rawfilm.pipeline.OffscreenRawProcessor
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.recipes.PipelineStageFlags
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.min

data class CaptureWorkerState(
    val isProcessing: Boolean = false,
    val pendingCount: Int = 0,
    val isLoadingGallery: Boolean = false,
    val isSavingEdit: Boolean = false,
    val burstCapturedCount: Int = 0,
    val burstTargetCount: Int = 0,
    val isMergingBurst: Boolean = false,
    val mergingFrameCount: Int = 0,
    val burstCaptureCompletedSeq: Long = 0L,
    val shots: List<CapturedShot> = emptyList(),
    val latestThumbnail: Bitmap? = null,
    val lastEventMessage: String? = null,
    val eventSequence: Long = 0L,
) {
    val isCapturingBurst: Boolean
        get() = burstTargetCount > 1

    val burstCaptureProgress: Float
        get() = if (burstTargetCount > 1) {
            (burstCapturedCount.toFloat() / burstTargetCount).coerceIn(0f, 1f)
        } else {
            0f
        }
}

class CapturePipelineWorker(
    private val context: Context,
    assets: AssetManager,
    private val cameraManager: CameraManager,
) {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "RawFilmCaptureWorker").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val offscreenProcessor = OffscreenRawProcessor(assets)
    private val offscreenPhotoEditor = OffscreenPhotoEditor(assets)

    private val _state = MutableStateFlow(CaptureWorkerState())
    val state: StateFlow<CaptureWorkerState> = _state.asStateFlow()

    fun refreshGallery() {
        _state.update { it.copy(isLoadingGallery = true) }
        executor.execute {
            val loaded = MediaStoreSaver.loadRawFilmGallery(context)
            val existingRevs = _state.value.shots.associate { it.id to it.editRevision }
            val merged = loaded.map { shot ->
                val rev = existingRevs[shot.id] ?: 0
                if (rev > 0) shot.copy(editRevision = rev) else shot
            }
            val thumb = merged.firstOrNull()?.let { first ->
                MediaStoreSaver.loadCenterSquareThumbnail(context, first.displayUri, 160)
            }
            _state.update {
                it.copy(
                    isLoadingGallery = false,
                    shots = merged,
                    latestThumbnail = thumb ?: it.latestThumbnail.takeIf { _ -> merged.isNotEmpty() },
                )
            }
        }
    }

    /**
     * Re-renders [sourceShot] from its ungraded RAW master (or paired DNG fallback) with
     * [editRecipe] and updates the paired JPEG in `DCIM/Camera` in place (or recreates it).
     */
    fun saveEditedShot(
        sourceShot: CapturedShot,
        editRecipe: FilmRecipe,
        stageFlags: PipelineStageFlags,
        noiseReductionLevel: Int,
        recipeStrength: Float = 1f,
        onComplete: (Boolean, CapturedShot?) -> Unit,
    ) {
        _state.update { it.copy(isSavingEdit = true) }
        executor.execute {
            var srcBitmap: Bitmap? = null
            var outBitmap: Bitmap? = null
            try {
                val rawPath = sourceShot.rawCompareFilePath
                if (rawPath != null && File(rawPath).exists()) {
                    srcBitmap = BitmapFactory.decodeFile(rawPath)
                }
                if (srcBitmap == null) {
                    srcBitmap = MediaStoreSaver.decodeOrientedBitmap(
                        resolver = context.contentResolver,
                        uri = sourceShot.dngUri ?: sourceShot.displayUri,
                        maxDim = 4096,
                    )
                }
                val source = srcBitmap ?: error("Could not decode RAW source image")

                outBitmap = offscreenPhotoEditor.processBitmap(
                    sourceBitmap = source,
                    recipe = editRecipe,
                    stageFlags = stageFlags,
                    noiseReductionLevel = noiseReductionLevel,
                    recipeStrength = recipeStrength,
                )

                val savedShot = MediaStoreSaver.updateOrCreatePairedJpeg(
                    context = context,
                    bitmap = outBitmap,
                    sourceShot = sourceShot,
                    appliedRecipe = editRecipe,
                    noiseReductionLevel = noiseReductionLevel,
                    recipeStrength = recipeStrength,
                )

                val newThumb = if (_state.value.shots.firstOrNull()?.id == savedShot.id) {
                    createCenterSquareThumbnail(outBitmap, 160)
                } else {
                    _state.value.latestThumbnail
                }

                _state.update { current ->
                    current.copy(
                        isSavingEdit = false,
                        shots = current.shots.map { if (it.id == sourceShot.id) savedShot else it },
                        latestThumbnail = newThumb,
                        lastEventMessage = "Updated photo",
                        eventSequence = current.eventSequence + 1L,
                    )
                }
                mainHandler.post { onComplete(true, savedShot) }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save edited shot ${sourceShot.id}", e)
                _state.update {
                    it.copy(
                        isSavingEdit = false,
                        lastEventMessage = "Edit save failed: ${e.message}",
                        eventSequence = it.eventSequence + 1L,
                    )
                }
                mainHandler.post { onComplete(false, null) }
            } finally {
                srcBitmap?.recycle()
                outBitmap?.recycle()
            }
        }
    }

    fun updateBurstProgress(captured: Int, total: Int) {
        if (total <= 1) return
        _state.update {
            it.copy(
                isProcessing = true,
                burstCapturedCount = captured.coerceIn(0, total),
                burstTargetCount = total,
            )
        }
    }

    fun clearBurstProgress(completedBurst: Boolean = false) {
        _state.update { current ->
            current.copy(
                burstCapturedCount = 0,
                burstTargetCount = 0,
                burstCaptureCompletedSeq = if (completedBurst) {
                    current.burstCaptureCompletedSeq + 1L
                } else {
                    current.burstCaptureCompletedSeq
                },
                isProcessing = current.pendingCount > 0,
            )
        }
    }

    fun enqueueCapture(
        captureData: StillCaptureData,
        displayRotationDeg: Int,
        aspectRatio: AspectRatioMode,
        saveFormat: SaveFormat,
        recipe: FilmRecipe,
        stageFlags: PipelineStageFlags,
        noiseReductionLevel: Int,
        recipeStrength: Float = 1f,
    ) {
        _state.update {
            it.copy(
                isProcessing = true,
                pendingCount = it.pendingCount + 1,
                burstCapturedCount = 0,
                burstTargetCount = 0,
                isMergingBurst = captureData.frameCount > 1,
                mergingFrameCount = if (captureData.frameCount > 1) captureData.frameCount else it.mergingFrameCount,
            )
        }

        executor.execute {
            val startMs = SystemClock.elapsedRealtime()
            val captureTimeMs = System.currentTimeMillis()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(captureTimeMs))
            val shotId = "RAWFILM_$stamp"
            val includeDng = saveFormat == SaveFormat.JPG_DNG
            val stackedFrames = captureData.frameCount

            var processedBitmap: Bitmap? = null
            var rawCompareBitmap: Bitmap? = null
            try {
                val renderResult = offscreenProcessor.processFullRes(
                    frames = captureData.frames,
                    displayRotationDeg = displayRotationDeg,
                    aspectRatio = aspectRatio,
                    recipe = recipe,
                    stageFlags = stageFlags,
                    noiseReductionLevel = noiseReductionLevel,
                    includeRawComparison = includeDng,
                    recipeStrength = recipeStrength,
                )
                processedBitmap = renderResult.processedBitmap
                rawCompareBitmap = renderResult.rawComparisonBitmap

                val (jpegUri, jpegName) = MediaStoreSaver.saveJpegWithExif(
                    context = context,
                    bitmap = processedBitmap,
                    shotId = shotId,
                    metadata = captureData.metadata,
                    recipe = recipe,
                    captureTimeMs = captureTimeMs,
                )

                val dngSaved = if (includeDng) {
                    MediaStoreSaver.saveDng(
                        context = context,
                        cameraManager = cameraManager,
                        captureData = captureData,
                        shotId = shotId,
                        displayRotationDeg = displayRotationDeg,
                        recipe = recipe,
                        captureTimeMs = captureTimeMs,
                    )
                } else {
                    null
                }

                val rawMasterPath = if (dngSaved != null && rawCompareBitmap != null) {
                    MediaStoreSaver.saveRawMaster(context, rawCompareBitmap, shotId)
                } else {
                    null
                }

                val thumb = if (dngSaved != null) {
                    createCenterSquareThumbnail(processedBitmap, 160)
                } else {
                    null
                }

                val shot = if (dngSaved != null) {
                    CapturedShot(
                        id = shotId,
                        jpegUri = jpegUri,
                        jpegDisplayName = jpegName,
                        dngUri = dngSaved.first,
                        dngDisplayName = dngSaved.second,
                        rawCompareFilePath = rawMasterPath,
                        width = processedBitmap.width,
                        height = processedBitmap.height,
                        captureTimeMs = captureTimeMs,
                        lensLabel = captureData.metadata.lensLabel,
                        iso = captureData.metadata.iso,
                        exposureTimeNs = captureData.metadata.exposureTimeNs,
                        focalLengthMm = captureData.metadata.focalLengthMm,
                        aperture = captureData.metadata.aperture,
                        estimatedCctKelvin = captureData.metadata.estimatedCctKelvin,
                        recipe = recipe,
                        aspectRatio = aspectRatio,
                        saveFormat = SaveFormat.JPG_DNG,
                        stackedFrames = stackedFrames,
                        noiseReductionLevel = noiseReductionLevel,
                        recipeStrength = recipeStrength.coerceIn(0f, 1f),
                    ).also { savedShot ->
                        MediaStoreSaver.saveShotSidecar(context, savedShot)
                    }
                } else {
                    null
                }

                val elapsedMs = SystemClock.elapsedRealtime() - startMs
                val stackSuffix = if (stackedFrames > 1) " · ${stackedFrames}× Stack" else ""
                val eventMsg = if (dngSaved != null) {
                    "Saved DNG + JPG$stackSuffix (${elapsedMs}ms)"
                } else if (includeDng) {
                    "Saved JPG → Camera (DNG failed)"
                } else {
                    "Saved JPG → Camera$stackSuffix (${elapsedMs}ms)"
                }
                Log.i(
                    TAG,
                    "Captured $shotId ${processedBitmap.width}x${processedBitmap.height} ${captureData.metadata.lensLabel} " +
                        "frames=$stackedFrames recipe='${recipe.name}' format=${saveFormat.label} " +
                        "dng=${dngSaved != null} in ${elapsedMs}ms",
                )

                _state.update { current ->
                    val nextPending = (current.pendingCount - 1).coerceAtLeast(0)
                    current.copy(
                        isProcessing = nextPending > 0,
                        pendingCount = nextPending,
                        isMergingBurst = if (nextPending == 0) false else current.isMergingBurst,
                        mergingFrameCount = if (nextPending == 0) 0 else current.mergingFrameCount,
                        shots = if (shot != null) listOf(shot) + current.shots else current.shots,
                        latestThumbnail = thumb ?: current.latestThumbnail,
                        lastEventMessage = eventMsg,
                        eventSequence = current.eventSequence + 1L,
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Full-res capture failed for $shotId", e)
                _state.update { current ->
                    val nextPending = (current.pendingCount - 1).coerceAtLeast(0)
                    current.copy(
                        isProcessing = nextPending > 0,
                        pendingCount = nextPending,
                        isMergingBurst = if (nextPending == 0) false else current.isMergingBurst,
                        mergingFrameCount = if (nextPending == 0) 0 else current.mergingFrameCount,
                        lastEventMessage = "Capture failed: ${e.message}",
                        eventSequence = current.eventSequence + 1L,
                    )
                }
            } finally {
                processedBitmap?.recycle()
                rawCompareBitmap?.recycle()
            }
        }
    }

    fun deleteShot(shot: CapturedShot) {
        executor.execute {
            val deleted = MediaStoreSaver.deleteShotFiles(context, shot)
            val remaining = _state.value.shots.filterNot { it.id == shot.id }
            val nextThumb = if (deleted) {
                remaining.firstOrNull()?.let { first ->
                    MediaStoreSaver.loadCenterSquareThumbnail(context, first.displayUri, 160)
                }
            } else {
                _state.value.latestThumbnail
            }
            _state.update { current ->
                current.copy(
                    shots = if (deleted) remaining else current.shots,
                    latestThumbnail = if (deleted) nextThumb else current.latestThumbnail,
                    lastEventMessage = if (deleted) "Photo deleted" else "Could not delete photo",
                    eventSequence = current.eventSequence + 1L,
                )
            }
        }
    }

    fun reportError(message: String) {
        _state.update {
            it.copy(
                burstCapturedCount = 0,
                burstTargetCount = 0,
                isMergingBurst = if (it.pendingCount > 0) it.isMergingBurst else false,
                mergingFrameCount = if (it.pendingCount > 0) it.mergingFrameCount else 0,
                isProcessing = it.pendingCount > 0,
                lastEventMessage = message,
                eventSequence = it.eventSequence + 1L,
            )
        }
    }

    fun release() {
        executor.execute {
            offscreenProcessor.release()
            offscreenPhotoEditor.release()
        }
        executor.shutdown()
    }

    private fun createCenterSquareThumbnail(source: Bitmap, sizePx: Int): Bitmap {
        val side = min(source.width, source.height)
        val x = (source.width - side) / 2
        val y = (source.height - side) / 2
        val square = Bitmap.createBitmap(source, x, y, side, side)
        val scaled = Bitmap.createScaledBitmap(square, sizePx, sizePx, true)
        if (square !== scaled && square !== source) {
            square.recycle()
        }
        return scaled
    }

    companion object {
        private const val TAG = "RawFilmCapture"
    }
}
