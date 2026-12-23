package com.example.rawfilm.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.recipes.FilmRecipeJson
import com.example.rawfilm.recipes.PipelineStageFlags
import com.example.rawfilm.ui.theme.RawFilmColors
import com.example.rawfilm.ui.theme.RawFilmMonoStyle
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun RecipeTweakSheet(
    recipe: FilmRecipe,
    hasUnsavedChanges: Boolean,
    hasSavedOverride: Boolean,
    canReset: Boolean,
    stageFlags: PipelineStageFlags,
    noiseReductionLevel: Int,
    isBypassingRaw: Boolean,
    onBypassChanged: (Boolean) -> Unit,
    onNoiseReductionChanged: (Int) -> Unit,
    onUpdateRecipe: ((FilmRecipe) -> FilmRecipe) -> Unit,
    onToggleStage: ((PipelineStageFlags) -> PipelineStageFlags) -> Unit,
    onSave: () -> Unit,
    onReset: () -> Unit,
    onCopyJson: () -> Unit,
    onShareJson: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp)
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(Color(0xD4101014))
            .border(
                width = 0.75.dp,
                color = RawFilmColors.BorderSubtle,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .navigationBarsPadding()
            .padding(top = 8.dp, bottom = 10.dp),
    ) {
        // Drag handle bar
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .width(36.dp)
                .height(3.5.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x55F5F5F7)),
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Row 1: Recipe name + status badge + Hold RAW bypass + Close
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                RecipeLogoOrb(
                    recipe = recipe,
                    size = 20.dp,
                    glowAlpha = if (hasUnsavedChanges) 0.72f else 0.50f,
                )
                Text(
                    text = recipe.name,
                    style = RawFilmMonoStyle.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RawFilmColors.TextPrimary,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!hasUnsavedChanges && hasSavedOverride) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0x28E5A952))
                            .border(0.5.dp, Color(0x88E5A952), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = "CUSTOM",
                            style = RawFilmMonoStyle.copy(
                                color = RawFilmColors.AmberAccent,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Inline Hold-to-Bypass RAW A/B pill
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (isBypassingRaw) RawFilmColors.AmberAccent else Color(0xFF232329))
                        .border(
                            0.75.dp,
                            if (isBypassingRaw) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                            RoundedCornerShape(50),
                        )
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onBypassChanged(true)
                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        onBypassChanged(false)
                                    }
                                },
                            )
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = "RAW",
                        style = RawFilmMonoStyle.copy(
                            color = if (isBypassingRaw) RawFilmColors.TrueBlack else RawFilmColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                        ),
                    )
                }

                SheetIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close",
                    onClick = onClose,
                )
            }
        }

        Spacer(modifier = Modifier.height(7.dp))

        // Row 2: Action bar — prominent Save pill, Revert/Reset pill, Copy & Share JSON
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (hasUnsavedChanges) RawFilmColors.AmberAccent else Color(0xFF232329))
                    .border(
                        0.75.dp,
                        if (hasUnsavedChanges) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                        RoundedCornerShape(50),
                    )
                    .alpha(if (hasUnsavedChanges) 1f else 0.6f)
                    .clickable(enabled = hasUnsavedChanges) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSave()
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val saveTint = if (hasUnsavedChanges) RawFilmColors.TrueBlack else RawFilmColors.TextSecondary
                Icon(
                    imageVector = Icons.Rounded.Save,
                    contentDescription = if (hasUnsavedChanges) "Save Recipe" else "Recipe Saved",
                    tint = saveTint,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = if (hasUnsavedChanges) "Save" else "Saved",
                    style = RawFilmMonoStyle.copy(
                        color = saveTint,
                        fontWeight = if (hasUnsavedChanges) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 10.5.sp,
                    ),
                )
            }

            val resetLabel = if (hasUnsavedChanges && hasSavedOverride) "Revert" else "Reset"
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF232329))
                    .border(0.75.dp, RawFilmColors.BorderSubtle, RoundedCornerShape(50))
                    .alpha(if (canReset) 1f else 0.38f)
                    .clickable(enabled = canReset) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onReset()
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = resetLabel,
                    tint = RawFilmColors.TextPrimary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = resetLabel,
                    style = RawFilmMonoStyle.copy(
                        color = RawFilmColors.TextPrimary,
                        fontWeight = FontWeight.Medium,
                        fontSize = 10.5.sp,
                    ),
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            SheetIconButton(
                icon = Icons.Rounded.ContentCopy,
                contentDescription = "Copy JSON",
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCopyJson()
                },
            )
            SheetIconButton(
                icon = Icons.Rounded.Share,
                contentDescription = "Share JSON",
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onShareJson()
                },
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(thickness = 0.5.dp, color = RawFilmColors.BorderSubtle)

        // Scrollable recipe parameter sliders + stage toggles (shared with PhotoEditorScreen)
        RecipeTweakControlsBody(
            recipe = recipe,
            stageFlags = stageFlags,
            noiseReductionLevel = noiseReductionLevel,
            onNoiseReductionChanged = onNoiseReductionChanged,
            onUpdateRecipe = onUpdateRecipe,
            onToggleStage = onToggleStage,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
    }
}

