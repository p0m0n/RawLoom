package com.devalexbyte.rawloom.gl

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Environment
import android.provider.MediaStore
import com.devalexbyte.rawloom.lut.CubeLut3D
import com.devalexbyte.rawloom.model.EditRecipe
import com.devalexbyte.rawloom.model.PhotoPixelBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ExportFormat(val mimeType: String, val ext: String, val compressFormat: Bitmap.CompressFormat) {
    JPEG("image/jpeg", "jpg", Bitmap.CompressFormat.JPEG),
    PNG("image/png", "png", Bitmap.CompressFormat.PNG)
}

object LumaOffscreenExporter {

    suspend fun exportToGallery(
        context: Context,
        buffer: PhotoPixelBuffer,
        recipe: EditRecipe,
        lut: CubeLut3D?,
        baseFileName: String,
        format: ExportFormat = ExportFormat.JPEG,
        quality: Int = 95
    ): String = withContext(Dispatchers.Default) {
        val bitmap = renderOffscreenFbo(buffer, recipe, lut)
        try {
            val cleanName = baseFileName.substringBeforeLast('.').ifBlank { "RawLoom" }
            val outName = "${cleanName}_RawLoom_${System.currentTimeMillis()}.${format.ext}"

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, outName)
                put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/RawLoom")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val outUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Не удалось создать файл в галерее")

            resolver.openOutputStream(outUri)?.use { stream ->
                bitmap.compress(format.compressFormat, quality, stream)
            } ?: throw IllegalStateException("Не удалось открыть поток записи")

            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(outUri, values, null, null)
            outName
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Uses a 1x1 EGL Pbuffer + OpenGL ES 3.0 FBO so high-resolution RAW exports are not
     * blocked by strict EGL Pbuffer surface size limits, while respecting GL_MAX_TEXTURE_SIZE
     * and swapping width/height on 90°/270° quarter-turn rotations.
     */
    private fun renderOffscreenFbo(
        buffer: PhotoPixelBuffer,
        recipe: EditRecipe,
        lut: CubeLut3D?
    ): Bitmap {
        val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        require(display != EGL14.EGL_NO_DISPLAY) { "EGL display unavailable" }
        val version = IntArray(2)
        require(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL init failed" }

        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, 0x0040, // EGL_OPENGL_ES3_BIT_KHR
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(display, attribList, 0, configs, 0, 1, numConfigs, 0)
        val config = configs.firstOrNull()?.takeIf { numConfigs[0] > 0 }
            ?: throw IllegalStateException("EGL3 config unavailable")

        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        val eglContext: EGLContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        val dummySurface: EGLSurface = EGL14.eglCreatePbufferSurface(
            display,
            config,
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE),
            0
        )

        val fboIds = IntArray(1)
        val outTexIds = IntArray(1)

        try {
            require(EGL14.eglMakeCurrent(display, dummySurface, dummySurface, eglContext)) {
                "eglMakeCurrent failed"
            }

            val maxTexArr = IntArray(1)
            GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxTexArr, 0)
            val maxEdge = min(maxTexArr[0].coerceAtLeast(2048), 8192)

            val swapped = (recipe.quarterTurns and 1) == 1
            val rawOutW = if (swapped) buffer.height else buffer.width
            val rawOutH = if (swapped) buffer.width else buffer.height
            val scale = if (max(rawOutW, rawOutH) > maxEdge) {
                maxEdge.toFloat() / max(rawOutW, rawOutH).toFloat()
            } else {
                1f
            }
            val outW = max(1, (rawOutW * scale).roundToInt())
            val outH = max(1, (rawOutH * scale).roundToInt())

            GLES30.glGenFramebuffers(1, fboIds, 0)
            GLES30.glGenTextures(1, outTexIds, 0)

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, outTexIds[0])
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
                outW, outH, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboIds[0])
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, outTexIds[0], 0
            )
            val fbStatus = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
            require(fbStatus == GLES30.GL_FRAMEBUFFER_COMPLETE) {
                "Offscreen FBO incomplete: 0x${Integer.toHexString(fbStatus)}"
            }

            GLES30.glViewport(0, 0, outW, outH)
            val renderer = LumaGlRenderer()
            renderer.initForOffscreen()
            renderer.recipe = recipe
            renderer.uploadPhotoTexture(buffer)
            if (lut != null) {
                renderer.uploadLutTexture(lut)
            }
            renderer.drawQuad(outW, outH, applyViewportTransform = false)
            GLES30.glFinish()

            val pixelBuf = ByteBuffer.allocateDirect(outW * outH * 4).order(ByteOrder.nativeOrder())
            GLES30.glReadPixels(0, 0, outW, outH, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixelBuf)
            renderer.releaseOffscreen()

            val raw = ByteArray(outW * outH * 4)
            pixelBuf.rewind()
            pixelBuf.get(raw)
            val flipped = ByteArray(raw.size)
            val stride = outW * 4
            for (y in 0 until outH) {
                System.arraycopy(raw, y * stride, flipped, (outH - 1 - y) * stride, stride)
            }

            val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(ByteBuffer.wrap(flipped))
            return bmp
        } finally {
            if (fboIds[0] != 0) GLES30.glDeleteFramebuffers(1, fboIds, 0)
            if (outTexIds[0] != 0) GLES30.glDeleteTextures(1, outTexIds, 0)
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, dummySurface)
            EGL14.eglDestroyContext(display, eglContext)
            EGL14.eglTerminate(display)
        }
    }
}
