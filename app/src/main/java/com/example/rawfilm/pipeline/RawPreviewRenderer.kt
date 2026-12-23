package com.example.rawfilm.pipeline

import android.content.res.AssetManager
import android.opengl.GLES32
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.util.Log
import com.example.rawfilm.camera.AspectRatioMode
import com.example.rawfilm.camera.RawFrameBufferPool
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.recipes.PipelineStageFlags
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class RawPreviewRenderer(
    assets: AssetManager,
    private val framePool: RawFrameBufferPool,
    private val displayRotationProvider: () -> Int,
    private val onGlFpsUpdated: (Float) -> Unit,
    private val onFrameLayoutUpdated: (ViewfinderFrameLayout) -> Unit,
) : GLSurfaceView.Renderer {

    private val pipeline = RawShaderPipeline(assets)
    private var viewportWidth = 0
    private var viewportHeight = 0

    private val aspectRatioRef = AtomicReference(AspectRatioMode.RATIO_4_3)
    private val showZebraRef = AtomicBoolean(false)
    private val recipeRef = AtomicReference(FilmRecipe.FALLBACK_CLASSIC_CHROME_WARM)
    private val stageFlagsRef = AtomicReference(PipelineStageFlags())
    private val noiseReductionLevelRef = AtomicInteger(3)
    private val bypassRecipeRef = AtomicBoolean(false)
    private val recipeStrengthRef = AtomicReference(1f)
    private val startTimeNs = System.nanoTime()

    private var fpsWindowStartMs = 0L
    private var fpsFrameCount = 0
    private var lastReportedLayout: ViewfinderFrameLayout? = null

    fun setAspectRatio(mode: AspectRatioMode) {
        aspectRatioRef.set(mode)
    }

    fun setShowZebra(enabled: Boolean) {
        showZebraRef.set(enabled)
    }

    fun setRecipe(recipe: FilmRecipe) {
        recipeRef.set(recipe)
    }

    fun setStageFlags(flags: PipelineStageFlags) {
        stageFlagsRef.set(flags)
    }

    fun setNoiseReductionLevel(level: Int) {
        noiseReductionLevelRef.set(level.coerceIn(0, 10))
    }

    fun setBypassRecipe(bypass: Boolean) {
        bypassRecipeRef.set(bypass)
    }

    fun setRecipeStrength(strength: Float) {
        recipeStrengthRef.set(strength.coerceIn(0f, 1f))
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val vendor = GLES32.glGetString(GLES32.GL_VENDOR)
        val renderer = GLES32.glGetString(GLES32.GL_RENDERER)
        val version = GLES32.glGetString(GLES32.GL_VERSION)
        val extensions = GLES32.glGetString(GLES32.GL_EXTENSIONS).orEmpty()
        val hasColorBufferFloat = extensions.contains("GL_EXT_color_buffer_float") ||
            extensions.contains("GL_EXT_color_buffer_half_float")
        Log.i(
            TAG,
            "GL surface created: vendor=$vendor renderer=$renderer version=$version " +
                "floatBufferExt=$hasColorBufferFloat",
        )
        GLES32.glDisable(GLES32.GL_DEPTH_TEST)
        GLES32.glDisable(GLES32.GL_CULL_FACE)
        pipeline.init()
        fpsWindowStartMs = SystemClock.elapsedRealtime()
        fpsFrameCount = 0
        lastReportedLayout = null
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width
        viewportHeight = height
        lastReportedLayout = null
        Log.i(TAG, "GL surface changed: ${width}x$height")
    }

    override fun onDrawFrame(gl: GL10?) {
        val slot = framePool.acquireForRender()
        if (slot != null) {
            try {
                pipeline.uploadRawFrame(slot.buffer, slot.metadata)
            } finally {
                framePool.releaseFromRender(slot.slotIndex)
            }
        }

        if (viewportWidth > 0 && viewportHeight > 0) {
            val timeSec = ((System.nanoTime() - startTimeNs) / 1_000_000_000.0).toFloat()
            val layout = pipeline.render(
                viewportWidth = viewportWidth,
                viewportHeight = viewportHeight,
                displayRotationDeg = displayRotationProvider(),
                aspectRatio = aspectRatioRef.get(),
                showZebra = showZebraRef.get(),
                timeSec = timeSec,
                recipe = recipeRef.get(),
                stageFlags = stageFlagsRef.get(),
                noiseReductionLevel = noiseReductionLevelRef.get(),
                bypassRecipe = bypassRecipeRef.get(),
                recipeStrength = recipeStrengthRef.get(),
            )
            if (layout != null && layout != lastReportedLayout) {
                lastReportedLayout = layout
                onFrameLayoutUpdated(layout)
            }
        }

        if (slot != null) {
            fpsFrameCount += 1
            val nowMs = SystemClock.elapsedRealtime()
            val elapsed = nowMs - fpsWindowStartMs
            if (elapsed >= 500L) {
                val fps = fpsFrameCount * 1000f / elapsed
                fpsFrameCount = 0
                fpsWindowStartMs = nowMs
                onGlFpsUpdated(fps)
            }
        }
    }

    fun release() {
        pipeline.release()
    }

    companion object {
        private const val TAG = "RawFilmGL"
    }
}
