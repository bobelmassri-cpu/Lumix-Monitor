package com.patloch.lumixmonitor.opengl

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Parses 3D LUT (.cube) files for OpenGL ES 3.0 GL_TEXTURE_3D uploading.
 * Supports standard 17x, 33x, and 64x LUT sizes, as well as procedural built-in
 * Panasonic V-Log to Rec.709 conversion.
 */
class CubeLutData(
    val size: Int,
    val buffer: ByteBuffer
)

object CubeLutParser {

    /**
     * Parses an Adobe .cube 3D LUT stream into a direct ByteBuffer formatted for GL_RGB.
     */
    fun parse(inputStream: InputStream): CubeLutData {
        val reader = BufferedReader(InputStreamReader(inputStream))
        var lutSize = 0
        val rawValues = mutableListOf<Float>()

        reader.useLines { lines ->
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue
                }

                if (trimmed.startsWith("LUT_3D_SIZE")) {
                    val parts = trimmed.split("\\s+".toRegex())
                    if (parts.size >= 2) {
                        lutSize = parts[1].toIntOrNull() ?: 0
                    }
                    continue
                }

                if (trimmed.startsWith("TITLE") ||
                    trimmed.startsWith("DOMAIN_MIN") ||
                    trimmed.startsWith("DOMAIN_MAX") ||
                    trimmed.startsWith("LUT_1D_SIZE")
                ) {
                    continue
                }

                val rgbTokens = trimmed.split("\\s+".toRegex())
                if (rgbTokens.size >= 3) {
                    val r = rgbTokens[0].toFloatOrNull()
                    val g = rgbTokens[1].toFloatOrNull()
                    val b = rgbTokens[2].toFloatOrNull()
                    if (r != null && g != null && b != null) {
                        rawValues.add(r)
                        rawValues.add(g)
                        rawValues.add(b)
                    }
                }
            }
        }

        require(lutSize > 0) { "Invalid or missing LUT_3D_SIZE in .cube file" }
        val expectedEntries = lutSize * lutSize * lutSize * 3
        require(rawValues.size >= expectedEntries) {
            "Insufficient LUT data: expected $expectedEntries floats, found ${rawValues.size}"
        }

        val byteBuffer = ByteBuffer.allocateDirect(expectedEntries).order(ByteOrder.nativeOrder())
        for (i in 0 until expectedEntries) {
            val clamped = min(1.0f, max(0.0f, rawValues[i]))
            byteBuffer.put((clamped * 255.0f).toInt().toByte())
        }
        byteBuffer.position(0)

        return CubeLutData(lutSize, byteBuffer)
    }

    /**
     * Procedurally generates a 33x33x33 Panasonic V-Log to Rec.709 3D LUT.
     * Uses Panasonic's official V-Log inverse transfer function and standard Rec.709 OETF.
     */
    fun generateBuiltInVLogToRec709(size: Int = 33): CubeLutData {
        val totalBytes = size * size * size * 3
        val buffer = ByteBuffer.allocateDirect(totalBytes).order(ByteOrder.nativeOrder())

        // Panasonic V-Log constants
        val cut2 = 0.181f
        val b = 0.00873f
        val c = 0.241514f
        val d = 0.599115f

        fun vLogToLinear(v: Float): Float {
            return if (v >= cut2) {
                10.0.pow(((v - d) / c).toDouble()).toFloat() - b
            } else {
                (v - 0.125f) / 5.6f
            }.coerceAtLeast(0.0f)
        }

        fun linearToRec709(l: Float): Float {
            return if (l < 0.018f) {
                4.5f * l
            } else {
                1.099f * l.pow(0.45f) - 0.099f
            }.coerceIn(0.0f, 1.0f)
        }

        val step = 1.0f / (size - 1)
        // Standard .cube indexing: Blue is outermost, Green is middle, Red is innermost
        for (bIdx in 0 until size) {
            val inB = bIdx * step
            val outB = linearToRec709(vLogToLinear(inB))
            for (gIdx in 0 until size) {
                val inG = gIdx * step
                val outG = linearToRec709(vLogToLinear(inG))
                for (rIdx in 0 until size) {
                    val inR = rIdx * step
                    val outR = linearToRec709(vLogToLinear(inR))

                    buffer.put((outR * 255.0f).toInt().toByte())
                    buffer.put((outG * 255.0f).toInt().toByte())
                    buffer.put((outB * 255.0f).toInt().toByte())
                }
            }
        }

        buffer.position(0)
        return CubeLutData(size, buffer)
    }
}
