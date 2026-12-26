package com.devalexbyte.rawloom.model

import android.graphics.Bitmap
import android.net.Uri
import java.util.Locale
import kotlin.math.roundToInt

data class PhotoMetadata(
    val uri: Uri,
    val displayName: String,
    val formatLabel: String,
    val width: Int,
    val height: Int,
    val isRaw: Boolean,
    val decodedWithLibRaw: Boolean,
    val cameraMake: String = "",
    val cameraModel: String = "",
    val iso: Int? = null,
    val shutterSeconds: Float? = null,
    val aperture: Float? = null,
    val focalLengthMm: Float? = null
) {
    fun cameraSummary(): String {
        val cam = listOf(cameraMake, cameraModel)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .trim()
        return cam.ifBlank { "Камера не указана" }
    }

    fun exposureSummary(): String {
        val parts = mutableListOf<String>()
        focalLengthMm?.takeIf { it > 0f }?.let { parts += "${it.roundToInt()} мм" }
        aperture?.takeIf { it > 0f }?.let { parts += "f/${String.format(Locale.US, "%.1f", it)}" }
        shutterSeconds?.takeIf { it > 0f }?.let { s ->
            parts += if (s < 1f) {
                "1/${(1f / s).roundToInt()} с"
            } else {
                "${String.format(Locale.US, "%.1f", s)} с"
            }
        }
        iso?.takeIf { it > 0 }?.let { parts += "ISO $it" }
        return parts.joinToString(" · ").ifBlank { "${width}×${height}" }
    }
}

sealed class PhotoPixelBuffer {
    abstract val width: Int
    abstract val height: Int

    /** 16-bit half-float RGBA buffer (4 shorts per pixel) directly from LibRaw. */
    class HalfFloatRgba16F(
        override val width: Int,
        override val height: Int,
        val pixels: ShortArray
    ) : PhotoPixelBuffer()

    /** Standard 8-bit ARGB_8888 Bitmap (JPEG/PNG/WebP/HEIF or fallback). */
    class BitmapRgba8(
        val bitmap: Bitmap
    ) : PhotoPixelBuffer() {
        override val width: Int get() = bitmap.width
        override val height: Int get() = bitmap.height
    }
}

data class DecodedPhoto(
    val metadata: PhotoMetadata,
    val buffer: PhotoPixelBuffer,
    val previewBitmapForHistogram: Bitmap
)
