package com.example.rawfilm.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.rawfilm.camera.BurstStackMode
import com.example.rawfilm.camera.CameraMode
import com.example.rawfilm.camera.MeteringMode
import com.example.rawfilm.camera.SaveFormat
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.storage.MediaStoreSaver
import com.example.rawfilm.ui.components.RecipeLogoOrb
import com.example.rawfilm.ui.theme.RawFilmColors
import com.example.rawfilm.ui.theme.RawFilmMonoStyle
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    activeRecipe: FilmRecipe,
    hasUnsavedRecipeChanges: Boolean,
    saveFormat: SaveFormat,
    cameraMode: CameraMode,
    meteringMode: MeteringMode,
    isManualExposure: Boolean,
    burstStackMode: BurstStackMode,
    noiseReductionLevel: Int,
    showGrid: Boolean,
    showHistogram: Boolean,
    showZebra: Boolean,
    showDebugHud: Boolean,
    onOpenEditRecipe: () -> Unit,
    onSelectSaveFormat: (SaveFormat) -> Unit,
    onSelectCameraMode: (CameraMode) -> Unit,
    onSelectMeteringMode: (MeteringMode) -> Unit,
    onSelectBurstStackMode: (BurstStackMode) -> Unit,
    onNoiseReductionChanged: (Int) -> Unit,
    onToggleGrid: (Boolean) -> Unit,
    onToggleHistogram: (Boolean) -> Unit,
    onToggleZebra: (Boolean) -> Unit,
    onToggleDebugHud: (Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(RawFilmColors.TrueBlack)
            .safeDrawingPadding(),
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(RawFilmColors.SurfacePill)
                    .border(0.75.dp, RawFilmColors.BorderSubtle, CircleShape)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onBack()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = RawFilmColors.TextPrimary,
                    modifier = Modifier.size(19.dp),
                )
            }
            Text(
                text = "Settings",
                style = MaterialTheme.typography.titleMedium.copy(
                    color = RawFilmColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp,
                ),
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Card 1: Active Film Recipe + Edit Recipe action
            SettingsCard(title = "Active Film Recipe") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RecipeLogoOrb(
                        recipe = activeRecipe,
                        size = 34.dp,
                        glowAlpha = 0.72f,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = if (hasUnsavedRecipeChanges) "${activeRecipe.name} *" else activeRecipe.name,
                            style = RawFilmMonoStyle.copy(
                                color = RawFilmColors.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (activeRecipe.description.isNotBlank()) {
                            Text(
                                text = activeRecipe.description,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = RawFilmColors.TextSecondary,
                                    fontSize = 11.5.sp,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(RawFilmColors.AmberAccent)
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenEditRecipe()
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Edit Recipe",
                            tint = RawFilmColors.TrueBlack,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Edit Recipe",
                            style = RawFilmMonoStyle.copy(
                                color = RawFilmColors.TrueBlack,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                            ),
                        )
                    }
                }
            }

            // Card 2: Capture Settings
            SettingsCard(title = "Capture") {
                Text(
                    text = "Camera Mode",
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = RawFilmColors.TextPrimary,
                        fontSize = 13.sp,
                    ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CameraMode.entries.forEach { mode ->
                        SettingsChoiceChip(
                            label = mode.label,
                            selected = cameraMode == mode,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectCameraMode(mode)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    text = "Simple hides manual EV/ISO/Shutter/Focus controls and keeps only recipe strength.",
                    style = RawFilmMonoStyle.copy(
                        color = RawFilmColors.TextSecondary,
                        fontSize = 10.sp,
                    ),
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    thickness = 0.5.dp,
                    color = RawFilmColors.BorderSubtle,
                )

                Text(
                    text = "Save Format",
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = RawFilmColors.TextPrimary,
                        fontSize = 13.sp,
                    ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(SaveFormat.JPG_DNG, SaveFormat.JPG).forEach { format ->
                        SettingsChoiceChip(
                            label = format.label,
                            selected = saveFormat == format,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectSaveFormat(format)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    text = "DNG → ${MediaStoreSaver.DNG_RELATIVE_PATH} · JPG → ${MediaStoreSaver.JPEG_RELATIVE_PATH}",
                    style = RawFilmMonoStyle.copy(
                        color = RawFilmColors.TextSecondary,
                        fontSize = 10.sp,
                    ),
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    thickness = 0.5.dp,
                    color = RawFilmColors.BorderSubtle,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Multi-Frame Stack",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = RawFilmColors.TextPrimary,
                            fontSize = 13.sp,
                        ),
                    )
                    Text(
                        text = burstStackMode.label,
                        style = RawFilmMonoStyle.copy(
                            color = RawFilmColors.AmberAccent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BurstStackMode.entries.forEach { mode ->
                        val chipLabel = if (mode == BurstStackMode.OFF) "OFF" else mode.shortLabel
                        SettingsChoiceChip(
                            label = chipLabel,
                            selected = burstStackMode == mode,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectBurstStackMode(mode)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    thickness = 0.5.dp,
                    color = RawFilmColors.BorderSubtle,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Noise Reduction",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = RawFilmColors.TextPrimary,
                            fontSize = 13.sp,
                        ),
                    )
                    val nrTag = when {
                        noiseReductionLevel == 0 -> "OFF"
                        noiseReductionLevel <= 3 -> "Low ($noiseReductionLevel)"
                        noiseReductionLevel <= 6 -> "Med ($noiseReductionLevel)"
                        else -> "High ($noiseReductionLevel)"
                    }
                    Text(
                        text = nrTag,
                        style = RawFilmMonoStyle.copy(
                            color = RawFilmColors.AmberAccent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("OFF" to 0, "Low" to 3, "Med" to 6, "High" to 9).forEach { (label, level) ->
                        val selected = when (level) {
                            0 -> noiseReductionLevel == 0
                            3 -> noiseReductionLevel in 1..4
                            6 -> noiseReductionLevel in 5..7
                            else -> noiseReductionLevel >= 8
                        }
                        SettingsChoiceChip(
                            label = label,
                            selected = selected,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onNoiseReductionChanged(level)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Slider(
                    value = noiseReductionLevel.toFloat(),
                    onValueChange = { raw ->
                        val stepped = raw.roundToInt().coerceIn(0, 10)
                        if (stepped != noiseReductionLevel) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNoiseReductionChanged(stepped)
                        }
                    },
                    valueRange = 0f..10f,
                    steps = 9,
                    colors = SliderDefaults.colors(
                        thumbColor = RawFilmColors.AmberAccent,
                        activeTrackColor = RawFilmColors.AmberAccent,
                        inactiveTrackColor = Color(0xFF2C2C34),
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent,
                    ),
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    thickness = 0.5.dp,
                    color = RawFilmColors.BorderSubtle,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Metering Mode",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = RawFilmColors.TextPrimary,
                            fontSize = 13.sp,
                        ),
                    )
                    if (cameraMode == CameraMode.SIMPLE) {
                        Text(
                            text = "Pro mode only",
                            style = RawFilmMonoStyle.copy(
                                color = RawFilmColors.TextSecondary,
                                fontSize = 10.sp,
                            ),
                        )
                    } else if (isManualExposure) {
                        Text(
                            text = "AE disabled",
                            style = RawFilmMonoStyle.copy(
                                color = RawFilmColors.TextSecondary,
                                fontSize = 10.sp,
                            ),
                        )
                    }
                }
                val meteringDimmed = cameraMode == CameraMode.SIMPLE || isManualExposure
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (meteringDimmed) 0.50f else 1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MeteringMode.entries.forEach { mode ->
                        val label = when (mode) {
                            MeteringMode.MULTI -> "Multi"
                            MeteringMode.CENTER -> "Center"
                            MeteringMode.SPOT -> "Spot"
                        }
                        SettingsChoiceChip(
                            label = label,
                            selected = meteringMode == mode,
                            onClick = {
                                if (cameraMode == CameraMode.PRO) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectMeteringMode(mode)
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Card 3: Viewfinder Overlays
            SettingsCard(title = "Viewfinder Overlays") {
                SettingsPageToggleRow("Rule-of-Thirds Grid", showGrid, onToggleGrid)
                HorizontalDivider(thickness = 0.5.dp, color = RawFilmColors.BorderSubtle)
                SettingsPageToggleRow("Live Histogram", showHistogram, onToggleHistogram)
                HorizontalDivider(thickness = 0.5.dp, color = RawFilmColors.BorderSubtle)
                SettingsPageToggleRow("Highlight Zebra (96%+)", showZebra, onToggleZebra)
                HorizontalDivider(thickness = 0.5.dp, color = RawFilmColors.BorderSubtle)
                SettingsPageToggleRow("Debug Telemetry HUD", showDebugHud, onToggleDebugHud)
            }

            // Card 4: Storage Paths
            SettingsCard(title = "Storage Paths") {
                StoragePathRow("DNG Negatives", MediaStoreSaver.DNG_RELATIVE_PATH)
                HorizontalDivider(thickness = 0.5.dp, color = RawFilmColors.BorderSubtle)
                StoragePathRow("Gallery Photos", MediaStoreSaver.JPEG_RELATIVE_PATH)
            }

            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(RawFilmColors.SurfacePanel)
            .border(0.75.dp, RawFilmColors.BorderSubtle, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title.uppercase(),
            style = RawFilmMonoStyle.copy(
                color = RawFilmColors.TextSecondary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
            ),
        )
        content()
    }
}

@Composable
private fun SettingsChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) RawFilmColors.AmberAccent else Color(0xFF232329),
        animationSpec = tween(150),
        label = "settingsChipBg",
    )
    val border by animateColorAsState(
        targetValue = if (selected) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
        animationSpec = tween(150),
        label = "settingsChipBorder",
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(0.75.dp, border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = RawFilmMonoStyle.copy(
                color = if (selected) RawFilmColors.TrueBlack else RawFilmColors.TextPrimary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 12.sp,
            ),
        )
    }
}

@Composable
private fun SettingsPageToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                color = RawFilmColors.TextPrimary,
                fontSize = 13.5.sp,
            ),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(it)
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = RawFilmColors.TrueBlack,
                checkedTrackColor = RawFilmColors.AmberAccent,
                uncheckedThumbColor = RawFilmColors.TextSecondary,
                uncheckedTrackColor = Color(0xFF28282E),
                uncheckedBorderColor = RawFilmColors.BorderSubtle,
            ),
        )
    }
}

@Composable
private fun StoragePathRow(
    label: String,
    path: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                color = RawFilmColors.TextPrimary,
                fontSize = 13.sp,
            ),
        )
        Text(
            text = path,
            style = RawFilmMonoStyle.copy(
                color = RawFilmColors.AmberAccent,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}
