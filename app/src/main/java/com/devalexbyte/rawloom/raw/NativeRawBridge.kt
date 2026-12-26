package com.devalexbyte.rawloom.raw

/** Returned from C++ JNI when LibRaw decodes a camera RAW file into RGBA16F. */
class NativeRawResult(
    val width: Int,
    val height: Int,
    val rgba16f: ShortArray,
    val cameraMake: String,
    val cameraModel: String,
    val iso: Float,
    val shutter: Float,
    val aperture: Float,
    val focalLength: Float
)

object NativeRawBridge {
    private val libraryLoaded: Boolean = try {
        System.loadLibrary("rawloom_native")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    fun isAvailable(): Boolean = libraryLoaded && isLibRawEnabled()

    fun versionText(): String = if (libraryLoaded) getLibRawVersion() else "native library unavailable"

    external fun isLibRawEnabled(): Boolean
    external fun getLibRawVersion(): String
    external fun decodeRawFd(fd: Int, halfSize: Boolean): NativeRawResult?
    external fun extractThumbnailFd(fd: Int): ByteArray?
}
