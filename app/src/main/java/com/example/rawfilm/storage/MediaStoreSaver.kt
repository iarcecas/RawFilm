package com.example.rawfilm.storage

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.hardware.camera2.CameraManager
import android.hardware.camera2.DngCreator
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import com.example.rawfilm.camera.AspectRatioMode
import com.example.rawfilm.camera.RawFrameMetadata
import com.example.rawfilm.camera.SaveFormat
import com.example.rawfilm.camera.StillCaptureData
import com.example.rawfilm.pipeline.ViewfinderGeometry
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.recipes.FilmRecipeJson
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

object MediaStoreSaver {

    private const val TAG = "RawFilmCapture"
    const val DNG_RELATIVE_PATH = "Pictures/RawFilm"
    const val JPEG_RELATIVE_PATH = "DCIM/Camera"
    const val ALBUM_RELATIVE_PATH = DNG_RELATIVE_PATH

    private const val RAW_MASTERS_DIR = "raw_masters"
    private const val SHOT_META_DIR = "shot_meta"
    private const val LEGACY_RAW_PREVIEWS_DIR = "raw_previews"

    private val sidecarJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    /**
     * Returns a tightly packed 16-bit Bayer [ByteBuffer] suitable for [DngCreator.writeByteBuffer].
     * Returns [src] directly without copying when `rowStrideBytes == width * 2`.
     */
    fun repackRawBufferIfNeeded(
        src: ByteBuffer,
        width: Int,
        height: Int,
        rowStrideBytes: Int,
    ): ByteBuffer {
        val packedRowBytes = width * 2
        val packedTotal = packedRowBytes * height
        if (rowStrideBytes == packedRowBytes && src.capacity() >= packedTotal) {
            return src.duplicate().apply {
                order(ByteOrder.nativeOrder())
                position(0)
                limit(packedTotal)
            }
        }

        val dst = ByteBuffer.allocateDirect(packedTotal).order(ByteOrder.nativeOrder())
        val srcDup = src.duplicate().apply { clear() }
        val rowTemp = ByteArray(packedRowBytes)
        for (row in 0 until height) {
            val rowOffset = row * rowStrideBytes
            if (rowOffset + packedRowBytes <= srcDup.limit()) {
                srcDup.position(rowOffset)
                srcDup.get(rowTemp, 0, packedRowBytes)
                dst.put(rowTemp)
            } else {
                val avail = (srcDup.limit() - rowOffset).coerceAtLeast(0)
                if (avail > 0) {
                    srcDup.position(rowOffset)
                    srcDup.get(rowTemp, 0, avail)
                }
                rowTemp.fill(0, avail, packedRowBytes)
                dst.put(rowTemp)
            }
        }
        dst.flip()
        return dst
    }

    fun exifOrientationForCapture(
        sensorOrientation: Int,
        displayRotationDeg: Int,
        isFrontCamera: Boolean,
    ): Int {
        val rotationCw = ViewfinderGeometry.computeRotationCw(
            sensorOrientation = sensorOrientation,
            displayRotationDeg = displayRotationDeg,
            isFrontCamera = isFrontCamera,
        )
        return if (!isFrontCamera) {
            when (rotationCw) {
                90 -> ExifInterface.ORIENTATION_ROTATE_90
                180 -> ExifInterface.ORIENTATION_ROTATE_180
                270 -> ExifInterface.ORIENTATION_ROTATE_270
                else -> ExifInterface.ORIENTATION_NORMAL
            }
        } else {
            when (rotationCw) {
                90 -> ExifInterface.ORIENTATION_TRANSPOSE
                180 -> ExifInterface.ORIENTATION_FLIP_VERTICAL
                270 -> ExifInterface.ORIENTATION_TRANSVERSE
                else -> ExifInterface.ORIENTATION_FLIP_HORIZONTAL
            }
        }
    }

