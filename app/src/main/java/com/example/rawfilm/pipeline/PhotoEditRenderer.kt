package com.example.rawfilm.pipeline

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.opengl.GLES32
import android.opengl.GLSurfaceView
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.recipes.PipelineStageFlags
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class PhotoEditRenderer(
    assets: AssetManager,
) : GLSurfaceView.Renderer {

    private val pipeline = PhotoEditPipeline(assets)
    private var viewportWidth = 0
    private var viewportHeight = 0

    private val pendingBitmapRef = AtomicReference<Bitmap?>(null)
    private val recipeRef = AtomicReference(
        FilmRecipe(
            id = "editor_original",
            name = "Original",
            description = "unedited photo",
            colorProfile = FilmRecipe.COLOR_PROFILE_NEUTRAL,
        ),
    )
    private val stageFlagsRef = AtomicReference(PipelineStageFlags())
    private val noiseReductionRef = AtomicInteger(0)
    private val bypassOriginalRef = AtomicBoolean(false)
    private val recipeStrengthRef = AtomicReference(1f)

    fun setSourceBitmap(bitmap: Bitmap) {
        pendingBitmapRef.set(bitmap)
    }

    fun setRecipe(recipe: FilmRecipe) {
        recipeRef.set(recipe)
    }

    fun setStageFlags(flags: PipelineStageFlags) {
        stageFlagsRef.set(flags)
    }

    fun setNoiseReductionLevel(level: Int) {
        noiseReductionRef.set(level.coerceIn(0, 10))
    }

    fun setBypassOriginal(bypass: Boolean) {
        bypassOriginalRef.set(bypass)
    }

    fun setRecipeStrength(strength: Float) {
        recipeStrengthRef.set(strength.coerceIn(0f, 1f))
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES32.glDisable(GLES32.GL_DEPTH_TEST)
        GLES32.glDisable(GLES32.GL_CULL_FACE)
        pipeline.init()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width
        viewportHeight = height
    }

    override fun onDrawFrame(gl: GL10?) {
        val bmp = pendingBitmapRef.getAndSet(null)
        if (bmp != null && !bmp.isRecycled) {
            pipeline.uploadBitmap(bmp)
        }
        if (viewportWidth > 0 && viewportHeight > 0) {
            pipeline.renderToScreen(
                viewportW = viewportWidth,
                viewportH = viewportHeight,
                recipe = recipeRef.get(),
                stageFlags = stageFlagsRef.get(),
                noiseReductionLevel = noiseReductionRef.get(),
                bypassOriginal = bypassOriginalRef.get(),
                recipeStrength = recipeStrengthRef.get(),
            )
        }
    }

    fun release() {
        pipeline.release()
    }
}
