package com.example.rawfilm.camera

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class CameraStreamStatus {
    IDLE,
    OPENING,
    STREAMING,
    ERROR,
}

data class BurstRawFrame(
    val rawBytes: ByteBuffer,
    val metadata: RawFrameMetadata,
)

data class StillCaptureData(
    val frames: List<BurstRawFrame>,
    val captureResult: CaptureResult?,
    val characteristicsCameraId: String,
) {
    val referenceFrame: BurstRawFrame get() = frames.first()
    val rawBytes: ByteBuffer get() = referenceFrame.rawBytes
    val metadata: RawFrameMetadata get() = referenceFrame.metadata
    val frameCount: Int get() = frames.size
}

data class CameraUiState(
    val lenses: List<RawLensInfo> = emptyList(),
    val activeLens: RawLensInfo? = null,
    val status: CameraStreamStatus = CameraStreamStatus.IDLE,
    val cameraFps: Float = 0f,
    val latestMetadata: RawFrameMetadata? = null,
    val manualControls: ManualControlState = ManualControlState(),
    val liveFocusDistance: Float = 0f,
    val afState: Int = CaptureResult.CONTROL_AF_STATE_INACTIVE,
    val aeState: Int = CaptureResult.CONTROL_AE_STATE_INACTIVE,
    val histogram: HistogramData? = null,
    val errorMessage: String? = null,
)