    private fun writeJpegWithExifToTempFile(
        context: Context,
        bitmap: Bitmap,
        displayName: String,
        softwareTag: String,
        iso: Int,
        exposureTimeNs: Long,
        aperture: Float,
        focalLengthMm: Float,
        lensLabel: String,
        recipe: FilmRecipe,
        captureTimeMs: Long,
    ): File {
        val tempFile = File(context.cacheDir, "tmp_$displayName")
        tempFile.outputStream().use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)) {
                "JPEG compression failed"
            }
        }

        val dateStr = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(captureTimeMs))
        val exif = ExifInterface(tempFile.absolutePath)
        exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
        exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
        exif.setAttribute(ExifInterface.TAG_SOFTWARE, softwareTag)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, dateStr)
        exif.setAttribute(ExifInterface.TAG_DATETIME, dateStr)
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        if (iso > 0) {
            exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, iso.toString())
        }
        if (exposureTimeNs > 0L) {
            val sec = exposureTimeNs / 1_000_000_000.0
            exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, String.format(Locale.US, "%.8f", sec))
        }
        if (aperture > 0f) {
            exif.setAttribute(ExifInterface.TAG_F_NUMBER, String.format(Locale.US, "%.2f", aperture))
        }
        if (focalLengthMm > 0f) {
            val num = (focalLengthMm * 100f).toInt()
            exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "$num/100")
        }
        exif.setAttribute(
            ExifInterface.TAG_IMAGE_DESCRIPTION,
            "RawFilm · ${recipe.name} · $lensLabel",
        )
        exif.setAttribute(ExifInterface.TAG_USER_COMMENT, FilmRecipeJson.encode(recipe))
        exif.saveAttributes()
        return tempFile
    }

    private fun insertJpegFromTempFile(
        resolver: ContentResolver,
        tempFile: File,
        displayName: String,
        captureTimeMs: Long,
    ): Uri {
        val dateSeconds = captureTimeMs / 1000L
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, JPEG_RELATIVE_PATH)
            put(MediaStore.Images.Media.DATE_TAKEN, captureTimeMs)
            put(MediaStore.Images.Media.DATE_ADDED, dateSeconds)
            put(MediaStore.Images.Media.DATE_MODIFIED, dateSeconds)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore insert failed for $displayName")

        resolver.openOutputStream(uri)?.use { out ->
            tempFile.inputStream().use { input -> input.copyTo(out) }
        } ?: error("Failed to open output stream for $uri")

        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }

    fun saveJpegWithExif(
        context: Context,
        bitmap: Bitmap,
        shotId: String,
        metadata: RawFrameMetadata,
        recipe: FilmRecipe,
        captureTimeMs: Long,
    ): Pair<Uri, String> {
        val displayName = "$shotId.jpg"
        val tempFile = writeJpegWithExifToTempFile(
            context = context,
            bitmap = bitmap,
            displayName = displayName,
            softwareTag = "RawFilm (${recipe.name})",
            iso = metadata.iso,
            exposureTimeNs = metadata.exposureTimeNs,
            aperture = metadata.aperture,
            focalLengthMm = metadata.focalLengthMm,
            lensLabel = metadata.lensLabel,
            recipe = recipe,
            captureTimeMs = captureTimeMs,
        )
        try {
            val uri = insertJpegFromTempFile(
                resolver = context.contentResolver,
                tempFile = tempFile,
                displayName = displayName,
                captureTimeMs = captureTimeMs,
            )
            Log.i(TAG, "Saved JPEG $displayName ($JPEG_RELATIVE_PATH)")
            return Pair(uri, displayName)
        } finally {
            if (tempFile.exists()) {
                tempFile.delete()
            }
        }
    }

    /**
     * Updates the paired JPEG in place (or creates a new one in `DCIM/Camera` if missing)
     * and persists the new recipe/NR in the shot's sidecar JSON.
     */
    fun updateOrCreatePairedJpeg(
        context: Context,
        bitmap: Bitmap,
        sourceShot: CapturedShot,
        appliedRecipe: FilmRecipe,
        noiseReductionLevel: Int,
        recipeStrength: Float = 1f,
    ): CapturedShot {
        val nowMs = System.currentTimeMillis()
        val displayName = sourceShot.jpegDisplayName.ifBlank { "${sourceShot.id}.jpg" }
        val tempFile = writeJpegWithExifToTempFile(
            context = context,
            bitmap = bitmap,
            displayName = "update_$displayName",
            softwareTag = "RawFilm Editor (${appliedRecipe.name})",
            iso = sourceShot.iso,
            exposureTimeNs = sourceShot.exposureTimeNs,
            aperture = sourceShot.aperture,
            focalLengthMm = sourceShot.focalLengthMm,
            lensLabel = sourceShot.lensLabel,
            recipe = appliedRecipe,
            captureTimeMs = sourceShot.captureTimeMs,
        )
        try {
            val resolver = context.contentResolver
            var updatedUri: Uri? = null

            val existingUri = sourceShot.jpegUri
            if (existingUri != null) {
                try {
                    val stream = resolver.openOutputStream(existingUri, "wt")
                    if (stream != null) {
                        stream.use { out ->
                            tempFile.inputStream().use { input -> input.copyTo(out) }
                        }
                        val values = ContentValues().apply {
                            put(MediaStore.Images.Media.DATE_MODIFIED, nowMs / 1000L)
                            put(MediaStore.Images.Media.WIDTH, bitmap.width)
                            put(MediaStore.Images.Media.HEIGHT, bitmap.height)
                        }
                        try {
                            resolver.update(existingUri, values, null, null)
                        } catch (_: Exception) {
                        }
                        updatedUri = existingUri
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Existing paired JPEG unavailable for $existingUri, recreating in $JPEG_RELATIVE_PATH", e)
                }
            }

            val finalUri = updatedUri ?: insertJpegFromTempFile(
                resolver = resolver,
                tempFile = tempFile,
                displayName = displayName,
                captureTimeMs = sourceShot.captureTimeMs,
            )

            val updatedShot = sourceShot.copy(
                jpegUri = finalUri,
                jpegDisplayName = displayName,
                width = bitmap.width,
                height = bitmap.height,
                recipe = appliedRecipe,
                noiseReductionLevel = noiseReductionLevel,
                recipeStrength = recipeStrength.coerceIn(0f, 1f),
                editRevision = sourceShot.editRevision + 1,
            )
            saveShotSidecar(context, updatedShot)
            return updatedShot
        } finally {
            if (tempFile.exists()) {
                tempFile.delete()
            }
        }
    }

    fun saveDng(
        context: Context,
        cameraManager: CameraManager,
        captureData: StillCaptureData,
        shotId: String,
        displayRotationDeg: Int,
        recipe: FilmRecipe,
        captureTimeMs: Long,
    ): Pair<Uri, String>? {
        val captureResult = captureData.captureResult ?: run {
            Log.w(TAG, "Skipping DNG export: missing CaptureResult")
            return null
        }
        val displayName = "$shotId.dng"
        val resolver = context.contentResolver
        var pendingUri: Uri? = null
        return try {
            val chars = cameraManager.getCameraCharacteristics(captureData.characteristicsCameraId)
            val meta = captureData.metadata
            val packed = repackRawBufferIfNeeded(
                src = captureData.rawBytes,
                width = meta.sensorWidth,
                height = meta.sensorHeight,
                rowStrideBytes = meta.rowStrideBytes,
            )

            val dateSeconds = captureTimeMs / 1000L
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/x-adobe-dng")
                put(MediaStore.Images.Media.RELATIVE_PATH, DNG_RELATIVE_PATH)
                put(MediaStore.Images.Media.DATE_TAKEN, captureTimeMs)
                put(MediaStore.Images.Media.DATE_ADDED, dateSeconds)
                put(MediaStore.Images.Media.DATE_MODIFIED, dateSeconds)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore insert failed for $displayName")
            pendingUri = uri

            val orientation = exifOrientationForCapture(
                sensorOrientation = meta.sensorOrientation,
                displayRotationDeg = displayRotationDeg,
                isFrontCamera = meta.isFrontCamera,
            )
            DngCreator(chars, captureResult).use { creator ->
                creator.setOrientation(orientation)
                creator.setDescription("RawFilm (${recipe.name}) · ${meta.lensLabel}")
                resolver.openOutputStream(uri)?.use { out ->
                    creator.writeByteBuffer(out, Size(meta.sensorWidth, meta.sensorHeight), packed, 0L)
                } ?: error("Failed to open DNG output stream for $uri")
            }

            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            Log.i(TAG, "Saved DNG $displayName ($DNG_RELATIVE_PATH)")
            Pair(uri, displayName)
        } catch (e: Exception) {
            Log.e(TAG, "DNG export failed for $displayName", e)
            pendingUri?.let {
                try {
                    resolver.delete(it, null, null)
                } catch (_: Exception) {
                }
            }
            null
        }
    }

    fun saveRawMaster(
        context: Context,
        rawBitmap: Bitmap,
        shotId: String,
    ): String? = try {
        val dir = File(context.filesDir, RAW_MASTERS_DIR).apply { mkdirs() }
        val file = File(dir, "$shotId.jpg")
        file.outputStream().use { out ->
            check(rawBitmap.compress(Bitmap.CompressFormat.JPEG, 98, out)) {
                "Raw master compression failed"
            }
        }
        file.absolutePath
    } catch (e: Exception) {
        Log.w(TAG, "Failed to save raw master for $shotId", e)
        null
    }

    fun saveShotSidecar(
        context: Context,
        shot: CapturedShot,
    ) {
        try {
            val dir = File(context.filesDir, SHOT_META_DIR).apply { mkdirs() }
            val file = File(dir, "${shot.id}.json")
            val meta = ShotSidecarMetadata(
                shotId = shot.id,
                lensLabel = shot.lensLabel,
                iso = shot.iso,
                exposureTimeNs = shot.exposureTimeNs,
                focalLengthMm = shot.focalLengthMm,
                aperture = shot.aperture,
                estimatedCctKelvin = shot.estimatedCctKelvin,
                stackedFrames = shot.stackedFrames,
                noiseReductionLevel = shot.noiseReductionLevel,
                recipeStrength = shot.recipeStrength.coerceIn(0f, 1f),
                width = shot.width,
                height = shot.height,
                recipe = shot.recipe,
                jpegDisplayName = shot.jpegDisplayName,
            )
            file.writeText(sidecarJson.encodeToString(ShotSidecarMetadata.serializer(), meta))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save sidecar metadata for ${shot.id}", e)
        }
    }

    fun loadShotSidecar(
        context: Context,
        shotId: String,
    ): ShotSidecarMetadata? = try {
        val file = File(context.filesDir, "$SHOT_META_DIR/$shotId.json")
        if (!file.exists()) {
            null
        } else {
            sidecarJson.decodeFromString(ShotSidecarMetadata.serializer(), file.readText())
        }
    } catch (e: Exception) {
        Log.w(TAG, "Failed to load sidecar metadata for $shotId", e)
        null
    }

    /**
     * Loads ONLY DNG-backed shots stored inside `Pictures/RawFilm` (or legacy `DCIM/RawFilm`),
     * pairing each `.dng` with its matching `RAWFILM_*.jpg` from `DCIM/Camera` (or legacy RawFilm
     * folders). Standalone JPEGs without a `.dng` are excluded.
     */
    fun loadRawFilmGallery(context: Context): List<CapturedShot> {
        val resolver = context.contentResolver
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.MIME_TYPE,
        )

        data class MediaEntry(
            val id: Long,
            val uri: Uri,
            val displayName: String,
            val relativePath: String,
            val baseName: String,
            val captureTimeMs: Long,
            val width: Int,
            val height: Int,
            val isDng: Boolean,
        )

        fun queryEntries(selection: String, selectionArgs: Array<String>): List<MediaEntry> {
            val result = mutableListOf<MediaEntry>()
            val sortCandidates = listOf(
                "${MediaStore.Images.Media.DATE_TAKEN} DESC, ${MediaStore.Images.Media.DATE_MODIFIED} DESC, ${MediaStore.Images.Media._ID} DESC",
                "${MediaStore.Images.Media.DATE_MODIFIED} DESC, ${MediaStore.Images.Media._ID} DESC",
            )
            for (sortOrder in sortCandidates) {
                try {
                    resolver.query(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        projection,
                        selection,
                        selectionArgs,
                        sortOrder,
                    )?.use { cursor ->
                        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                        val pathCol = cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                        val takenCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                        val modCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
                        val wCol = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
                        val hCol = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
                        val mimeCol = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)

                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idCol)
                            val displayName = cursor.getString(nameCol) ?: continue
                            val relPath = if (pathCol >= 0) cursor.getString(pathCol).orEmpty() else ""
                            val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
                            val isDng = displayName.endsWith(".dng", ignoreCase = true) ||
                                mime.contains("dng", ignoreCase = true)
                            val dateTaken = if (takenCol >= 0 && !cursor.isNull(takenCol)) cursor.getLong(takenCol) else 0L
                            val dateModMs = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) * 1000L else 0L
                            val width = if (wCol >= 0 && !cursor.isNull(wCol)) cursor.getInt(wCol) else 0
                            val height = if (hCol >= 0 && !cursor.isNull(hCol)) cursor.getInt(hCol) else 0
                            val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                            val baseName = displayName.substringBeforeLast('.')
                            result.add(
                                MediaEntry(
                                    id = id,
                                    uri = uri,
                                    displayName = displayName,
                                    relativePath = relPath,
                                    baseName = baseName,
                                    captureTimeMs = if (dateTaken > 0L) dateTaken else dateModMs,
                                    width = width,
                                    height = height,
                                    isDng = isDng,
                                ),
                            )
                        }
                    }
                    break
                } catch (e: Exception) {
                    Log.w(TAG, "RawFilm gallery query failed with sort='$sortOrder'", e)
                }
            }
            return result
        }

        // Query 1: DNG negatives stored in RawFilm folders only.
        val dngEntries = queryEntries(
            selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? OR " +
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?",
            selectionArgs = arrayOf("Pictures/RawFilm%", "DCIM/RawFilm%"),
        ).filter { it.isDng }

        if (dngEntries.isEmpty()) {
            Log.i(TAG, "Loaded 0 DNG shots from RawFilm gallery")
            return emptyList()
        }

        // Query 2: Paired RAWFILM_* JPEGs across DCIM/Camera and legacy RawFilm folders.
        val jpegEntries = queryEntries(
            selection = "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ? AND (" +
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? OR " +
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? OR " +
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?)",
            selectionArgs = arrayOf("RAWFILM_%", "DCIM/Camera%", "Pictures/RawFilm%", "DCIM/RawFilm%"),
        ).filterNot { it.isDng }

        val jpegByBase = mutableMapOf<String, MediaEntry>()
        for (entry in jpegEntries) {
            val existing = jpegByBase[entry.baseName]
            val entryInCamera = entry.relativePath.startsWith(JPEG_RELATIVE_PATH, ignoreCase = true)
            val existingInCamera = existing?.relativePath?.startsWith(JPEG_RELATIVE_PATH, ignoreCase = true) == true
            if (existing == null ||
                (entryInCamera && !existingInCamera) ||
                (entryInCamera == existingInCamera && entry.captureTimeMs > existing.captureTimeMs)
            ) {
                jpegByBase[entry.baseName] = entry
            }
        }

        val rawMasterDir = File(context.filesDir, RAW_MASTERS_DIR)
        val legacyPreviewDir = File(context.cacheDir, LEGACY_RAW_PREVIEWS_DIR)
        val fallbackRecipe = FilmRecipe(
            id = "raw_negative",
            name = "RAW Negative",
            description = "unprocessed raw",
            colorProfile = FilmRecipe.COLOR_PROFILE_NEUTRAL,
        )

        val shots = dngEntries
            .sortedByDescending { it.captureTimeMs }
            .map { dng ->
                val pairedJpeg = jpegByBase[dng.baseName]
                val sidecar = loadShotSidecar(context, dng.baseName)

                var recipe = sidecar?.recipe ?: fallbackRecipe
                var iso = sidecar?.iso ?: 0
                var exposureTimeNs = sidecar?.exposureTimeNs ?: 0L
                var focalLengthMm = sidecar?.focalLengthMm ?: 0f
                var aperture = sidecar?.aperture ?: 0f
                var lensLabel = sidecar?.lensLabel?.ifBlank { "RawFilm" } ?: "RawFilm"
                val cct = sidecar?.estimatedCctKelvin ?: 5500f
                val stackedFrames = sidecar?.stackedFrames ?: 1
                val nrLevel = sidecar?.noiseReductionLevel ?: 0
                val recipeStrength = sidecar?.recipeStrength?.coerceIn(0f, 1f) ?: 1f
                var width = sidecar?.width?.takeIf { it > 0 } ?: pairedJpeg?.width?.takeIf { it > 0 } ?: dng.width
                var height = sidecar?.height?.takeIf { it > 0 } ?: pairedJpeg?.height?.takeIf { it > 0 } ?: dng.height

                if (sidecar == null) {
                    val exifUri = pairedJpeg?.uri ?: dng.uri
                    try {
                        resolver.openInputStream(exifUri)?.use { stream ->
                            val exif = ExifInterface(stream)
                            val comment = exif.getAttribute(ExifInterface.TAG_USER_COMMENT)
                            if (!comment.isNullOrBlank()) {
                                try {
                                    recipe = FilmRecipeJson.decode(comment)
                                } catch (_: Exception) {
                                }
                            }
                            iso = exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, iso)
                            exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.toDoubleOrNull()?.let { sec ->
                                if (sec > 0.0) exposureTimeNs = (sec * 1_000_000_000.0).toLong()
                            }
                            exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.toFloatOrNull()?.let { f ->
                                if (f > 0f) aperture = f
                            }
                            exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { raw ->
                                focalLengthMm = parseRationalOrFloat(raw)
                            }
                            exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)?.let { desc ->
                                val parts = desc.split("·").map { it.trim() }.filter { it.isNotEmpty() }
                                if (parts.isNotEmpty()) lensLabel = parts.last()
                            }
                            if (width <= 0) width = exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, 0)
                            if (height <= 0) height = exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, 0)
                        }
                    } catch (_: Exception) {
                    }
                }

                val rawMasterFile = File(rawMasterDir, "${dng.baseName}.jpg")
                val legacyPreviewFile = File(legacyPreviewDir, "${dng.baseName}.jpg")
                val rawComparePath = when {
                    rawMasterFile.exists() -> rawMasterFile.absolutePath
                    legacyPreviewFile.exists() -> legacyPreviewFile.absolutePath
                    else -> null
                }

                CapturedShot(
                    id = dng.baseName,
                    jpegUri = pairedJpeg?.uri,
                    jpegDisplayName = pairedJpeg?.displayName ?: sidecar?.jpegDisplayName ?: "${dng.baseName}.jpg",
                    dngUri = dng.uri,
                    dngDisplayName = dng.displayName,
                    rawCompareFilePath = rawComparePath,
                    width = width,
                    height = height,
                    captureTimeMs = dng.captureTimeMs,
                    lensLabel = lensLabel,
                    iso = iso,
                    exposureTimeNs = exposureTimeNs,
                    focalLengthMm = focalLengthMm,
                    aperture = aperture,
                    estimatedCctKelvin = cct,
                    recipe = recipe,
                    aspectRatio = inferAspectRatio(width, height),
                    saveFormat = SaveFormat.JPG_DNG,
                    stackedFrames = stackedFrames,
                    noiseReductionLevel = nrLevel,
                    recipeStrength = recipeStrength,
                )
            }

        Log.i(TAG, "Loaded ${shots.size} DNG shots from RawFilm gallery")
        return shots
    }

    private fun parseRationalOrFloat(raw: String): Float = try {
        if (raw.contains('/')) {
            val parts = raw.split('/')
            val num = parts[0].trim().toFloat()
            val den = parts[1].trim().toFloat()
            if (den != 0f) num / den else 0f
        } else {
            raw.trim().toFloat()
        }
    } catch (_: Exception) {
        0f
    }

    private fun inferAspectRatio(width: Int, height: Int): AspectRatioMode {
        if (width <= 0 || height <= 0) return AspectRatioMode.RATIO_4_3
        val longOverShort = max(width, height).toFloat() / min(width, height).toFloat()
        return when {
            longOverShort > 1.65f -> AspectRatioMode.RATIO_16_9
            longOverShort > 1.41f -> AspectRatioMode.RATIO_3_2
            else -> AspectRatioMode.RATIO_4_3
        }
    }

    fun decodeOrientedBitmap(
        resolver: ContentResolver,
        uri: Uri,
        maxDim: Int,
    ): Bitmap? = try {
        val orientation = try {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
        var sample = 1
        if (boundsOpts.outWidth > 0 && boundsOpts.outHeight > 0) {
            while (boundsOpts.outWidth / sample > maxDim || boundsOpts.outHeight / sample > maxDim) {
                sample *= 2
            }
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
            ?: return decodeWithImageDecoder(resolver, uri, maxDim)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return raw
        }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        rotated
    } catch (_: Exception) {
        decodeWithImageDecoder(resolver, uri, maxDim)
    }

    private fun decodeWithImageDecoder(
        resolver: ContentResolver,
        uri: Uri,
        maxDim: Int,
    ): Bitmap? = try {
        val source = ImageDecoder.createSource(resolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
            val w = info.size.width
            val h = info.size.height
            var sample = 1
            while (w / sample > maxDim || h / sample > maxDim) {
                sample *= 2
            }
            if (sample > 1) {
                decoder.setTargetSampleSize(sample)
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "ImageDecoder fallback failed for $uri", e)
        null
    }

    fun deleteShotFiles(
        context: Context,
        shot: CapturedShot,
    ): Boolean {
        val resolver = context.contentResolver
        var ok = true
        shot.dngUri?.let { dngUri ->
            try {
                resolver.delete(dngUri, null, null)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to delete DNG $dngUri", e)
                ok = false
            }
        }
        shot.jpegUri?.let { jpegUri ->
            try {
                resolver.delete(jpegUri, null, null)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to delete paired JPEG $jpegUri", e)
                if (shot.dngUri == null) ok = false
            }
        }
        shot.rawCompareFilePath?.let { path ->
            try {
                val file = File(path)
                if (file.exists()) file.delete()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to delete raw master $path", e)
            }
        }
        try {
            val masterFile = File(context.filesDir, "$RAW_MASTERS_DIR/${shot.id}.jpg")
            if (masterFile.exists()) masterFile.delete()
        } catch (_: Exception) {
        }
        try {
            val metaFile = File(context.filesDir, "$SHOT_META_DIR/${shot.id}.json")
            if (metaFile.exists()) metaFile.delete()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to delete sidecar meta for ${shot.id}", e)
        }
        return ok
    }

    fun loadCenterSquareThumbnail(
        context: Context,
        uri: Uri,
        sizePx: Int = 160,
    ): Bitmap? = try {
        val decoded = decodeOrientedBitmap(context.contentResolver, uri, maxDim = sizePx * 2) ?: return null
        val side = minOf(decoded.width, decoded.height)
        val x = (decoded.width - side) / 2
        val y = (decoded.height - side) / 2
        val square = Bitmap.createBitmap(decoded, x, y, side, side)
        val scaled = Bitmap.createScaledBitmap(square, sizePx, sizePx, true)
        if (square !== decoded && square !== scaled) square.recycle()
        if (decoded !== scaled) decoded.recycle()
        scaled
    } catch (_: Exception) {
        null
    }
}
