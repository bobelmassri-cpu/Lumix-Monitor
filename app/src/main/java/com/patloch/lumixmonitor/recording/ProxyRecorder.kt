package com.patloch.lumixmonitor.recording

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.*
import android.os.Environment
import android.util.Log
import android.view.Surface
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean

/**
 * High-performance on-device H.264 proxy recorder using MediaCodec + MediaMuxer + EGLSurface.
 * Encodes the rendered OpenGL surface (with 3D LUT baked in) directly on GPU hardware silicon
 * with zero CPU frame copying.
 */
class ProxyRecorder {

    private var mediaCodec: MediaCodec? = null
    private var mediaMuxer: MediaMuxer? = null
    private var inputSurface: Surface? = null
    private var encoderEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var videoTrackIndex = -1
    private var muxerStarted = false
    private var outputFile: File? = null

    val isRecording = AtomicBoolean(false)
    private var drainThread: Thread? = null

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY

    fun start(
        context: Context,
        width: Int,
        height: Int
    ): File {
        if (isRecording.get()) {
            return outputFile ?: File("")
        }

        val alignedWidth = (width / 16) * 16
        val alignedHeight = (height / 16) * 16

        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        val file = File(dir, "Lumix_Proxy_$timeStamp.mp4")
        outputFile = file

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, alignedWidth, alignedHeight).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000) // 6 Mbps
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()
        codec.start()
        mediaCodec = codec

        mediaMuxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxerStarted = false
        videoTrackIndex = -1

        // Create EGLSurface bound to the MediaCodec input surface
        eglDisplay = EGL14.eglGetCurrentDisplay()
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val numConfigs = IntArray(1)
        val configAttribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, 0x0040, // EGL_OPENGL_ES3_BIT
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE
        )
        EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0)
        val eglConfig = configs[0] ?: throw RuntimeException("Failed to find compatible EGLConfig for recording")

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        encoderEglSurface = EGL14.eglCreateWindowSurface(
            eglDisplay,
            eglConfig,
            inputSurface,
            surfaceAttribs,
            0
        )
        if (encoderEglSurface == EGL14.EGL_NO_SURFACE) {
            val error = EGL14.eglGetError()
            throw RuntimeException("Failed to create encoder EGL surface: 0x" + Integer.toHexString(error))
        }

        isRecording.set(true)

        // Drain thread
        drainThread = Thread({
            drainEncoderLoop()
        }, "ProxyRecorder-Drain").apply { start() }

        Log.d("LUMIX", "Proxy recording started: ${file.absolutePath}")
        return file
    }

    /**
     * Renders a frame to the encoder's EGLSurface. Must be called from the OpenGL GLThread.
     */
    fun recordFrame(
        displaySurface: EGLSurface,
        eglContext: EGLContext,
        presentationTimeNs: Long,
        drawCallback: () -> Unit
    ) {
        if (!isRecording.get() || encoderEglSurface == EGL14.EGL_NO_SURFACE) return

        // 1. Switch to encoder EGLSurface
        EGL14.eglMakeCurrent(eglDisplay, encoderEglSurface, encoderEglSurface, eglContext)

        // 2. Draw frame (with LUT baked in)
        drawCallback()

        // 3. Set presentation timestamp and swap buffer to hardware encoder
        EGLExt.eglPresentationTimeANDROID(eglDisplay, encoderEglSurface, presentationTimeNs)
        EGL14.eglSwapBuffers(eglDisplay, encoderEglSurface)

        // 4. Restore original display surface
        EGL14.eglMakeCurrent(eglDisplay, displaySurface, displaySurface, eglContext)
    }

    fun stop(): File? {
        if (!isRecording.compareAndSet(true, false)) {
            return outputFile
        }

        try {
            mediaCodec?.signalEndOfInputStream()
            drainThread?.join(1500)
        } catch (e: Exception) {
            Log.w("LUMIX", "Error waiting for recorder drain: ${e.message}")
        }

        try {
            if (encoderEglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, encoderEglSurface)
                encoderEglSurface = EGL14.EGL_NO_SURFACE
            }
            inputSurface?.release()
            inputSurface = null

            mediaCodec?.stop()
            mediaCodec?.release()
            mediaCodec = null

            if (muxerStarted) {
                mediaMuxer?.stop()
            }
            mediaMuxer?.release()
            mediaMuxer = null
        } catch (e: Exception) {
            Log.w("LUMIX", "Error releasing recorder resources: ${e.message}")
        }

        Log.d("LUMIX", "Proxy recording stopped: ${outputFile?.absolutePath}")
        return outputFile
    }

    private fun drainEncoderLoop() {
        val codec = mediaCodec ?: return
        val bufferInfo = MediaCodec.BufferInfo()

        while (isRecording.get()) {
            drainOutput(codec, bufferInfo, timeoutUs = 10_000)
        }
        // Drain any remaining buffers after recording stopped
        drainOutput(codec, bufferInfo, timeoutUs = 50_000)
    }

    private fun drainOutput(codec: MediaCodec, bufferInfo: MediaCodec.BufferInfo, timeoutUs: Long) {
        while (true) {
            val status = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                status == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (muxerStarted) {
                        Log.w("LUMIX", "MediaCodec format changed twice")
                        return
                    }
                    val newFormat = codec.outputFormat
                    videoTrackIndex = mediaMuxer?.addTrack(newFormat) ?: -1
                    mediaMuxer?.start()
                    muxerStarted = true
                }
                status >= 0 -> {
                    val encodedBuffer = codec.getOutputBuffer(status)
                    if (encodedBuffer != null && bufferInfo.size > 0 && muxerStarted) {
                        encodedBuffer.position(bufferInfo.offset)
                        encodedBuffer.limit(bufferInfo.offset + bufferInfo.size)
                        mediaMuxer?.writeSampleData(videoTrackIndex, encodedBuffer, bufferInfo)
                    }
                    codec.releaseOutputBuffer(status, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        return
                    }
                }
            }
        }
    }
}
