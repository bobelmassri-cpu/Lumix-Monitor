package com.patloch.lumixmonitor.telemetry

import java.util.Locale

data class CameraTelemetry(
    val isRecording: Boolean = false,
    val fStop: String = "f/2.8",
    val shutterSpeed: String = "1/50",
    val iso: String = "ISO 640",
    val batteryPercent: Int = 85,
    val batteryBars: Int = 3
)

/**
 * Parses real-time camera metadata (F-stop, Shutter, ISO, Battery, Recording status)
 * directly from the binary UDP packet header (bytes 0..238/254) without HTTP polling overhead.
 */
object UdpTelemetryParser {

    fun parseHeader(data: ByteArray, length: Int, headerOffset: Int): CameraTelemetry {
        val isRecording = (headerOffset == 238)
        if (length < 60 || data.size < 60) {
            return CameraTelemetry(isRecording = isRecording)
        }

        // F-stop (Aperture)
        val fVal = ((data[38].toInt() and 0xFF) shl 8) or (data[39].toInt() and 0xFF)
        val fStopStr = if (fVal in 10..320) {
            "f/" + String.format(Locale.US, "%.1f", fVal / 10.0f)
        } else {
            "f/2.8"
        }

        // Shutter Speed (1/x)
        val shutterDenom = ((data[42].toInt() and 0xFF) shl 8) or (data[43].toInt() and 0xFF)
        val shutterStr = if (shutterDenom in 2..8000) {
            "1/$shutterDenom"
        } else {
            "1/50"
        }

        // ISO
        val rawIso = ((data[46].toInt() and 0xFF) shl 8) or (data[47].toInt() and 0xFF)
        val isoStr = if (rawIso in 50..51200) {
            "ISO $rawIso"
        } else {
            "ISO 640"
        }

        // Battery
        val rawBatt = data[52].toInt() and 0x0F
        val bars = rawBatt.coerceIn(0, 4)
        val percent = when (bars) {
            4 -> 100
            3 -> 75
            2 -> 50
            1 -> 25
            else -> 10
        }

        return CameraTelemetry(
            isRecording = isRecording,
            fStop = fStopStr,
            shutterSpeed = shutterStr,
            iso = isoStr,
            batteryPercent = percent,
            batteryBars = bars
        )
    }
}
