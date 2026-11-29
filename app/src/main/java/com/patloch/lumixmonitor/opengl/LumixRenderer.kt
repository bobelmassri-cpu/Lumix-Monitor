package com.patloch.lumixmonitor.opengl

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.SystemClock
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * High-performance OpenGL ES 3.0 renderer implementing the Monitor+ video pipeline:
 * Input Texture -> De-Log / 3D LUT -> Assist (Peaking / Dual Zebras / False Color) -> Geometry Transform.
 */
class LumixRenderer : GLSurfaceView.Renderer {

    // -------------------------------------------------------------------------
    // Configuration & State
    // -------------------------------------------------------------------------

    // LUT (Task 2.2)
    @Volatile var lutEnabled: Boolean = false
    @Volatile var lutOpacity: Float = 1.0f
    @Volatile var splitWipeEnabled: Boolean = false
    @Volatile var splitWipePosition: Float = 0.5f
    @Volatile var preLutAnalysis: Boolean = true

    // False Color (Task 2.3)
    // 0 = Off, 1 = Standard IRE, 2 = ARRI, 3 = Atomos, 4 = Custom
    @Volatile var falseColorProfile: Int = 0
    @Volatile var vLogNormalization: Boolean = false

    // Focus Peaking (Task 2.4)
    @Volatile var peakingEnabled: Boolean = false
    @Volatile var peakingThreshold: Float = 3.0f
    @Volatile var peakingColor: FloatArray = floatArrayOf(1.0f, 0.0f, 0.0f) // Red default
    @Volatile var monochromeAssist: Boolean = false

    // Dual Zebras (Task 2.5)
    @Volatile var zebra1Enabled: Boolean = false
    @Volatile var zebra1Threshold: Float = 95.0f
    @Volatile var zebra2Enabled: Boolean = false
    @Volatile var zebra2Low: Float = 65.0f
    @Volatile var zebra2High: Float = 75.0f

    // Geometry & Transform (Task 2.6)
    @Volatile var anamorphicRatio: Float = 1.0f
    @Volatile var flipH: Boolean = false
    @Volatile var flipV: Boolean = false
    @Volatile var rotate180: Boolean = false
    @Volatile var zoomScale: Float = 1.0f
    @Volatile var panX: Float = 0.0f
    @Volatile var panY: Float = 0.0f

    // Onion Skin (Task 4.2)
    @Volatile var onionEnabled: Boolean = false
    @Volatile var onionOpacity: Float = 0.5f
    private var pendingOnionBitmap: Bitmap? = null

    // Proxy Recorder (Task 4.3)
    val proxyRecorder = com.patloch.lumixmonitor.recording.ProxyRecorder()

    // -------------------------------------------------------------------------
    // Internal GL Handles
    // -------------------------------------------------------------------------

    private var programId = 0
    private var inputTextureId = 0
    private var lut3DTextureId = 0
    private var onionTextureId = 0

    // Vertex attributes / uniforms
    private var aPositionHandle = 0
    private var aTexCoordHandle = 0
    private var uMvpMatrixHandle = 0
    private var uTextureHandle = 0
    private var uLut3DHandle = 0
    private var uOnionTextureHandle = 0
    private var uOnionEnabledHandle = 0
    private var uOnionOpacityHandle = 0
    private var uLutEnabledHandle = 0
    private var uLutOpacityHandle = 0
    private var uSplitWipeEnabledHandle = 0
    private var uSplitWipePositionHandle = 0
    private var uPreLutAnalysisHandle = 0
    private var uFalseColorProfileHandle = 0
    private var uVLogNormalizationHandle = 0
    private var uPeakingEnabledHandle = 0
    private var uPeakingThresholdHandle = 0
    private var uPeakingColorHandle = 0
    private var uMonochromeAssistHandle = 0
    private var uTexelSizeHandle = 0
    private var uZebra1EnabledHandle = 0
    private var uZebra1ThresholdHandle = 0
    private var uZebra2EnabledHandle = 0
    private var uZebra2LowHandle = 0
    private var uZebra2HighHandle = 0
    private var uTimeHandle = 0

