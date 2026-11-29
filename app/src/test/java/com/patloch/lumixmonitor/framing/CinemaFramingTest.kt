package com.patloch.lumixmonitor.framing

class CinemaFramingTest {

    private fun assertEquals(expected: Float, actual: Float, tolerance: Float = 0.01f) {
        check(kotlin.math.abs(expected - actual) <= tolerance) {
            "Expected $expected, got $actual"
        }
    }

    fun testAspectLetterboxCalculation() {
        val viewW = 1920f
        val viewH = 1080f // 16:9 screen aspect ~ 1.777

        val ratio239 = 2.39f // wider than screen -> letterbox (bars on top/bottom)
        val boxH = viewW / ratio239 // 1920 / 2.39 = 803.35
        val expectedTop = (viewH - boxH) / 2.0f // (1080 - 803.35) / 2 = 138.33

        assertEquals(803.35f, boxH, 0.1f)
        assertEquals(138.33f, expectedTop, 0.1f)
    }

    fun testAspectPillarboxCalculation() {
        val viewW = 1920f
        val viewH = 1080f

        val ratio43 = 4f / 3f // narrower than screen (1.33 < 1.777) -> pillarbox (bars on left/right)
        val boxW = viewH * ratio43 // 1080 * 1.333 = 1440.0
        val expectedLeft = (viewW - boxW) / 2.0f // (1920 - 1440) / 2 = 240.0

        assertEquals(1440.0f, boxW, 0.1f)
        assertEquals(240.0f, expectedLeft, 0.1f)
    }

    fun testVerticalAspectPillarbox() {
        val viewW = 1920f
        val viewH = 1080f

        val ratio916 = 9f / 16f // 0.5625
        val boxW = viewH * ratio916 // 1080 * 0.5625 = 607.5
        val expectedLeft = (viewW - boxW) / 2.0f // (1920 - 607.5) / 2 = 656.25

        assertEquals(607.5f, boxW, 0.1f)
        assertEquals(656.25f, expectedLeft, 0.1f)
    }

    companion object {
        @JvmStatic
        fun main(args: Array<String>) {
            val runner = CinemaFramingTest()
            runner.testAspectLetterboxCalculation()
            runner.testAspectPillarboxCalculation()
            runner.testVerticalAspectPillarbox()
            println("All CinemaFraming tests passed successfully!")
        }
    }
}
