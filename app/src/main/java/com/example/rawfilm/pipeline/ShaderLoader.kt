package com.example.rawfilm.pipeline

import android.content.res.AssetManager
import android.opengl.GLES32
import android.util.Log

object ShaderLoader {

    private const val TAG = "RawFilmGL"
    private const val SHADER_ASSET_DIR = "pipeline/shaders"

    fun loadProgram(
        assets: AssetManager,
        vertexAssetName: String,
        fragmentAssetName: String,
    ): Int {
        val vertSource = readAssetText(assets, "$SHADER_ASSET_DIR/$vertexAssetName")
        val fragSource = readAssetText(assets, "$SHADER_ASSET_DIR/$fragmentAssetName")
        return compileProgram(vertSource, fragSource, "$vertexAssetName + $fragmentAssetName")
    }

    private fun readAssetText(assets: AssetManager, path: String): String =
        assets.open(path).bufferedReader().use { it.readText() }

    private fun compileProgram(vertSource: String, fragSource: String, label: String): Int {
        val vertShader = compileShader(GLES32.GL_VERTEX_SHADER, vertSource, "$label [VERT]")
        val fragShader = compileShader(GLES32.GL_FRAGMENT_SHADER, fragSource, "$label [FRAG]")

        val program = GLES32.glCreateProgram()
        check(program != 0) { "glCreateProgram returned 0 for $label" }
        GLES32.glAttachShader(program, vertShader)
        GLES32.glAttachShader(program, fragShader)
        GLES32.glLinkProgram(program)

        val linkStatus = IntArray(1)
        GLES32.glGetProgramiv(program, GLES32.GL_LINK_STATUS, linkStatus, 0)
        GLES32.glDeleteShader(vertShader)
        GLES32.glDeleteShader(fragShader)

        if (linkStatus[0] == 0) {
            val log = GLES32.glGetProgramInfoLog(program)
            GLES32.glDeleteProgram(program)
            Log.e(TAG, "Program link failed ($label): $log")
            error("Program link failed ($label): $log")
        }

        Log.i(TAG, "Compiled shader program: $label (id=$program)")
        return program
    }

    private fun compileShader(type: Int, source: String, label: String): Int {
        val shader = GLES32.glCreateShader(type)
        check(shader != 0) { "glCreateShader returned 0 for $label" }
        GLES32.glShaderSource(shader, source)
        GLES32.glCompileShader(shader)

        val compileStatus = IntArray(1)
        GLES32.glGetShaderiv(shader, GLES32.GL_COMPILE_STATUS, compileStatus, 0)
        if (compileStatus[0] == 0) {
            val log = GLES32.glGetShaderInfoLog(shader)
            GLES32.glDeleteShader(shader)
            Log.e(TAG, "Shader compile failed ($label):\n$log\nSource:\n$source")
            error("Shader compile failed ($label): $log")
        }
        return shader
    }
}
