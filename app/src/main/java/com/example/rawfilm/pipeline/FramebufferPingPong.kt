package com.example.rawfilm.pipeline

import android.opengl.GLES32
import android.util.Log

/**
 * Manages linear floating-point (`GL_RGBA16F`) offscreen framebuffers for multi-pass
 * shader ping-ponging, falling back to `GL_RGBA8` only if floating-point render targets are
 * unsupported by the GPU driver. A third slot is lazily allocated only when blending a partial
 * recipe strength so full-strength (`100%`) and bypass (`0%`) renders keep a 2-buffer footprint.
 */
class FramebufferPingPong {

    private val fbos = IntArray(3)
    private val textures = IntArray(3)
    private var readIndex = 0
    private var writeIndex = 1
    private var baseIndex = -1
    private var thirdSlotAllocated = false

    var width: Int = 0
        private set
    var height: Int = 0
        private set
    var isFloatTarget: Boolean = false
        private set

    fun resizeIfNeeded(targetWidth: Int, targetHeight: Int) {
        if (targetWidth <= 0 || targetHeight <= 0) return
        if (width == targetWidth && height == targetHeight && fbos[0] != 0) return

        release()
        width = targetWidth
        height = targetHeight

        if (!allocateTargets(targetWidth, targetHeight, useFloat16 = true)) {
            Log.w(TAG, "GL_RGBA16F FBO incomplete; falling back to GL_RGBA8")
            release()
            width = targetWidth
            height = targetHeight
            check(allocateTargets(targetWidth, targetHeight, useFloat16 = false)) {
                "Failed to allocate ping-pong FBOs at ${targetWidth}x$targetHeight"
            }
            isFloatTarget = false
        } else {
            isFloatTarget = true
        }

        readIndex = 0
        writeIndex = 1
        baseIndex = -1
        thirdSlotAllocated = false
        Log.i(
            TAG,
            "Allocated ping-pong FBOs ${width}x$height format=${if (isFloatTarget) "RGBA16F" else "RGBA8"}",
        )
    }

    private fun allocateTargets(w: Int, h: Int, useFloat16: Boolean): Boolean =
        allocateSlot(0, w, h, useFloat16) && allocateSlot(1, w, h, useFloat16)

    private fun allocateSlot(index: Int, w: Int, h: Int, useFloat16: Boolean): Boolean {
        val internalFormat = if (useFloat16) GLES32.GL_RGBA16F else GLES32.GL_RGBA8
        val type = if (useFloat16) GLES32.GL_HALF_FLOAT else GLES32.GL_UNSIGNED_BYTE

        val fboArr = IntArray(1)
        val texArr = IntArray(1)
        GLES32.glGenFramebuffers(1, fboArr, 0)
        GLES32.glGenTextures(1, texArr, 0)
        fbos[index] = fboArr[0]
        textures[index] = texArr[0]

        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, textures[index])
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MIN_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_MAG_FILTER, GLES32.GL_LINEAR)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_S, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexParameteri(GLES32.GL_TEXTURE_2D, GLES32.GL_TEXTURE_WRAP_T, GLES32.GL_CLAMP_TO_EDGE)
        GLES32.glTexImage2D(
            GLES32.GL_TEXTURE_2D,
            0,
            internalFormat,
            w,
            h,
            0,
            GLES32.GL_RGBA,
            type,
            null,
        )

        GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, fbos[index])
        GLES32.glFramebufferTexture2D(
            GLES32.GL_FRAMEBUFFER,
            GLES32.GL_COLOR_ATTACHMENT0,
            GLES32.GL_TEXTURE_2D,
            textures[index],
            0,
        )
        val status = GLES32.glCheckFramebufferStatus(GLES32.GL_FRAMEBUFFER)
        GLES32.glBindFramebuffer(GLES32.GL_FRAMEBUFFER, 0)
        GLES32.glBindTexture(GLES32.GL_TEXTURE_2D, 0)
        if (status != GLES32.GL_FRAMEBUFFER_COMPLETE) {
            Log.w(TAG, "FBO[$index] status=0x${status.toString(16)} useFloat16=$useFloat16")
            return false
        }
        return true
    }

    /**
     * Pins the current read buffer so subsequent recipe passes ping-pong across the remaining
     * two slots while preserving the base linear buffer for `pass6` cross-fading.
     */
    fun pinReadAsBase(): Int {
        if (!thirdSlotAllocated) {
            check(allocateSlot(2, width, height, isFloatTarget)) {
                "Failed to allocate 3rd ping-pong FBO slot at ${width}x$height"
            }
            thirdSlotAllocated = true
            Log.i(TAG, "Lazily allocated 3rd ping-pong FBO slot ${width}x$height")
        }
        baseIndex = readIndex
        writeIndex = (baseIndex + 1) % 3
        return textures[baseIndex]
    }

    fun unpinBase() {
        baseIndex = -1
        readIndex = 0
        writeIndex = 1
    }

    fun baseTextureId(): Int = if (baseIndex >= 0) textures[baseIndex] else textures[readIndex]

    fun writeFboId(): Int = fbos[writeIndex]

    fun readTextureId(): Int = textures[readIndex]

    fun swap() {
        if (baseIndex < 0) {
            val tmp = readIndex
            readIndex = writeIndex
            writeIndex = tmp
        } else {
            val nextRead = writeIndex
            val nextWrite = if (readIndex == baseIndex) (3 - baseIndex - writeIndex) else readIndex
            readIndex = nextRead
            writeIndex = nextWrite
        }
    }

    fun release() {
        for (i in 0..2) {
            if (fbos[i] != 0) {
                GLES32.glDeleteFramebuffers(1, intArrayOf(fbos[i]), 0)
                fbos[i] = 0
            }
            if (textures[i] != 0) {
                GLES32.glDeleteTextures(1, intArrayOf(textures[i]), 0)
                textures[i] = 0
            }
        }
        readIndex = 0
        writeIndex = 1
        baseIndex = -1
        thirdSlotAllocated = false
        width = 0
        height = 0
    }

    companion object {
        private const val TAG = "RawFilmGL"
    }
}
