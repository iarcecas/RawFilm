package com.example.rawfilm.recipes

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

@Serializable
data class FilmRecipe(
    val id: String,
    val name: String,
    val description: String = "",
    val colorProfile: String = COLOR_PROFILE_CLASSIC_CHROME,
    val wbKelvin: Int = 0, // 0 = Auto WB from scene metadata
    val exposureBiasEv: Float = 0f,
    val wbTempShift: Int = 0,
    val wbTintShift: Int = 0,
    val greenTint: Float = 0f, // -0.5..+0.5 subtle green/magenta axis
    val dynamicRange: Int = 100,
    val highlightTone: Float = 0f,
    val shadowTone: Float = 0f,
    val saturation: Float = 0f,
    val chromaRolloff: Float = 0f,
    val clarity: Float = 0f, // -5..+5 midtone micro-contrast / negative bloom
    val sharpness: Float = 0f, // -4..+4 unsharp mask edge crispness
    val grainStrength: Float = 0f,
    val grainSize: Float = 0.35f,
    val vignette: Float = 0f,
) {
    companion object {
        const val COLOR_PROFILE_CLASSIC_CHROME = "classic_chrome"
        const val COLOR_PROFILE_CLASSIC_NEGATIVE = "classic_negative"
        const val COLOR_PROFILE_NEUTRAL = "neutral"

        val FALLBACK_CLASSIC_CHROME_WARM = FilmRecipe(
            id = "classic_chrome_warm",
            name = "Classic Chrome Warm",
            description = "muted warm, soft",
            exposureBiasEv = -0.3f,
            wbTempShift = 2,
            wbTintShift = -4,
            dynamicRange = 200,
            highlightTone = -1.0f,
            shadowTone = 1.0f,
            saturation = -0.15f,
            chromaRolloff = 0.35f,
            grainStrength = 0f,
            grainSize = 0.35f,
            vignette = 0f,
        )
    }
}

fun FilmRecipe.colorProfileIndex(): Int = when (colorProfile.lowercase()) {
    FilmRecipe.COLOR_PROFILE_CLASSIC_NEGATIVE -> 1
    FilmRecipe.COLOR_PROFILE_NEUTRAL -> 2
    else -> 0
}

fun FilmRecipe.colorProfileLabel(): String = when (colorProfile.lowercase()) {
    FilmRecipe.COLOR_PROFILE_CLASSIC_NEGATIVE -> "Classic Neg"
    FilmRecipe.COLOR_PROFILE_NEUTRAL -> "Neutral"
    else -> "Classic Chrome"
}

data class PipelineStageFlags(
    val noiseReduction: Boolean = true,
    val wbColorShift: Boolean = true,
    val dynamicRange: Boolean = true,
    val toneCurve: Boolean = true,
    val chromaRolloff: Boolean = true,
    val claritySharpness: Boolean = true,
    val grainAndVignette: Boolean = true,
)

object FilmRecipeJson {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun decode(rawJson: String): FilmRecipe = json.decodeFromString(FilmRecipe.serializer(), rawJson)

    fun encode(recipe: FilmRecipe): String = json.encodeToString(FilmRecipe.serializer(), recipe)

    fun roundTo1(value: Float): Float = (value * 10f).roundToInt() / 10f

    fun roundTo2(value: Float): Float = (value * 100f).roundToInt() / 100f
}
