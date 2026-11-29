package com.patloch.lumixmonitor

/**
 * High-performance dynamic scanner for JPEG Start Of Image (SOI) markers (0xFF, 0xD8)
 * in incoming UDP datagram payloads.
 *
 * Implements Phase 1 Task 1.2:
 * 1. Fast-check current offset (O(1) steady-state, 0 allocations)
 * 2. Fast-check standard Lumix offsets: 254 (standby) and 238 (recording)
 * 3. Fallback scan range 128..512 for other Lumix camera bodies (S5II, GH5, GH6, S1H)
 */
object JpegStreamScanner {
    const val OFFSET_STANDBY = 254
    const val OFFSET_RECORDING = 238
    const val SCAN_START = 128
    const val SCAN_MAX = 512

    /**
     * Checks if the 2-byte JPEG SOI marker (0xFF, 0xD8) is present at [offset].
     */
    fun isJpegMarkerAt(data: ByteArray, length: Int, offset: Int): Boolean {
        return offset >= 0 && offset + 1 < length &&
                (data[offset].toInt() and 0xFF == 0xFF) &&
                (data[offset + 1].toInt() and 0xFF == 0xD8)
    }

    /**
     * Resolves the JPEG payload offset within a UDP datagram packet.
     *
     * Returns the offset index, or -1 if no valid SOI marker was found.
     */
    fun findJpegOffset(data: ByteArray, length: Int, currentOffset: Int): Int {
        // 1. Fast-check current offset
        if (isJpegMarkerAt(data, length, currentOffset)) {
            return currentOffset
        }

        // 2. Fast-check standard Lumix offsets (standby vs recording)
        if (currentOffset != OFFSET_STANDBY && isJpegMarkerAt(data, length, OFFSET_STANDBY)) {
            return OFFSET_STANDBY
        }
        if (currentOffset != OFFSET_RECORDING && isJpegMarkerAt(data, length, OFFSET_RECORDING)) {
            return OFFSET_RECORDING
        }

        // 3. Fallback scan bytes 128..512 for other Lumix models
        val maxScan = minOf(length - 1, SCAN_MAX)
        for (i in SCAN_START until maxScan) {
            if ((data[i].toInt() and 0xFF == 0xFF) && (data[i + 1].toInt() and 0xFF == 0xD8)) {
                return i
            }
        }

        return -1
    }
}
