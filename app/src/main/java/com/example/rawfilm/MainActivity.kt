package com.example.rawfilm

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.camera2.CameraManager
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.view.OrientationEventListener
import android.view.Surface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.example.rawfilm.camera.AspectRatioMode
import com.example.rawfilm.camera.BurstStackMode
import com.example.rawfilm.camera.Camera2RawController
import com.example.rawfilm.camera.CameraMode
import com.example.rawfilm.camera.RawCameraProbe
import com.example.rawfilm.camera.RawFrameBufferPool
import com.example.rawfilm.camera.SaveFormat
import com.example.rawfilm.pipeline.RawPreviewRenderer
import com.example.rawfilm.pipeline.ViewfinderFrameLayout
import com.example.rawfilm.recipes.RecipeRepository
import com.example.rawfilm.storage.CapturePipelineWorker
import com.example.rawfilm.storage.CapturedShot
import com.example.rawfilm.ui.CameraScreen
import com.example.rawfilm.ui.theme.RawFilmTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class MainActivity : ComponentActivity() {

    private val framePool = RawFrameBufferPool()
    private val glSurfaceViewRef = AtomicReference<GLSurfaceView?>(null)
    private val hasCameraPermissionFlow = MutableStateFlow(false)
    private val glFpsFlow = MutableStateFlow(0f)
    private val frameLayoutFlow = MutableStateFlow<ViewfinderFrameLayout?>(null)

    private val lockedAspectRatio = AspectRatioMode.RATIO_4_3
    private val saveFormatFlow = MutableStateFlow(SaveFormat.JPG_DNG)
    private val showGridFlow = MutableStateFlow(true)
    private val showHistogramFlow = MutableStateFlow(false)
    private val showZebraFlow = MutableStateFlow(false)
    private val showDebugHudFlow = MutableStateFlow(false)
    private val burstStackModeFlow = MutableStateFlow(BurstStackMode.BURST_6)
    private val noiseReductionFlow = MutableStateFlow(3)
    private val cameraModeFlow = MutableStateFlow(CameraMode.PRO)
    private val recipeStrengthFlow = MutableStateFlow(1f)
    private val isBypassingRawFlow = MutableStateFlow(false)
    private val captureDeviceRotationDeg = AtomicInteger(0)

    private lateinit var recipeRepository: RecipeRepository
    private lateinit var cameraController: Camera2RawController
    private lateinit var previewRenderer: RawPreviewRenderer
    private lateinit var captureWorker: CapturePipelineWorker
    private var orientationListener: OrientationEventListener? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermissionFlow.value = granted
        if (granted) {
            cameraController.start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prefs = getSharedPreferences(RecipeRepository.PREFS_NAME, Context.MODE_PRIVATE)
        burstStackModeFlow.value = BurstStackMode.fromFrameCount(prefs.getInt(PREF_BURST_STACK_FRAMES, 6))
        noiseReductionFlow.value = prefs.getInt(RecipeRepository.PREF_NOISE_REDUCTION_LEVEL, 3).coerceIn(0, 10)
        cameraModeFlow.value = CameraMode.fromName(prefs.getString(PREF_CAMERA_MODE, CameraMode.PRO.name))
        recipeStrengthFlow.value = prefs.getFloat(PREF_RECIPE_STRENGTH, 1f).coerceIn(0f, 1f)
        recipeRepository = RecipeRepository.fromContext(applicationContext)
        val cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val discoveredLenses = RawCameraProbe.scan(cameraManager)

        captureWorker = CapturePipelineWorker(
            context = applicationContext,
            assets = assets,
            cameraManager = cameraManager,
        )
        captureWorker.refreshGallery()

        cameraController = Camera2RawController(
            context = applicationContext,
            cameraManager = cameraManager,
            framePool = framePool,
            onNewFrameAvailable = {
                glSurfaceViewRef.get()?.requestRender()
            },
        )
        cameraController.initializeLenses(discoveredLenses)

        previewRenderer = RawPreviewRenderer(
            assets = assets,
            framePool = framePool,
            displayRotationProvider = { currentDisplayRotationDegrees() },
            onGlFpsUpdated = { fps ->
                glFpsFlow.value = fps
            },
            onFrameLayoutUpdated = { layout ->
                frameLayoutFlow.value = layout
            },
        )
        previewRenderer.setRecipe(recipeRepository.state.value.currentRecipe)
        previewRenderer.setStageFlags(recipeRepository.state.value.stageFlags)
        previewRenderer.setNoiseReductionLevel(noiseReductionFlow.value)
        previewRenderer.setRecipeStrength(recipeStrengthFlow.value)

        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                val snapped = when {
                    orientation in 45..134 -> 270
                    orientation in 135..224 -> 180
                    orientation in 225..314 -> 90
                    else -> 0
                }
                captureDeviceRotationDeg.set(snapped)
            }
        }

        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        hasCameraPermissionFlow.value = granted
        if (!granted) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }

        setContent {
            RawFilmTheme {
                val cameraState by cameraController.uiState.collectAsState()
                val recipeState by recipeRepository.state.collectAsState()
                val captureState by captureWorker.state.collectAsState()
                val glFps by glFpsFlow.collectAsState()
                val frameLayout by frameLayoutFlow.collectAsState()
                val hasPermission by hasCameraPermissionFlow.collectAsState()
                val saveFormat by saveFormatFlow.collectAsState()
                val showGrid by showGridFlow.collectAsState()
                val showHistogram by showHistogramFlow.collectAsState()
                val showZebra by showZebraFlow.collectAsState()
                val showDebugHud by showDebugHudFlow.collectAsState()
                val burstStackMode by burstStackModeFlow.collectAsState()
                val noiseReductionLevel by noiseReductionFlow.collectAsState()
                val cameraMode by cameraModeFlow.collectAsState()
                val recipeStrength by recipeStrengthFlow.collectAsState()
                val isBypassingRaw by isBypassingRawFlow.collectAsState()

                CameraScreen(
                    cameraState = cameraState,
                    recipeState = recipeState,
                    captureState = captureState,
                    glFps = glFps,
                    frameLayout = frameLayout,
                    hasCameraPermission = hasPermission,
                    saveFormat = saveFormat,
                    cameraMode = cameraMode,
                    recipeStrength = recipeStrength,
                    showGrid = showGrid,
                    showHistogram = showHistogram,
                    showZebra = showZebra,
                    showDebugHud = showDebugHud,
                    burstStackMode = burstStackMode,
                    noiseReductionLevel = noiseReductionLevel,
                    isBypassingRaw = isBypassingRaw,
                    renderer = previewRenderer,
                    onRequestPermission = {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                    onSelectLens = { lens ->
                        cameraController.switchLens(lens)
                    },
                    onToggleSaveFormat = {
                        saveFormatFlow.value = saveFormatFlow.value.toggled()
                    },
                    onSelectSaveFormat = { format ->
                        saveFormatFlow.value = format
                    },
                    onSelectCameraMode = { mode ->
                        cameraModeFlow.value = mode
                        getSharedPreferences(RecipeRepository.PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putString(PREF_CAMERA_MODE, mode.name)
                            .apply()
                        if (mode == CameraMode.SIMPLE) {
                            cameraController.resetAutoExposure()
                            cameraController.setEvSteps(0)
                            cameraController.unlockAeAf()
                        }
                    },
                    onRecipeStrengthChanged = { strength ->
                        val clamped = strength.coerceIn(0f, 1f)
                        recipeStrengthFlow.value = clamped
                        getSharedPreferences(RecipeRepository.PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putFloat(PREF_RECIPE_STRENGTH, clamped)
                            .apply()
                        previewRenderer.setRecipeStrength(clamped)
                        glSurfaceViewRef.get()?.requestRender()
                    },
                    onSelectMeteringMode = { mode ->
                        cameraController.setMeteringMode(mode)
                    },
                    onSelectBurstStackMode = { mode ->
                        burstStackModeFlow.value = mode
                        getSharedPreferences(RecipeRepository.PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putInt(PREF_BURST_STACK_FRAMES, mode.frameCount)
                            .apply()
                    },
                    onNoiseReductionChanged = { level ->
                        val clamped = level.coerceIn(0, 10)
                        noiseReductionFlow.value = clamped
                        getSharedPreferences(RecipeRepository.PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putInt(RecipeRepository.PREF_NOISE_REDUCTION_LEVEL, clamped)
                            .apply()
                        previewRenderer.setNoiseReductionLevel(clamped)
                        glSurfaceViewRef.get()?.requestRender()
                    },
                    onToggleGrid = { showGridFlow.value = it },
                    onToggleHistogram = {
                        showHistogramFlow.value = it
                        cameraController.setHistogramEnabled(it)
                    },
                    onToggleZebra = {
                        showZebraFlow.value = it
                        previewRenderer.setShowZebra(it)
                        glSurfaceViewRef.get()?.requestRender()
                    },
                    onToggleDebugHud = { showDebugHudFlow.value = it },
                    onEvStepsChanged = { cameraController.setEvSteps(it) },
                    onIsoChanged = { cameraController.setManualIso(it) },
                    onShutterChanged = { cameraController.setManualShutterNs(it) },
                    onFocusDioptersChanged = { cameraController.setManualFocus(it) },
                    onResetAutoExposure = { cameraController.resetAutoExposure() },
                    onEnableMultiFocus = { cameraController.unlockAeAf() },
                    onTapToFocus = { sx, sy, lockAeAf ->
                        cameraController.triggerTapToFocus(sx, sy, lockAeAf)
                    },
                    onUnlockAeAf = { cameraController.unlockAeAf() },
                    onBypassChanged = { bypass ->
                        isBypassingRawFlow.value = bypass
                        previewRenderer.setBypassRecipe(bypass)
                        glSurfaceViewRef.get()?.requestRender()
                    },
                    onSelectRecipe = { recipe ->
                        recipeRepository.selectRecipe(recipe.id)
                        previewRenderer.setRecipe(recipeRepository.state.value.currentRecipe)
                        glSurfaceViewRef.get()?.requestRender()
                    },
                    onStepRecipe = { delta ->
                        recipeRepository.stepRecipe(delta)
                        previewRenderer.setRecipe(recipeRepository.state.value.currentRecipe)
                        glSurfaceViewRef.get()?.requestRender()
                    },
                    onUpdateRecipe = { transform ->
                        recipeRepository.updateCurrentRecipe(transform)
                        previewRenderer.setRecipe(recipeRepository.state.value.currentRecipe)
                        glSurfaceViewRef.get()?.requestRender()
                    },
                    onToggleStage = { transform ->
                        recipeRepository.toggleStage(transform)
                        previewRenderer.setStageFlags(recipeRepository.state.value.stageFlags)
                        glSurfaceViewRef.get()?.requestRender()
                    },
                    onSaveRecipe = {
                        recipeRepository.saveCurrentRecipe()
                    },
                    onResetRecipe = {
                        val outcome = recipeRepository.resetToDefault()
                        previewRenderer.setRecipe(recipeRepository.state.value.currentRecipe)
                        glSurfaceViewRef.get()?.requestRender()
                        outcome
                    },
                    onCopyRecipeJson = {
                        val json = recipeRepository.exportCurrentRecipeJson()
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("RawFilm Recipe JSON", json))
                    },
                    onShareRecipeJson = {
                        val json = recipeRepository.exportCurrentRecipeJson()
                        val name = recipeRepository.state.value.currentRecipe.name
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_SUBJECT, "$name.json")
                            putExtra(Intent.EXTRA_TEXT, json)
                        }
                        startActivity(Intent.createChooser(sendIntent, "Export Recipe JSON"))
                    },
                    onCapturePhoto = {
                        val snapshotAspect = lockedAspectRatio
                        val snapshotFormat = saveFormatFlow.value
                        val snapshotRecipe = recipeRepository.state.value.currentRecipe
                        val snapshotStages = recipeRepository.state.value.stageFlags
                        val snapshotNr = noiseReductionFlow.value
                        val snapshotStrength = recipeStrengthFlow.value
                        val snapshotFrames = burstStackModeFlow.value.frameCount
                        val snapshotRot = captureDeviceRotationDeg.get()
                        cameraController.captureStillFrame(
                            burstFrameCount = snapshotFrames,
                            onProgress = { captured, total ->
                                captureWorker.updateBurstProgress(captured, total)
                            },
                            onCaptured = { captureData ->
                                captureWorker.clearBurstProgress(completedBurst = captureData.frameCount > 1)
                                captureWorker.enqueueCapture(
                                    captureData = captureData,
                                    displayRotationDeg = snapshotRot,
                                    aspectRatio = snapshotAspect,
                                    saveFormat = snapshotFormat,
                                    recipe = snapshotRecipe,
                                    stageFlags = snapshotStages,
                                    noiseReductionLevel = snapshotNr,
                                    recipeStrength = snapshotStrength,
                                )
                            },
                            onError = { msg ->
                                captureWorker.clearBurstProgress(completedBurst = false)
                                captureWorker.reportError(msg)
                            },
                        )
                    },
                    onRefreshGallery = {
                        captureWorker.refreshGallery()
                    },
                    onDeleteShot = { shot: CapturedShot ->
                        captureWorker.deleteShot(shot)
                    },
                    onSaveEditedShot = { shot, editRecipe, stageFlags, nrLevel, strength, onComplete ->
                        captureWorker.saveEditedShot(
                            sourceShot = shot,
                            editRecipe = editRecipe,
                            stageFlags = stageFlags,
                            noiseReductionLevel = nrLevel,
                            recipeStrength = strength,
                            onComplete = onComplete,
                        )
                    },
                    onSurfaceViewCreated = { view ->
                        glSurfaceViewRef.set(view)
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        orientationListener?.enable()
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        hasCameraPermissionFlow.value = granted
        if (granted) {
            cameraController.start()
        }
    }

    override fun onPause() {
        orientationListener?.disable()
        cameraController.stop()
        super.onPause()
    }

    override fun onDestroy() {
        val glView = glSurfaceViewRef.getAndSet(null)
        glView?.queueEvent {
            previewRenderer.release()
        }
        cameraController.release()
        captureWorker.release()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun currentDisplayRotationDegrees(): Int {
        val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display.rotation
        } else {
            windowManager.defaultDisplay.rotation
        }
        return when (rotation) {
            Surface.ROTATION_0 -> 0
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
    }

    companion object {
        private const val PREF_BURST_STACK_FRAMES = "burst_stack_frames"
        private const val PREF_CAMERA_MODE = "camera_mode"
        private const val PREF_RECIPE_STRENGTH = "recipe_strength"
    }
}
