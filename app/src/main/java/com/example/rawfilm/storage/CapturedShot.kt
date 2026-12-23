package com.example.rawfilm.storage

import android.net.Uri
import com.example.rawfilm.camera.AspectRatioMode
import com.example.rawfilm.camera.SaveFormat
import com.example.rawfilm.recipes.FilmRecipe
import kotlinx.serialization.Serializable

data class CapturedShot(
    val id: String,
    val jpegUri: Uri?,
    val jpegDisplayName: String,
    val dngUri: Uri?,
    val dngDisplayName: String?,
    val rawCompareFilePath: String?,
    val width: Int,
    val height: Int,
    val captureTimeMs: Long,
    val lensLabel: String,
    val iso: Int,
    val exposureTimeNs: Long,
    val focalLengthMm: Float,
    val aperture: Float,
    val estimatedCctKelvin: Float,
    val recipe: FilmRecipe,
    val aspectRatio: AspectRatioMode,
    val saveFormat: SaveFormat,
    val stackedFrames: Int = 1,
    val noiseReductionLevel: Int = 0,
    val recipeStrength: Float = 1f,
    val editRevision: Int = 0,
) {
    val displayUri: Uri
        get() = jpegUri ?: dngUri ?: error("Shot has no media URI")
}

@Serializable
data class ShotSidecarMetadata(
    val shotId: String,
    val lensLabel: String,
    val iso: Int = 0,
    val exposureTimeNs: Long = 0L,
    val focalLengthMm: Float = 0f,
    val aperture: Float = 0f,
    val estimatedCctKelvin: Float = 5500f,
    val stackedFrames: Int = 1,
    val noiseReductionLevel: Int = 0,
    val recipeStrength: Float = 1f,
    val width: Int = 0,
    val height: Int = 0,
    val recipe: FilmRecipe,
    val jpegDisplayName: String? = null,
)
