package com.example.rawfilm.pipeline

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.opengl.GLES32
import android.opengl.GLUtils
import android.util.Log
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.recipes.PipelineStageFlags
import com.example.rawfilm.recipes.colorProfileIndex
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Reuses RawFilm's exact modular GLSL recipe passes (`pass1b`..`pass6`) on already-rendered
 * gallery JPEGs by decoding sRGB to linear via `pass0_srgb_to_linear.frag`.
 */
class PhotoEditPipeline(
    private val assets: AssetManager,
) {
    private var emptyVao = 0
    private var sourceTexId = 0
    private var srcWidth = 0
    private var srcHeight = 0

    private var pass0Program = 0
    private var pass1bProgram = 0
    private var pass2Program = 0
    private var pass3Program = 0
    private var pass4Program = 0
    private var pass5Program = 0
    private var pass5bProgram = 0
    private var pass6Program = 0
    private val pingPong = FramebufferPingPong()

    private var p0ImageTexLoc = -1

    private var p1bInputTexLoc = -1
    private var p1bTexelSizeLoc = -1
    private var p1bNoiseReductionLoc = -1

    private var p2InputTexLoc = -1
    private var p2ExposureBiasEvLoc = -1
    private var p2WbRedShiftLoc = -1
    private var p2WbBlueShiftLoc = -1
    private var p2TargetKelvinLoc = -1
    private var p2SceneKelvinLoc = -1
    private var p2GreenTintLoc = -1

    private var p3InputTexLoc = -1
    private var p3DynamicRangeLoc = -1

    private var p4InputTexLoc = -1
    private var p4HighlightToneLoc = -1
    private var p4ShadowToneLoc = -1

    private var p5InputTexLoc = -1
    private var p5SaturationLoc = -1
    private var p5ChromaRolloffLoc = -1
    private var p5ColorProfileLoc = -1

    private var p5bInputTexLoc = -1
    private var p5bTexelSizeLoc = -1
    private var p5bClarityLoc = -1
    private var p5bSharpnessLoc = -1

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

    private var hasUploadedImage = false

    fun init() {
        val vaoArr = IntArray(1)
        GLES32.glGenVertexArrays(1, vaoArr, 0)
        emptyVao = vaoArr[0]

        val texArr = IntArray(1)
        GLES32.glGenTextures(1, texArr, 0)
        sourceTexId = texArr[0]
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, sourceTexId)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)

        pass0Program = ShaderLoader.loadProgram(assets, "fullscreen_quad.vert", "pass0_srgb_to_linear.frag")
        p0ImageTexLoc = GLES32.glGetUniformLocation(pass0Program, "uImageTex")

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

        hasUploadedImage = false
        checkGlError("init")
    }

    fun uploadBitmap(bitmap: Bitmap) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return
        srcWidth = bitmap.width
        srcHeight = bitmap.height
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, sourceTexId)
        GLES32.glPixelStorei(GLES32.GL_UNPACK_ALIGNMENT, 4)
        GLES32.glPixelStorei(GLES32.GL_UNPACK_ROW_LENGTH, 0)
        GLUtils.texImage2D(GLES32.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)
        pingPong.resizeIfNeeded(srcWidth, srcHeight)
        hasUploadedImage = true
        checkGlError("uploadBitmap")
    }

    fun renderToScreen(
        viewportW: Int,
        viewportH: Int,
        recipe: FilmRecipe,
        stageFlags: PipelineStageFlags,
        noiseReductionLevel: Int,
        bypassOriginal: Boolean,
        recipeStrength: Float = 1f,
    ) {
        GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, 0)
        GLES32.glViewport(0, 0, viewportW, viewportH)
        GLES32.glClearColor(0.05098f, 0.05098f, 0.05882f, 1f) // #0D0D0F
        GLES32.glClear(GLES32.GL_COLOR_BUFFER_BIT)
        if (!hasUploadedImage || srcWidth <= 0 || srcHeight <= 0) return

        val clamped = recipeStrength.coerceIn(0f, 1f)
        GLES32.glBindVertexArray(emptyVao)
        pingPong.unpinBase()
        runPass0AndRecipeStages(recipe, stageFlags, noiseReductionLevel, bypassOriginal, clamped)

        val srcAspect = srcWidth.toFloat() / srcHeight.toFloat()
        val vpAspect = viewportW.toFloat() / viewportH.coerceAtLeast(1).toFloat()
        val left: Float
        val top: Float
        val right: Float
        val bottom: Float
        if (srcAspect > vpAspect) {
            val fitH = vpAspect / srcAspect
            left = 0f
            right = 1f
            top = (1f - fitH) * 0.5f
            bottom = top + fitH
        } else {
            val fitW = srcAspect / vpAspect
            top = 0f
            bottom = 1f
            left = (1f - fitW) * 0.5f
            right = left + fitW
        }

        GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, 0)
        GLES32.glViewport(0, 0, viewportW, viewportH)
        drawPass6(
            frameLeft = left,
            frameTop = top,
            frameRight = right,
            frameBottom = bottom,
            flipOutputY = false,
            applyGrainVignette = !bypassOriginal && stageFlags.grainAndVignette && clamped > 0.001f,
            recipe = recipe,
            recipeStrength = if (bypassOriginal || clamped <= 0.001f) 1f else clamped,
        )
        pingPong.unpinBase()

        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)
        GLES32.glBindVertexArray(0)
        checkGlError("renderToScreen")
    }

    fun renderOffscreenToBitmap(
        sourceBitmap: Bitmap,
        recipe: FilmRecipe,
        stageFlags: PipelineStageFlags,
        noiseReductionLevel: Int,
        recipeStrength: Float = 1f,
    ): Bitmap {
        uploadBitmap(sourceBitmap)
        val outW = sourceBitmap.width
        val outH = sourceBitmap.height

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
                "PhotoEdit output FBO incomplete at ${outW}x$outH"
            }

            val clamped = recipeStrength.coerceIn(0f, 1f)
            GLES32.glBindVertexArray(emptyVao)
            pingPong.unpinBase()
            runPass0AndRecipeStages(recipe, stageFlags, noiseReductionLevel, bypassOriginal = false, recipeStrength = clamped)

            GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, outFboArr[0])
            GLES32.glViewport(0, 0, outW, outH)
            drawPass6(
                frameLeft = 0f,
                frameTop = 0f,
                frameRight = 1f,
                frameBottom = 1f,
                flipOutputY = true,
                applyGrainVignette = stageFlags.grainAndVignette && clamped > 0.001f,
                recipe = recipe,
                recipeStrength = if (clamped <= 0.001f) 1f else clamped,
            )
            pingPong.unpinBase()

            val buf = ByteBuffer.allocateDirect(outW * outH * 4).order(ByteOrder.nativeOrder())
            GLES32.glPixelStorei(GLES32.GL_PACK_ALIGNMENT, 4)
            GLES32.glPixelStorei(GLES32.GL_PACK_ROW_LENGTH, 0)
            GLES32.glReadPixels(0, 0, outW, outH, GLES32.GL_RGBA, GLES32.GL_UNSIGNED_BYTE, buf)
            buf.position(0)
            return Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888).apply {
                copyPixelsFromBuffer(buf)
            }
        } finally {
            GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)
            GLES32.glBindVertexArray(0)
            GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, 0)
            GLES32.glDeleteFramebuffers(1, outFboArr, 0)
            GLES32.glDeleteTextures(1, outTexArr, 0)
            pingPong.release()
        }
    }

    private fun runPass0AndRecipeStages(
        recipe: FilmRecipe,
        stageFlags: PipelineStageFlags,
        noiseReductionLevel: Int,
        bypassOriginal: Boolean,
        recipeStrength: Float,
    ) {
        GLES32.glViewport(0, 0, pingPong.width, pingPong.height)
        val texelW = 1f / pingPong.width.coerceAtLeast(1)
        val texelH = 1f / pingPong.height.coerceAtLeast(1)

        // Pass 0: decode sRGB photo -> linear float RGBA16F
        GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, pingPong.writeFboId())
        GLES32.glUseProgram(pass0Program)
        GLES32.glActiveTexture(GLES32.GL_TEXTURE0)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, sourceTexId)
        GLES32.glUniform1i(p0ImageTexLoc, 0)
        GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
        pingPong.swap()

        if (bypassOriginal) return

        if (stageFlags.noiseReduction && noiseReductionLevel > 0) {
            bindPingPongPass(pass1bProgram, p1bInputTexLoc)
            GLES32.glUniform2f(p1bTexelSizeLoc, texelW, texelH)
            GLES32.glUniform1f(p1bNoiseReductionLoc, noiseReductionLevel.coerceIn(0, 10).toFloat())
            GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
            pingPong.swap()
        }

        if (recipeStrength <= 0.001f) return
        if (recipeStrength < 0.999f) {
            pingPong.pinReadAsBase()
        }
        if (stageFlags.wbColorShift) {
            bindPingPongPass(pass2Program, p2InputTexLoc)
            GLES32.glUniform1f(p2ExposureBiasEvLoc, recipe.exposureBiasEv)
            GLES32.glUniform1f(p2WbRedShiftLoc, recipe.wbTempShift.toFloat())
            GLES32.glUniform1f(p2WbBlueShiftLoc, recipe.wbTintShift.toFloat())
            GLES32.glUniform1f(p2TargetKelvinLoc, recipe.wbKelvin.toFloat())
            GLES32.glUniform1f(p2SceneKelvinLoc, 5500f)
            GLES32.glUniform1f(p2GreenTintLoc, recipe.greenTint)
            GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
            pingPong.swap()
        }
        if (stageFlags.dynamicRange && recipe.dynamicRange > 100) {
            bindPingPongPass(pass3Program, p3InputTexLoc)
            GLES32.glUniform1i(p3DynamicRangeLoc, recipe.dynamicRange)
            GLES32.glDrawArrays(GLES32.GL_TRIANGLES, 0, 3)
            pingPong.swap()
        }
        if (stageFlags.toneCurve && (abs(recipe.highlightTone) >= 0.01f || abs(recipe.shadowTone) >= 0.01f)) {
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
        flipOutputY: Boolean,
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
        GLES32.glUniform4f(p6SensorCropRectLoc, 0f, 0f, 1f, 1f)
        GLES32.glUniform1i(p6RotationCwLoc, 0)
        GLES32.glUniform1i(p6MirrorHorizontalLoc, 0)
        GLES32.glUniform1i(p6FlipOutputYLoc, if (flipOutputY) 1 else 0)
        GLES32.glUniform1i(p6ShowZebraLoc, 0)
        GLES32.glUniform1f(p6TimeSecLoc, 0f)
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
            pass0Program,
            pass1bProgram,
            pass2Program,
            pass3Program,
            pass4Program,
            pass5Program,
            pass5bProgram,
            pass6Program,
        )
        for (prog in programs) {
            if (prog != 0) GLES32.glDeleteProgram(prog)
        }
        pass0Program = 0
        pass1bProgram = 0
        pass2Program = 0
        pass3Program = 0
        pass4Program = 0
        pass5Program = 0
        pass5bProgram = 0
        pass6Program = 0

        if (sourceTexId != 0) {
            GLES32.glDeleteTextures(1, intArrayOf(sourceTexId), 0)
            sourceTexId = 0
        }
        if (emptyVao != 0) {
            GLES32.glDeleteVertexArrays(1, intArrayOf(emptyVao), 0)
            emptyVao = 0
        }
        hasUploadedImage = false
    }

    private fun checkGlError(stage: String) {
        var err = GLES32.glGetError()
        while (err != GLES32.GL_NO_ERROR) {
            Log.e(TAG, "GL error at $stage: 0x${err.toString(16)}")
            err = GLES32.glGetError()
        }
    }

    companion object {
        private const val TAG = "RawFilmEditorGL"
    }
}
