package com.example.rawfilm.ui

import android.opengl.GLSurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.rawfilm.camera.BurstStackMode
import com.example.rawfilm.camera.CameraMode
import com.example.rawfilm.camera.CameraUiState
import com.example.rawfilm.camera.FocusIndicatorState
import com.example.rawfilm.camera.ManualDialTab
import com.example.rawfilm.camera.MeteringMode
import com.example.rawfilm.camera.RawLensInfo
import com.example.rawfilm.camera.SaveFormat
import com.example.rawfilm.pipeline.RawPreviewRenderer
import com.example.rawfilm.pipeline.ViewfinderFrameLayout
import com.example.rawfilm.pipeline.ViewfinderGeometry
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.recipes.PipelineStageFlags
import com.example.rawfilm.recipes.RecipeRegistryState
import com.example.rawfilm.recipes.RecipeResetOutcome
import com.example.rawfilm.storage.CaptureWorkerState
import com.example.rawfilm.storage.CapturedShot
import com.example.rawfilm.ui.components.BottomControlDeck
import com.example.rawfilm.ui.components.RecipeTweakSheet
import com.example.rawfilm.ui.components.TopBarPills
import com.example.rawfilm.ui.components.ViewfinderBottomControls
import com.example.rawfilm.ui.components.ViewfinderOverlays
import com.example.rawfilm.ui.theme.RawFilmColors
import com.example.rawfilm.ui.theme.RawFilmMonoStyle
import kotlinx.coroutines.delay

