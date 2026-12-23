package com.example.rawfilm.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.rawfilm.camera.CameraMode
import com.example.rawfilm.camera.MeteringMode
import com.example.rawfilm.camera.SaveFormat
import com.example.rawfilm.ui.theme.RawFilmColors
import com.example.rawfilm.ui.theme.RawFilmMonoStyle

@Composable
fun TopBarPills(
    saveFormat: SaveFormat,
    cameraMode: CameraMode,
    meteringMode: MeteringMode,
    isManualExposure: Boolean,
    showSettings: Boolean,
    onToggleSaveFormat: () -> Unit,
    onSelectCameraMode: (CameraMode) -> Unit,
    onCycleMeteringMode: () -> Unit,
    onToggleSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val gearRotation by animateFloatAsState(
        targetValue = if (showSettings) 90f else 0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 380f),
        label = "settingsGearRotation",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .height(42.dp),
    ) {
        val isRawDng = saveFormat == SaveFormat.JPG_DNG
        val formatBorder by animateColorAsState(
            targetValue = if (isRawDng) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
            animationSpec = tween(160),
            label = "formatBorder",
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .clip(RoundedCornerShape(50))
                .background(RawFilmColors.SurfacePill)
                .border(0.75.dp, formatBorder, RoundedCornerShape(50))
                .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleSaveFormat()
                }
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(
                text = saveFormat.label,
                style = RawFilmMonoStyle.copy(
                    color = if (isRawDng) RawFilmColors.AmberAccent else RawFilmColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                ),
            )
        }

        // Centered 2-segment Simple | Pro toggle
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .clip(RoundedCornerShape(50))
                .background(RawFilmColors.SurfacePill)
                .border(0.75.dp, RawFilmColors.BorderSubtle, RoundedCornerShape(50))
                .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CameraMode.entries.forEach { mode ->
                val selected = mode == cameraMode
                val segBg by animateColorAsState(
                    targetValue = if (selected) RawFilmColors.AmberAccent else Color.Transparent,
                    animationSpec = tween(150),
                    label = "modeSegBg",
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(segBg)
                        .clickable {
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectCameraMode(mode)
                            }
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = mode.label,
                        style = RawFilmMonoStyle.copy(
                            color = if (selected) RawFilmColors.TrueBlack else RawFilmColors.TextSecondary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 11.5.sp,
                        ),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = cameraMode == CameraMode.PRO,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(120)),
            ) {
                val highlightMetering = !isManualExposure && meteringMode != MeteringMode.MULTI
                val meteringTint by animateColorAsState(
                    targetValue = if (highlightMetering) RawFilmColors.AmberAccent else RawFilmColors.TextPrimary,
                    animationSpec = tween(160),
                    label = "meteringTint",
                )
                val meteringBorder by animateColorAsState(
                    targetValue = if (highlightMetering) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                    animationSpec = tween(160),
                    label = "meteringBorder",
                )
                Row(
                    modifier = Modifier
                        .alpha(if (isManualExposure) 0.5f else 1f)
                        .clip(RoundedCornerShape(50))
                        .background(RawFilmColors.SurfacePill)
                        .border(0.75.dp, meteringBorder, RoundedCornerShape(50))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCycleMeteringMode()
                        }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MeteringModeIcon(
                        mode = meteringMode,
                        tint = meteringTint,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = meteringMode.shortLabel,
                        style = RawFilmMonoStyle.copy(
                            color = meteringTint,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                        ),
                    )
                }
            }

            val gearBg by animateColorAsState(
                targetValue = if (showSettings) RawFilmColors.AmberAccent else RawFilmColors.SurfacePill,
                animationSpec = tween(160),
                label = "gearBg",
            )
            val gearBorder by animateColorAsState(
                targetValue = if (showSettings) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                animationSpec = tween(160),
                label = "gearBorder",
            )
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(gearBg)
                    .border(0.75.dp, gearBorder, CircleShape)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleSettings()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = if (showSettings) RawFilmColors.TrueBlack else RawFilmColors.TextPrimary,
                    modifier = Modifier
                        .size(21.dp)
                        .rotate(gearRotation),
                )
            }
        }
    }
}

@Composable
private fun MeteringModeIcon(
    mode: MeteringMode,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val stroke = 1.4.dp.toPx()
        val inset = stroke * 0.6f
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f

        drawRoundRect(
            color = tint,
            topLeft = Offset(inset, inset * 1.4f),
            size = Size(w - inset * 2f, h - inset * 2.8f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = stroke),
        )

        when (mode) {
            MeteringMode.MULTI -> {
                drawCircle(
                    color = tint,
                    radius = minOf(w, h) * 0.14f,
                    center = Offset(cx, cy),
                )
                drawLine(tint, Offset(inset + 1.5f, cy), Offset(cx - minOf(w, h) * 0.24f, cy), stroke * 0.8f)
                drawLine(tint, Offset(cx + minOf(w, h) * 0.24f, cy), Offset(w - inset - 1.5f, cy), stroke * 0.8f)
            }
            MeteringMode.CENTER -> {
                drawCircle(
                    color = tint,
                    radius = minOf(w, h) * 0.24f,
                    center = Offset(cx, cy),
                    style = Stroke(width = stroke * 0.9f),
                )
            }
            MeteringMode.SPOT -> {
                drawCircle(
                    color = tint,
                    radius = minOf(w, h) * 0.16f,
                    center = Offset(cx, cy),
                )
            }
        }
    }
}
