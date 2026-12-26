package com.devalexbyte.rawloom.raw

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.devalexbyte.rawloom.model.DecodedPhoto
import com.devalexbyte.rawloom.model.PhotoMetadata
import com.devalexbyte.rawloom.model.PhotoPixelBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

class RawDecoder(private val context: Context) {

    companion object {
        private val RAW_EXTENSIONS = setOf(
            "cr3", "cr2", "crw", "nef", "nrw", "arw", "srf", "sr2",
            "raf", "orf", "rw2", "dng", "pef", "srw", "iiq", "3fr"
        )
    }

    suspend fun decode(uri: Uri, fullResolution: Boolean = false): DecodedPhoto =
        withContext(Dispatchers.IO) {
            val displayName = resolveDisplayName(uri)
            val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)
            val isRaw = ext in RAW_EXTENSIONS
            val formatLabel = if (ext.isNotBlank()) ext.uppercase(Locale.US) else "IMG"

            // 1. Try true 16-bit LibRaw decoding when available and file is RAW.
            if (isRaw && NativeRawBridge.isAvailable()) {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                val rawResult = pfd?.use { descriptor ->
                    NativeRawBridge.decodeRawFd(descriptor.fd, !fullResolution)
                }
                if (rawResult != null && rawResult.width > 0 && rawResult.height > 0) {
                    val histBmp = buildHistogramPreviewFromHalfFloat(
                        rawResult.width,
                        rawResult.height,
                        rawResult.rgba16f
                    )
                    val meta = PhotoMetadata(
                        uri = uri,
                        displayName = displayName,
                        formatLabel = formatLabel,
                        width = rawResult.width,
                        height = rawResult.height,
                        isRaw = true,
                        decodedWithLibRaw = true,
                        cameraMake = rawResult.cameraMake.trim(),
                        cameraModel = rawResult.cameraModel.trim(),
                        iso = rawResult.iso.roundToInt().takeIf { it > 0 },
                        shutterSeconds = rawResult.shutter.takeIf { it > 0f },
                        aperture = rawResult.aperture.takeIf { it > 0f },
                        focalLengthMm = rawResult.focalLength.takeIf { it > 0f }
                    )
                    return@withContext DecodedPhoto(
                        metadata = meta,
                        buffer = PhotoPixelBuffer.HalfFloatRgba16F(
                            width = rawResult.width,
                            height = rawResult.height,
                            pixels = rawResult.rgba16f
                        ),
                        previewBitmapForHistogram = histBmp
                    )
                }

                // 1b. If full RAW demosaic failed, try LibRaw embedded JPEG thumbnail.
                val thumbBytes = context.contentResolver.openFileDescriptor(uri, "r")?.use { d ->
                    NativeRawBridge.extractThumbnailFd(d.fd)
                }
                if (thumbBytes != null && thumbBytes.isNotEmpty()) {
                    val thumbBmp = BitmapFactory.decodeByteArray(thumbBytes, 0, thumbBytes.size)
                    if (thumbBmp != null) {
                        val exif = readExif(uri)
                        val oriented = applyExifOrientation(thumbBmp, exif)
                        return@withContext buildStandardDecodedPhoto(
                            uri, displayName, formatLabel, isRaw, oriented, exif
                        )
                    }
                }
            }

            // 2. Fallback / standard images (JPEG, PNG, WebP, HEIF, DNG via ImageDecoder).
            val exif = readExif(uri)
            val bitmap = decodeStandardBitmap(uri, exif, maxEdge = if (fullResolution) 8192 else 2560)
            buildStandardDecodedPhoto(uri, displayName, formatLabel, isRaw, bitmap, exif)
        }

    private fun buildStandardDecodedPhoto(
        uri: Uri,
        displayName: String,
        formatLabel: String,
        isRaw: Boolean,
        bitmap: Bitmap,
        exif: ExifInterface?
    ): DecodedPhoto {
        val histW = 256
        val histH = max(1, (histW.toFloat() * bitmap.height / max(1, bitmap.width)).roundToInt())
        val histBmp = Bitmap.createScaledBitmap(bitmap, histW, histH, true)

        val meta = PhotoMetadata(
            uri = uri,
            displayName = displayName,
            formatLabel = formatLabel,
            width = bitmap.width,
            height = bitmap.height,
            isRaw = isRaw,
            decodedWithLibRaw = false,
            cameraMake = exif?.getAttribute(ExifInterface.TAG_MAKE).orEmpty().trim(),
            cameraModel = exif?.getAttribute(ExifInterface.TAG_MODEL).orEmpty().trim(),
            iso = exif?.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0)?.takeIf { it > 0 },
            shutterSeconds = exif?.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
                ?.toFloat()?.takeIf { it > 0f },
            aperture = exif?.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
                ?.toFloat()?.takeIf { it > 0f },
            focalLengthMm = exif?.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0)
                ?.toFloat()?.takeIf { it > 0f }
        )

        return DecodedPhoto(
            metadata = meta,
            buffer = PhotoPixelBuffer.BitmapRgba8(bitmap),
            previewBitmapForHistogram = histBmp
        )
    }

    private fun decodeStandardBitmap(uri: Uri, exif: ExifInterface?, maxEdge: Int): Bitmap {
        return try {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
                val w = info.size.width
                val h = info.size.height
                val longest = max(w, h)
                if (longest > maxEdge) {
                    val scale = maxEdge.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        max(1, (w * scale).roundToInt()),
                        max(1, (h * scale).roundToInt())
                    )
                }
            }
        } catch (_: Throwable) {
            val decoded = context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input)
            } ?: throw IllegalStateException(
                "Не удалось открыть файл. Для камерных RAW установите LibRaw (см. README)."
            )
            applyExifOrientation(decoded, exif)
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, exif: ExifInterface?): Bitmap {
        val orientation = exif?.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        ) ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun readExif(uri: Uri): ExifInterface? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { ExifInterface(it) }
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = c.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "photo"
    }

    private fun buildHistogramPreviewFromHalfFloat(w: Int, h: Int, rgba16f: ShortArray): Bitmap {
        val targetW = 192
        val targetH = max(1, (targetW.toFloat() * h / max(1, w)).roundToInt())
        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(targetW * targetH)
        for (y in 0 until targetH) {
            val srcY = (y.toLong() * h / targetH).toInt().coerceIn(0, h - 1)
            for (x in 0 until targetW) {
                val srcX = (x.toLong() * w / targetW).toInt().coerceIn(0, w - 1)
                val base = (srcY * w + srcX) * 4
                val r = (halfToFloat(rgba16f[base]).coerceIn(0f, 1f) * 255f).roundToInt()
                val g = (halfToFloat(rgba16f[base + 1]).coerceIn(0f, 1f) * 255f).roundToInt()
                val b = (halfToFloat(rgba16f[base + 2]).coerceIn(0f, 1f) * 255f).roundToInt()
                pixels[y * targetW + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        bmp.setPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        return bmp
    }

    private fun halfToFloat(half: Short): Float {
        val bits = half.toInt() and 0xFFFF
        val sign = if ((bits and 0x8000) != 0) -1f else 1f
        val exp = (bits ushr 10) and 0x1F
        val mant = bits and 0x3FF
        return when (exp) {
            0 -> sign * (mant / 1024f) * 2f.pow(-14)
            31 -> if (mant == 0) sign * Float.POSITIVE_INFINITY else Float.NaN
            else -> sign * (1f + mant / 1024f) * 2f.pow(exp - 15)
        }
    }
}