@Composable
fun CameraScreen(
    cameraState: CameraUiState,
    recipeState: RecipeRegistryState,
    captureState: CaptureWorkerState,
    glFps: Float,
    frameLayout: ViewfinderFrameLayout?,
    hasCameraPermission: Boolean,
    saveFormat: SaveFormat,
    cameraMode: CameraMode,
    recipeStrength: Float,
    showGrid: Boolean,
    showHistogram: Boolean,
    showZebra: Boolean,
    showDebugHud: Boolean,
    burstStackMode: BurstStackMode,
    noiseReductionLevel: Int,
    isBypassingRaw: Boolean,
    renderer: RawPreviewRenderer,
    onRequestPermission: () -> Unit,
    onSelectLens: (RawLensInfo) -> Unit,
    onToggleSaveFormat: () -> Unit,
    onSelectSaveFormat: (SaveFormat) -> Unit,
    onSelectCameraMode: (CameraMode) -> Unit,
    onRecipeStrengthChanged: (Float) -> Unit,
    onSelectMeteringMode: (MeteringMode) -> Unit,
    onSelectBurstStackMode: (BurstStackMode) -> Unit,
    onNoiseReductionChanged: (Int) -> Unit,
    onToggleGrid: (Boolean) -> Unit,
    onToggleHistogram: (Boolean) -> Unit,
    onToggleZebra: (Boolean) -> Unit,
    onToggleDebugHud: (Boolean) -> Unit,
    onEvStepsChanged: (Int) -> Unit,
    onIsoChanged: (Int) -> Unit,
    onShutterChanged: (Long) -> Unit,
    onFocusDioptersChanged: (Float) -> Unit,
    onResetAutoExposure: () -> Unit,
    onEnableMultiFocus: () -> Unit,
    onTapToFocus: (sensorNormX: Float, sensorNormY: Float, lockAeAf: Boolean) -> Unit,
    onUnlockAeAf: () -> Unit,
    onBypassChanged: (Boolean) -> Unit,
    onSelectRecipe: (FilmRecipe) -> Unit,
    onStepRecipe: (Int) -> Unit,
    onUpdateRecipe: ((FilmRecipe) -> FilmRecipe) -> Unit,
    onToggleStage: ((PipelineStageFlags) -> PipelineStageFlags) -> Unit,
    onSaveRecipe: () -> Unit,
    onResetRecipe: () -> RecipeResetOutcome,
    onCopyRecipeJson: () -> Unit,
    onShareRecipeJson: () -> Unit,
    onCapturePhoto: () -> Unit,
    onRefreshGallery: () -> Unit,
    onDeleteShot: (CapturedShot) -> Unit,
    onSaveEditedShot: (CapturedShot, FilmRecipe, PipelineStageFlags, Int, Float, (Boolean, CapturedShot?) -> Unit) -> Unit,
    onSurfaceViewCreated: (GLSurfaceView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var showSettings by remember { mutableStateOf(false) }
    var showLensPicker by remember { mutableStateOf(false) }
    var showRecipeStrip by remember { mutableStateOf(false) }
    var showTweakSheet by remember { mutableStateOf(false) }
    var showReviewScreen by remember { mutableStateOf(false) }
    // Collapsed by default: the manual ruler slider only appears when a dial pill is tapped.
    var activeDialTab by remember { mutableStateOf<ManualDialTab?>(null) }
    var focusIndicator by remember { mutableStateOf<FocusIndicatorState?>(null) }
    var nextTriggerId by remember { mutableLongStateOf(0L) }
    var statusToast by remember { mutableStateOf<String?>(null) }
    var toastSeq by remember { mutableLongStateOf(0L) }
    var showShutterBlink by remember { mutableStateOf(false) }
    var blinkSeq by remember { mutableLongStateOf(0L) }

    val latestFrameLayout by rememberUpdatedState(frameLayout)
    val meteringMode = cameraState.manualControls.meteringMode
    val isManualExposure = cameraState.manualControls.isManualExposure

    LaunchedEffect(toastSeq) {
        if (statusToast != null) {
            delay(2000L)
            statusToast = null
        }
    }

    LaunchedEffect(blinkSeq) {
        if (blinkSeq > 0L) {
            showShutterBlink = true
            delay(110L)
            showShutterBlink = false
        }
    }

    // Surface background capture worker completion/error messages cleanly.
    LaunchedEffect(captureState.eventSequence) {
        if (captureState.eventSequence > 0L && captureState.lastEventMessage != null) {
            statusToast = captureState.lastEventMessage
            toastSeq += 1L
        }
    }

    // Fire blink + haptic tick right when the final burst frame is captured (safe to move phone now).
    LaunchedEffect(captureState.burstCaptureCompletedSeq) {
        if (captureState.burstCaptureCompletedSeq > 0L) {
            blinkSeq += 1L
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    // Clear focus ring when switching lenses.
    LaunchedEffect(cameraState.activeLens?.id) {
        focusIndicator = null
    }

    fun showInfo(msg: String) {
        statusToast = msg
        toastSeq += 1L
    }

    fun handleSelectCameraMode(mode: CameraMode) {
        if (mode == CameraMode.SIMPLE) {
            activeDialTab = null
            focusIndicator = null
        }
        onSelectCameraMode(mode)
        showInfo("${mode.label} Mode")
    }

    fun dismissFloatingTrays(): Boolean {
        if (showTweakSheet || showSettings || activeDialTab != null || showRecipeStrip || showLensPicker) {
            showTweakSheet = false
            showSettings = false
            activeDialTab = null
            showRecipeStrip = false
            showLensPicker = false
            return true
        }
        return false
    }

    // Intercept system back button / gesture to close overlays in priority order before exiting app.
    BackHandler(
        enabled = showReviewScreen ||
            showTweakSheet ||
            showSettings ||
            activeDialTab != null ||
            showRecipeStrip ||
            showLensPicker,
    ) {
        when {
            showReviewScreen -> showReviewScreen = false
            showSettings -> showSettings = false
            showTweakSheet -> showTweakSheet = false
            activeDialTab != null -> activeDialTab = null
            showRecipeStrip -> showRecipeStrip = false
            showLensPicker -> showLensPicker = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(RawFilmColors.TrueBlack),
    ) {
        // Dedicated non-overlapping vertical layout: Slim TopBar | Viewfinder | Compact Bottom Deck.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
            TopBarPills(
                saveFormat = saveFormat,
                cameraMode = cameraMode,
                meteringMode = meteringMode,
                isManualExposure = isManualExposure,
                showSettings = showSettings,
                onToggleSaveFormat = onToggleSaveFormat,
                onSelectCameraMode = ::handleSelectCameraMode,
                onCycleMeteringMode = {
                    val next = meteringMode.next()
                    onSelectMeteringMode(next)
                    showInfo("Metering: ${next.fullLabel}")
                },
                onToggleSettings = {
                    val opening = !showSettings
                    showSettings = opening
                    if (opening) {
                        showTweakSheet = false
                        activeDialTab = null
                        showRecipeStrip = false
                        showLensPicker = false
                    }
                },
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                if (hasCameraPermission) {
                    RawViewfinderSurface(
                        renderer = renderer,
                        onSurfaceViewCreated = onSurfaceViewCreated,
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Tap-to-focus / AE-lock gesture layer shares exact bounds with GLSurfaceView.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onTap = { offset ->
                                        if (dismissFloatingTrays()) return@detectTapGestures
                                        val layout = latestFrameLayout ?: return@detectTapGestures
                                        val normX = offset.x / size.width.toFloat().coerceAtLeast(1f)
                                        val normY = offset.y / size.height.toFloat().coerceAtLeast(1f)
                                        val sensorPt = ViewfinderGeometry.screenTapToSensorNormalized(
                                            normX,
                                            normY,
                                            layout,
                                        ) ?: return@detectTapGestures
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        nextTriggerId += 1L
                                        focusIndicator = FocusIndicatorState(
                                            normX = normX,
                                            normY = normY,
                                            isLocked = false,
                                            afState = cameraState.afState,
                                            triggerId = nextTriggerId,
                                        )
                                        onTapToFocus(sensorPt.first, sensorPt.second, false)
                                    },
                                    onLongPress = { offset ->
                                        if (dismissFloatingTrays()) return@detectTapGestures
                                        val layout = latestFrameLayout ?: return@detectTapGestures
                                        val normX = offset.x / size.width.toFloat().coerceAtLeast(1f)
                                        val normY = offset.y / size.height.toFloat().coerceAtLeast(1f)
                                        val sensorPt = ViewfinderGeometry.screenTapToSensorNormalized(
                                            normX,
                                            normY,
                                            layout,
                                        ) ?: return@detectTapGestures
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        nextTriggerId += 1L
                                        focusIndicator = FocusIndicatorState(
                                            normX = normX,
                                            normY = normY,
                                            isLocked = true,
                                            afState = cameraState.afState,
                                            triggerId = nextTriggerId,
                                        )
                                        onTapToFocus(sensorPt.first, sensorPt.second, true)
                                    },
                                )
                            },
                    )

                    ViewfinderOverlays(
                        frameLayout = frameLayout,
                        cameraState = cameraState,
                        glFps = glFps,
                        meteringMode = meteringMode,
                        isManualExposure = isManualExposure,
                        showGrid = showGrid,
                        showHistogram = showHistogram,
                        showDebugHud = showDebugHud,
                        noiseReductionLevel = noiseReductionLevel,
                        burstCapturedCount = captureState.burstCapturedCount,
                        burstTargetCount = captureState.burstTargetCount,
                        focusIndicator = focusIndicator,
                        isBypassingRaw = isBypassingRaw,
                        isSimpleMode = cameraMode == CameraMode.SIMPLE,
                        onUnlockAeAf = {
                            focusIndicator = null
                            onUnlockAeAf()
                            showInfo("Multi AF active")
                        },
                        onEnableMultiFocus = {
                            focusIndicator = null
                            onEnableMultiFocus()
                            showInfo("Multi AF active")
                        },
                    )

                    // Brief shutter-blink feedback overlay on capture
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showShutterBlink,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x990D0D0F)),
                        )
                    }
                } else {
                    PermissionPrompt(
                        onRequestPermission = onRequestPermission,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(32.dp),
                    )
                }

                // Bottom-of-viewfinder stack: error/toast/stacking banners hovering cleanly above floating controls
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    cameraState.errorMessage?.let { errorMsg ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xD9381515))
                                .border(1.dp, RawFilmColors.ErrorRed, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = errorMsg,
                                style = RawFilmMonoStyle.copy(color = Color(0xFFFFD0D0)),
                            )
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = captureState.isMergingBurst && !captureState.isCapturingBurst,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xD8141418))
                                .border(0.75.dp, RawFilmColors.BorderSubtle, RoundedCornerShape(50))
                                .padding(horizontal = 13.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = "PROCESSING ${captureState.mergingFrameCount}×…",
                                style = RawFilmMonoStyle.copy(
                                    color = RawFilmColors.TextSecondary,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 10.sp,
                                ),
                            )
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = statusToast != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xEE18181C))
                                .border(0.75.dp, RawFilmColors.AmberAccent, RoundedCornerShape(50))
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = statusToast.orEmpty(),
                                style = RawFilmMonoStyle.copy(
                                    color = RawFilmColors.AmberAccent,
                                    fontSize = 10.sp,
                                ),
                            )
                        }
                    }

                    ViewfinderBottomControls(
                        lenses = cameraState.lenses,
                        activeLens = cameraState.activeLens,
                        recipes = recipeState.recipes,
                        activeRecipe = recipeState.currentRecipe,
                        isRecipeModified = recipeState.hasUnsavedChanges,
                        showLensPicker = showLensPicker,
                        showRecipeStrip = showRecipeStrip,
                        activeDialTab = if (cameraMode == CameraMode.SIMPLE) null else activeDialTab,
                        metadata = cameraState.latestMetadata,
                        controls = cameraState.manualControls,
                        isBypassingRaw = isBypassingRaw,
                        onToggleLensPicker = {
                            val opening = !showLensPicker
                            showLensPicker = opening
                            if (opening) {
                                showRecipeStrip = false
                                activeDialTab = null
                                showSettings = false
                                showTweakSheet = false
                            }
                        },
                        onSelectLens = { lens ->
                            showLensPicker = false
                            onSelectLens(lens)
                        },
                        onToggleRecipeStrip = {
                            val opening = !showRecipeStrip
                            showRecipeStrip = opening
                            if (opening) {
                                showLensPicker = false
                                activeDialTab = null
                                showSettings = false
                                showTweakSheet = false
                            }
                        },
                        onSelectRecipe = { recipe ->
                            onSelectRecipe(recipe)
                            showRecipeStrip = false
                            showInfo("${recipe.name}")
                        },
                        onStepRecipe = { delta ->
                            showRecipeStrip = false
                            showLensPicker = false
                            onStepRecipe(delta)
                        },
                        onCloseDial = { activeDialTab = null },
                        onEvStepsChanged = onEvStepsChanged,
                        onIsoChanged = onIsoChanged,
                        onShutterChanged = onShutterChanged,
                        onFocusDioptersChanged = { diopters ->
                            focusIndicator = null
                            onFocusDioptersChanged(diopters)
                        },
                        onResetAutoExposure = onResetAutoExposure,
                        onResetAutoFocus = {
                            focusIndicator = null
                            onEnableMultiFocus()
                            showInfo("Multi AF active")
                        },
                        onBypassChanged = onBypassChanged,
                    )
                }
            }

            BottomControlDeck(
                cameraMode = cameraMode,
                recipeStrength = recipeStrength,
                activeRecipe = recipeState.currentRecipe,
                isProcessingCapture = captureState.isProcessing,
                isCapturingBurst = captureState.isCapturingBurst,
                burstProgress = captureState.burstCaptureProgress,
                latestThumbnail = captureState.latestThumbnail,
                activeDialTab = if (cameraMode == CameraMode.SIMPLE) null else activeDialTab,
                lens = cameraState.activeLens,
                metadata = cameraState.latestMetadata,
                controls = cameraState.manualControls,
                onRecipeStrengthChanged = onRecipeStrengthChanged,
                onToggleDialTab = { tab ->
                    val next = if (activeDialTab == tab) null else tab
                    activeDialTab = next
                    if (next != null) {
                        showRecipeStrip = false
                        showLensPicker = false
                        showSettings = false
                        showTweakSheet = false
                    }
                },
                onThumbnailClick = {
                    showReviewScreen = true
                },
                onShutterClick = {
                    if (captureState.isCapturingBurst) return@BottomControlDeck
                    if (burstStackMode == BurstStackMode.OFF) {
                        blinkSeq += 1L
                    }
                    onCapturePhoto()
                },
            )
        }

        // Full-page Settings screen
        AnimatedVisibility(
            visible = showSettings,
            enter = slideInHorizontally { it / 3 } + fadeIn(),
            exit = slideOutHorizontally { it / 3 } + fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            SettingsScreen(
                activeRecipe = recipeState.currentRecipe,
                hasUnsavedRecipeChanges = recipeState.hasUnsavedChanges,
                saveFormat = saveFormat,
                cameraMode = cameraMode,
                meteringMode = meteringMode,
                isManualExposure = isManualExposure,
                burstStackMode = burstStackMode,
                noiseReductionLevel = noiseReductionLevel,
                showGrid = showGrid,
                showHistogram = showHistogram,
                showZebra = showZebra,
                showDebugHud = showDebugHud,
                onOpenEditRecipe = {
                    showSettings = false
                    showTweakSheet = true
                },
                onSelectSaveFormat = onSelectSaveFormat,
                onSelectCameraMode = ::handleSelectCameraMode,
                onSelectMeteringMode = { mode ->
                    onSelectMeteringMode(mode)
                    showInfo("Metering: ${mode.fullLabel}")
                },
                onSelectBurstStackMode = { mode ->
                    onSelectBurstStackMode(mode)
                    showInfo(if (mode == BurstStackMode.OFF) "Stacking: OFF" else "Stacking: ${mode.label}")
                },
                onNoiseReductionChanged = onNoiseReductionChanged,
                onToggleGrid = onToggleGrid,
                onToggleHistogram = onToggleHistogram,
                onToggleZebra = onToggleZebra,
                onToggleDebugHud = onToggleDebugHud,
                onBack = { showSettings = false },
            )
        }

        // Transparent outside-tap catcher: dismisses RecipeTweakSheet without dimming or focusing.
        if (showTweakSheet) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { showTweakSheet = false })
                    },
            )
        }

        // Semi-transparent live Recipe Tweak Sheet with NO dimming scrim so the viewfinder stays bright.
        AnimatedVisibility(
            visible = showTweakSheet,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            RecipeTweakSheet(
                recipe = recipeState.currentRecipe,
                hasUnsavedChanges = recipeState.hasUnsavedChanges,
                hasSavedOverride = recipeState.hasSavedOverride,
                canReset = recipeState.canReset,
                stageFlags = recipeState.stageFlags,
                noiseReductionLevel = noiseReductionLevel,
                isBypassingRaw = isBypassingRaw,
                onBypassChanged = onBypassChanged,
                onNoiseReductionChanged = onNoiseReductionChanged,
                onUpdateRecipe = onUpdateRecipe,
                onToggleStage = onToggleStage,
                onSave = {
                    onSaveRecipe()
                    showInfo("Saved ${recipeState.currentRecipe.name}")
                },
                onReset = {
                    when (onResetRecipe()) {
                        RecipeResetOutcome.REVERTED_UNSAVED -> showInfo("Reverted unsaved changes")
                        RecipeResetOutcome.RESET_TO_FACTORY -> showInfo("Reset to factory default")
                        RecipeResetOutcome.NO_CHANGE -> Unit
                    }
                },
                onCopyJson = {
                    onCopyRecipeJson()
                    showInfo("Recipe JSON copied")
                },
                onShareJson = onShareRecipeJson,
                onClose = { showTweakSheet = false },
            )
        }

        // Full-screen Minimal Shot Review viewer
        AnimatedVisibility(
            visible = showReviewScreen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            ShotReviewScreen(
                shots = captureState.shots,
                recipes = recipeState.recipes,
                isLoadingGallery = captureState.isLoadingGallery,
                isSavingEdit = captureState.isSavingEdit,
                onRefreshGallery = onRefreshGallery,
                onBack = { showReviewScreen = false },
                onDeleteShot = onDeleteShot,
                onSaveEditedShot = onSaveEditedShot,
            )
        }
    }
}

@Composable
private fun PermissionPrompt(
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(RawFilmColors.SurfacePanel)
            .border(0.75.dp, RawFilmColors.BorderSubtle, RoundedCornerShape(16.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Camera Access Required",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "RawFilm needs camera permission to probe RAW_SENSOR capabilities and render the live Bayer stream.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onRequestPermission,
            colors = ButtonDefaults.buttonColors(
                containerColor = RawFilmColors.AmberAccent,
                contentColor = RawFilmColors.TrueBlack,
            ),
        ) {
            Text(text = "Grant Camera Permission", fontWeight = FontWeight.SemiBold)
        }
    }
}
