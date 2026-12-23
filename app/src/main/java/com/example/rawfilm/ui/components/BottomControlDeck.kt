package com.example.rawfilm.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.example.rawfilm.camera.CameraMode
import com.example.rawfilm.camera.ManualControlState
import com.example.rawfilm.camera.ManualDialTab
import com.example.rawfilm.camera.RawFrameMetadata
import com.example.rawfilm.camera.RawLensInfo
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.ui.theme.RawFilmColors

@Composable
fun BottomControlDeck(
    cameraMode: CameraMode,
    recipeStrength: Float,
    activeRecipe: FilmRecipe,
    isProcessingCapture: Boolean,
    isCapturingBurst: Boolean,
    burstProgress: Float,
    latestThumbnail: Bitmap?,
    activeDialTab: ManualDialTab?,
    lens: RawLensInfo?,
    metadata: RawFrameMetadata?,
    controls: ManualControlState,
    onRecipeStrengthChanged: (Float) -> Unit,
    onToggleDialTab: (ManualDialTab) -> Unit,
    onThumbnailClick: () -> Unit,
    onShutterClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val accentColor = computeRecipeOrbPalette(activeRecipe).glow

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(RawFilmColors.TrueBlack)
            .border(width = 0.5.dp, color = Color(0x1FF5F5F7))
            .padding(top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Row 1: Easy-access recipe strength / intensity slider (always visible in Simple & Pro)
        RecipeIntensitySlider(
            strength = recipeStrength,
            accentColor = accentColor,
            onStrengthChanged = onRecipeStrengthChanged,
            compact = cameraMode == CameraMode.PRO,
        )

        // Row 2: Compact EV / ISO / SS / MF pills (Pro mode only)
        androidx.compose.animation.AnimatedVisibility(
            visible = cameraMode == CameraMode.PRO,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            ManualControlPillRow(
                activeTab = activeDialTab,
                lens = lens,
                metadata = metadata,
                controls = controls,
                onToggleTab = onToggleDialTab,
            )
        }

        // Row 3: Enlarged Thumbnail | Centered Tactile Shutter | Matching Spacer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp)
                .padding(horizontal = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(RawFilmColors.SurfacePill)
                    .border(
                        0.75.dp,
                        if (isProcessingCapture) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                        CircleShape,
                    )
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onThumbnailClick()
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (latestThumbnail != null) {
                    Image(
                        bitmap = latestThumbnail.asImageBitmap(),
                        contentDescription = "Shot Review",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = "Shot Review",
                        tint = RawFilmColors.TextSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                if (isProcessingCapture) {
                    CircularProgressIndicator(
                        color = RawFilmColors.AmberAccent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            TactileShutterButton(
                isProcessing = isProcessingCapture,
                isCapturingBurst = isCapturingBurst,
                burstProgress = burstProgress,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onShutterClick()
                },
            )

            Spacer(modifier = Modifier.size(52.dp))
        }
    }
}

@Composable
private fun TactileShutterButton(
    isProcessing: Boolean,
    isCapturingBurst: Boolean,
    burstProgress: Float,
    onClick: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val innerScale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.82f
            isCapturingBurst -> 0.84f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.52f, stiffness = 520f),
        label = "shutterInnerScale",
    )
    val animatedArc by animateFloatAsState(
        targetValue = if (isCapturingBurst) burstProgress.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(120),
        label = "shutterBurstArc",
    )

    Box(
        modifier = Modifier
            .size(78.dp)
            .clip(CircleShape)
            .border(
                width = 2.5.dp,
                color = when {
                    isCapturingBurst -> Color(0x55E5A952)
                    isProcessing -> RawFilmColors.AmberAccent
                    else -> RawFilmColors.TextPrimary
                },
                shape = CircleShape,
            )
            .pointerInput(isCapturingBurst) {
                detectTapGestures(
                    onPress = {
                        if (isCapturingBurst) return@detectTapGestures
                        pressed = true
                        val released = tryAwaitRelease()
                        pressed = false
                        if (released) {
                            onClick()
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (isCapturingBurst) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 3.dp.toPx()
                val inset = stroke * 0.5f
                drawArc(
                    color = RawFilmColors.AmberAccent,
                    startAngle = -90f,
                    sweepAngle = 360f * animatedArc,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Box(
            modifier = Modifier
                .size(62.dp)
                .scale(innerScale)
                .clip(CircleShape)
                .background(if (pressed || isCapturingBurst) RawFilmColors.AmberAccent else RawFilmColors.TextPrimary),
        )
    }
}