/**
 * Shared scrollable recipe adjustment controls (chips, sliders with parenthetical hints, and
 * pipeline PASSES toggles) reused by both the live camera [RecipeTweakSheet] and the gallery
 * Photo Editor screen.
 */
@Composable
internal fun RecipeTweakControlsBody(
    recipe: FilmRecipe,
    stageFlags: PipelineStageFlags,
    noiseReductionLevel: Int,
    onNoiseReductionChanged: (Int) -> Unit,
    onUpdateRecipe: ((FilmRecipe) -> FilmRecipe) -> Unit,
    onToggleStage: ((PipelineStageFlags) -> PipelineStageFlags) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Column(modifier = modifier) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Color Profile selector row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ParameterLabel(
                    label = "Color Profile",
                    hint = "film color look",
                    stacked = true,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(
                        FilmRecipe.COLOR_PROFILE_CLASSIC_CHROME to "Chrome",
                        FilmRecipe.COLOR_PROFILE_CLASSIC_NEGATIVE to "Classic Neg",
                        FilmRecipe.COLOR_PROFILE_NEUTRAL to "Neutral",
                    ).forEach { option ->
                        val id = option.first
                        val label = option.second
                        val selected = recipe.colorProfile.equals(id, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) RawFilmColors.AmberAccent else Color(0xFF232329))
                                .border(
                                    0.75.dp,
                                    if (selected) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                                    RoundedCornerShape(8.dp),
                                )
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateRecipe { it.copy(colorProfile = id) }
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = label,
                                style = RawFilmMonoStyle.copy(
                                    color = if (selected) RawFilmColors.TrueBlack else RawFilmColors.TextPrimary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 10.sp,
                                ),
                            )
                        }
                    }
                }
            }

            // WB Lock Kelvin selector row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ParameterLabel(
                    label = "WB Lock",
                    hint = "fixed light temp",
                    stacked = true,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(0 to "Auto", 5200 to "5200K", 5500 to "5500K", 5800 to "5800K").forEach { option ->
                        val k = option.first
                        val label = option.second
                        val selected = recipe.wbKelvin == k
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) RawFilmColors.AmberAccent else Color(0xFF232329))
                                .border(
                                    0.75.dp,
                                    if (selected) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                                    RoundedCornerShape(8.dp),
                                )
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateRecipe { it.copy(wbKelvin = k) }
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = label,
                                style = RawFilmMonoStyle.copy(
                                    color = if (selected) RawFilmColors.TrueBlack else RawFilmColors.TextPrimary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 10.sp,
                                ),
                            )
                        }
                    }
                }
            }

            RecipeSliderRow(
                label = "Exposure Bias",
                hint = "overall brightness",
                valueText = String.format(Locale.US, "%+.1f EV", recipe.exposureBiasEv),
                value = recipe.exposureBiasEv,
                valueRange = -2.0f..2.0f,
                onValueChange = { v ->
                    onUpdateRecipe { it.copy(exposureBiasEv = FilmRecipeJson.roundTo1(v)) }
                },
            )
            RecipeSliderRow(
                label = "WB Red Shift",
                hint = "warmth / cyan",
                valueText = String.format(Locale.US, "%+d", recipe.wbTempShift),
                value = recipe.wbTempShift.toFloat(),
                valueRange = -9f..9f,
                steps = 17,
                onValueChange = { v ->
                    onUpdateRecipe { it.copy(wbTempShift = v.roundToInt().coerceIn(-9, 9)) }
                },
            )
            RecipeSliderRow(
                label = "WB Blue Shift",
                hint = "cool / amber",
                valueText = String.format(Locale.US, "%+d", recipe.wbTintShift),
                value = recipe.wbTintShift.toFloat(),
                valueRange = -9f..9f,
                steps = 17,
                onValueChange = { v ->
                    onUpdateRecipe { it.copy(wbTintShift = v.roundToInt().coerceIn(-9, 9)) }
                },
            )
            RecipeSliderRow(
                label = "Green Tint",
                hint = "green / magenta cast",
                valueText = String.format(Locale.US, "%+.2f", recipe.greenTint),
                value = recipe.greenTint,
                valueRange = -0.30f..0.30f,
                onValueChange = { v ->
                    onUpdateRecipe { it.copy(greenTint = FilmRecipeJson.roundTo2(v)) }
                },
            )

            // Dynamic Range selector row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ParameterLabel(
                    label = "Dynamic Range",
                    hint = "highlight headroom",
                    stacked = true,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(100, 200, 400).forEach { dr ->
                        val selected = recipe.dynamicRange == dr
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) RawFilmColors.AmberAccent else Color(0xFF232329))
                                .border(
                                    0.75.dp,
                                    if (selected) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                                    RoundedCornerShape(8.dp),
                                )
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateRecipe { it.copy(dynamicRange = dr) }
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "DR$dr",
                                style = RawFilmMonoStyle.copy(
                                    color = if (selected) RawFilmColors.TrueBlack else RawFilmColors.TextPrimary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 10.sp,
                                ),
                            )
                        }
                    }
                }
            }

            RecipeSliderRow(
                label = "Highlight Tone",
                hint = "bright area contrast",
                valueText = String.format(Locale.US, "%+.1f", recipe.highlightTone),
                value = recipe.highlightTone,
                valueRange = -2.0f..4.0f,
                steps = 11,
                onValueChange = { v ->
                    val snapped = (v * 2f).roundToInt() / 2f
                    onUpdateRecipe { it.copy(highlightTone = snapped) }
                },
            )
            RecipeSliderRow(
                label = "Shadow Tone",
                hint = "dark area depth",
                valueText = String.format(Locale.US, "%+.1f", recipe.shadowTone),
                value = recipe.shadowTone,
                valueRange = -2.0f..4.0f,
                steps = 11,
                onValueChange = { v ->
                    val snapped = (v * 2f).roundToInt() / 2f
                    onUpdateRecipe { it.copy(shadowTone = snapped) }
                },
            )
            RecipeSliderRow(
                label = "Saturation",
                hint = "color intensity",
                valueText = String.format(Locale.US, "%+.2f", recipe.saturation),
                value = recipe.saturation,
                valueRange = -1.0f..1.0f,
                onValueChange = { v ->
                    val snapped = (v * 20f).roundToInt() / 20f
                    onUpdateRecipe { it.copy(saturation = FilmRecipeJson.roundTo2(snapped)) }
                },
            )
            RecipeSliderRow(
                label = "Chroma Roll-Off",
                hint = "deep color richness",
                valueText = String.format(Locale.US, "%.2f", recipe.chromaRolloff),
                value = recipe.chromaRolloff,
                valueRange = 0.0f..1.0f,
                onValueChange = { v ->
                    val snapped = (v * 20f).roundToInt() / 20f
                    onUpdateRecipe { it.copy(chromaRolloff = FilmRecipeJson.roundTo2(snapped)) }
                },
            )
            RecipeSliderRow(
                label = "Clarity",
                hint = "midtone punch / soft glow",
                valueText = String.format(Locale.US, "%+.1f", recipe.clarity),
                value = recipe.clarity,
                valueRange = -5.0f..5.0f,
                steps = 19,
                onValueChange = { v ->
                    val snapped = (v * 2f).roundToInt() / 2f
                    onUpdateRecipe { it.copy(clarity = snapped) }
                },
            )
            RecipeSliderRow(
                label = "Sharpness",
                hint = "edge crispness",
                valueText = String.format(Locale.US, "%+.1f", recipe.sharpness),
                value = recipe.sharpness,
                valueRange = -4.0f..4.0f,
                steps = 15,
                onValueChange = { v ->
                    val snapped = (v * 2f).roundToInt() / 2f
                    onUpdateRecipe { it.copy(sharpness = snapped) }
                },
            )
            RecipeSliderRow(
                label = "Noise Reduction",
                hint = "smooth sensor grain",
                valueText = if (noiseReductionLevel <= 0) "OFF" else "LV $noiseReductionLevel / 10",
                value = noiseReductionLevel.toFloat(),
                valueRange = 0f..10f,
                steps = 9,
                onValueChange = { v ->
                    val snapped = v.roundToInt().coerceIn(0, 10)
                    if (snapped != noiseReductionLevel) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onNoiseReductionChanged(snapped)
                    }
                },
            )
            RecipeSliderRow(
                label = "Grain Strength",
                hint = "film grain amount",
                valueText = "${(recipe.grainStrength * 100f).roundToInt()}",
                value = recipe.grainStrength,
                valueRange = 0.0f..1.0f,
                onValueChange = { v ->
                    onUpdateRecipe { it.copy(grainStrength = FilmRecipeJson.roundTo2(v)) }
                },
            )
            RecipeSliderRow(
                label = "Grain Size",
                hint = "fine to coarse texture",
                valueText = String.format(Locale.US, "%.2f", recipe.grainSize),
                value = recipe.grainSize,
                valueRange = 0.0f..1.0f,
                onValueChange = { v ->
                    val snapped = (v * 20f).roundToInt() / 20f
                    onUpdateRecipe { it.copy(grainSize = FilmRecipeJson.roundTo2(snapped)) }
                },
            )
            RecipeSliderRow(
                label = "Vignette",
                hint = "darkened corners",
                valueText = String.format(Locale.US, "%.2f", recipe.vignette),
                value = recipe.vignette,
                valueRange = 0.0f..1.0f,
                onValueChange = { v ->
                    val snapped = (v * 50f).roundToInt() / 50f
                    onUpdateRecipe { it.copy(vignette = FilmRecipeJson.roundTo2(snapped)) }
                },
            )
        }

        HorizontalDivider(thickness = 0.5.dp, color = RawFilmColors.BorderSubtle)

        // Bottom Pipeline Stage Toggles
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "PASSES",
                style = RawFilmMonoStyle.copy(color = RawFilmColors.TextSecondary, fontSize = 9.sp),
            )
            StageToggleChip("NR", stageFlags.noiseReduction) {
                onToggleStage { it.copy(noiseReduction = !it.noiseReduction) }
            }
            StageToggleChip("WB", stageFlags.wbColorShift) {
                onToggleStage { it.copy(wbColorShift = !it.wbColorShift) }
            }
            StageToggleChip("DR", stageFlags.dynamicRange) {
                onToggleStage { it.copy(dynamicRange = !it.dynamicRange) }
            }
            StageToggleChip("Tone", stageFlags.toneCurve) {
                onToggleStage { it.copy(toneCurve = !it.toneCurve) }
            }
            StageToggleChip("Chroma", stageFlags.chromaRolloff) {
                onToggleStage { it.copy(chromaRolloff = !it.chromaRolloff) }
            }
            StageToggleChip("Clarity", stageFlags.claritySharpness) {
                onToggleStage { it.copy(claritySharpness = !it.claritySharpness) }
            }
            StageToggleChip("Grain", stageFlags.grainAndVignette) {
                onToggleStage { it.copy(grainAndVignette = !it.grainAndVignette) }
            }
        }
    }
}

