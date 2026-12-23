package com.example.rawfilm.pipeline

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.opengl.GLES32
import android.os.SystemClock
import android.util.Log
import com.example.rawfilm.camera.AspectRatioMode
import com.example.rawfilm.camera.BurstRawFrame
import com.example.rawfilm.camera.RawFrameMetadata
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.recipes.PipelineStageFlags
import com.example.rawfilm.recipes.colorProfileIndex
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs

data class OffscreenRenderResult(
    val processedBitmap: Bitmap,
    val rawComparisonBitmap: Bitmap?,
)

class RawShaderPipeline(
    private val assets: AssetManager,
) {
    private var emptyVao = 0
    private var rawTextureId = 0
    private var rawTexWidth = 0
    private var rawTexHeight = 0

    private var pass1Program = 0
    private var pass1bProgram = 0
    private var pass2Program = 0
    private var pass3Program = 0
    private var pass4Program = 0
    private var pass5Program = 0
    private var pass5bProgram = 0
    private var pass6Program = 0
    private var burstMergeProgram = 0
    private val pingPong = FramebufferPingPong()

    // Pass 1: Linearize & Demosaic
    private var p1RawTexLoc = -1
    private var p1SensorSizeLoc = -1
    private var p1BayerPatternLoc = -1
    private var p1DemosaicModeLoc = -1
    private var p1BlackLevelLoc = -1
    private var p1WhiteLevelLoc = -1
    private var p1WbGainsLoc = -1
    private var p1CamToSrgbLoc = -1

    // Pass 1b: Edge-preserving Bilateral Noise Reduction
    private var p1bInputTexLoc = -1
    private var p1bTexelSizeLoc = -1
    private var p1bNoiseReductionLoc = -1

    // Pass 2: WB, Kelvin Lock & Color Shift
    private var p2InputTexLoc = -1
    private var p2ExposureBiasEvLoc = -1
    private var p2WbRedShiftLoc = -1
    private var p2WbBlueShiftLoc = -1
    private var p2TargetKelvinLoc = -1
    private var p2SceneKelvinLoc = -1
    private var p2GreenTintLoc = -1

    // Pass 3: Dynamic Range Lift
    private var p3InputTexLoc = -1
    private var p3DynamicRangeLoc = -1

    // Pass 4: Tone Curve
    private var p4InputTexLoc = -1
    private var p4HighlightToneLoc = -1
    private var p4ShadowToneLoc = -1

    // Pass 5: Chroma, Color Profile & Color Roll-Off
    private var p5InputTexLoc = -1
    private var p5SaturationLoc = -1
    private var p5ChromaRolloffLoc = -1
    private var p5ColorProfileLoc = -1

    // Pass 5b: Clarity, Bloom & Sharpness
    private var p5bInputTexLoc = -1
    private var p5bTexelSizeLoc = -1
    private var p5bClarityLoc = -1
    private var p5bSharpnessLoc = -1

    // Pass 6: Film Grain, Vignette & sRGB Output
    private var p6InputTexLoc = -1
    private var p6BaseTexLoc = -1
    private var p6RecipeStrengthLoc = -1
    private var p6FrameRectLoc = -1
    private var p6SensorCropRectLoc = -1
    private var p6RotationCwLoc = -1
    private var p6MirrorHorizontalLoc = -1
    private var p6FlipOutputYLoc = -1
    private var p6ShowZebraLoc = -1
    private var p6TimeSecLoc = -1
    private var p6ApplyGrainVignetteLoc = -1
    private var p6GrainStrengthLoc = -1
    private var p6GrainSizeLoc = -1
    private var p6VignetteLoc = -1

    // Multi-frame motion-rejecting burst merge
    private var bmAccumTexLoc = -1
    private var bmRefTexLoc = -1
    private var bmAltTexLoc = -1
    private var bmFlowTexLoc = -1
    private var bmTexelSizeLoc = -1
    private var bmExposureScaleLoc = -1
    private var bmNoiseSLoc = -1
    private var bmNoiseOLoc = -1
    private var bmIsoLoc = -1

    private var lastMetadata: RawFrameMetadata? = null
    private var hasUploadedFrame = false

    fun init() {
        val vaoArr = IntArray(1)
        GLES32.glGenVertexArrays(1, vaoArr, 0)
        emptyVao = vaoArr[0]

        val texArr = IntArray(1)
        GLES32.glGenTextures(1, texArr, 0)
        rawTextureId = texArr[0]
        rawTexWidth = 0
        rawTexHeight = 0
        hasUploadedFrame = false

        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, rawTextureId)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_NEAREST)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_NEAREST)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)

        pass1Program = ShaderLoader.loadProgram(assets, "fullscreen_quad.vert", "pass1_linearize_demosaic.frag")
        p1RawTexLoc = GLES32.glGetUniformLocation(pass1Program, "uRawTex")
        p1SensorSizeLoc = GLES32.glGetUniformLocation(pass1Program, "uSensorSize")
        p1BayerPatternLoc = GLES32.glGetUniformLocation(pass1Program, "uBayerPattern")
        p1DemosaicModeLoc = GLES32.glGetUniformLocation(pass1Program, "uDemosaicMode")
        p1BlackLevelLoc = GLES32.glGetUniformLocation(pass1Program, "uBlackLevel")
        p1WhiteLevelLoc = GLES32.glGetUniformLocation(pass1Program, "uWhiteLevel")
        p1WbGainsLoc = GLES32.glGetUniformLocation(pass1Program, "uWbGains")
        p1CamToSrgbLoc = GLES32.glGetUniformLocation(pass1Program, "uCamToLinearSrgb")

        pass1bProgram = ShaderLoader.loadProgram(assets, "fullscreen_quad.vert", "pass1b_denoise.frag")
        p1bInputTexLoc = GLES32.glGetUniformLocation(pass1bProgram, "uInputTex")
        p1bTexelSizeLoc = GLES32.glGetUniformLocation(pass1bProgram, "uTexelSize")
        p1bNoiseReductionLoc = GLES32.glGetUniformLocation(pass1bProgram, "uNoiseReduction")

        pass2Program = ShaderLoader.loadProgram(assets, "fullscreen_quad.vert", "pass2_wb_color_shift.frag")
        p2InputTexLoc = GLES32.glGetUniformLocation(pass2Program, "uInputTex")
        p2ExposureBiasEvLoc = GLES32.glGetUniformLocation(pass2Program, "uExposureBiasEv")
        p2WbRedShiftLoc = GLES32.glGetUniformLocation(pass2Program, "uWbRedShift")
        p2WbBlueShiftLoc = GLES32.glGetUniformLocation(pass2Program, "uWbBlueShift")
        p2TargetKelvinLoc = GLES32.glGetUniformLocation(pass2Program, "uTargetKelvin")
        p2SceneKelvinLoc = GLES32.glGetUniformLocation(pass2Program, "uSceneKelvin")
        p2GreenTintLoc = GLES32.glGetUniformLocation(pass2Program, "uGreenTint")

        pass3Program = ShaderLoader.loadProgram(assets, "fullscreen_quad.vert", "pass3_dynamic_range.frag")
        p3InputTexLoc = GLES32.glGetUniformLocation(pass3Program, "uInputTex")
        p3DynamicRangeLoc = GLES32.glGetUniformLocation(pass3Program, "uDynamicRange")

        pass4Program = ShaderLoader.loadProgram(assets, "fullscreen_quad.vert", "pass4_tone_curve.frag")
        p4InputTexLoc = GLES32.glGetUniformLocation(pass4Program, "uInputTex")
        p4HighlightToneLoc = GLES32.glGetUniformLocation(pass4Program, "uHighlightTone")
        p4ShadowToneLoc = GLES32.glGetUniformLocation(pass4Program, "uShadowTone")

        pass5Program = ShaderLoader.loadProgram(assets, "fullscreen_quad.vert", "pass5_chroma_rolloff.frag")
        p5InputTexLoc = GLES32.glGetUniformLocation(pass5Program, "uInputTex")
        p5SaturationLoc = GLES32.glGetUniformLocation(pass5Program, "uSaturation")
        p5ChromaRolloffLoc = GLES32.glGetUniformLocation(pass5Program, "uChromaRolloff")
        p5ColorProfileLoc = GLES32.glGetUniformLocation(pass5Program, "uColorProfile")

        pass5bProgram = ShaderLoader.loadProgram(assets, "fullscreen_quad.vert", "pass5b_clarity_sharpness.frag")
        p5bInputTexLoc = GLES32.glGetUniformLocation(pass5bProgram, "uInputTex")
        p5bTexelSizeLoc = GLES32.glGetUniformLocation(pass5bProgram, "uTexelSize")
        p5bClarityLoc = GLES32.glGetUniformLocation(pass5bProgram, "uClarity")
        p5bSharpnessLoc = GLES32.glGetUniformLocation(pass5bProgram, "uSharpness")

        pass6Program = ShaderLoader.loadProgram(assets, "fullscreen_quad.vert", "pass6_grain_output_srgb.frag")
        p6InputTexLoc = GLES32.glGetUniformLocation(pass6Program, "uInputTex")
        p6BaseTexLoc = GLES32.glGetUniformLocation(pass6Program, "uBaseTex")
        p6RecipeStrengthLoc = GLES32.glGetUniformLocation(pass6Program, "uRecipeStrength")
        p6FrameRectLoc = GLES32.glGetUniformLocation(pass6Program, "uFrameRect")
        p6SensorCropRectLoc = GLES32.glGetUniformLocation(pass6Program, "uSensorCropRect")
        p6RotationCwLoc = GLES32.glGetUniformLocation(pass6Program, "uRotationCw")
        p6MirrorHorizontalLoc = GLES32.glGetUniformLocation(pass6Program, "uMirrorHorizontal")
        p6FlipOutputYLoc = GLES32.glGetUniformLocation(pass6Program, "uFlipOutputY")
        p6ShowZebraLoc = GLES32.glGetUniformLocation(pass6Program, "uShowZebra")
        p6TimeSecLoc = GLES32.glGetUniformLocation(pass6Program, "uTimeSec")
        p6ApplyGrainVignetteLoc = GLES32.glGetUniformLocation(pass6Program, "uApplyGrainVignette")
        p6GrainStrengthLoc = GLES32.glGetUniformLocation(pass6Program, "uGrainStrength")
        p6GrainSizeLoc = GLES32.glGetUniformLocation(pass6Program, "uGrainSize")
        p6VignetteLoc = GLES32.glGetUniformLocation(pass6Program, "uVignette")

        burstMergeProgram = ShaderLoader.loadProgram(assets, "fullscreen_quad.vert", "pass_burst_merge.frag")
        bmAccumTexLoc = GLES32.glGetUniformLocation(burstMergeProgram, "uAccumTex")
        bmRefTexLoc = GLES32.glGetUniformLocation(burstMergeProgram, "uRefTex")
        bmAltTexLoc = GLES32.glGetUniformLocation(burstMergeProgram, "uAltTex")
        bmFlowTexLoc = GLES32.glGetUniformLocation(burstMergeProgram, "uFlowTex")
        bmTexelSizeLoc = GLES32.glGetUniformLocation(burstMergeProgram, "uTexelSize")
        bmExposureScaleLoc = GLES32.glGetUniformLocation(burstMergeProgram, "uExposureScale")
        bmNoiseSLoc = GLES32.glGetUniformLocation(burstMergeProgram, "uNoiseS")
        bmNoiseOLoc = GLES32.glGetUniformLocation(burstMergeProgram, "uNoiseO")
        bmIsoLoc = GLES32.glGetUniformLocation(burstMergeProgram, "uIso")

        checkGlError("init")
    }

    fun uploadRawFrame(
        buffer: ByteBuffer,
        metadata: RawFrameMetadata,
        fullResolution: Boolean = false,
    ) {
        val w = metadata.sensorWidth
        val h = metadata.sensorHeight
        if (w <= 0 || h <= 0) return

        val rowPixels = metadata.rowStrideBytes / 2
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, rawTextureId)
        GLES32.glPixelStorei(GLES32.GL_UNPACK_ALIGNMENT, 2)
        GLES32.glPixelStorei(GLES32.GL_UNPACK_ROW_LENGTH, if (rowPixels != w) rowPixels else 0)

        buffer.position(0)
        if (rawTexWidth != w || rawTexHeight != h) {
            rawTexWidth = w
            rawTexHeight = h
            GLES32.glTexImage2D(
                GLES32.GL_TEXTURE_2D,
                0,
                GLES32.GL_R16UI,
                w,
                h,
                0,
                GLES32.GL_RED_INTEGER,
                GLES32.GL_UNSIGNED_SHORT,
                buffer,
            )
            Log.i(TAG, "Allocated GL_R16UI raw texture ${w}x$h (rowStrideBytes=${metadata.rowStrideBytes})")
        } else {
            GLES32.glTexSubImage2D(
                GLES32.GL_TEXTURE_2D,
                0,
                0,
                0,
                w,
                h,
                GLES32.GL_RED_INTEGER,
                GLES32.GL_UNSIGNED_SHORT,
                buffer,
            )
        }

        // Always restore default unpack state.
        GLES32.glPixelStorei(GLES32.GL_UNPACK_ROW_LENGTH, 0)
        GLES32.glPixelStorei(GLES32.GL_UNPACK_ALIGNMENT, 4)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)

        val fboW = if (fullResolution) w else (w / 2).coerceAtLeast(1)
        val fboH = if (fullResolution) h else (h / 2).coerceAtLeast(1)
        pingPong.resizeIfNeeded(fboW, fboH)
        lastMetadata = metadata
        hasUploadedFrame = true
        checkGlError("uploadRawFrame")
    }

    fun render(
        viewportWidth: Int,
        viewportHeight: Int,
        displayRotationDeg: Int,
        aspectRatio: AspectRatioMode,
        showZebra: Boolean,
        timeSec: Float,
        recipe: FilmRecipe,
        stageFlags: PipelineStageFlags,
        noiseReductionLevel: Int,
        bypassRecipe: Boolean,
        recipeStrength: Float = 1f,
    ): ViewfinderFrameLayout? {
        GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, 0)
        GLES32.glViewport(0, 0, viewportWidth, viewportHeight)
        GLES32.glClearColor(0.05098f, 0.05098f, 0.05882f, 1f) // #0D0D0F
        GLES32.glClear(GLES32.GL_COLOR_BUFFER_BIT)

        val meta = lastMetadata
        if (!hasUploadedFrame || meta == null) return null

        val clamped = recipeStrength.coerceIn(0f, 1f)
        GLES32.glBindVertexArray(emptyVao)
        pingPong.unpinBase()
        runPass1IntoPingPong(meta, demosaicMode = 0)
        if (!bypassRecipe) {
            runDenoiseStage(stageFlags, noiseReductionLevel)
            if (clamped in 0.001f..0.999f) {
                pingPong.pinReadAsBase()
                runRecipeColorStages(meta, recipe, stageFlags)
            } else if (clamped >= 0.999f) {
                runRecipeColorStages(meta, recipe, stageFlags)
            }
        }

        val frameLayout = ViewfinderGeometry.computeFrameLayout(
            viewportWidth = viewportWidth.toFloat(),
            viewportHeight = viewportHeight.toFloat(),
            sensorWidth = meta.sensorWidth.toFloat(),
            sensorHeight = meta.sensorHeight.toFloat(),
            sensorOrientation = meta.sensorOrientation,
            displayRotationDeg = displayRotationDeg,
            isFrontCamera = meta.isFrontCamera,
            aspectRatio = aspectRatio,
        )

        val applyGrainVignette = !bypassRecipe && stageFlags.grainAndVignette && clamped > 0.001f
        val effectiveStrength = if (bypassRecipe || clamped <= 0.001f) 1f else clamped
        GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, 0)
        GLES32.glViewport(0, 0, viewportWidth, viewportHeight)
        drawPass6(
            frameLeft = frameLayout.frameLeft,
            frameTop = frameLayout.frameTop,
            frameRight = frameLayout.frameRight,
            frameBottom = frameLayout.frameBottom,
            cropU0 = frameLayout.cropU0,
            cropV0 = frameLayout.cropV0,
            cropU1 = frameLayout.cropU1,
            cropV1 = frameLayout.cropV1,
            rotationCw = frameLayout.rotationCw,
            mirrorHorizontal = frameLayout.mirrorHorizontal,
            flipOutputY = false,
            showZebra = showZebra,
            timeSec = timeSec,
            applyGrainVignette = applyGrainVignette,
            recipe = recipe,
            recipeStrength = effectiveStrength,
        )
        pingPong.unpinBase()

        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)
        GLES32.glBindVertexArray(0)
        checkGlError("render")
        return frameLayout
    }

    /**
     * Renders full-resolution Malvar-He-Cutler demosaic (optionally aligned and robustly stacked
     * across multiple linear Bayer burst frames) + all enabled recipe stages offscreen into an
     * upright cropped ARGB_8888 [Bitmap] (and optionally a paired linear RAW comparison bitmap).
     * Releases temporary full-res GPU targets before returning so idle memory stays minimal.
     */
    fun renderOffscreenToBitmaps(
        frames: List<BurstRawFrame>,
        displayRotationDeg: Int,
        aspectRatio: AspectRatioMode,
        recipe: FilmRecipe,
        stageFlags: PipelineStageFlags,
        noiseReductionLevel: Int,
        includeRawComparison: Boolean,
        recipeStrength: Float = 1f,
    ): OffscreenRenderResult {
        require(frames.isNotEmpty()) { "At least one frame is required for offscreen render" }
        val ref = frames.first()
        val meta = ref.metadata
        uploadRawFrame(ref.rawBytes, meta, fullResolution = true)

        val (outW, outH) = ViewfinderGeometry.computeExportDimensions(
            sensorWidth = meta.sensorWidth,
            sensorHeight = meta.sensorHeight,
            sensorOrientation = meta.sensorOrientation,
            displayRotationDeg = displayRotationDeg,
            isFrontCamera = meta.isFrontCamera,
            aspectRatio = aspectRatio,
        )
        val crop = ViewfinderGeometry.computeCropRect(
            sensorWidth = meta.sensorWidth.toFloat(),
            sensorHeight = meta.sensorHeight.toFloat(),
            aspectRatio = aspectRatio,
        )
        val rotationCw = ViewfinderGeometry.computeRotationCw(
            meta.sensorOrientation,
            displayRotationDeg,
            meta.isFrontCamera,
        )

        val outFboArr = IntArray(1)
        val outTexArr = IntArray(1)
        GLES32.glGenFramebuffers(1, outFboArr, 0)
        GLES32.glGenTextures(1, outTexArr, 0)

        try {
            GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, outTexArr[0])
            GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
            GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
            GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
            GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
            GLES32.glTexImage2D(
                GLES32.GL_TEXTURE_2D,
                0,
                GLES32.GL_RGBA8,
                outW,
                outH,
                0,
                GLES32.GL_RGBA,
                GLES32.GL_UNSIGNED_BYTE,
                null,
            )

            GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, outFboArr[0])
            GLES32.glFramebufferTexture2D(
                GLES32.GL_FRAMEBUFFER,
                GLES32.GL_COLOR_ATTACHMENT0,
                GLES32.GL_TEXTURE_2D,
                outTexArr[0],
                0,
            )
            check(GLES32.glCheckFramebufferStatus(GLES32.GL_FRAMEBUFFER) == GLES32.GL_FRAMEBUFFER_COMPLETE) {
                "Offscreen output FBO incomplete at ${outW}x$outH"
            }

            GLES32.glBindVertexArray(emptyVao)
            val pixelBuf = ByteBuffer.allocateDirect(outW * outH * 4).order(ByteOrder.nativeOrder())

            pingPong.unpinBase()
            if (frames.size > 1) {
                mergeBurstIntoPingPong(frames)
            } else {
                runPass1IntoPingPong(meta, demosaicMode = 1)
            }

            // Capture linear RAW comparison bitmap right after demosaic/stack BEFORE destructive recipe passes.
            val rawCompareBitmap = if (includeRawComparison) {
                GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, outFboArr[0])
                GLES32.glViewport(0, 0, outW, outH)
                drawPass6(
                    frameLeft = 0f,
                    frameTop = 0f,
                    frameRight = 1f,
                    frameBottom = 1f,
                    cropU0 = crop.cropU0,
                    cropV0 = crop.cropV0,
                    cropU1 = crop.cropU1,
                    cropV1 = crop.cropV1,
                    rotationCw = rotationCw,
                    mirrorHorizontal = meta.isFrontCamera,
                    flipOutputY = true,
                    showZebra = false,
                    timeSec = 0f,
                    applyGrainVignette = false,
                    recipe = recipe,
                    recipeStrength = 1f,
                )
                readFramebufferToBitmap(outW, outH, pixelBuf)
            } else {
                null
            }

            // Run enabled NR + recipe stages in-place on pingPong and emit final processed JPEG bitmap
            val clamped = recipeStrength.coerceIn(0f, 1f)
            runDenoiseStage(stageFlags, noiseReductionLevel)
            if (clamped in 0.001f..0.999f) {
                pingPong.pinReadAsBase()
                runRecipeColorStages(meta, recipe, stageFlags)
            } else if (clamped >= 0.999f) {
                runRecipeColorStages(meta, recipe, stageFlags)
            }
            GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, outFboArr[0])
            GLES32.glViewport(0, 0, outW, outH)
            drawPass6(
                frameLeft = 0f,
                frameTop = 0f,
                frameRight = 1f,
                frameBottom = 1f,
                cropU0 = crop.cropU0,
                cropV0 = crop.cropV0,
                cropU1 = crop.cropU1,
                cropV1 = crop.cropV1,
                rotationCw = rotationCw,
                mirrorHorizontal = meta.isFrontCamera,
                flipOutputY = true,
                showZebra = false,
                timeSec = 0f,
                applyGrainVignette = stageFlags.grainAndVignette && clamped > 0.001f,
                recipe = recipe,
                recipeStrength = if (clamped <= 0.001f) 1f else clamped,
            )
            val processedBitmap = readFramebufferToBitmap(outW, outH, pixelBuf)
            pingPong.unpinBase()

            GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)
            GLES32.glBindVertexArray(0)
            GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, 0)
            checkGlError("renderOffscreenToBitmaps")
            return OffscreenRenderResult(processedBitmap, rawCompareBitmap)
        } finally {
            GLES32.glDeleteFramebuffers(1, outFboArr, 0)
            GLES32.glDeleteTextures(1, outTexArr, 0)
            // Free large full-res ping-pong buffers right after capture.
            pingPong.release()
        }
    }

    private fun mergeBurstIntoPingPong(frames: List<BurstRawFrame>) {
        val startMs = SystemClock.elapsedRealtime()
        val ref = frames.first()
        val refMeta = ref.metadata
        val w = pingPong.width
        val h = pingPong.height
        val texelW = 1f / w.coerceAtLeast(1)
        val texelH = 1f / h.coerceAtLeast(1)

        val (noiseS, noiseO) = if (refMeta.noiseProfileS > 0f) {
            Pair(refMeta.noiseProfileS, refMeta.noiseProfileO)
        } else {
            RawFrameMetadata.estimateNoiseProfileFromIso(refMeta.iso)
        }

        val fboArr = IntArray(2)
        val texArr = IntArray(3) // 0=refTex, 1=altTex, 2=flowTex
        GLES32.glGenFramebuffers(2, fboArr, 0)
        GLES32.glGenTextures(3, texArr, 0)
        val refFbo = fboArr[0]
        val altFbo = fboArr[1]
        val refTex = texArr[0]
        val altTex = texArr[1]
        val flowTex = texArr[2]

        try {
            // Allocate RGBA16F ref and alt scratch render targets
            for (pairIdx in 0..1) {
                val tex = texArr[pairIdx]
                val fbo = fboArr[pairIdx]
                GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, tex)
                GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
                GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
                GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
                GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
                GLES32.glTexImage2D(
                    GLES32.GL_TEXTURE_2D,
                    0,
                    GLES32.GL_RGBA16F,
                    w,
                    h,
                    0,
                    GLES32.GL_RGBA,
                    GLES32.GL_HALF_FLOAT,
                    null,
                )
                GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, fbo)
                GLES32.glFramebufferTexture2D(
                    GLES32.GL_FRAMEBUFFER,
                    GLES32.GL_COLOR_ATTACHMENT0,
                    GLES32.GL_TEXTURE_2D,
                    tex,
                    0,
                )
                check(GLES32.glCheckFramebufferStatus(GLES32.GL_FRAMEBUFFER) == GLES32.GL_FRAMEBUFFER_COMPLETE) {
                    "Burst scratch FBO[$pairIdx] incomplete at ${w}x$h"
                }
            }

            // Configure GL_RG16F optical-flow texture (guaranteed GL_LINEAR in ES 3.2 core)
            GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, flowTex)
            GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
            GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
            GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
            GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
            GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)

            // Seed refFbo and pingPong accumulator with Frame 0 (demosaiced via Malvar-He-Cutler 5x5)
            drawPass1ToFbo(refFbo, w, h, refMeta, demosaicMode = 1)
            runPass1IntoPingPong(refMeta, demosaicMode = 1)

            val refPyramid = RawBurstAligner.buildReferencePyramid(
                rawBytes = ref.rawBytes,
                width = refMeta.sensorWidth,
                height = refMeta.sensorHeight,
                rowStrideBytes = refMeta.rowStrideBytes,
                bayerPattern = refMeta.bayerPattern,
            )
            val flowBuf = ByteBuffer
                .allocateDirect(RawBurstAligner.TILE_COLS * RawBurstAligner.TILE_ROWS * 2 * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()

            var shiftSum = 0f
            for (i in 1 until frames.size) {
                val alt = frames[i]
                val expScale = RawBurstAligner.computeExposureScale(refMeta, alt.metadata)
                val field = RawBurstAligner.alignFrame(
                    ref = refPyramid,
                    altBytes = alt.rawBytes,
                    altRowStrideBytes = alt.metadata.rowStrideBytes,
                    exposureScale = expScale,
                )
                shiftSum += field.meanShiftPx

                flowBuf.clear()
                flowBuf.put(field.offsetsUv)
                flowBuf.flip()
                GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, flowTex)
                GLES32.glPixelStorei(GLES32.GL_UNPACK_ALIGNMENT, 4)
                GLES32.glPixelStorei(GLES32.GL_UNPACK_ROW_LENGTH, 0)
                GLES32.glTexImage2D(
                    GLES32.GL_TEXTURE_2D,
                    0,
                    GLES32.GL_RG16F,
                    field.cols,
                    field.rows,
                    0,
                    GLES32.GL_RG,
                    GLES32.GL_FLOAT,
                    flowBuf,
                )

                uploadRawFrame(alt.rawBytes, alt.metadata, fullResolution = true)
                drawPass1ToFbo(altFbo, w, h, alt.metadata, demosaicMode = 1)

                GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, pingPong.writeFboId())
                GLES32.glViewport(0, 0, w, h)
                GLES32.glUseProgram(burstMergeProgram)
                GLES32.glActiveTexture(GLES32.GL_TEXTURE0)
                GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, pingPong.readTextureId())
                GLES32.glUniform1i(bmAccumTexLoc, 0)
                GLES32.glActiveTexture(GLES32.GL_TEXTURE1)
                GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, refTex)
                GLES32.glUniform1i(bmRefTexLoc, 1)
                GLES32.glActiveTexture(GLES32.GL_TEXTURE2)
                GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, altTex)
                GLES32.glUniform1i(bmAltTexLoc, 2)
                GLES32.glActiveTexture(GLES32.GL_TEXTURE3)
                GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, flowTex)
                GLES32.glUniform1i(bmFlowTexLoc, 3)

                GLES32.glUniform2f(bmTexelSizeLoc, texelW, texelH)
                GLES32.glUniform1f(bmExposureScaleLoc, expScale)
                GLES32.glUniform1f(bmNoiseSLoc, noiseS)
                GLES32.glUniform1f(bmNoiseOLoc, noiseO)
                GLES32.glUniform1f(bmIsoLoc, refMeta.iso.toFloat())

                GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
                pingPong.swap()
            }

            GLES32.glActiveTexture(GLES32.GL_TEXTURE0)
            val mergeMs = SystemClock.elapsedRealtime() - startMs
            val meanShift = shiftSum / (frames.size - 1).coerceAtLeast(1)
            Log.i(
                TAG,
                "Merged ${frames.size} frames in ${mergeMs}ms " +
                    "(meanShift=${String.format(Locale.US, "%.2f", meanShift)}px, " +
                    "ISO=${refMeta.iso}, S=${String.format(Locale.US, "%.2e", noiseS)}, " +
                    "O=${String.format(Locale.US, "%.2e", noiseO)})",
            )
            checkGlError("mergeBurstIntoPingPong")
        } finally {
            GLES32.glActiveTexture(GLES32.GL_TEXTURE0)
            GLES32.glDeleteFramebuffers(2, fboArr, 0)
            GLES32.glDeleteTextures(3, texArr, 0)
        }
    }

    private fun readFramebufferToBitmap(width: Int, height: Int, reusableBuffer: ByteBuffer): Bitmap {
        reusableBuffer.clear()
        GLES32.glPixelStorei(GLES32.GL_PACK_ALIGNMENT, 4)
        GLES32.glPixelStorei(GLES32.GL_PACK_ROW_LENGTH, 0)
        GLES32.glReadPixels(0, 0, width, height, GLES32.GL_RGBA, GLES32.GL_UNSIGNED_BYTE, reusableBuffer)
        reusableBuffer.position(0)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            copyPixelsFromBuffer(reusableBuffer)
        }
    }

    private fun runPass1IntoPingPong(
        meta: RawFrameMetadata,
        demosaicMode: Int,
    ) {
        drawPass1ToFbo(
            targetFboId = pingPong.writeFboId(),
            width = pingPong.width,
            height = pingPong.height,
            meta = meta,
            demosaicMode = demosaicMode,
        )
        pingPong.swap()
    }

    private fun drawPass1ToFbo(
        targetFboId: Int,
        width: Int,
        height: Int,
        meta: RawFrameMetadata,
        demosaicMode: Int,
    ) {
        GLES32.glViewport(0, 0, width, height)
        GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, targetFboId)
        GLES32.glUseProgram(pass1Program)
        GLES32.glActiveTexture(GLES32.GL_TEXTURE0)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, rawTextureId)
        GLES32.glUniform1i(p1RawTexLoc, 0)
        GLES32.glUniform2i(p1SensorSizeLoc, meta.sensorWidth, meta.sensorHeight)
        GLES32.glUniform1i(p1BayerPatternLoc, meta.bayerPattern)
        GLES32.glUniform1i(p1DemosaicModeLoc, demosaicMode)
        GLES32.glUniform4f(
            p1BlackLevelLoc,
            meta.blackLevel[0],
            meta.blackLevel[1],
            meta.blackLevel[2],
            meta.blackLevel[3],
        )
        GLES32.glUniform1f(p1WhiteLevelLoc, meta.whiteLevel)
        GLES32.glUniform3f(p1WbGainsLoc, meta.wbGains[0], meta.wbGains[1], meta.wbGains[2])
        GLES32.glUniformMatrix3fv(p1CamToSrgbLoc, 1, false, meta.camToLinearSrgbColMajor, 0)
        GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
    }

    private fun runDenoiseStage(
        stageFlags: PipelineStageFlags,
        noiseReductionLevel: Int,
    ) {
        if (!stageFlags.noiseReduction || noiseReductionLevel <= 0) return
        GLES32.glViewport(0, 0, pingPong.width, pingPong.height)
        val texelW = 1f / pingPong.width.coerceAtLeast(1)
        val texelH = 1f / pingPong.height.coerceAtLeast(1)
        bindPingPongPass(pass1bProgram, p1bInputTexLoc)
        GLES32.glUniform2f(p1bTexelSizeLoc, texelW, texelH)
        GLES32.glUniform1f(p1bNoiseReductionLoc, noiseReductionLevel.coerceIn(0, 10).toFloat())
        GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
        pingPong.swap()
    }

    private fun runRecipeColorStages(
        meta: RawFrameMetadata,
        recipe: FilmRecipe,
        stageFlags: PipelineStageFlags,
    ) {
        GLES32.glViewport(0, 0, pingPong.width, pingPong.height)
        val texelW = 1f / pingPong.width.coerceAtLeast(1)
        val texelH = 1f / pingPong.height.coerceAtLeast(1)

        if (stageFlags.wbColorShift) {
            bindPingPongPass(pass2Program, p2InputTexLoc)
            GLES32.glUniform1f(p2ExposureBiasEvLoc, recipe.exposureBiasEv)
            GLES32.glUniform1f(p2WbRedShiftLoc, recipe.wbTempShift.toFloat())
            GLES32.glUniform1f(p2WbBlueShiftLoc, recipe.wbTintShift.toFloat())
            GLES32.glUniform1f(p2TargetKelvinLoc, recipe.wbKelvin.toFloat())
            GLES32.glUniform1f(p2SceneKelvinLoc, meta.estimatedCctKelvin)
            GLES32.glUniform1f(p2GreenTintLoc, recipe.greenTint)
            GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
            pingPong.swap()
        }
        if (stageFlags.dynamicRange) {
            bindPingPongPass(pass3Program, p3InputTexLoc)
            GLES32.glUniform1i(p3DynamicRangeLoc, recipe.dynamicRange)
            GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
            pingPong.swap()
        }
        if (stageFlags.toneCurve) {
            bindPingPongPass(pass4Program, p4InputTexLoc)
            GLES32.glUniform1f(p4HighlightToneLoc, recipe.highlightTone)
            GLES32.glUniform1f(p4ShadowToneLoc, recipe.shadowTone)
            GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
            pingPong.swap()
        }
        if (stageFlags.chromaRolloff) {
            bindPingPongPass(pass5Program, p5InputTexLoc)
            GLES32.glUniform1f(p5SaturationLoc, recipe.saturation)
            GLES32.glUniform1f(p5ChromaRolloffLoc, recipe.chromaRolloff)
            GLES32.glUniform1i(p5ColorProfileLoc, recipe.colorProfileIndex())
            GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
            pingPong.swap()
        }
        if (stageFlags.claritySharpness && (abs(recipe.clarity) >= 0.01f || abs(recipe.sharpness) >= 0.01f)) {
            bindPingPongPass(pass5bProgram, p5bInputTexLoc)
            GLES32.glUniform2f(p5bTexelSizeLoc, texelW, texelH)
            GLES32.glUniform1f(p5bClarityLoc, recipe.clarity)
            GLES32.glUniform1f(p5bSharpnessLoc, recipe.sharpness)
            GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
            pingPong.swap()
        }
    }

    private fun drawPass6(
        frameLeft: Float,
        frameTop: Float,
        frameRight: Float,
        frameBottom: Float,
        cropU0: Float,
        cropV0: Float,
        cropU1: Float,
        cropV1: Float,
        rotationCw: Int,
        mirrorHorizontal: Boolean,
        flipOutputY: Boolean,
        showZebra: Boolean,
        timeSec: Float,
        applyGrainVignette: Boolean,
        recipe: FilmRecipe,
        recipeStrength: Float = 1f,
    ) {
        GLES32.glUseProgram(pass6Program)
        GLES32.glActiveTexture(GLES32.GL_TEXTURE0)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, pingPong.readTextureId())
        GLES32.glUniform1i(p6InputTexLoc, 0)
        GLES32.glActiveTexture(GLES32.GL_TEXTURE1)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, pingPong.baseTextureId())
        GLES32.glUniform1i(p6BaseTexLoc, 1)
        GLES32.glUniform1f(p6RecipeStrengthLoc, recipeStrength.coerceIn(0f, 1f))
        GLES32.glUniform4f(p6FrameRectLoc, frameLeft, frameTop, frameRight, frameBottom)
        GLES32.glUniform4f(p6SensorCropRectLoc, cropU0, cropV0, cropU1, cropV1)
        GLES32.glUniform1i(p6RotationCwLoc, rotationCw)
        GLES32.glUniform1i(p6MirrorHorizontalLoc, if (mirrorHorizontal) 1 else 0)
        GLES32.glUniform1i(p6FlipOutputYLoc, if (flipOutputY) 1 else 0)
        GLES32.glUniform1i(p6ShowZebraLoc, if (showZebra) 1 else 0)
        GLES32.glUniform1f(p6TimeSecLoc, timeSec)
        GLES32.glUniform1i(p6ApplyGrainVignetteLoc, if (applyGrainVignette) 1 else 0)
        GLES32.glUniform1f(p6GrainStrengthLoc, recipe.grainStrength)
        GLES32.glUniform1f(p6GrainSizeLoc, recipe.grainSize)
        GLES32.glUniform1f(p6VignetteLoc, recipe.vignette)
        GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
        GLES32.glActiveTexture(GLES32.GL_TEXTURE1)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)
        GLES32.glActiveTexture(GLES32.GL_TEXTURE0)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)
    }

    private fun bindPingPongPass(program: Int, inputTexLocation: Int) {
        GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, pingPong.writeFboId())
        GLES32.glUseProgram(program)
        GLES32.glActiveTexture(GLES32.GL_TEXTURE0)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, pingPong.readTextureId())
        GLES32.glUniform1i(inputTexLocation, 0)
    }

    fun release() {
        pingPong.release()
        val programs = intArrayOf(
            pass1Program,
            pass1bProgram,
            pass2Program,
            pass3Program,
            pass4Program,
            pass5Program,
            pass5bProgram,
            pass6Program,
            burstMergeProgram,
        )
        for (prog in programs) {
            if (prog != 0) GLES32.glDeleteProgram(prog)
        }
        pass1Program = 0
        pass1bProgram = 0
        pass2Program = 0
        pass3Program = 0
        pass4Program = 0
        pass5Program = 0
        pass5bProgram = 0
        pass6Program = 0
        burstMergeProgram = 0

        if (rawTextureId != 0) {
            GLES32.glDeleteTextures(1, intArrayOf(rawTextureId), 0)
            rawTextureId = 0
        }
        if (emptyVao != 0) {
            GLES32.glDeleteVertexArrays(1, intArrayOf(emptyVao), 0)
            emptyVao = 0
        }
        hasUploadedFrame = false
    }

    private fun checkGlError(stage: String) {
        var err = GLES32.glGetError()
        while (err != GLES32.GL_NO_ERROR) {
            Log.e(TAG, "GL error at $stage: 0x${err.toString(16)}")
            err = GLES32.glGetError()
        }
    }

    companion object {
        private const val TAG = "RawFilmGL"
    }
}
