package com.patloch.lumixmonitor

class JpegStreamScannerTest {

    private fun createPacket(length: Int, soiOffset: Int): ByteArray {
        val bytes = ByteArray(length)
        if (soiOffset >= 0 && soiOffset + 1 < length) {
            bytes[soiOffset] = 0xFF.toByte()
            bytes[soiOffset + 1] = 0xD8.toByte()
        }
        return bytes
    }

    private fun assertEquals(expected: Int, actual: Int) {
        check(expected == actual) { "Expected $expected, got $actual" }
    }

    fun testFastCheckCurrentOffset() {
        val packet = createPacket(1024, JpegStreamScanner.OFFSET_STANDBY)
        val offset = JpegStreamScanner.findJpegOffset(packet, packet.size, JpegStreamScanner.OFFSET_STANDBY)
        assertEquals(JpegStreamScanner.OFFSET_STANDBY, offset)
    }

    fun testTransitionStandbyToRecording() {
        // Camera starts recording: stream offset switches from 254 to 238
        val packet = createPacket(1024, JpegStreamScanner.OFFSET_RECORDING)
        val offset = JpegStreamScanner.findJpegOffset(packet, packet.size, JpegStreamScanner.OFFSET_STANDBY)
        assertEquals(JpegStreamScanner.OFFSET_RECORDING, offset)
    }

    fun testTransitionRecordingToStandby() {
        // Camera stops recording: stream offset switches from 238 to 254
        val packet = createPacket(1024, JpegStreamScanner.OFFSET_STANDBY)
        val offset = JpegStreamScanner.findJpegOffset(packet, packet.size, JpegStreamScanner.OFFSET_RECORDING)
        assertEquals(JpegStreamScanner.OFFSET_STANDBY, offset)
    }

    fun testFallbackScanForOtherLumixBodies() {
        // e.g. Lumix GH5 or S5II with header offset at 320
        val packet = createPacket(1024, 320)
        val offset = JpegStreamScanner.findJpegOffset(packet, packet.size, JpegStreamScanner.OFFSET_STANDBY)
        assertEquals(320, offset)
    }

    fun testInvalidOrCorruptPacketReturnsMinusOne() {
        // No JPEG SOI marker present
        val packet = ByteArray(1024)
        val offset = JpegStreamScanner.findJpegOffset(packet, packet.size, JpegStreamScanner.OFFSET_STANDBY)
        assertEquals(-1, offset)
    }

    fun testShortPacketReturnsMinusOne() {
        val packet = ByteArray(100)
        val offset = JpegStreamScanner.findJpegOffset(packet, packet.size, JpegStreamScanner.OFFSET_STANDBY)
        assertEquals(-1, offset)
    }

    companion object {
        @JvmStatic
        fun main(args: Array<String>) {
            val runner = JpegStreamScannerTest()
            runner.testFastCheckCurrentOffset()
            runner.testTransitionStandbyToRecording()
            runner.testTransitionRecordingToStandby()
            runner.testFallbackScanForOtherLumixBodies()
            runner.testInvalidOrCorruptPacketReturnsMinusOne()
            runner.testShortPacketReturnsMinusOne()
            println("All JpegStreamScanner tests passed successfully!")
        }
    }
}
