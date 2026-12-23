package com.example.rawfilm.ui.components

import android.hardware.camera2.CaptureResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusWeak
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.rawfilm.camera.CameraUiState
import com.example.rawfilm.camera.FocusIndicatorState
import com.example.rawfilm.camera.FocusMode
import com.example.rawfilm.camera.HistogramData
import com.example.rawfilm.camera.ManualControlUtils
import com.example.rawfilm.camera.MeteringMode
import com.example.rawfilm.camera.RawCameraProbe
import com.example.rawfilm.pipeline.ViewfinderFrameLayout
import com.example.rawfilm.ui.theme.RawFilmColors
import com.example.rawfilm.ui.theme.RawFilmMonoStyle
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ViewfinderOverlays(
    frameLayout: ViewfinderFrameLayout?,
    cameraState: CameraUiState,
    glFps: Float,
    meteringMode: MeteringMode,
    isManualExposure: Boolean,
    showGrid: Boolean,
    showHistogram: Boolean,
    showDebugHud: Boolean,
    noiseReductionLevel: Int,
    burstCapturedCount: Int,
    burstTargetCount: Int,
    focusIndicator: FocusIndicatorState?,
    isBypassingRaw: Boolean,
    isSimpleMode: Boolean = false,
    onUnlockAeAf: () -> Unit,
    onEnableMultiFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (frameLayout == null) return
    val haptics = LocalHapticFeedback.current
    val focusMode = cameraState.manualControls.focusMode
    val isCapturingBurst = burstTargetCount > 1
    val isScanning = cameraState.afState == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN ||
        cameraState.afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val containerW = constraints.maxWidth.toFloat()
        val containerH = constraints.maxHeight.toFloat()

        val fLeftPx = frameLayout.frameLeft * containerW
        val fTopPx = frameLayout.frameTop * containerH
        val fWidthPx = frameLayout.frameWidth * containerW
        val fHeightPx = frameLayout.frameHeight * containerH

        val frameWidthDp = with(density) { fWidthPx.toDp() }
        val frameHeightDp = with(density) { fHeightPx.toDp() }

        // Frame border, optional rule-of-thirds grid, and metering guide reticle
        Canvas(modifier = Modifier.fillMaxSize()) {
            val topLeft = Offset(fLeftPx, fTopPx)
            val frameSize = Size(fWidthPx, fHeightPx)
            if (showGrid) {
                val gridColor = Color(0x55F5F5F7)
                val strokeWidth = 0.75.dp.toPx()
                for (i in 1..2) {
                    val gx = fLeftPx + fWidthPx * (i / 3f)
                    val gy = fTopPx + fHeightPx * (i / 3f)
                    drawLine(
                        color = gridColor,
                        start = Offset(gx, fTopPx),
                        end = Offset(gx, fTopPx + fHeightPx),
                        strokeWidth = strokeWidth,
                    )
                    drawLine(
                        color = gridColor,
                        start = Offset(fLeftPx, gy),
                        end = Offset(fLeftPx + fWidthPx, gy),
                        strokeWidth = strokeWidth,
                    )
                }
            }

            if (!isSimpleMode && !isManualExposure) {
                val cx = fLeftPx + fWidthPx * 0.5f
                val cy = fTopPx + fHeightPx * 0.5f
                when (meteringMode) {
                    MeteringMode.CENTER -> {
                        drawCircle(
                            color = Color(0x40F5F5F7),
                            radius = 36.dp.toPx(),
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.dp.toPx()),
                        )
                    }
                    MeteringMode.SPOT -> {
                        if (focusIndicator == null) {
                            drawCircle(
                                color = Color(0xB3E5A952),
                                radius = 9.dp.toPx(),
                                center = Offset(cx, cy),
                                style = Stroke(width = 1.25.dp.toPx()),
                            )
                            drawCircle(
                                color = RawFilmColors.AmberAccent,
                                radius = 2.dp.toPx(),
                                center = Offset(cx, cy),
                            )
                        }
                    }
                    MeteringMode.MULTI -> Unit
                }
            }

            drawRect(
                color = if (isCapturingBurst) RawFilmColors.AmberAccent else Color(0x28F5F5F7),
                topLeft = topLeft,
                size = frameSize,
                style = Stroke(width = if (isCapturingBurst) 2.5.dp.toPx() else 0.75.dp.toPx()),
            )
        }

        // Frame-anchored HUD badges
        Box(
            modifier = Modifier
                .offset { IntOffset(fLeftPx.roundToInt(), fTopPx.roundToInt()) }
                .size(frameWidthDp, frameHeightDp),
        ) {
            val meta = cameraState.latestMetadata
            if (!isSimpleMode && meta != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x990D0D0F))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val isoLabel = if (meta.iso > 0) "ISO ${meta.iso}" else "ISO --"
                    val ssLabel = ManualControlUtils.formatShutterSpeed(meta.exposureTimeNs)
                    val apLabel = String.format(Locale.US, "f/%.1f", meta.aperture)
                    val wbLabel = "${meta.estimatedCctKelvin.toInt()}K"
                    Text(
                        text = "$isoLabel  $ssLabel  $apLabel  $wbLabel",
                        style = RawFilmMonoStyle.copy(
                            color = if (isManualExposure) {
                                RawFilmColors.AmberAccent
                            } else {
                                RawFilmColors.TextPrimary
                            },
                            fontSize = 11.5.sp,
                        ),
                    )
                }
            }

            if (showHistogram && cameraState.histogram != null) {
                LiveHistogramCard(
                    histogram = cameraState.histogram,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                )
            }

            // Hold-still burst progress banner (active strictly while camera grabs burst frames)
            AnimatedVisibility(
                visible = isCapturingBurst,
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(160)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 44.dp),
            ) {
                val targetProgress = if (burstTargetCount > 1) {
                    (burstCapturedCount.toFloat() / burstTargetCount).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val smoothProgress by animateFloatAsState(
                    targetValue = targetProgress,
                    animationSpec = tween(120),
                    label = "burstBannerProgress",
                )
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xE80D0D0F))
                        .border(1.dp, RawFilmColors.AmberAccent, RoundedCornerShape(14.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "HOLD STILL · $burstCapturedCount / $burstTargetCount",
                        style = RawFilmMonoStyle.copy(
                            color = RawFilmColors.AmberAccent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                        ),
                    )
                    Box(
                        modifier = Modifier
                            .width(136.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x40F5F5F7)),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(136.dp * smoothProgress)
                                .height(4.dp)
                                .clip(RoundedCornerShape(50))
                                .background(RawFilmColors.AmberAccent),
                        )
                    }
                }
            }

            // Top-center status pill: FOCUSING… or AE/AF LOCK (hidden while capturing burst)
            val showLockChip = cameraState.manualControls.aeAfLocked
            AnimatedVisibility(
                visible = !isCapturingBurst && (showLockChip || (isScanning && focusMode == FocusMode.TAP_AF)),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 42.dp),
            ) {
                if (showLockChip) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(RawFilmColors.AmberAccent)
                            .clickable { onUnlockAeAf() }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "AE/AF Locked",
                            tint = RawFilmColors.TrueBlack,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = if (isScanning) "FOCUSING…" else "AE/AF LOCK · TAP",
                            style = RawFilmMonoStyle.copy(
                                color = RawFilmColors.TrueBlack,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                            ),
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xC80D0D0F))
                            .border(0.75.dp, Color(0x88F5F5F7), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "FOCUSING…",
                            style = RawFilmMonoStyle.copy(
                                color = RawFilmColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 10.sp,
                            ),
                        )
                    }
                }
            }

            if (isBypassingRaw) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 62.dp)
                        .clip(RoundedCornerShape(50))
                        .background(RawFilmColors.AmberAccent)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "LINEAR RAW BYPASS",
                        style = RawFilmMonoStyle.copy(
                            color = RawFilmColors.TrueBlack,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                        ),
                    )
                }
            }

            // Easy-access Multi-Focus button anchored above the floating viewfinder controls (Pro mode only)
            if (!isSimpleMode) {
                val needsMultiReset = focusMode != FocusMode.MULTI_AF || cameraState.manualControls.aeAfLocked
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 10.dp, bottom = 62.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (needsMultiReset) Color(0xE0141418) else Color(0x880D0D0F))
                        .border(
                            width = 0.75.dp,
                            color = if (needsMultiReset) RawFilmColors.AmberAccent else Color(0x44F5F5F7),
                            shape = RoundedCornerShape(50),
                        )
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onEnableMultiFocus()
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (needsMultiReset) {
                        Icon(
                            imageVector = Icons.Rounded.CenterFocusWeak,
                            contentDescription = "Switch to Multi Focus",
                            tint = RawFilmColors.AmberAccent,
                            modifier = Modifier.size(15.dp),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(RawFilmColors.AmberAccent),
                        )
                    }
                    Text(
                        text = "MULTI AF",
                        style = RawFilmMonoStyle.copy(
                            color = if (needsMultiReset) RawFilmColors.AmberAccent else RawFilmColors.TextSecondary,
                            fontWeight = if (needsMultiReset) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 11.sp,
                        ),
                    )
                }
            }

            if (showDebugHud) {
                val lens = cameraState.activeLens
                val bayer = meta?.let { RawCameraProbe.bayerName(it.bayerPattern) } ?: lens?.bayerPatternName ?: "--"
                val sizeStr = meta?.let { "${it.sensorWidth}×${it.sensorHeight}" } ?: "--"
                val blStr = meta?.blackLevel?.joinToString(",") { it.toInt().toString() } ?: "--"
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 10.dp, bottom = 62.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xB80D0D0F))
                        .border(0.5.dp, RawFilmColors.BorderSubtle, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "CAM %s · %s · %s · C %.1f / GL %.1f fps",
                            lens?.id ?: "--",
                            bayer,
                            sizeStr,
                            cameraState.cameraFps,
                            glFps,
                        ),
                        style = RawFilmMonoStyle.copy(fontSize = 9.sp, color = RawFilmColors.AmberAccent),
                    )
                    Text(
                        text = "BL [$blStr] WL ${meta?.whiteLevel?.toInt() ?: "--"} " +
                            "FD ${ManualControlUtils.formatFocusDistance(cameraState.liveFocusDistance)} · " +
                            "NR ${if (noiseReductionLevel <= 0) "OFF" else noiseReductionLevel}",
                        style = RawFilmMonoStyle.copy(fontSize = 9.sp, color = RawFilmColors.TextSecondary),
                    )
                }
            }
        }

        // Animated tap-to-focus / AE lock ring with live status label
        if (focusIndicator != null) {
            FocusRingOverlay(
                indicator = focusIndicator,
                afState = cameraState.afState,
                containerW = containerW,
                containerH = containerH,
            )
        }
    }
}