@Composable
private fun ParameterLabel(
    label: String,
    hint: String,
    stacked: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (stacked) {
        Column(modifier = modifier) {
            Text(
                text = label,
                style = RawFilmMonoStyle.copy(color = RawFilmColors.TextSecondary, fontSize = 11.sp),
                maxLines = 1,
            )
            Text(
                text = "($hint)",
                style = RawFilmMonoStyle.copy(color = Color(0x88F5F5F7), fontSize = 9.sp),
                maxLines = 1,
            )
        }
    } else {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = RawFilmColors.TextSecondary, fontSize = 11.sp)) {
                    append(label)
                }
                withStyle(SpanStyle(color = Color(0x88F5F5F7), fontSize = 9.5.sp)) {
                    append(" ($hint)")
                }
            },
            style = RawFilmMonoStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
    }
}

@Composable
private fun RecipeSliderRow(
    label: String,
    hint: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ParameterLabel(
                label = label,
                hint = hint,
                stacked = false,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
            Text(
                text = valueText,
                style = RawFilmMonoStyle.copy(
                    color = RawFilmColors.AmberAccent,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                ),
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp),
            colors = SliderDefaults.colors(
                thumbColor = RawFilmColors.AmberAccent,
                activeTrackColor = RawFilmColors.AmberAccent,
                inactiveTrackColor = Color(0xFF2C2C34),
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun StageToggleChip(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (enabled) Color(0x28E5A952) else Color(0xFF1D1D22))
            .border(
                0.75.dp,
                if (enabled) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                RoundedCornerShape(50),
            )
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = RawFilmMonoStyle.copy(
                color = if (enabled) RawFilmColors.AmberAccent else RawFilmColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}

@Composable
private fun SheetIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(CircleShape)
            .background(Color(0xFF232329))
            .border(0.75.dp, RawFilmColors.BorderSubtle, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = RawFilmColors.TextPrimary,
            modifier = Modifier.size(16.dp),
        )
    }
}