    private val vertexBuffer: FloatBuffer
    private val mvpMatrix = FloatArray(16)

    private var viewportWidth = 1920
    private var viewportHeight = 1080
    private var frameWidth = 640
    private var frameHeight = 480

    // Frame synchronization
    private val frameLock = Any()
    private var pendingBitmap: Bitmap? = null
    private var newFrameAvailable = false
    private var pendingLutData: CubeLutData? = null

    private val startTime = SystemClock.uptimeMillis()

    init {
        // Quad vertices (X, Y, U, V)
        val quadCoords = floatArrayOf(
            -1.0f, -1.0f, 0.0f, 1.0f,
             1.0f, -1.0f, 1.0f, 1.0f,
            -1.0f,  1.0f, 0.0f, 0.0f,
             1.0f,  1.0f, 1.0f, 0.0f
        )
        vertexBuffer = ByteBuffer.allocateDirect(quadCoords.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(quadCoords)
                position(0)
            }
    }

    fun updateFrame(bitmap: Bitmap) {
        synchronized(frameLock) {
            pendingBitmap = bitmap
            newFrameAvailable = true
        }
    }

    fun setCustomLut(lutData: CubeLutData) {
        synchronized(frameLock) {
            pendingLutData = lutData
        }
    }

    // -------------------------------------------------------------------------
    // GLSurfaceView.Renderer Callbacks
    // -------------------------------------------------------------------------

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.0f, 0.0f, 0.0f, 1.0f)
        setupShaders()
        setupInputTexture()
        setupOnionTexture()
        setupDefaultLut()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width
        viewportHeight = height
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        // Upload new camera frame if available
        var bitmapToUpload: Bitmap? = null
        var lutToUpload: CubeLutData? = null
        var onionToUpload: Bitmap? = null
        synchronized(frameLock) {
            if (newFrameAvailable) {
                bitmapToUpload = pendingBitmap
                newFrameAvailable = false
            }
            if (pendingLutData != null) {
                lutToUpload = pendingLutData
                pendingLutData = null
            }
            if (pendingOnionBitmap != null) {
                onionToUpload = pendingOnionBitmap
                pendingOnionBitmap = null
            }
        }

        if (lutToUpload != null) {
            upload3DLut(lutToUpload!!)
        }

        if (onionToUpload != null && !onionToUpload!!.isRecycled) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, onionTextureId)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, onionToUpload!!, 0)
        }

        if (bitmapToUpload != null && !bitmapToUpload!!.isRecycled) {
            val bmp = bitmapToUpload!!
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inputTextureId)
            if (bmp.width != frameWidth || bmp.height != frameHeight) {
                frameWidth = bmp.width
                frameHeight = bmp.height
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            } else {
                GLUtils.texSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, bmp)
            }
        }

        GLES30.glUseProgram(programId)

        // Geometry Transform Matrix (Task 2.6)
        calculateMvpMatrix()
        GLES30.glUniformMatrix4fv(uMvpMatrixHandle, 1, false, mvpMatrix, 0)

        // Textures
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inputTextureId)
        GLES30.glUniform1i(uTextureHandle, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lut3DTextureId)
        GLES30.glUniform1i(uLut3DHandle, 1)

        // Onion Skin texture (Task 4.2)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, onionTextureId)
        GLES30.glUniform1i(uOnionTextureHandle, 2)
        GLES30.glUniform1i(uOnionEnabledHandle, if (onionEnabled) 1 else 0)
        GLES30.glUniform1f(uOnionOpacityHandle, onionOpacity)

        // LUT uniforms (Task 2.2)
        GLES30.glUniform1i(uLutEnabledHandle, if (lutEnabled) 1 else 0)
        GLES30.glUniform1f(uLutOpacityHandle, lutOpacity)
        GLES30.glUniform1i(uSplitWipeEnabledHandle, if (splitWipeEnabled) 1 else 0)
        GLES30.glUniform1f(uSplitWipePositionHandle, splitWipePosition)
        GLES30.glUniform1i(uPreLutAnalysisHandle, if (preLutAnalysis) 1 else 0)

        // False Color uniforms (Task 2.3)
        GLES30.glUniform1i(uFalseColorProfileHandle, falseColorProfile)
        GLES30.glUniform1i(uVLogNormalizationHandle, if (vLogNormalization) 1 else 0)

        // Peaking uniforms (Task 2.4)
        GLES30.glUniform1i(uPeakingEnabledHandle, if (peakingEnabled) 1 else 0)
        GLES30.glUniform1f(uPeakingThresholdHandle, peakingThreshold)
        GLES30.glUniform3fv(uPeakingColorHandle, 1, peakingColor, 0)
        GLES30.glUniform1i(uMonochromeAssistHandle, if (monochromeAssist) 1 else 0)
        GLES30.glUniform2f(uTexelSizeHandle, 1.0f / frameWidth.toFloat(), 1.0f / frameHeight.toFloat())

        // Dual Zebras uniforms (Task 2.5)
        GLES30.glUniform1i(uZebra1EnabledHandle, if (zebra1Enabled) 1 else 0)
        GLES30.glUniform1f(uZebra1ThresholdHandle, zebra1Threshold)
        GLES30.glUniform1i(uZebra2EnabledHandle, if (zebra2Enabled) 1 else 0)
        GLES30.glUniform1f(uZebra2LowHandle, zebra2Low)
        GLES30.glUniform1f(uZebra2HighHandle, zebra2High)

        val elapsedSeconds = (SystemClock.uptimeMillis() - startTime) / 1000.0f
        GLES30.glUniform1f(uTimeHandle, elapsedSeconds)

        // VBO attributes
        vertexBuffer.position(0)
        GLES30.glEnableVertexAttribArray(aPositionHandle)
        GLES30.glVertexAttribPointer(aPositionHandle, 2, GLES30.GL_FLOAT, false, 4 * 4, vertexBuffer)

        vertexBuffer.position(2)
        GLES30.glEnableVertexAttribArray(aTexCoordHandle)
        GLES30.glVertexAttribPointer(aTexCoordHandle, 2, GLES30.GL_FLOAT, false, 4 * 4, vertexBuffer)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        // Task 4.3: Hardware Proxy Recording (encodes OpenGL surface with LUT directly on GPU)
        if (proxyRecorder.isRecording.get()) {
            val displaySurface = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
            val eglContext = EGL14.eglGetCurrentContext()
            val presentationTimeNs = System.nanoTime()
            proxyRecorder.recordFrame(displaySurface, eglContext, presentationTimeNs) {
                GLES30.glViewport(0, 0, frameWidth, frameHeight)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            }
            GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
        }

        GLES30.glDisableVertexAttribArray(aPositionHandle)
        GLES30.glDisableVertexAttribArray(aTexCoordHandle)
    }

    // -------------------------------------------------------------------------
    // Geometry Matrix Calculation (Task 2.6)
    // -------------------------------------------------------------------------

    private fun calculateMvpMatrix() {
        Matrix.setIdentityM(mvpMatrix, 0)

        // 1. Pan offset (scaled by zoom)
        Matrix.translateM(mvpMatrix, 0, panX, panY, 0f)

        // 2. Pinch-to-Zoom
        Matrix.scaleM(mvpMatrix, 0, zoomScale, zoomScale, 1f)

        // 3. Aspect Ratio Fit & Anamorphic Desqueeze
        val effectiveAspect = (frameWidth.toFloat() / frameHeight.toFloat()) * anamorphicRatio
        val screenAspect = viewportWidth.toFloat() / viewportHeight.toFloat()

        var scaleX: Float
        var scaleY: Float

        if (effectiveAspect > screenAspect) {
            scaleX = 1.0f
            scaleY = screenAspect / effectiveAspect
        } else {
            scaleX = effectiveAspect / screenAspect
            scaleY = 1.0f
        }

        // 4. Orientation flips & 180 rotate
        if (flipH) scaleX = -scaleX
        if (flipV) scaleY = -scaleY
        if (rotate180) {
            scaleX = -scaleX
            scaleY = -scaleY
        }

        Matrix.scaleM(mvpMatrix, 0, scaleX, scaleY, 1f)
    }

    // -------------------------------------------------------------------------
    // GL Setup & 3D LUT Texture
    // -------------------------------------------------------------------------

    private fun setupInputTexture() {
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        inputTextureId = textures[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inputTextureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }

    private fun setupOnionTexture() {
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        onionTextureId = textures[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, onionTextureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }

    fun setOnionSkinBitmap(bitmap: Bitmap) {
        synchronized(frameLock) {
            pendingOnionBitmap = bitmap
            onionEnabled = true
        }
    }

    fun captureCurrentFrameAsOnion() {
        synchronized(frameLock) {
            val current = pendingBitmap
            if (current != null && !current.isRecycled) {
                pendingOnionBitmap = current.copy(current.config ?: Bitmap.Config.ARGB_8888, false)
                onionEnabled = true
            }
        }
    }

    private fun setupDefaultLut() {
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        lut3DTextureId = textures[0]
        val builtInLut = CubeLutParser.generateBuiltInVLogToRec709(33)
        upload3DLut(builtInLut)
    }

    private fun upload3DLut(lut: CubeLutData) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lut3DTextureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D,
            0,
            GLES30.GL_RGB,
            lut.size,
            lut.size,
            lut.size,
            0,
            GLES30.GL_RGB,
            GLES30.GL_UNSIGNED_BYTE,
            lut.buffer
        )
    }

    // -------------------------------------------------------------------------
    // Shaders
    // -------------------------------------------------------------------------

    private fun setupShaders() {
        val vertexShader = compileShader(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER_SRC)
        val fragmentShader = compileShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER_SRC)

        programId = GLES30.glCreateProgram()
        GLES30.glAttachShader(programId, vertexShader)
        GLES30.glAttachShader(programId, fragmentShader)
        GLES30.glLinkProgram(programId)

        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(programId, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val error = GLES30.glGetProgramInfoLog(programId)
            GLES30.glDeleteProgram(programId)
            throw RuntimeException("GL Program link failed: $error")
        }

        aPositionHandle = GLES30.glGetAttribLocation(programId, "aPosition")
        aTexCoordHandle = GLES30.glGetAttribLocation(programId, "aTexCoord")
        uMvpMatrixHandle = GLES30.glGetUniformLocation(programId, "uMvpMatrix")
        uTextureHandle = GLES30.glGetUniformLocation(programId, "uTexture")
        uLut3DHandle = GLES30.glGetUniformLocation(programId, "uLut3D")
        uOnionTextureHandle = GLES30.glGetUniformLocation(programId, "uOnionTexture")
        uOnionEnabledHandle = GLES30.glGetUniformLocation(programId, "uOnionEnabled")
        uOnionOpacityHandle = GLES30.glGetUniformLocation(programId, "uOnionOpacity")
        uLutEnabledHandle = GLES30.glGetUniformLocation(programId, "uLutEnabled")
        uLutOpacityHandle = GLES30.glGetUniformLocation(programId, "uLutOpacity")
        uSplitWipeEnabledHandle = GLES30.glGetUniformLocation(programId, "uSplitWipeEnabled")
        uSplitWipePositionHandle = GLES30.glGetUniformLocation(programId, "uSplitWipePosition")
        uPreLutAnalysisHandle = GLES30.glGetUniformLocation(programId, "uPreLutAnalysis")
        uFalseColorProfileHandle = GLES30.glGetUniformLocation(programId, "uFalseColorProfile")
        uVLogNormalizationHandle = GLES30.glGetUniformLocation(programId, "uVLogNormalization")
        uPeakingEnabledHandle = GLES30.glGetUniformLocation(programId, "uPeakingEnabled")
        uPeakingThresholdHandle = GLES30.glGetUniformLocation(programId, "uPeakingThreshold")
        uPeakingColorHandle = GLES30.glGetUniformLocation(programId, "uPeakingColor")
        uMonochromeAssistHandle = GLES30.glGetUniformLocation(programId, "uMonochromeAssist")
        uTexelSizeHandle = GLES30.glGetUniformLocation(programId, "uTexelSize")
        uZebra1EnabledHandle = GLES30.glGetUniformLocation(programId, "uZebra1Enabled")
        uZebra1ThresholdHandle = GLES30.glGetUniformLocation(programId, "uZebra1Threshold")
        uZebra2EnabledHandle = GLES30.glGetUniformLocation(programId, "uZebra2Enabled")
        uZebra2LowHandle = GLES30.glGetUniformLocation(programId, "uZebra2Low")
        uZebra2HighHandle = GLES30.glGetUniformLocation(programId, "uZebra2High")
        uTimeHandle = GLES30.glGetUniformLocation(programId, "uTime")
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw RuntimeException("Shader compilation failed: $log")
        }
        return shader
    }

    companion object {
        private const val VERTEX_SHADER_SRC = """#version 300 es
layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;

uniform mat4 uMvpMatrix;
out vec2 vTexCoord;

void main() {
    vTexCoord = aTexCoord;
    gl_Position = uMvpMatrix * vec4(aPosition, 0.0, 1.0);
}
"""

        private const val FRAGMENT_SHADER_SRC = """#version 300 es
precision highp float;
precision mediump sampler3D;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;
uniform sampler3D uLut3D;
uniform sampler2D uOnionTexture;
uniform bool uOnionEnabled;
uniform float uOnionOpacity;

// LUT uniforms
uniform bool uLutEnabled;
uniform float uLutOpacity;
uniform bool uSplitWipeEnabled;
uniform float uSplitWipePosition;
uniform bool uPreLutAnalysis;

// False Color uniforms
uniform int uFalseColorProfile;
uniform bool uVLogNormalization;

// Focus Peaking uniforms
uniform bool uPeakingEnabled;
uniform float uPeakingThreshold;
uniform vec3 uPeakingColor;
uniform bool uMonochromeAssist;
uniform vec2 uTexelSize;

// Dual Zebras uniforms
uniform bool uZebra1Enabled;
uniform float uZebra1Threshold;
uniform bool uZebra2Enabled;
uniform float uZebra2Low;
uniform float uZebra2High;
uniform float uTime;

vec3 getFalseColor(float ire, int profile) {
    if (profile == 1) {
        // Standard Cinema IRE
        if (ire < 4.0)   return vec3(0.5, 0.0, 0.5); // Purple (clipping black)
        if (ire < 10.0)  return vec3(0.0, 0.0, 1.0); // Blue (underexposed)
        if (ire < 20.0)  return vec3(0.0, 0.3, 0.6); // Dark teal
        if (ire < 42.0)  return vec3(0.2, 0.2, 0.2); // Gray
        if (ire < 48.0)  return vec3(0.0, 0.8, 0.0); // Green (18% middle gray)
        if (ire < 60.0)  return vec3(0.3, 0.3, 0.3); // Gray
        if (ire < 75.0)  return vec3(1.0, 1.0, 0.0); // Yellow (skin tone)
        if (ire < 85.0)  return vec3(1.0, 0.5, 0.0); // Orange
        if (ire < 95.0)  return vec3(1.0, 0.0, 0.0); // Red (near clipping)
        return vec3(1.0, 1.0, 1.0);                  // White (clipped highlights)
    } else if (profile == 2) {
        // ARRI False Color Profile
        if (ire < 2.0)   return vec3(0.4, 0.0, 0.4); // Purple (clipped blacks)
        if (ire < 5.0)   return vec3(0.0, 0.0, 0.8); // Blue
        if (ire < 38.0)  return vec3(0.3, 0.3, 0.3); // Mid-tone neutral
        if (ire < 42.0)  return vec3(0.0, 1.0, 0.0); // Green (18% neutral grey)
        if (ire < 52.0)  return vec3(0.4, 0.4, 0.4); // Mid-tone neutral
        if (ire < 56.0)  return vec3(1.0, 0.4, 0.7); // Pink (skin tone)
        if (ire < 95.0)  return vec3(0.5, 0.5, 0.5); // Neutral high
        if (ire < 99.0)  return vec3(1.0, 1.0, 0.0); // Yellow (highlight warning)
        return vec3(1.0, 0.0, 0.0);                  // Red (clipped highlights)
    } else if (profile == 3) {
        // Atomos False Color Profile
        if (ire < 5.0)   return vec3(0.0, 0.0, 0.5);
        if (ire < 15.0)  return vec3(0.0, 0.5, 1.0);
        if (ire < 35.0)  return vec3(0.0, 0.7, 0.2);
        if (ire < 45.0)  return vec3(0.2, 1.0, 0.2);
        if (ire < 65.0)  return vec3(1.0, 0.8, 0.0);
        if (ire < 85.0)  return vec3(1.0, 0.4, 0.0);
        if (ire < 98.0)  return vec3(0.9, 0.0, 0.0);
        return vec3(1.0, 1.0, 1.0);
    } else {
        // Custom IRE profile (high visibility bands)
        if (ire < 5.0)   return vec3(0.0, 0.0, 0.0);
        if (ire < 40.0)  return vec3(0.2, 0.2, 0.5);
        if (ire < 50.0)  return vec3(0.0, 1.0, 0.0); // 18% gray target
        if (ire < 65.0)  return vec3(0.4, 0.4, 0.4);
        if (ire < 75.0)  return vec3(1.0, 0.9, 0.0); // Skin tones
        if (ire < 95.0)  return vec3(0.6, 0.6, 0.6);
        return vec3(1.0, 0.0, 0.0);                  // Red clip
    }
}

vec3 getElZoneColor(vec3 rgb) {
    float v = rgb.r;
    float linearVal = (v >= 0.181) ? (pow(10.0, (v - 0.599115) / 0.241514) - 0.00873) : ((v - 0.125) / 5.6);
    linearVal = max(linearVal, 0.00005);
    float stops = log2(linearVal / 0.18);

    if (stops >= 6.0) return vec3(1.0, 1.0, 1.0);        // +6 EV White Clip
    if (stops >= 5.0) return vec3(1.0, 0.2, 0.2);        // +5 EV Light Red
    if (stops >= 4.0) return vec3(0.9, 0.0, 0.0);        // +4 EV Red
    if (stops >= 3.0) return vec3(1.0, 0.5, 0.0);        // +3 EV Orange
    if (stops >= 2.0) return vec3(1.0, 0.9, 0.0);        // +2 EV Yellow
    if (stops >= 1.0) return vec3(1.0, 0.5, 0.8);        // +1 EV Pink (Caucasian skin highlight)
    if (stops >= -0.5) return vec3(0.0, 0.9, 0.1);       // -0.5..+1.0 EV Green (18% Middle Gray target)
    if (stops >= -1.5) return vec3(0.0, 0.5, 0.1);       // -1 EV Dark Green
    if (stops >= -2.5) return vec3(0.4, 0.5, 0.2);       // -2 EV Olive
    if (stops >= -3.5) return vec3(0.0, 0.7, 0.9);       // -3 EV Cyan
    if (stops >= -4.5) return vec3(0.0, 0.2, 0.8);       // -4 EV Blue
    if (stops >= -5.5) return vec3(0.5, 0.0, 0.5);       // -5 EV Purple
    return vec3(0.0, 0.0, 0.0);                          // < -5.5 EV Clipped Black
}

void main() {
    vec4 raw = texture(uTexture, vTexCoord);

    // 1. De-Log / 3D LUT Pass
    vec3 graded = raw.rgb;
    if (uLutEnabled) {
        vec3 lutSample = texture(uLut3D, raw.rgb).rgb;
        graded = mix(raw.rgb, lutSample, uLutOpacity);
    }

    // Split-Screen Wipe
    vec3 baseColor = graded;
    if (uSplitWipeEnabled) {
        if (vTexCoord.x < uSplitWipePosition) {
            baseColor = raw.rgb;
        }
        // White vertical divider line
        if (abs(vTexCoord.x - uSplitWipePosition) < uTexelSize.x * 2.0) {
            fragColor = vec4(1.0, 1.0, 1.0, 1.0);
            return;
        }
    }

    // Onion Skin Blend (Task 4.2)
    if (uOnionEnabled) {
        vec4 ghost = texture(uOnionTexture, vTexCoord);
        baseColor = mix(baseColor, ghost.rgb, uOnionOpacity);
    }

    // 2. Pre-LUT vs Post-LUT Analysis Selection
    vec3 analysisColor = uPreLutAnalysis ? raw.rgb : baseColor;
    float luma = dot(analysisColor, vec3(0.2126, 0.7152, 0.0722));

    if (uVLogNormalization) {
        luma = clamp((luma - 0.073) / (0.800 - 0.073), 0.0, 1.0);
    }
    float ire = luma * 100.0;

    // 3. False Color / EL Zone Pass
    if (uFalseColorProfile > 0) {
        if (uFalseColorProfile == 5) {
            fragColor = vec4(getElZoneColor(analysisColor), 1.0);
        } else {
            fragColor = vec4(getFalseColor(ire, uFalseColorProfile), 1.0);
        }
        return;
    }

    // 4. Focus Peaking (Sobel filter in GLSL)
    if (uPeakingEnabled) {
        float tl = dot(texture(uTexture, vTexCoord + vec2(-uTexelSize.x, -uTexelSize.y)).rgb, vec3(0.2126, 0.7152, 0.0722));
        float t  = dot(texture(uTexture, vTexCoord + vec2(0.0,           -uTexelSize.y)).rgb, vec3(0.2126, 0.7152, 0.0722));
        float tr = dot(texture(uTexture, vTexCoord + vec2( uTexelSize.x, -uTexelSize.y)).rgb, vec3(0.2126, 0.7152, 0.0722));
        float l  = dot(texture(uTexture, vTexCoord + vec2(-uTexelSize.x, 0.0)).rgb,           vec3(0.2126, 0.7152, 0.0722));
        float r  = dot(texture(uTexture, vTexCoord + vec2( uTexelSize.x, 0.0)).rgb,           vec3(0.2126, 0.7152, 0.0722));
        float bl = dot(texture(uTexture, vTexCoord + vec2(-uTexelSize.x,  uTexelSize.y)).rgb, vec3(0.2126, 0.7152, 0.0722));
        float b  = dot(texture(uTexture, vTexCoord + vec2(0.0,            uTexelSize.y)).rgb, vec3(0.2126, 0.7152, 0.0722));
        float br = dot(texture(uTexture, vTexCoord + vec2( uTexelSize.x,  uTexelSize.y)).rgb, vec3(0.2126, 0.7152, 0.0722));

        float gx = -tl - 2.0 * l - bl + tr + 2.0 * r + br;
        float gy = -tl - 2.0 * t - tr + bl + 2.0 * b + br;
        float edge = sqrt(gx * gx + gy * gy);

        if (edge > (uPeakingThreshold * 0.04)) {
            baseColor = uPeakingColor;
        } else if (uMonochromeAssist) {
            baseColor = vec3(luma);
        }
    }

    // 5. Dual Animated Zebra Stripes
    if (uZebra1Enabled && ire >= uZebra1Threshold) {
        float stripe1 = step(0.5, fract((gl_FragCoord.x + gl_FragCoord.y + uTime * 45.0) / 16.0));
        baseColor = mix(baseColor, vec3(stripe1, 0.0, 0.0), 0.75);
    } else if (uZebra2Enabled && ire >= uZebra2Low && ire <= uZebra2High) {
        float stripe2 = step(0.5, fract((gl_FragCoord.x - gl_FragCoord.y + uTime * 45.0) / 16.0));
        baseColor = mix(baseColor, vec3(0.0, stripe2 * 0.8, stripe2), 0.75);
    }

    fragColor = vec4(baseColor, 1.0);
}
"""
    }
}