@Composable
private fun FocusRingOverlay(
    indicator: FocusIndicatorState,
    afState: Int,
    containerW: Float,
    containerH: Float,
) {
    val haptics = LocalHapticFeedback.current
    val isScanning = afState == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN ||
        afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN
    val isLockedSuccess = afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
        afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED
    val isFailed = afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED

    var wasScanning by remember(indicator.triggerId) { mutableStateOf(false) }
    LaunchedEffect(indicator.triggerId, isScanning, isLockedSuccess) {
        if (isScanning) {
            wasScanning = true
        } else if (wasScanning && isLockedSuccess) {
            wasScanning = false
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    var visible by remember(indicator.triggerId) { mutableStateOf(true) }
    LaunchedEffect(indicator.triggerId, indicator.isLocked, isScanning) {
        visible = true
        // Wait until focusing completes before starting auto-fade timer.
        if (!indicator.isLocked && !isScanning) {
            delay(2200L)
            visible = false
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "focusPulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "focusPulseScale",
    )

    val settleScale by animateFloatAsState(
        targetValue = if (visible) 1f else 1.22f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 450f),
        label = "focusRingScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        label = "focusRingAlpha",
    )

    val ringColor = when {
        isFailed && !indicator.isLocked -> RawFilmColors.ErrorRed
        isScanning -> RawFilmColors.TextPrimary
        isLockedSuccess || indicator.isLocked -> RawFilmColors.AmberAccent
        else -> RawFilmColors.TextPrimary
    }

    val statusLabel = when {
        isScanning -> "FOCUSING…"
        isFailed -> "NO LOCK"
        indicator.isLocked -> "AE/AF LOCK"
        isLockedSuccess -> "FOCUSED"
        else -> "FOCUSING…"
    }

    val ringSizeDp = 58.dp
    val ringPx = with(LocalDensity.current) { ringSizeDp.toPx() }
    val xPx = (indicator.normX * containerW - ringPx / 2f).roundToInt()
    val yPx = (indicator.normY * containerH - ringPx / 2f).roundToInt()

    Column(
        modifier = Modifier
            .offset { IntOffset(xPx, yPx) }
            .scale(if (isScanning) pulseScale else settleScale)
            .alpha(alpha),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(ringSizeDp)
                .border(1.5.dp, ringColor, RoundedCornerShape(8.dp)),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val midX = size.width / 2f
                val midY = size.height / 2f
                val tick = 5.dp.toPx()
                val stroke = 1.2.dp.toPx()
                drawLine(ringColor, Offset(midX, 0f), Offset(midX, tick), stroke)
                drawLine(ringColor, Offset(midX, size.height - tick), Offset(midX, size.height), stroke)
                drawLine(ringColor, Offset(0f, midY), Offset(tick, midY), stroke)
                drawLine(ringColor, Offset(size.width - tick, midY), Offset(size.width, midY), stroke)
            }
        }
        Row(
            modifier = Modifier
                .padding(top = 4.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0xC80D0D0F))
                .border(0.5.dp, ringColor.copy(alpha = 0.7f), RoundedCornerShape(50))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (indicator.isLocked && !isScanning) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = ringColor,
                    modifier = Modifier.size(9.dp),
                )
            }
            Text(
                text = statusLabel,
                style = RawFilmMonoStyle.copy(
                    color = ringColor,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
    }
}

