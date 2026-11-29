package com.patloch.lumixmonitor.opengl

import java.io.ByteArrayInputStream

class CubeLutParserTest {

    private fun assertEquals(expected: Any, actual: Any) {
        check(expected == actual) { "Expected $expected, got $actual" }
    }

    fun testGenerateBuiltInVLog() {
        val lut = CubeLutParser.generateBuiltInVLogToRec709(17)
        assertEquals(17, lut.size)
        assertEquals(17 * 17 * 17 * 3, lut.buffer.capacity())
    }

    fun testParseCubeString() {
        val cubeContent = """
            # Title comment
            TITLE "Test LUT"
            LUT_3D_SIZE 2
            DOMAIN_MIN 0.0 0.0 0.0
            DOMAIN_MAX 1.0 1.0 1.0
            
            0.0 0.0 0.0
            1.0 0.0 0.0
            0.0 1.0 0.0
            1.0 1.0 0.0
            0.0 0.0 1.0
            1.0 0.0 1.0
            0.0 1.0 1.0
            1.0 1.0 1.0
        """.trimIndent()

        val stream = ByteArrayInputStream(cubeContent.toByteArray())
        val lut = CubeLutParser.parse(stream)

        assertEquals(2, lut.size)
        assertEquals(2 * 2 * 2 * 3, lut.buffer.capacity())
        // First entry: 0 0 0
        assertEquals(0.toByte(), lut.buffer.get(0))
        assertEquals(0.toByte(), lut.buffer.get(1))
        assertEquals(0.toByte(), lut.buffer.get(2))
        // Second entry: 1.0 0.0 0.0 -> 255 0 0
        assertEquals((-1).toByte(), lut.buffer.get(3)) // 255 as signed byte is -1
        assertEquals(0.toByte(), lut.buffer.get(4))
        assertEquals(0.toByte(), lut.buffer.get(5))
    }

    companion object {
        @JvmStatic
        fun main(args: Array<String>) {
            val runner = CubeLutParserTest()
            runner.testGenerateBuiltInVLog()
            runner.testParseCubeString()
            println("All CubeLutParser tests passed successfully!")
        }
    }
}
