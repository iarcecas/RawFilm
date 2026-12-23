package com.example.rawfilm.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.rawfilm.recipes.FilmRecipe
import kotlin.math.abs

const val EDITOR_ORIGINAL_ID = "editor_original"

data class RecipeOrbPalette(
    val highlight: Color,
    val midtone: Color,
    val shadow: Color,
    val glow: Color,
)

/**
 * Computes a deterministic 4-color glowing orb palette that reflects the actual film recipe's
 * color profile, white balance temperature/shift, green tint, saturation, and tonal contrast.
 */
fun computeRecipeOrbPalette(recipe: FilmRecipe): RecipeOrbPalette {
    val isPureNeutral = recipe.id == EDITOR_ORIGINAL_ID ||
        (recipe.colorProfile.equals(FilmRecipe.COLOR_PROFILE_NEUTRAL, ignoreCase = true) &&
            recipe.wbTempShift == 0 &&
            recipe.wbTintShift == 0 &&
            abs(recipe.greenTint) < 0.01f &&
            abs(recipe.saturation) < 0.02f)

    if (isPureNeutral) {
        return RecipeOrbPalette(
            highlight = Color(0xFFF2F2F6),
            midtone = Color(0xFFA8ACB8),
            shadow = Color(0xFF555966),
            glow = Color(0xFFD8DCE6),
        )
    }

    val base = when (recipe.id) {
        "reggies_portra" -> RecipeOrbPalette(
            highlight = Color(0xFFFFEED2),
            midtone = Color(0xFFE7A96D),
            shadow = Color(0xFF7B4C35),
            glow = Color(0xFFF0B471),
        )
        "kodachrome_64" -> RecipeOrbPalette(
            highlight = Color(0xFFFFD885),
            midtone = Color(0xFFD64C3A),
            shadow = Color(0xFF541D20),
            glow = Color(0xFFEB6A45),
        )
        "classic_cuban_negative" -> RecipeOrbPalette(
            highlight = Color(0xFFFFBA66),
            midtone = Color(0xFFC45B2C),
            shadow = Color(0xFF1F4348),
            glow = Color(0xFFE07638),
        )
        "kodak_portra_400_v2" -> RecipeOrbPalette(
            highlight = Color(0xFFFFF3D4),
            midtone = Color(0xFF9EC39E),
            shadow = Color(0xFF5B7358),
            glow = Color(0xFFB5CFA3),
        )
        "pacific_blues" -> RecipeOrbPalette(
            highlight = Color(0xFFFADBB0),
            midtone = Color(0xFF2F8FA3),
            shadow = Color(0xFF0E3042),
            glow = Color(0xFF39A9BD),
        )
        "classic_chrome_warm" -> RecipeOrbPalette(
            highlight = Color(0xFFEEE0C8),
            midtone = Color(0xFFB0906B),
            shadow = Color(0xFF47505B),
            glow = Color(0xFFC9A67D),
        )
        else -> when (recipe.colorProfile.lowercase()) {
            FilmRecipe.COLOR_PROFILE_CLASSIC_NEGATIVE -> RecipeOrbPalette(
                highlight = Color(0xFFFFD2A3),
                midtone = Color(0xFF4B8C99),
                shadow = Color(0xFF1E2D36),
                glow = Color(0xFF5FA3A8),
            )
            FilmRecipe.COLOR_PROFILE_NEUTRAL -> RecipeOrbPalette(
                highlight = Color(0xFFE8E8EC),
                midtone = Color(0xFF9DA2AE),
                shadow = Color(0xFF494D57),
                glow = Color(0xFFC0C5D2),
            )
            else -> RecipeOrbPalette(
                highlight = Color(0xFFF2E2C9),
                midtone = Color(0xFFC9996B),
                shadow = Color(0xFF4E525C),
                glow = Color(0xFFD6A876),
            )
        }
    }

    // Modulate live from recipe slider values so the orb shifts in real time while tweaking.
    val warmFactor = (recipe.wbTempShift - recipe.wbTintShift) / 18f // ~[-1..+1]
    val kelvinBias = if (recipe.wbKelvin > 0) (5600f - recipe.wbKelvin) / 2000f else 0f
    val totalWarm = (warmFactor * 0.20f + kelvinBias * 0.14f).coerceIn(-0.28f, 0.28f)
    val greenBias = (recipe.greenTint * 0.55f).coerceIn(-0.22f, 0.22f)
    val satFactor = (1f + recipe.saturation * 0.55f).coerceIn(0.25f, 1.5f)
    val shadowDepth = (1f - recipe.shadowTone * 0.08f).coerceIn(0.65f, 1.30f)
    val highLift = (1f + recipe.highlightTone * 0.04f).coerceIn(0.84f, 1.18f)

    fun tintChannel(c: Color, lumaScale: Float): Color {
        val r = (c.red + totalWarm * 0.45f - greenBias * 0.20f) * lumaScale
        val g = (c.green + totalWarm * 0.10f + greenBias * 0.45f) * lumaScale
        val b = (c.blue - totalWarm * 0.45f - greenBias * 0.15f) * lumaScale
        val y = 0.2126f * r + 0.7152f * g + 0.0722f * b
        return Color(
            red = (y + (r - y) * satFactor).coerceIn(0f, 1f),
            green = (y + (g - y) * satFactor).coerceIn(0f, 1f),
            blue = (y + (b - y) * satFactor).coerceIn(0f, 1f),
            alpha = 1f,
        )
    }

    val hl = tintChannel(base.highlight, highLift)
    val mid = tintChannel(base.midtone, 1f)
    val sh = tintChannel(base.shadow, shadowDepth)
    val glow = tintChannel(base.glow, 1.05f)
    return RecipeOrbPalette(hl, mid, sh, glow)
}

@Composable
fun RecipeLogoOrb(
    recipe: FilmRecipe,
    size: Dp = 26.dp,
    glowAlpha: Float = 0.72f,
    modifier: Modifier = Modifier,
) {
    val palette = computeRecipeOrbPalette(recipe)
    val hl by animateColorAsState(palette.highlight, tween(320), label = "orbHighlight")
    val mid by animateColorAsState(palette.midtone, tween(320), label = "orbMidtone")
    val glow by animateColorAsState(palette.glow, tween(320), label = "orbGlow")

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val center = Offset(w * 0.5f, h * 0.5f)
        val fullRadius = minOf(w, h) * 0.5f

        // Outer radial bloom with smooth feathered falloff and no hard edge
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to glow.copy(alpha = glowAlpha),
                    0.38f to glow.copy(alpha = glowAlpha * 0.60f),
                    0.68f to glow.copy(alpha = glowAlpha * 0.20f),
                    1.0f to Color.Transparent,
                ),
                center = center,
                radius = fullRadius,
            ),
            radius = fullRadius,
            center = center,
        )

        // Pure feathered luminous core tinted by the recipe's highlight and midtone
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to hl,
                    0.30f to hl.copy(alpha = 0.95f),
                    0.48f to mid.copy(alpha = 0.72f),
                    0.66f to mid.copy(alpha = 0.0f),
                ),
                center = center,
                radius = fullRadius,
            ),
            radius = fullRadius,
            center = center,
        )
    }
}