class Camera2RawController(
    private val context: Context,
    private val cameraManager: CameraManager,
    private val framePool: RawFrameBufferPool,
    private val onNewFrameAvailable: () -> Unit,
) {
    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private val sessionGeneration = AtomicInteger(0)
    private val histogramEnabled = AtomicBoolean(false)

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraExecutor: Executor? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var activeLens: RawLensInfo? = null
    private var isStarted = false

    private var manualState = ManualControlState()
    private var tapAfRect: MeteringRectangle? = null
    private var tapFocusNormPoint: Pair<Float, Float>? = null

    private val resultLock = Any()
    private val recentResults = LinkedHashMap<Long, TotalCaptureResult>()
    @Volatile
    private var latestCaptureResult: TotalCaptureResult? = null
    @Volatile
    private var lastLiveIso: Int = 100
    @Volatile
    private var lastLiveExposureNs: Long = 16_666_667L
    private var loggedFirstFrameForGeneration = -1
    private var lastAfState = CaptureResult.CONTROL_AF_STATE_INACTIVE
    private var lastAeState = CaptureResult.CONTROL_AE_STATE_INACTIVE
    private var histogramFrameCounter = 0

    private var fpsWindowStartMs = 0L
    private var fpsFrameCount = 0

    private var repeatingCallback: CameraCaptureSession.CaptureCallback? = null

    private var burstAeAwbLocked = false

    private class ActiveBurstCapture(
        val targetCount: Int,
        val lens: RawLensInfo,
        val generation: Int,
        val onProgress: (Int, Int) -> Unit,
        val onCaptured: (StillCaptureData) -> Unit,
        val onError: (String) -> Unit,
        val frames: MutableList<BurstRawFrame> = mutableListOf(),
        var timeoutRunnable: Runnable? = null,
    )

    private class WaitingCapture(
        val frames: List<BurstRawFrame>,
        val lens: RawLensInfo,
        val onCaptured: (StillCaptureData) -> Unit,
        val onError: (String) -> Unit,
    )

    private var activeBurst: ActiveBurstCapture? = null
    private var waitingCapture: WaitingCapture? = null

    fun initializeLenses(lenses: List<RawLensInfo>) {
        val defaultLens = lenses.firstOrNull { it.displayLabel == "1x" }
            ?: lenses.firstOrNull { !it.isFrontCamera }
            ?: lenses.firstOrNull()
        activeLens = defaultLens
        _uiState.update {
            it.copy(
                lenses = lenses,
                activeLens = defaultLens,
                errorMessage = if (lenses.isEmpty()) "No RAW_SENSOR capable cameras found." else null,
            )
        }
    }

    fun start() {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) {
            _uiState.update {
                it.copy(
                    status = CameraStreamStatus.IDLE,
                    errorMessage = "Camera permission is required.",
                )
            }
            return
        }

        val lens = activeLens ?: _uiState.value.lenses.firstOrNull() ?: return
        activeLens = lens
        isStarted = true
        ensureCameraThread()
        val gen = sessionGeneration.incrementAndGet()
        cameraHandler?.post { openLensInternal(lens, gen) }
    }

    fun stop() {
        isStarted = false
        val gen = sessionGeneration.incrementAndGet()
        val handler = cameraHandler
        if (handler != null) {
            handler.post {
                if (gen == sessionGeneration.get()) {
                    closeResourcesInternal()
                    framePool.clear()
                }
            }
        } else {
            closeResourcesInternal()
            framePool.clear()
        }
        _uiState.update { it.copy(status = CameraStreamStatus.IDLE, cameraFps = 0f) }
    }

    fun switchLens(lens: RawLensInfo) {
        if (activeLens?.id == lens.id && _uiState.value.status == CameraStreamStatus.STREAMING) {
            return
        }
        activeLens = lens
        val resetControls = ManualControlState(meteringMode = manualState.meteringMode)
        _uiState.update {
            it.copy(
                activeLens = lens,
                errorMessage = null,
                cameraFps = 0f,
                latestMetadata = null,
                manualControls = resetControls,
                histogram = null,
                afState = CaptureResult.CONTROL_AF_STATE_INACTIVE,
                aeState = CaptureResult.CONTROL_AE_STATE_INACTIVE,
            )
        }
        if (!isStarted) {
            manualState = resetControls
            tapAfRect = null
            tapFocusNormPoint = null
            return
        }
        ensureCameraThread()
        val gen = sessionGeneration.incrementAndGet()
        cameraHandler?.post {
            manualState = resetControls
            tapAfRect = null
            tapFocusNormPoint = null
            openLensInternal(lens, gen)
        }
    }

    fun setEvSteps(steps: Int) {
        cameraHandler?.post {
            val lens = activeLens ?: return@post
            val clamped = steps.coerceIn(lens.aeCompensationRange.lower, lens.aeCompensationRange.upper)
            manualState = manualState.copy(
                evSteps = clamped,
                manualIso = null,
                manualShutterNs = null,
            )
            _uiState.update { it.copy(manualControls = manualState) }
            updateRepeatingRequestInternal()
        }
    }

    fun setManualIso(iso: Int) {
        cameraHandler?.post {
            val lens = activeLens ?: return@post
            val clampedIso = lens.isoRange?.let { iso.coerceIn(it.lower, it.upper) } ?: iso
            val currentShutter = manualState.manualShutterNs ?: lastLiveExposureNs
            val clampedShutter = lens.exposureTimeRangeNs?.let {
                currentShutter.coerceIn(it.lower, it.upper)
            } ?: currentShutter
            manualState = manualState.copy(
                manualIso = clampedIso,
                manualShutterNs = clampedShutter,
                aeAfLocked = false,
            )
            _uiState.update { it.copy(manualControls = manualState) }
            updateRepeatingRequestInternal()
        }
    }

    fun setManualShutterNs(ns: Long) {
        cameraHandler?.post {
            val lens = activeLens ?: return@post
            val clampedShutter = lens.exposureTimeRangeNs?.let { ns.coerceIn(it.lower, it.upper) } ?: ns
            val currentIso = manualState.manualIso ?: lastLiveIso
            val clampedIso = lens.isoRange?.let { currentIso.coerceIn(it.lower, it.upper) } ?: currentIso
            manualState = manualState.copy(
                manualIso = clampedIso,
                manualShutterNs = clampedShutter,
                aeAfLocked = false,
            )
            _uiState.update { it.copy(manualControls = manualState) }
            updateRepeatingRequestInternal()
        }
    }

    fun resetAutoExposure() {
        cameraHandler?.post {
            manualState = manualState.copy(
                evSteps = 0,
                manualIso = null,
                manualShutterNs = null,
                aeAfLocked = false,
            )
            _uiState.update { it.copy(manualControls = manualState) }
            updateRepeatingRequestInternal()
        }
    }

    fun setMeteringMode(mode: MeteringMode) {
        cameraHandler?.post {
            manualState = manualState.copy(meteringMode = mode)
            _uiState.update { it.copy(manualControls = manualState) }
            val lensLabel = activeLens?.displayLabel ?: "--"
            Log.i(TAG, "Metering mode set to ${mode.name} on $lensLabel")
            updateRepeatingRequestInternal()
        }
    }

    fun setManualFocus(diopters: Float) {
        cameraHandler?.post {
            val lens = activeLens ?: return@post
            if (lens.minFocusDistance <= 0f) return@post
            val clamped = diopters.coerceIn(0f, lens.minFocusDistance)
            tapAfRect = null
            tapFocusNormPoint = null
            manualState = manualState.copy(
                manualFocusDiopters = clamped,
                focusMode = FocusMode.MANUAL,
            )
            _uiState.update { it.copy(manualControls = manualState) }
            updateRepeatingRequestInternal()
        }
    }

    fun resetAutoFocus() {
        unlockAeAf()
    }

    fun triggerTapToFocus(sensorNormX: Float, sensorNormY: Float, lockAeAf: Boolean) {
        cameraHandler?.post {
            val lens = activeLens ?: return@post
            val camera = cameraDevice ?: return@post
            val session = captureSession ?: return@post
            val reader = imageReader ?: return@post
            val callback = repeatingCallback ?: return@post
            val handler = cameraHandler ?: return@post

            val clampedX = sensorNormX.coerceIn(0f, 1f)
            val clampedY = sensorNormY.coerceIn(0f, 1f)
            tapFocusNormPoint = Pair(clampedX, clampedY)
            tapAfRect = buildMeteringRect(lens, clampedX, clampedY, 0.12f)

            val shouldLock = lockAeAf && !manualState.isManualExposure && lens.aeLockAvailable
            manualState = manualState.copy(
                manualFocusDiopters = null,
                aeAfLocked = shouldLock,
                focusMode = FocusMode.TAP_AF,
            )
            // Immediately reflect ACTIVE_SCAN so the UI shows "FOCUSING…" right on tap.
            lastAfState = CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN
            _uiState.update {
                it.copy(
                    manualControls = manualState,
                    afState = CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN,
                )
            }

            try {
                val repeating = buildPreviewRequestBuilder(camera, reader, lens, forSingleAfTrigger = false)
                session.setRepeatingRequest(repeating.build(), callback, handler)

                val trigger = buildPreviewRequestBuilder(camera, reader, lens, forSingleAfTrigger = true)
                session.capture(trigger.build(), callback, handler)
                Log.i(
                    TAG,
                    "Tap AF triggered on ${lens.displayLabel} norm=(${"%.2f".format(Locale.US, clampedX)}," +
                        "${"%.2f".format(Locale.US, clampedY)}) metering=${manualState.meteringMode.name} lock=$shouldLock",
                )
            } catch (e: Exception) {
                Log.w(TAG, "triggerTapToFocus failed", e)
            }
        }
    }

    fun unlockAeAf() {
        cameraHandler?.post {
            val lens = activeLens ?: return@post
            tapAfRect = null
            tapFocusNormPoint = null
            manualState = manualState.copy(
                manualFocusDiopters = null,
                aeAfLocked = false,
                focusMode = FocusMode.MULTI_AF,
            )
            _uiState.update { it.copy(manualControls = manualState) }

            val camera = cameraDevice ?: return@post
            val session = captureSession ?: return@post
            val reader = imageReader ?: return@post
            val callback = repeatingCallback ?: return@post
            val handler = cameraHandler ?: return@post

            try {
                val cancelBuilder = buildPreviewRequestBuilder(camera, reader, lens, forSingleAfTrigger = false).apply {
                    set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL)
                }
                session.capture(cancelBuilder.build(), callback, handler)
                val repeating = buildPreviewRequestBuilder(camera, reader, lens, forSingleAfTrigger = false)
                session.setRepeatingRequest(repeating.build(), callback, handler)
                Log.i(TAG, "Switched to MULTI AF on ${lens.displayLabel}")
            } catch (e: Exception) {
                Log.w(TAG, "unlockAeAf failed", e)
            }
        }
    }

    fun captureStillFrame(
        burstFrameCount: Int = 1,
        onProgress: (captured: Int, total: Int) -> Unit = { _, _ -> },
        onCaptured: (StillCaptureData) -> Unit,
        onError: (String) -> Unit,
    ) {
        val handler = cameraHandler
        if (handler == null) {
            onError("Camera is not ready.")
            return
        }
        val target = burstFrameCount.coerceIn(1, 8)
        handler.post {
            val lens = activeLens
            if (cameraDevice == null || captureSession == null || lens == null) {
                onError("Camera stream is not active.")
                return@post
            }
            if (activeBurst != null || waitingCapture != null) {
                onError("Capture already in progress.")
                return@post
            }
            val burst = ActiveBurstCapture(
                targetCount = target,
                lens = lens,
                generation = sessionGeneration.get(),
                onProgress = onProgress,
                onCaptured = onCaptured,
                onError = onError,
            )
            activeBurst = burst
            if (target > 1) {
                burstAeAwbLocked = true
                updateRepeatingRequestInternal()
                onProgress(0, target)
            }
            val timeoutMs = maxOf(1200L, target * 300L)
            val timeoutRunnable = Runnable {
                if (activeBurst === burst) {
                    Log.w(TAG, "Burst timed out at ${burst.frames.size}/${burst.targetCount} frames")
                    finishActiveBurstInternal(burst)
                }
            }
            burst.timeoutRunnable = timeoutRunnable
            handler.postDelayed(timeoutRunnable, timeoutMs)
            Log.i(TAG, "Still RAW capture armed on ${lens.displayLabel} (frames=$target)")
        }
    }

    fun setHistogramEnabled(enabled: Boolean) {
        histogramEnabled.set(enabled)
        if (!enabled) {
            _uiState.update { it.copy(histogram = null) }
        }
    }

    fun release() {
        stop()
        val thread = cameraThread
        cameraThread = null
        cameraHandler = null
        cameraExecutor = null
        thread?.quitSafely()
    }

    private fun ensureCameraThread() {
        if (cameraThread != null) return
        val thread = HandlerThread("RawFilmCamera").also { it.start() }
        val handler = Handler(thread.looper)
        cameraThread = thread
        cameraHandler = handler
        cameraExecutor = Executor { runnable -> handler.post(runnable) }
    }

    @SuppressLint("MissingPermission")
    private fun openLensInternal(lens: RawLensInfo, gen: Int) {
        closeResourcesInternal()
        framePool.clear()
        synchronized(resultLock) {
            recentResults.clear()
            latestCaptureResult = null
        }
        fpsWindowStartMs = SystemClock.elapsedRealtime()
        fpsFrameCount = 0
        histogramFrameCounter = 0

        _uiState.update {
            it.copy(
                activeLens = lens,
                status = CameraStreamStatus.OPENING,
                errorMessage = null,
            )
        }

        val handler = cameraHandler ?: return
        Log.i(
            TAG,
            "Opening lens label=${lens.displayLabel} id=${lens.id} openId=${lens.openCameraId} " +
                "physId=${lens.physicalCameraId ?: "direct"} size=${lens.rawSize.width}x${lens.rawSize.height}",
        )

        val reader = ImageReader.newInstance(
            lens.rawSize.width,
            lens.rawSize.height,
            ImageFormat.RAW_SENSOR,
            4,
        )
        reader.setOnImageAvailableListener({ imgReader ->
            handleImageAvailable(imgReader, lens, gen)
        }, handler)
        imageReader = reader

        try {
            cameraManager.openCamera(
                lens.openCameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (gen != sessionGeneration.get()) {
                            camera.close()
                            return
                        }
                        cameraDevice = camera
                        createSessionInternal(camera, reader, lens, gen)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        if (gen != sessionGeneration.get()) return
                        cameraDevice = null
                        _uiState.update {
                            it.copy(
                                status = CameraStreamStatus.ERROR,
                                errorMessage = "Camera ${lens.displayLabel} disconnected.",
                            )
                        }
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        if (gen != sessionGeneration.get()) return
                        cameraDevice = null
                        val msg = "Camera ${lens.displayLabel} open error ($error)"
                        Log.e(TAG, msg)
                        _uiState.update {
                            it.copy(
                                status = CameraStreamStatus.ERROR,
                                errorMessage = msg,
                            )
                        }
                    }
                },
                handler,
            )
        } catch (e: Exception) {
            val msg = "Failed to open camera ${lens.id}: ${e.message}"
            Log.e(TAG, msg, e)
            closeResourcesInternal()
            _uiState.update {
                it.copy(
                    status = CameraStreamStatus.ERROR,
                    errorMessage = msg,
                )
            }
        }
    }

    private fun createSessionInternal(
        camera: CameraDevice,
        reader: ImageReader,
        lens: RawLensInfo,
        gen: Int,
    ) {
        val executor = cameraExecutor ?: return
        val outputConfig = OutputConfiguration(reader.surface).apply {
            if (lens.physicalCameraId != null) {
                setPhysicalCameraId(lens.physicalCameraId)
            }
        }
        val sessionConfig = SessionConfiguration(
            SessionConfiguration.SESSION_REGULAR,
            listOf(outputConfig),
            executor,
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (gen != sessionGeneration.get()) {
                        session.close()
                        return
                    }
                    captureSession = session
                    startRepeatingPreview(camera, session, reader, lens, gen)
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    if (gen != sessionGeneration.get()) return
                    val msg = "RAW session configuration failed for ${lens.displayLabel} (${lens.id})"
                    Log.e(TAG, msg)
                    _uiState.update {
                        it.copy(
                            status = CameraStreamStatus.ERROR,
                            errorMessage = msg,
                        )
                    }
                }
            },
        )
        try {
            camera.createCaptureSession(sessionConfig)
        } catch (e: Exception) {
            val msg = "createCaptureSession failed for ${lens.id}: ${e.message}"
            Log.e(TAG, msg, e)
            _uiState.update {
                it.copy(
                    status = CameraStreamStatus.ERROR,
                    errorMessage = msg,
                )
            }
        }
    }

    private fun startRepeatingPreview(
        camera: CameraDevice,
        session: CameraCaptureSession,
        reader: ImageReader,
        lens: RawLensInfo,
        gen: Int,
    ) {
        val handler = cameraHandler ?: return
        val callback = object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult,
            ) {
                if (gen != sessionGeneration.get()) return
                val physResult = getPhysicalResult(result, lens)
                val ts = result.get(CaptureResult.SENSOR_TIMESTAMP)
                val afState = physResult?.get(CaptureResult.CONTROL_AF_STATE)
                    ?: result.get(CaptureResult.CONTROL_AF_STATE)
                    ?: CaptureResult.CONTROL_AF_STATE_INACTIVE
                val aeState = physResult?.get(CaptureResult.CONTROL_AE_STATE)
                    ?: result.get(CaptureResult.CONTROL_AE_STATE)
                    ?: CaptureResult.CONTROL_AE_STATE_INACTIVE
                val isoVal = physResult?.get(CaptureResult.SENSOR_SENSITIVITY)
                    ?: result.get(CaptureResult.SENSOR_SENSITIVITY)
                val expVal = physResult?.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                    ?: result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                if (isoVal != null && isoVal > 0) lastLiveIso = isoVal
                if (expVal != null && expVal > 0L) lastLiveExposureNs = expVal

                synchronized(resultLock) {
                    latestCaptureResult = result
                    if (ts != null) {
                        recentResults[ts] = result
                        while (recentResults.size > 20) {
                            val oldest = recentResults.entries.firstOrNull()?.key ?: break
                            recentResults.remove(oldest)
                        }
                    }
                }

                val waiting = waitingCapture
                if (waiting != null && ts != null && waiting.frames.first().metadata.timestampNs == ts) {
                    waitingCapture = null
                    val phys = getPhysicalResult(result, waiting.lens)
                    val charId = if (phys != null && waiting.lens.physicalCameraId != null) {
                        waiting.lens.physicalCameraId
                    } else {
                        waiting.lens.openCameraId
                    }
                    waiting.onCaptured(
                        StillCaptureData(
                            frames = waiting.frames,
                            captureResult = phys ?: result,
                            characteristicsCameraId = charId,
                        ),
                    )
                }

                if (afState != lastAfState || aeState != lastAeState) {
                    lastAfState = afState
                    lastAeState = aeState
                    _uiState.update { it.copy(afState = afState, aeState = aeState) }
                }
            }
        }
        repeatingCallback = callback

        try {
            val requestBuilder = buildPreviewRequestBuilder(camera, reader, lens, forSingleAfTrigger = false)
            session.setRepeatingRequest(requestBuilder.build(), callback, handler)

            Log.i(TAG, "Repeating RAW_SENSOR preview started for ${lens.displayLabel} (${lens.id})")
            _uiState.update { it.copy(status = CameraStreamStatus.STREAMING, errorMessage = null) }
        } catch (e: Exception) {
            val msg = "setRepeatingRequest failed for ${lens.id}: ${e.message}"
            Log.e(TAG, msg, e)
            _uiState.update {
                it.copy(
                    status = CameraStreamStatus.ERROR,
                    errorMessage = msg,
                )
            }
        }
    }

    private fun updateRepeatingRequestInternal() {
        val lens = activeLens ?: return
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val reader = imageReader ?: return
        val callback = repeatingCallback ?: return
        val handler = cameraHandler ?: return
        try {
            val builder = buildPreviewRequestBuilder(camera, reader, lens, forSingleAfTrigger = false)
            session.setRepeatingRequest(builder.build(), callback, handler)
        } catch (e: Exception) {
            Log.w(TAG, "updateRepeatingRequestInternal failed for ${lens.id}", e)
        }
    }

    private fun buildPreviewRequestBuilder(
        camera: CameraDevice,
        reader: ImageReader,
        lens: RawLensInfo,
        forSingleAfTrigger: Boolean,
    ): CaptureRequest.Builder {
        val state = manualState
        val afRect = tapAfRect
        val aeRect = computeAeMeteringRect(lens, state, tapFocusNormPoint)
        return camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(reader.surface)
            // Keep CONTROL_MODE_AUTO so AWB continues running even under manual exposure/focus.
            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)

            if (state.isManualExposure) {
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                val iso = (state.manualIso ?: lastLiveIso).let {
                    lens.isoRange?.let { r -> it.coerceIn(r.lower, r.upper) } ?: it
                }
                val shutter = (state.manualShutterNs ?: lastLiveExposureNs).let {
                    lens.exposureTimeRangeNs?.let { r -> it.coerceIn(r.lower, r.upper) } ?: it
                }
                set(CaptureRequest.SENSOR_SENSITIVITY, iso)
                set(CaptureRequest.SENSOR_EXPOSURE_TIME, shutter)
                if (lens.aeLockAvailable) {
                    set(CaptureRequest.CONTROL_AE_LOCK, false)
                }
            } else {
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                val clampedEv = state.evSteps.coerceIn(
                    lens.aeCompensationRange.lower,
                    lens.aeCompensationRange.upper,
                )
                set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, clampedEv)
                if (lens.maxAeRegions > 0) {
                    set(CaptureRequest.CONTROL_AE_REGIONS, aeRect?.let { arrayOf(it) })
                }
                if (lens.aeLockAvailable) {
                    set(CaptureRequest.CONTROL_AE_LOCK, state.aeAfLocked || burstAeAwbLocked)
                }
            }
            try {
                set(CaptureRequest.CONTROL_AWB_LOCK, burstAeAwbLocked)
            } catch (_: Exception) {
            }

            if (state.manualFocusDiopters != null && lens.minFocusDistance > 0f) {
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                set(
                    CaptureRequest.LENS_FOCUS_DISTANCE,
                    state.manualFocusDiopters.coerceIn(0f, lens.minFocusDistance),
                )
                set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
                if (lens.maxAfRegions > 0) {
                    set(CaptureRequest.CONTROL_AF_REGIONS, null)
                }
            } else if (afRect != null) {
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                if (lens.maxAfRegions > 0) {
                    set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(afRect))
                }
                set(
                    CaptureRequest.CONTROL_AF_TRIGGER,
                    if (forSingleAfTrigger) {
                        CaptureRequest.CONTROL_AF_TRIGGER_START
                    } else {
                        CaptureRequest.CONTROL_AF_TRIGGER_IDLE
                    },
                )
            } else {
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
                if (lens.maxAfRegions > 0) {
                    set(CaptureRequest.CONTROL_AF_REGIONS, null)
                }
            }
        }
    }

    private fun computeAeMeteringRect(
        lens: RawLensInfo,
        state: ManualControlState,
        tapNormPoint: Pair<Float, Float>?,
    ): MeteringRectangle? = when (state.meteringMode) {
        MeteringMode.MULTI -> tapNormPoint?.let { (x, y) -> buildMeteringRect(lens, x, y, 0.12f) }
        MeteringMode.CENTER -> buildMeteringRect(lens, 0.5f, 0.5f, 0.42f)
        MeteringMode.SPOT -> {
            val (x, y) = tapNormPoint ?: Pair(0.5f, 0.5f)
            buildMeteringRect(lens, x, y, 0.08f)
        }
    }

    private fun buildMeteringRect(
        lens: RawLensInfo,
        centerNormX: Float,
        centerNormY: Float,
        boxFraction: Float,
    ): MeteringRectangle {
        val active = lens.activeArraySize
        val coords = ManualControlUtils.computeMeteringRectCoords(
            left = active.left,
            top = active.top,
            width = active.width(),
            height = active.height(),
            centerNormX = centerNormX,
            centerNormY = centerNormY,
            boxFraction = boxFraction,
        )
        return MeteringRectangle(coords[0], coords[1], coords[2], coords[3], MeteringRectangle.METERING_WEIGHT_MAX)
    }

    private fun getPhysicalResult(result: TotalCaptureResult?, lens: RawLensInfo): CaptureResult? {
        val physId = lens.physicalCameraId ?: return result
        if (result == null) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            result.physicalCameraTotalResults[physId]
        } else {
            @Suppress("DEPRECATION")
            result.physicalCameraResults[physId]
        }
    }

    private fun handleImageAvailable(reader: ImageReader, lens: RawLensInfo, gen: Int) {
        val image = try {
            reader.acquireLatestImage()
        } catch (e: IllegalStateException) {
            Log.w(TAG, "acquireLatestImage failed", e)
            return
        } ?: return

        try {
            if (gen != sessionGeneration.get()) return

            val plane = image.planes[0]
            val srcBuffer = plane.buffer
            val rowStride = plane.rowStride
            val width = image.width
            val height = image.height
            val timestamp = image.timestamp

            val matchedResult = synchronized(resultLock) {
                recentResults[timestamp] ?: latestCaptureResult
            }
            val physResult = getPhysicalResult(matchedResult, lens)

            val dynamicBlack = physResult?.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL)
                ?: matchedResult?.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL)
            val blackLevel = if (dynamicBlack != null && dynamicBlack.size >= 4) {
                floatArrayOf(dynamicBlack[0], dynamicBlack[1], dynamicBlack[2], dynamicBlack[3])
            } else {
                lens.staticBlackLevel.copyOf()
            }
            val whiteLevel = (physResult?.get(CaptureResult.SENSOR_DYNAMIC_WHITE_LEVEL)
                ?: matchedResult?.get(CaptureResult.SENSOR_DYNAMIC_WHITE_LEVEL)
                ?: lens.staticWhiteLevel).toFloat()

            val neutralPoint = physResult?.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT)
                ?: matchedResult?.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT)
            val fallbackGains = physResult?.get(CaptureResult.COLOR_CORRECTION_GAINS)
                ?: matchedResult?.get(CaptureResult.COLOR_CORRECTION_GAINS)
            val fallbackCctMatrix = physResult?.get(CaptureResult.COLOR_CORRECTION_TRANSFORM)
                ?: matchedResult?.get(CaptureResult.COLOR_CORRECTION_TRANSFORM)
            val wbGains = ColorScience.computeWbGains(neutralPoint, fallbackGains)
            val cctKelvin = ColorScience.estimateCctKelvin(neutralPoint, lens)
            val camToSrgb = ColorScience.computeCameraToLinearSrgbColumnMajor(
                lens = lens,
                cctKelvin = cctKelvin,
                fallbackColorCorrectionTransform = fallbackCctMatrix,
            )

            val exposureTimeNs = physResult?.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                ?: matchedResult?.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0L
            val iso = physResult?.get(CaptureResult.SENSOR_SENSITIVITY)
                ?: matchedResult?.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0
            val focalLengthMm = physResult?.get(CaptureResult.LENS_FOCAL_LENGTH)
                ?: matchedResult?.get(CaptureResult.LENS_FOCAL_LENGTH) ?: lens.focalLengthMm
            val aperture = physResult?.get(CaptureResult.LENS_APERTURE)
                ?: matchedResult?.get(CaptureResult.LENS_APERTURE) ?: lens.aperture
            val focusDist = physResult?.get(CaptureResult.LENS_FOCUS_DISTANCE)
                ?: matchedResult?.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f
            val (noiseS, noiseO) = extractNoiseProfile(
                physResult?.get(CaptureResult.SENSOR_NOISE_PROFILE)
                    ?: matchedResult?.get(CaptureResult.SENSOR_NOISE_PROFILE),
                iso,
            )

            val metadata = RawFrameMetadata(
                sensorWidth = width,
                sensorHeight = height,
                rowStrideBytes = rowStride,
                bayerPattern = lens.colorFilterArrangement,
                blackLevel = blackLevel,
                whiteLevel = whiteLevel,
                wbGains = wbGains,
                camToLinearSrgbColMajor = camToSrgb,
                sensorOrientation = lens.sensorOrientation,
                isFrontCamera = lens.isFrontCamera,
                exposureTimeNs = exposureTimeNs,
                iso = iso,
                focalLengthMm = focalLengthMm,
                aperture = aperture,
                estimatedCctKelvin = cctKelvin,
                timestampNs = timestamp,
                lensId = lens.id,
                lensLabel = lens.displayLabel,
                noiseProfileS = noiseS,
                noiseProfileO = noiseO,
            )

            if (loggedFirstFrameForGeneration != gen) {
                loggedFirstFrameForGeneration = gen
                logFirstFrameDiagnostics(srcBuffer, metadata, neutralPoint)
            }

            val updatedHistogram = if (histogramEnabled.get()) {
                histogramFrameCounter += 1
                if (histogramFrameCounter % 3 == 1) {
                    HistogramCalculator.compute(srcBuffer, metadata)
                } else {
                    null
                }
            } else {
                null
            }

            val burst = activeBurst
            if (burst != null && burst.generation == gen) {
                val requiredBytes = rowStride * height
                val srcDup = srcBuffer.duplicate().apply { clear() }
                val copyBuf = ByteBuffer.allocateDirect(maxOf(srcDup.remaining(), requiredBytes))
                    .order(ByteOrder.nativeOrder())
                copyBuf.put(srcDup)
                while (copyBuf.position() < requiredBytes) {
                    copyBuf.put(0)
                }
                copyBuf.flip()

                burst.frames.add(BurstRawFrame(copyBuf, metadata))
                if (burst.targetCount > 1) {
                    burst.onProgress(burst.frames.size, burst.targetCount)
                }
                if (burst.frames.size >= burst.targetCount) {
                    finishActiveBurstInternal(burst)
                }
            }

            framePool.publishFrame(srcBuffer, metadata)
            onNewFrameAvailable()

            fpsFrameCount += 1
            val nowMs = SystemClock.elapsedRealtime()
            val elapsed = nowMs - fpsWindowStartMs
            if (elapsed >= 500L) {
                val fps = fpsFrameCount * 1000f / elapsed
                fpsFrameCount = 0
                fpsWindowStartMs = nowMs
                _uiState.update {
                    it.copy(
                        cameraFps = fps,
                        latestMetadata = metadata,
                        liveFocusDistance = focusDist,
                        histogram = updatedHistogram ?: it.histogram,
                    )
                }
            } else if (updatedHistogram != null || _uiState.value.latestMetadata == null) {
                _uiState.update {
                    it.copy(
                        latestMetadata = it.latestMetadata ?: metadata,
                        liveFocusDistance = focusDist,
                        histogram = updatedHistogram ?: it.histogram,
                    )
                }
            }
        } finally {
            image.close()
        }
    }

    private fun logFirstFrameDiagnostics(
        srcBuffer: ByteBuffer,
        meta: RawFrameMetadata,
        neutralPoint: Array<android.util.Rational>?,
    ) {
        try {
            val dup = srcBuffer.duplicate().apply {
                clear()
                order(ByteOrder.LITTLE_ENDIAN)
            }
            val limit = dup.limit()
            val cx = (meta.sensorWidth / 2) and 1.inv()
            val cy = (meta.sensorHeight / 2) and 1.inv()

            fun sample(x: Int, y: Int): Int {
                val offset = y * meta.rowStrideBytes + x * 2
                if (offset + 1 >= limit) return -1
                return dup.getShort(offset).toInt() and 0xFFFF
            }

            var minVal = Int.MAX_VALUE
            var maxVal = Int.MIN_VALUE
            val stepY = maxOf(1, meta.sensorHeight / 32)
            val stepX = maxOf(1, meta.sensorWidth / 32)
            var y = 0
            while (y < meta.sensorHeight) {
                var x = 0
                while (x < meta.sensorWidth) {
                    val v = sample(x, y)
                    if (v >= 0) {
                        if (v < minVal) minVal = v
                        if (v > maxVal) maxVal = v
                    }
                    x += stepX
                }
                y += stepY
            }

            val c00 = sample(cx, cy)
            val c10 = sample(cx + 1, cy)
            val c01 = sample(cx, cy + 1)
            val c11 = sample(cx + 1, cy + 1)
            val npStr = neutralPoint?.joinToString(",") { "%.3f".format(Locale.US, it.toFloat()) } ?: "null"
            val shutterStr = ManualControlUtils.formatShutterSpeed(meta.exposureTimeNs)

            Log.i(
                TAG,
                "FirstFrame lens=${meta.lensLabel}(${meta.lensId}) ${meta.sensorWidth}x${meta.sensorHeight} " +
                    "rowStride=${meta.rowStrideBytes} bytes=$limit " +
                    "bayer=${RawCameraProbe.bayerName(meta.bayerPattern)} " +
                    "BL=[${meta.blackLevel.joinToString(",") { "%.1f".format(Locale.US, it) }}] " +
                    "WL=${meta.whiteLevel.toInt()} " +
                    "sampleRange=[$minVal..$maxVal] center2x2=[$c00,$c10,$c01,$c11] " +
                    "neutral=[$npStr] wbGains=[${meta.wbGains.joinToString(",") { "%.2f".format(Locale.US, it) }}] " +
                    "CCT=${meta.estimatedCctKelvin.toInt()}K ISO=${meta.iso} Shutter=$shutterStr " +
                    "noise=(S=${"%.2e".format(Locale.US, meta.noiseProfileS)},O=${"%.2e".format(Locale.US, meta.noiseProfileO)})",
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to log first-frame diagnostics", e)
        }
    }

    private fun extractNoiseProfile(
        profile: Array<android.util.Pair<Double, Double>>?,
        iso: Int,
    ): Pair<Float, Float> {
        if (profile != null && profile.isNotEmpty()) {
            var sSum = 0.0
            var oSum = 0.0
            var count = 0
            for (pair in profile) {
                val s = pair?.first ?: continue
                val o = pair.second ?: continue
                if (s.isFinite() && o.isFinite() && s > 0.0 && o >= 0.0) {
                    sSum += s
                    oSum += o
                    count += 1
                }
            }
            if (count > 0) {
                return Pair((sSum / count).toFloat(), (oSum / count).toFloat())
            }
        }
        return RawFrameMetadata.estimateNoiseProfileFromIso(iso)
    }

    private fun finishActiveBurstInternal(burst: ActiveBurstCapture) {
        if (activeBurst !== burst) return
        activeBurst = null
        burst.timeoutRunnable?.let { cameraHandler?.removeCallbacks(it) }
        burst.timeoutRunnable = null

        val wasBurst = burst.targetCount > 1
        if (burstAeAwbLocked) {
            burstAeAwbLocked = false
            if (wasBurst && cameraDevice != null && captureSession != null) {
                updateRepeatingRequestInternal()
            }
        }

        val capturedFrames = burst.frames.toList()
        if (capturedFrames.isEmpty()) {
            burst.onError("Burst capture timed out.")
            return
        }

        val refTs = capturedFrames.first().metadata.timestampNs
        val exactMatch = synchronized(resultLock) { recentResults[refTs] }
        if (exactMatch != null) {
            val phys = getPhysicalResult(exactMatch, burst.lens)
            val charId = if (phys != null && burst.lens.physicalCameraId != null) {
                burst.lens.physicalCameraId
            } else {
                burst.lens.openCameraId
            }
            burst.onCaptured(
                StillCaptureData(
                    frames = capturedFrames,
                    captureResult = phys ?: exactMatch,
                    characteristicsCameraId = charId,
                ),
            )
        } else {
            val waiting = WaitingCapture(capturedFrames, burst.lens, burst.onCaptured, burst.onError)
            waitingCapture = waiting
            cameraHandler?.postDelayed({
                if (waitingCapture === waiting) {
                    waitingCapture = null
                    val fallback = synchronized(resultLock) { latestCaptureResult }
                    val phys = getPhysicalResult(fallback, waiting.lens)
                    val charId = if (phys != null && waiting.lens.physicalCameraId != null) {
                        waiting.lens.physicalCameraId
                    } else {
                        waiting.lens.openCameraId
                    }
                    waiting.onCaptured(
                        StillCaptureData(
                            frames = waiting.frames,
                            captureResult = phys ?: fallback,
                            characteristicsCameraId = charId,
                        ),
                    )
                }
            }, 150L)
        }
    }

    private fun closeResourcesInternal() {
        burstAeAwbLocked = false
        activeBurst?.let { burst ->
            activeBurst = null
            burst.timeoutRunnable?.let { cameraHandler?.removeCallbacks(it) }
            burst.timeoutRunnable = null
            burst.onError("Capture cancelled.")
        }
        waitingCapture?.let {
            waitingCapture = null
            it.onError("Capture cancelled.")
        }
        repeatingCallback = null
        try {
            captureSession?.stopRepeating()
        } catch (_: Exception) {
        }
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null

        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        }
        cameraDevice = null

        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null
    }

    companion object {
        private const val TAG = "RawFilmCamera"
    }
}
