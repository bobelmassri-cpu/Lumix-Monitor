package com.patloch.lumixmonitor.scopes

import java.util.Arrays

enum class ScopeType {
    OFF,
    WAVEFORM,
    RGB_PARADE,
    VECTORSCOPE,
    HISTOGRAM
}

enum class ScopeSize(val label: String, val widthDp: Int, val heightDp: Int) {
    SMALL("S", 220, 124),
    MEDIUM("M", 280, 158),
    LARGE("L", 360, 202)
}

/**
 * High-performance, zero-allocation compute engine for cinema video scopes:
 * - Luma Waveform (256x100 IRE)
 * - RGB Parade (3x85x100 IRE)
 * - Vectorscope (128x128 UV with Skin-Tone I-Line)
 * - RGB + Luma Histogram (256 bins)
 */
class ScopeComputePipeline {

    companion object {
        const val DOWNSAMPLE_WIDTH = 256
        const val DOWNSAMPLE_HEIGHT = 144
        const val WAVEFORM_HEIGHT = 100
        const val PARADE_WIDTH = 85
        const val VECTORSCOPE_SIZE = 128
    }

    // Zero-allocation reusable buffers
    val downsamplePixels = IntArray(DOWNSAMPLE_WIDTH * DOWNSAMPLE_HEIGHT)

    // Waveform: [col: 0..255][ire: 0..99]
    val waveformBins = IntArray(DOWNSAMPLE_WIDTH * WAVEFORM_HEIGHT)

    // Parade: 3 channels x 85 cols x 100 IRE
    val paradeBinsR = IntArray(PARADE_WIDTH * WAVEFORM_HEIGHT)
    val paradeBinsG = IntArray(PARADE_WIDTH * WAVEFORM_HEIGHT)
    val paradeBinsB = IntArray(PARADE_WIDTH * WAVEFORM_HEIGHT)

    // Vectorscope: 128x128 grid
    val vectorscopeBins = IntArray(VECTORSCOPE_SIZE * VECTORSCOPE_SIZE)

    // Histogram: 256 bins
    val histR = IntArray(256)
    val histG = IntArray(256)
    val histB = IntArray(256)
    val histL = IntArray(256)
    var maxHistCount = 1

    /**
     * Subsamples input frame pixels into the pre-allocated [DOWNSAMPLE_WIDTH] x [DOWNSAMPLE_HEIGHT] buffer.
     * Zero heap allocation.
     */
    fun downsample(srcPixels: IntArray, srcWidth: Int, srcHeight: Int) {
        val xRatio = srcWidth.toFloat() / DOWNSAMPLE_WIDTH
        val yRatio = srcHeight.toFloat() / DOWNSAMPLE_HEIGHT

        var dstIdx = 0
        for (y in 0 until DOWNSAMPLE_HEIGHT) {
            val srcY = (y * yRatio).toInt().coerceIn(0, srcHeight - 1)
            val srcRowOffset = srcY * srcWidth
            for (x in 0 until DOWNSAMPLE_WIDTH) {
                val srcX = (x * xRatio).toInt().coerceIn(0, srcWidth - 1)
                downsamplePixels[dstIdx++] = srcPixels[srcRowOffset + srcX]
            }
        }
    }

    /**
     * Computes scopes based on active [scopeType].
     * Zero heap allocation hot path.
     */
    fun compute(type: ScopeType, vectorscopeZoom: Float = 1.0f) {
        when (type) {
            ScopeType.OFF -> return
            ScopeType.WAVEFORM -> computeWaveform()
            ScopeType.RGB_PARADE -> computeParade()
            ScopeType.VECTORSCOPE -> computeVectorscope(vectorscopeZoom)
            ScopeType.HISTOGRAM -> computeHistogram()
        }
    }

    private fun computeWaveform() {
        Arrays.fill(waveformBins, 0)
        for (x in 0 until DOWNSAMPLE_WIDTH) {
            for (y in 0 until DOWNSAMPLE_HEIGHT) {
                val pixel = downsamplePixels[y * DOWNSAMPLE_WIDTH + x]
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF

                val luma = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255.0f
                val ire = (luma * 99.0f).toInt().coerceIn(0, 99)
                waveformBins[x * WAVEFORM_HEIGHT + ire]++
            }
        }
    }

    private fun computeParade() {
        Arrays.fill(paradeBinsR, 0)
        Arrays.fill(paradeBinsG, 0)
        Arrays.fill(paradeBinsB, 0)

        for (x in 0 until DOWNSAMPLE_WIDTH) {
            val px = ((x * PARADE_WIDTH) / DOWNSAMPLE_WIDTH).coerceIn(0, PARADE_WIDTH - 1)
            for (y in 0 until DOWNSAMPLE_HEIGHT) {
                val pixel = downsamplePixels[y * DOWNSAMPLE_WIDTH + x]
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF

                val rIre = ((r / 255.0f) * 99.0f).toInt().coerceIn(0, 99)
                val gIre = ((g / 255.0f) * 99.0f).toInt().coerceIn(0, 99)
                val bIre = ((b / 255.0f) * 99.0f).toInt().coerceIn(0, 99)

                paradeBinsR[px * WAVEFORM_HEIGHT + rIre]++
                paradeBinsG[px * WAVEFORM_HEIGHT + gIre]++
                paradeBinsB[px * WAVEFORM_HEIGHT + bIre]++
            }
        }
    }

    private fun computeVectorscope(zoom: Float) {
        Arrays.fill(vectorscopeBins, 0)
        val center = VECTORSCOPE_SIZE / 2.0f
        val halfSize = VECTORSCOPE_SIZE / 2.0f

        val totalPixels = DOWNSAMPLE_WIDTH * DOWNSAMPLE_HEIGHT
        for (i in 0 until totalPixels) {
            val pixel = downsamplePixels[i]
            val r = ((pixel shr 16) and 0xFF) / 255.0f
            val g = ((pixel shr 8) and 0xFF) / 255.0f
            val b = (pixel and 0xFF) / 255.0f

            // Rec.709 U and V chroma coordinates
            val u = -0.14713f * r - 0.28886f * g + 0.43600f * b
            val v =  0.61500f * r - 0.51499f * g - 0.10001f * b

            val x = (center + u * halfSize * 2.0f * zoom).toInt()
            val y = (center - v * halfSize * 2.0f * zoom).toInt()

            if (x in 0 until VECTORSCOPE_SIZE && y in 0 until VECTORSCOPE_SIZE) {
                vectorscopeBins[y * VECTORSCOPE_SIZE + x]++
            }
        }
    }

    private fun computeHistogram() {
        Arrays.fill(histR, 0)
        Arrays.fill(histG, 0)
        Arrays.fill(histB, 0)
        Arrays.fill(histL, 0)
        maxHistCount = 1

        val totalPixels = DOWNSAMPLE_WIDTH * DOWNSAMPLE_HEIGHT
        for (i in 0 until totalPixels) {
            val pixel = downsamplePixels[i]
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            val luma = (0.2126f * r + 0.7152f * g + 0.0722f * b).toInt().coerceIn(0, 255)

            histR[r]++
            histG[g]++
            histB[b]++
            histL[luma]++
        }

        for (i in 0 until 256) {
            val maxLocal = maxOf(histR[i], histG[i], histB[i], histL[i])
            if (maxLocal > maxHistCount) {
                maxHistCount = maxLocal
            }
        }
    }
}
