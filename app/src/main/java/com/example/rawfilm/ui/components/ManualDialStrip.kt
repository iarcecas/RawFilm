package com.example.rawfilm.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.rawfilm.camera.FocusMode
import com.example.rawfilm.camera.ManualControlState
import com.example.rawfilm.camera.ManualControlUtils
import com.example.rawfilm.camera.ManualDialTab
import com.example.rawfilm.camera.RawFrameMetadata
import com.example.rawfilm.camera.RawLensInfo
import com.example.rawfilm.ui.theme.RawFilmColors
import com.example.rawfilm.ui.theme.RawFilmMonoStyle
import kotlin.math.abs
import kotlin.math.roundToInt

private const val FOCUS_STEP_COUNT = 41
private val FROSTED_CARD_BG = Color(0xE8121216)

/**
 * Compact always-visible pill row for EV / ISO / SS / MF. Clicking a pill pops up the
 * on-demand [ManualDialFloatingCard] over the bottom of the viewfinder; clicking again hides it.
 */
@Composable
fun ManualControlPillRow(
    activeTab: ManualDialTab?,
    lens: RawLensInfo?,
    metadata: RawFrameMetadata?,
    controls: ManualControlState,
    onToggleTab: (ManualDialTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val evStepSize = lens?.aeCompensationStep ?: 0.1f
    val focusValue = when (controls.focusMode) {
        FocusMode.MULTI_AF -> "MULTI"
        FocusMode.TAP_AF -> "POINT"
        FocusMode.MANUAL -> ManualControlUtils.formatFocusDistance(controls.manualFocusDiopters)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DialTabPill(
            label = "EV",
            value = if (controls.isManualExposure) "MAN" else ManualControlUtils.formatEv(controls.evSteps, evStepSize),
            selected = activeTab == ManualDialTab.EV,
            manual = controls.evSteps != 0 && !controls.isManualExposure,
            onClick = { onToggleTab(ManualDialTab.EV) },
            modifier = Modifier.weight(1f),
        )
        DialTabPill(
            label = "ISO",
            value = (controls.manualIso ?: metadata?.iso?.takeIf { it > 0 })?.toString() ?: "--",
            selected = activeTab == ManualDialTab.ISO,
            manual = controls.manualIso != null,
            onClick = { onToggleTab(ManualDialTab.ISO) },
            modifier = Modifier.weight(1f),
        )
        DialTabPill(
            label = "SS",
            value = ManualControlUtils.formatShutterSpeed(controls.manualShutterNs ?: metadata?.exposureTimeNs ?: 0L),
            selected = activeTab == ManualDialTab.SHUTTER,
            manual = controls.manualShutterNs != null,
            onClick = { onToggleTab(ManualDialTab.SHUTTER) },
            modifier = Modifier.weight(1f),
        )
        DialTabPill(
            label = "MF",
            value = focusValue,
            selected = activeTab == ManualDialTab.FOCUS,
            manual = controls.focusMode != FocusMode.MULTI_AF,
            onClick = { onToggleTab(ManualDialTab.FOCUS) },
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Floating frosted ruler dial card that slides up at the bottom of the viewfinder only while a
 * manual control pill is actively selected.
 */
@Composable
fun ManualDialFloatingCard(
    activeTab: ManualDialTab,
    lens: RawLensInfo?,
    metadata: RawFrameMetadata?,
    controls: ManualControlState,
    onEvStepsChanged: (Int) -> Unit,
    onIsoChanged: (Int) -> Unit,
    onShutterChanged: (Long) -> Unit,
    onFocusDioptersChanged: (Float) -> Unit,
    onResetAutoExposure: () -> Unit,
    onResetAutoFocus: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val evStepSize = lens?.aeCompensationStep ?: 0.1f
    val evMin = lens?.aeCompensationRange?.lower ?: -20
    val evMax = lens?.aeCompensationRange?.upper ?: 20
    val isoSteps = remember(lens?.id, lens?.isoRange) { ManualControlUtils.buildIsoSteps(lens?.isoRange) }
    val shutterSteps = remember(lens?.id, lens?.exposureTimeRangeNs) {
        ManualControlUtils.buildShutterStepsNs(lens?.exposureTimeRangeNs)
    }
    val minFocus = lens?.minFocusDistance ?: 0f

    val isCurrentTabManual = when (activeTab) {
        ManualDialTab.EV -> controls.evSteps != 0
        ManualDialTab.ISO -> controls.manualIso != null
        ManualDialTab.SHUTTER -> controls.manualShutterNs != null
        ManualDialTab.FOCUS -> controls.focusMode != FocusMode.MULTI_AF
    }

    val liveIso = metadata?.iso?.takeIf { it > 0 } ?: 100
    val liveShutter = metadata?.exposureTimeNs?.takeIf { it > 0L } ?: 16_666_667L

    val activeTitle = when (activeTab) {
        ManualDialTab.EV -> "EXPOSURE"
        ManualDialTab.ISO -> "ISO"
        ManualDialTab.SHUTTER -> "SHUTTER"
        ManualDialTab.FOCUS -> "FOCUS"
    }
    val activeReadout = when (activeTab) {
        ManualDialTab.EV -> if (controls.isManualExposure) {
            "MAN"
        } else {
            "${ManualControlUtils.formatEv(controls.evSteps, evStepSize)} EV"
        }
        ManualDialTab.ISO -> (controls.manualIso ?: liveIso).toString()
        ManualDialTab.SHUTTER -> ManualControlUtils.formatShutterSpeed(controls.manualShutterNs ?: liveShutter)
        ManualDialTab.FOCUS -> when (controls.focusMode) {
            FocusMode.MULTI_AF -> "MULTI AF"
            FocusMode.TAP_AF -> "POINT AF"
            FocusMode.MANUAL -> ManualControlUtils.formatFocusDistance(controls.manualFocusDiopters)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(FROSTED_CARD_BG)
            .border(0.75.dp, Color(0x55E5A952), RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Header row: animated label/value readout + AUTO/MULTI reset chip + close button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    (slideInVertically(tween(180)) { it / 2 } + fadeIn(tween(160))) togetherWith
                        (slideOutVertically(tween(140)) { -it / 2 } + fadeOut(tween(120)))
                },
                label = "dialHeaderSwap",
            ) { tab ->
                val title = when (tab) {
                    ManualDialTab.EV -> activeTitle
                    ManualDialTab.ISO -> activeTitle
                    ManualDialTab.SHUTTER -> activeTitle
                    ManualDialTab.FOCUS -> activeTitle
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = RawFilmMonoStyle.copy(
                            color = RawFilmColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Text(
                        text = activeReadout,
                        style = RawFilmMonoStyle.copy(
                            color = RawFilmColors.AmberAccent,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedVisibility(
                    visible = isCurrentTabManual,
                    enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.85f),
                    exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.85f),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x28E5A952))
                            .border(0.75.dp, RawFilmColors.AmberAccent, RoundedCornerShape(50))
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (activeTab == ManualDialTab.FOCUS) onResetAutoFocus() else onResetAutoExposure()
                            }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = if (activeTab == ManualDialTab.FOCUS) "MULTI AF" else "AUTO",
                            style = RawFilmMonoStyle.copy(
                                color = RawFilmColors.AmberAccent,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.5.sp,
                            ),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(0x26FFFFFF))
                        .border(0.5.dp, Color(0x38F5F5F7), CircleShape)
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClose()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close Dial",
                        tint = RawFilmColors.TextPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Tactile horizontal ruler dial with smooth tab transition
        AnimatedContent(
            targetState = activeTab,
            transitionSpec = {
                fadeIn(tween(160)) togetherWith fadeOut(tween(120))
            },
            label = "dialRulerSwap",
        ) { tab ->
            val config = when (tab) {
                ManualDialTab.EV -> {
                    val count = (evMax - evMin + 1).coerceAtLeast(1)
                    val idx = (controls.evSteps - evMin).coerceIn(0, count - 1)
                    DialConfig(
                        count = count,
                        currentIndex = idx,
                        onChange = { newIdx -> onEvStepsChanged(evMin + newIdx) },
                        disabledLabel = null,
                    )
                }
                ManualDialTab.ISO -> {
                    val current = controls.manualIso ?: liveIso
                    DialConfig(
                        count = isoSteps.size,
                        currentIndex = ManualControlUtils.nearestIndexInt(isoSteps, current),
                        onChange = { newIdx -> onIsoChanged(isoSteps[newIdx]) },
                        disabledLabel = null,
                    )
                }
                ManualDialTab.SHUTTER -> {
                    val current = controls.manualShutterNs ?: liveShutter
                    DialConfig(
                        count = shutterSteps.size,
                        currentIndex = ManualControlUtils.nearestIndexLong(shutterSteps, current),
                        onChange = { newIdx -> onShutterChanged(shutterSteps[newIdx]) },
                        disabledLabel = null,
                    )
                }
                ManualDialTab.FOCUS -> {
                    if (minFocus <= 0f) {
                        DialConfig(count = 1, currentIndex = 0, onChange = {}, disabledLabel = "FIXED FOCUS")
                    } else {
                        val frac = controls.manualFocusDiopters?.let {
                            ManualControlUtils.dioptersToFocusFraction(it, minFocus)
                        } ?: 0f
                        DialConfig(
                            count = FOCUS_STEP_COUNT,
                            currentIndex = (frac * (FOCUS_STEP_COUNT - 1)).roundToInt().coerceIn(0, FOCUS_STEP_COUNT - 1),
                            onChange = { newIdx ->
                                val newFrac = newIdx.toFloat() / (FOCUS_STEP_COUNT - 1).toFloat()
                                onFocusDioptersChanged(ManualControlUtils.focusFractionToDiopters(newFrac, minFocus))
                            },
                            disabledLabel = null,
                        )
                    }
                }
            }

            if (config.disabledLabel != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = config.disabledLabel,
                        style = RawFilmMonoStyle.copy(
                            color = RawFilmColors.TextSecondary,
                            fontSize = 11.sp,
                        ),
                    )
                }
            } else {
                TickRulerDial(
                    tabKey = tab,
                    stepCount = config.count,
                    currentIndex = config.currentIndex,
                    onIndexChanged = config.onChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp),
                )
            }
        }
    }
}

private data class DialConfig(
    val count: Int,
    val currentIndex: Int,
    val onChange: (Int) -> Unit,
    val disabledLabel: String?,
)

@Composable
private fun DialTabPill(
    label: String,
    value: String,
    selected: Boolean,
    manual: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.06f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "dialPillScale",
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            selected -> Color(0x30E5A952)
            manual -> Color(0x18E5A952)
            else -> Color(0x14FFFFFF)
        },
        animationSpec = tween(180),
        label = "dialPillBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected || manual) RawFilmColors.AmberAccent else Color(0x28F5F5F7),
        animationSpec = tween(180),
        label = "dialPillBorder",
    )

    Column(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(0.75.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = RawFilmMonoStyle.copy(
                fontSize = 10.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected || manual) RawFilmColors.AmberAccent else RawFilmColors.TextSecondary,
            ),
        )
        Text(
            text = value,
            style = RawFilmMonoStyle.copy(
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected || manual) RawFilmColors.AmberAccent else RawFilmColors.TextPrimary,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun TickRulerDial(
    tabKey: ManualDialTab,
    stepCount: Int,
    currentIndex: Int,
    onIndexChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val tickSpacingPx = with(density) { 12.dp.toPx() }
    val latestCount by rememberUpdatedState(stepCount)
    val latestIndex by rememberUpdatedState(currentIndex)
    val latestCallback by rememberUpdatedState(onIndexChanged)

    var dragAccumPx by remember(tabKey) { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .pointerInput(tabKey) {
                detectHorizontalDragGestures(
                    onDragStart = { dragAccumPx = 0f },
                    onDragEnd = { dragAccumPx = 0f },
                    onDragCancel = { dragAccumPx = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragAccumPx -= dragAmount
                        val deltaSteps = (dragAccumPx / tickSpacingPx).toInt()
                        if (deltaSteps != 0) {
                            dragAccumPx -= deltaSteps * tickSpacingPx
                            val nextIdx = (latestIndex + deltaSteps).coerceIn(0, (latestCount - 1).coerceAtLeast(0))
                            if (nextIdx != latestIndex) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                latestCallback(nextIdx)
                            }
                        }
                    },
                )
            },
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val centerX = w / 2f
            val baseY = h - 4.dp.toPx()

            for (i in 0 until stepCount) {
                val x = centerX + (i - currentIndex) * tickSpacingPx
                if (x < -tickSpacingPx || x > w + tickSpacingPx) continue
                val isMajor = i % 5 == 0
                val isCurrent = i == currentIndex
                val tickH = when {
                    isCurrent -> 20.dp.toPx()
                    isMajor -> 15.dp.toPx()
                    else -> 8.dp.toPx()
                }
                val distAlpha = (1f - abs(x - centerX) / (w * 0.52f)).coerceIn(0.12f, 1f)
                val color = if (isCurrent) {
                    RawFilmColors.AmberAccent
                } else {
                    RawFilmColors.TextPrimary.copy(alpha = distAlpha * (if (isMajor) 0.72f else 0.35f))
                }
                drawLine(
                    color = color,
                    start = Offset(x, baseY - tickH),
                    end = Offset(x, baseY),
                    strokeWidth = if (isCurrent || isMajor) 1.5.dp.toPx() else 1.dp.toPx(),
                )
            }

            // Fixed center amber needle
            drawLine(
                color = RawFilmColors.AmberAccent,
                start = Offset(centerX, 2.dp.toPx()),
                end = Offset(centerX, baseY + 2.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
            )
        }

        // Edge fade vignette matching frosted card background
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        0f to FROSTED_CARD_BG,
                        0.12f to Color.Transparent,
                        0.88f to Color.Transparent,
                        1f to FROSTED_CARD_BG,
                    ),
                ),
        )
    }
}
