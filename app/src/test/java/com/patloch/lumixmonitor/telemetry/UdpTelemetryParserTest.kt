package com.patloch.lumixmonitor.telemetry

class UdpTelemetryParserTest {

    private fun assertEquals(expected: Any, actual: Any) {
        check(expected == actual) { "Expected $expected, got $actual" }
    }

    fun testRecordingFlagFromHeaderOffset() {
        val data = ByteArray(256)
        val standbyTelemetry = UdpTelemetryParser.parseHeader(data, data.size, 254)
        assertEquals(false, standbyTelemetry.isRecording)

        val recTelemetry = UdpTelemetryParser.parseHeader(data, data.size, 238)
        assertEquals(true, recTelemetry.isRecording)
    }

    fun testParsedExposureValues() {
        val data = ByteArray(256)
        // Aperture f/4.0 -> fVal = 40 (0x0028)
        data[38] = 0x00
        data[39] = 0x28
        // Shutter 1/125 -> denom = 125 (0x007D)
        data[42] = 0x00
        data[43] = 0x7D
        // ISO 800 -> 800 (0x0320)
        data[46] = 0x03
        data[47] = 0x20
        // Battery 3 bars
        data[52] = 0x03

        val telemetry = UdpTelemetryParser.parseHeader(data, data.size, 254)
        assertEquals("f/4.0", telemetry.fStop)
        assertEquals("1/125", telemetry.shutterSpeed)
        assertEquals("ISO 800", telemetry.iso)
        assertEquals(75, telemetry.batteryPercent)
        assertEquals(3, telemetry.batteryBars)
    }

    companion object {
        @JvmStatic
        fun main(args: Array<String>) {
            val runner = UdpTelemetryParserTest()
            runner.testRecordingFlagFromHeaderOffset()
            runner.testParsedExposureValues()
            println("All UdpTelemetryParser tests passed successfully!")
        }
    }
}
