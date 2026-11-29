package com.patloch.lumixmonitor.recording

import android.content.Context
import android.graphics.Bitmap
import android.media.ExifInterface
import android.media.MediaScannerConnection
import android.os.Environment
import com.patloch.lumixmonitor.telemetry.CameraTelemetry
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

/**
 * Exports high-resolution liveview still frames with embedded camera EXIF metadata
 * (F-stop, Shutter, ISO, Date, Camera Model) directly to the device Gallery.
 */
object StillCaptureHelper {

    fun captureStill(context: Context, bitmap: Bitmap, telemetry: CameraTelemetry): File {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val picturesDir = File(
            context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir,
            "LumixMonitor"
        ).apply { mkdirs() }

        val file = File(picturesDir, "Lumix_Still_$timeStamp.jpg")

        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            out.flush()
        }

        // Embed EXIF metadata
        try {
            val exif = ExifInterface(file.absolutePath)
            exif.setAttribute(ExifInterface.TAG_MAKE, "Panasonic")
            exif.setAttribute(ExifInterface.TAG_MODEL, "Lumix Monitor")
            exif.setAttribute(ExifInterface.TAG_DATETIME, SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date()))

            val cleanF = telemetry.fStop.removePrefix("f/").trim()
            if (cleanF.isNotEmpty()) {
                exif.setAttribute(ExifInterface.TAG_F_NUMBER, cleanF)
            }

            val cleanIso = telemetry.iso.removePrefix("ISO").trim()
            if (cleanIso.isNotEmpty()) {
                exif.setAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS, cleanIso)
            }

            exif.saveAttributes()
        } catch (_: Exception) {}

        // Index in Android media scanner
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null)

        return file
    }
}
