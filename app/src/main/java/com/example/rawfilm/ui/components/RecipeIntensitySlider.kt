package com.example.rawfilm.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.rawfilm.ui.theme.RawFilmColors
import com.example.rawfilm.ui.theme.RawFilmMonoStyle
import kotlin.math.roundToInt

/**
 * Tactile 0%–100% film recipe strength slider with subtle glowing accent dot,
 * 5% haptic detents, and tap-to-reset percentage readout.
 */
@Composable
fun RecipeIntensitySlider(
    strength: Float,
    accentColor: Color,
    onStrengthChanged: (Float) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val clamped = strength.coerceIn(0f, 1f)
    val percent = (clamped * 100f).roundToInt()
    val latestCallback by rememberUpdatedState(onStrengthChanged)
    val latestPercent by rememberUpdatedState(percent)

    var isDragging by remember { mutableStateOf(false) }
    var lastBucket by remember { mutableIntStateOf(percent / 5) }

    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging) 1.18f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 460f),
        label = "strengthThumbScale",
    )
    val activeAccent by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(220),
        label = "strengthAccentColor",
    )
    val readoutColor by animateColorAsState(
        targetValue = if (percent < 100) RawFilmColors.AmberAccent else RawFilmColors.TextPrimary,
        animationSpec = tween(160),
        label = "strengthReadoutColor",
    )

    fun updateFromX(xPx: Float, widthPx: Float) {
        if (widthPx <= 1f) return
        val raw = (xPx / widthPx).coerceIn(0f, 1f)
        val pct = (raw * 100f).roundToInt()
        val bucket = pct / 5
        if (bucket != lastBucket) {
            lastBucket = bucket
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        if (pct != latestPercent) {
            latestCallback(pct / 100f)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colorStops = arrayOf(
                                0f to activeAccent,
                                0.65f to activeAccent.copy(alpha = 0.85f),
                                1f to activeAccent.copy(alpha = 0.15f),
                            ),
                        ),
                    ),
            )
            Text(
                text = "STRENGTH",
                style = RawFilmMonoStyle.copy(
                    color = RawFilmColors.TextSecondary,
                    fontSize = if (compact) 10.5.sp else 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp,
                ),
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .height(32.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val inset = 8.dp.toPx()
                        val usableW = (size.width - inset * 2f).coerceAtLeast(1f)
                        updateFromX(offset.x - inset, usableW)
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            lastBucket = latestPercent / 5
                            val inset = 8.dp.toPx()
                            val usableW = (size.width - inset * 2f).coerceAtLeast(1f)
                            updateFromX(offset.x - inset, usableW)
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val inset = 8.dp.toPx()
                            val usableW = (size.width - inset * 2f).coerceAtLeast(1f)
                            updateFromX(change.position.x - inset, usableW)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackH = 4.dp.toPx()
                val baseThumbR = 8.dp.toPx()
                val cy = size.height * 0.5f
                val inset = baseThumbR
                val usableW = (size.width - inset * 2f).coerceAtLeast(1f)
                val thumbX = inset + usableW * clamped

                // Inactive dark track
                drawRoundRect(
                    color = Color(0xFF282830),
                    topLeft = Offset(inset, cy - trackH * 0.5f),
                    size = Size(usableW, trackH),
                    cornerRadius = CornerRadius(trackH * 0.5f, trackH * 0.5f),
                )

                // Active filled track
                val activeW = (thumbX - inset).coerceAtLeast(0f)
                if (activeW > 0.5f) {
                    drawRoundRect(
                        color = activeAccent.copy(alpha = 0.92f),
                        topLeft = Offset(inset, cy - trackH * 0.5f),
                        size = Size(activeW, trackH),
                        cornerRadius = CornerRadius(trackH * 0.5f, trackH * 0.5f),
                    )
                }

                // Soft glow halo around thumb
                val thumbR = baseThumbR * thumbScale
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0f to activeAccent.copy(alpha = if (isDragging) 0.52f else 0.34f),
                            1f to Color.Transparent,
                        ),
                        center = Offset(thumbX, cy),
                        radius = thumbR * 1.9f,
                    ),
                    radius = thumbR * 1.9f,
                    center = Offset(thumbX, cy),
                )

                // Crisp luminous thumb
                drawCircle(
                    color = Color(0xFFF5F5F7),
                    radius = thumbR,
                    center = Offset(thumbX, cy),
                )
            }
        }

        Text(
            text = "$percent%",
            modifier = Modifier
                .width(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = clamped < 0.995f) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    lastBucket = 20
                    onStrengthChanged(1f)
                }
                .padding(vertical = 4.dp),
            style = RawFilmMonoStyle.copy(
                color = readoutColor,
                fontSize = if (compact) 11.5.sp else 12.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
            ),
            maxLines = 1,
        )
    }
}
