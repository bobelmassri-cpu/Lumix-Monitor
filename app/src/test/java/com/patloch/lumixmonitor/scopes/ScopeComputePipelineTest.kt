package com.patloch.lumixmonitor.scopes

class ScopeComputePipelineTest {

    private fun assertEquals(expected: Any, actual: Any) {
        check(expected == actual) { "Expected $expected, got $actual" }
    }

    private fun assertTrue(condition: Boolean) {
        check(condition) { "Condition was false" }
    }

    fun testDownsamplingZeroAllocation() {
        val pipeline = ScopeComputePipeline()
        val srcWidth = 640
        val srcHeight = 480
        val src = IntArray(srcWidth * srcHeight) { 0xFF112233.toInt() }

        pipeline.downsample(src, srcWidth, srcHeight)
        assertEquals(256 * 144, pipeline.downsamplePixels.size)
        assertEquals(0xFF112233.toInt(), pipeline.downsamplePixels[0])
        assertEquals(0xFF112233.toInt(), pipeline.downsamplePixels[256 * 144 - 1])
    }

    fun testWaveformComputation() {
        val pipeline = ScopeComputePipeline()
        // Fill half image with black (0 IRE), half with full white (100 IRE)
        for (i in 0 until (256 * 144) / 2) {
            pipeline.downsamplePixels[i] = 0xFF000000.toInt()
        }
        for (i in (256 * 144) / 2 until (256 * 144)) {
            pipeline.downsamplePixels[i] = 0xFFFFFFFF.toInt()
        }

        pipeline.compute(ScopeType.WAVEFORM)

        // Check that column 0 has energy at IRE 0 and IRE 99
        val binLow = pipeline.waveformBins[0 * 100 + 0]
        val binHigh = pipeline.waveformBins[0 * 100 + 99]
        assertTrue(binLow > 0)
        assertTrue(binHigh > 0)
    }

    fun testVectorscopeSkinToneRange() {
        val pipeline = ScopeComputePipeline()
        // Caucasian / typical human skin tone sample: R=210, G=150, B=120
        val skinColor = (0xFF shl 24) or (210 shl 16) or (150 shl 8) or 120
        pipeline.downsamplePixels.fill(skinColor)

        pipeline.compute(ScopeType.VECTORSCOPE, 1.0f)

        // Find the peak coordinates on the 128x128 vectorscope
        var maxPeak = 0
        var peakX = -1
        var peakY = -1
        for (y in 0 until 128) {
            for (x in 0 until 128) {
                val count = pipeline.vectorscopeBins[y * 128 + x]
                if (count > maxPeak) {
                    maxPeak = count
                    peakX = x
                    peakY = y
                }
            }
        }

        assertTrue(maxPeak > 0)
        // Center is (64, 64). Skin tone should fall in upper-left quadrant (X < 64, Y < 64)
        assertTrue(peakX < 64)
        assertTrue(peakY < 64)
    }

    companion object {
        @JvmStatic
        fun main(args: Array<String>) {
            val runner = ScopeComputePipelineTest()
            runner.testDownsamplingZeroAllocation()
            runner.testWaveformComputation()
            runner.testVectorscopeSkinToneRange()
            println("All ScopeComputePipeline tests passed successfully!")
        }
    }
}
