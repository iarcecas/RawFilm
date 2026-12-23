package com.example.rawfilm.pipeline

import android.content.res.AssetManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES32
import android.util.Log
import com.example.rawfilm.camera.AspectRatioMode
import com.example.rawfilm.camera.BurstRawFrame
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.recipes.PipelineStageFlags

/**
 * Headless EGL14 OpenGL ES 3.2 context used strictly on the background capture worker thread
 * to render full-resolution Malvar-He-Cutler frames (and multi-frame burst stacks) without
 * blocking the live viewfinder.
 */
class OffscreenRawProcessor(
    private val assets: AssetManager,
) {
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var pipeline: RawShaderPipeline? = null

    fun processFullRes(
        frames: List<BurstRawFrame>,
        displayRotationDeg: Int,
        aspectRatio: AspectRatioMode,
        recipe: FilmRecipe,
        stageFlags: PipelineStageFlags,
        noiseReductionLevel: Int,
        includeRawComparison: Boolean,
        recipeStrength: Float = 1f,
    ): OffscreenRenderResult {
        ensureInitialized()
        val pipe = pipeline ?: error("Offscreen RawShaderPipeline failed to initialize")
        return pipe.renderOffscreenToBitmaps(
            frames = frames,
            displayRotationDeg = displayRotationDeg,
            aspectRatio = aspectRatio,
            recipe = recipe,
            stageFlags = stageFlags,
            noiseReductionLevel = noiseReductionLevel,
            includeRawComparison = includeRawComparison,
            recipeStrength = recipeStrength,
        )
    }

    private fun ensureInitialized() {
        if (eglContext != EGL14.EGL_NO_CONTEXT && pipeline != null) {
            if (EGL14.eglGetCurrentContext() != eglContext) {
                EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
            }
            return
        }

        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay failed" }
        val versions = IntArray(2)
        check(EGL14.eglInitialize(display, versions, 0, versions, 1)) { "eglInitialize failed" }

        val configAttribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        check(EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0) {
            "eglChooseConfig failed for offscreen ES3 pbuffer"
        }
        val config = configs[0]!!

        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
            EGL14.EGL_NONE,
        )
        val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }

        val pbufferAttribs = intArrayOf(
            EGL14.EGL_WIDTH, 1,
            EGL14.EGL_HEIGHT, 1,
            EGL14.EGL_NONE,
        )
        val surface = EGL14.eglCreatePbufferSurface(display, config, pbufferAttribs, 0)
        check(surface != EGL14.EGL_NO_SURFACE) { "eglCreatePbufferSurface failed" }
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }

        eglDisplay = display
        eglContext = context
        eglSurface = surface

        GLES32.glDisable(GLES32.GL_DEPTH_TEST)
        GLES32.glDisable(GLES32.GL_CULL_FACE)

        pipeline = RawShaderPipeline(assets).also { it.init() }
        Log.i(TAG, "Offscreen EGL14 ES3 context initialized (${GLES32.glGetString(GLES32.GL_VERSION)})")
    }

    fun release() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT) {
            try {
                EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
                pipeline?.release()
            } catch (e: Exception) {
                Log.w(TAG, "Error releasing offscreen pipeline", e)
            }
            pipeline = null
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            eglContext = EGL14.EGL_NO_CONTEXT
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }

    companion object {
        private const val TAG = "RawFilmCapture"
    }
}