@Composable
private fun LiveHistogramCard(
    histogram: HistogramData,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .width(104.dp)
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0x990D0D0F))
            .border(0.5.dp, RawFilmColors.BorderSubtle, RoundedCornerShape(8.dp))
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val bins = histogram.bins
            if (bins.isEmpty()) return@Canvas
            val w = size.width
            val h = size.height
            val stepX = w / (bins.size - 1).coerceAtLeast(1)

            val path = Path().apply {
                moveTo(0f, h)
                bins.forEachIndexed { idx, v ->
                    val x = idx * stepX
                    val y = h - (v.coerceIn(0f, 1f) * h)
                    lineTo(x, y)
                }
                lineTo(w, h)
                close()
            }
            drawPath(path = path, color = Color(0x88F5F5F7))

            val strokePath = Path().apply {
                bins.forEachIndexed { idx, v ->
                    val x = idx * stepX
                    val y = h - (v.coerceIn(0f, 1f) * h)
                    if (idx == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
            drawPath(path = strokePath, color = RawFilmColors.TextPrimary, style = Stroke(width = 1.dp.toPx()))

            if (histogram.highlightClipRatio > 0.01f) {
                drawRect(
                    color = RawFilmColors.AmberAccent,
                    topLeft = Offset(w - 2.dp.toPx(), 0f),
                    size = Size(2.dp.toPx(), h),
                )
            }
        }
    }
}
