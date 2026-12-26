package com.devalexbyte.rawloom.gl

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import com.devalexbyte.rawloom.lut.CubeLut3D
import com.devalexbyte.rawloom.model.EditRecipe
import com.devalexbyte.rawloom.model.PhotoPixelBuffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max

class LumaGlRenderer : GLSurfaceView.Renderer {

    private var program = 0
    private var photoTextureId = 0
    private var lutTextureId = 0
    private var hasLutTexture = false
    private var lutSize = 0f

    private var viewWidth = 1
    private var viewHeight = 1
    private var imageWidth = 1
    private var imageHeight = 1

    // Keep last uploaded sources so EGL context recreation (onResume) automatically restores them.
    @Volatile private var currentPhoto: PhotoPixelBuffer? = null
    @Volatile private var currentLut: CubeLut3D? = null
    @Volatile private var photoDirty = false
    @Volatile private var lutDirty = false

    @Volatile var recipe: EditRecipe = EditRecipe()
    @Volatile var showOriginal: Boolean = false
    @Volatile var splitEnabled: Boolean = false
    @Volatile var splitPos: Float = 0.5f
    @Volatile var zoom: Float = 1f
    @Volatile var panX: Float = 0f
    @Volatile var panY: Float = 0f

    private val quadVertices: FloatBuffer = ByteBuffer
        .allocateDirect(4 * 4 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(
                floatArrayOf(
                    -1f, -1f, 0f, 1f,
                     1f, -1f, 1f, 1f,
                    -1f,  1f, 0f, 0f,
                     1f,  1f, 1f, 0f
                )
            )
            position(0)
        }

    fun setPhoto(buffer: PhotoPixelBuffer) {
        currentPhoto = buffer
        photoDirty = true
    }

    fun setLut(lut: CubeLut3D?) {
        currentLut = lut
        lutDirty = true
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Reset GL handles on new/recreated EGL context
        photoTextureId = 0
        lutTextureId = 0
        hasLutTexture = false
        GLES30.glClearColor(0.051f, 0.055f, 0.063f, 1f)
        program = createProgram(LumaShaders.VERTEX_SHADER, LumaShaders.FRAGMENT_SHADER)
        if (currentPhoto != null) photoDirty = true
        if (currentLut != null) lutDirty = true
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = max(1, width)
        viewHeight = max(1, height)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        if (photoDirty) {
            currentPhoto?.let { uploadPhotoTexture(it) }
            photoDirty = false
        }

        if (lutDirty) {
            val lut = currentLut
            if (lut == null) {
                if (lutTextureId != 0) {
                    GLES30.glDeleteTextures(1, intArrayOf(lutTextureId), 0)
                    lutTextureId = 0
                }
                hasLutTexture = false
                lutSize = 0f
            } else {
                uploadLutTexture(lut)
            }
            lutDirty = false
        }

        if (photoTextureId == 0 || program == 0) return

        drawQuad(
            targetWidth = viewWidth,
            targetHeight = viewHeight,
            applyViewportTransform = true
        )
    }

    internal fun uploadPhotoTexture(photo: PhotoPixelBuffer) {
        if (photoTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(photoTextureId), 0)
        }
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        photoTextureId = ids[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, photoTextureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        imageWidth = photo.width
        imageHeight = photo.height

        when (photo) {
            is PhotoPixelBuffer.HalfFloatRgba16F -> {
                GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 2)
                val shortBuf: ShortBuffer = ByteBuffer
                    .allocateDirect(photo.pixels.size * 2)
                    .order(ByteOrder.nativeOrder())
                    .asShortBuffer()
                    .apply {
                        put(photo.pixels)
                        position(0)
                    }
                GLES30.glTexImage2D(
                    GLES30.GL_TEXTURE_2D,
                    0,
                    GLES30.GL_RGBA16F,
                    photo.width,
                    photo.height,
                    0,
                    GLES30.GL_RGBA,
                    GLES30.GL_HALF_FLOAT,
                    shortBuf
                )
            }
            is PhotoPixelBuffer.BitmapRgba8 -> {
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, photo.bitmap, 0)
            }
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    internal fun uploadLutTexture(lut: CubeLut3D) {
        if (lutTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(lutTextureId), 0)
        }
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        lutTextureId = ids[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTextureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        val buf = ByteBuffer
            .allocateDirect(lut.rgbaData.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(lut.rgbaData)
                position(0)
            }

        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D,
            0,
            GLES30.GL_RGBA16F,
            lut.size,
            lut.size,
            lut.size,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_FLOAT,
            buf
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, 0)
        hasLutTexture = true
        lutSize = lut.size.toFloat()
    }

    internal fun drawQuad(targetWidth: Int, targetHeight: Int, applyViewportTransform: Boolean) {
        val r = recipe
        GLES30.glUseProgram(program)

        val viewAspect = targetWidth.toFloat() / max(1, targetHeight).toFloat()
        val rawAspect = imageWidth.toFloat() / max(1, imageHeight).toFloat()
        val isQuarterSwapped = (r.quarterTurns and 1) == 1
        val effectiveAspect = if (isQuarterSwapped) 1f / rawAspect else rawAspect

        var scaleX = 1f
        var scaleY = 1f
        if (applyViewportTransform) {
            if (effectiveAspect > viewAspect) {
                scaleY = viewAspect / effectiveAspect
            } else {
                scaleX = effectiveAspect / viewAspect
            }
            if (isQuarterSwapped) {
                // Compensate for vertex shader aspect-space 90° rotation
                scaleX *= rawAspect
                scaleY /= rawAspect
            }
            scaleX *= zoom
            scaleY *= zoom
        } else if (isQuarterSwapped) {
            // Offscreen target already has swapped (height x width) dimensions
            scaleX = rawAspect
            scaleY = 1f / rawAspect
        }

        val totalRotationRad = Math.toRadians((r.rotationDeg + r.quarterTurns * 90f).toDouble()).toFloat()

        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uScale"), scaleX, scaleY)
        GLES30.glUniform2f(
            GLES30.glGetUniformLocation(program, "uOffset"),
            if (applyViewportTransform) panX else 0f,
            if (applyViewportTransform) panY else 0f
        )
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uRotationRad"), totalRotationRad)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uImageAspect"), rawAspect)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, photoTextureId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uTexture"), 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, if (hasLutTexture) lutTextureId else 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uLutTex"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uHasLut"), if (hasLutTexture) 1 else 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uLutSize"), lutSize)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uLutIntensity"), r.lutIntensity)

        GLES30.glUniform2f(
            GLES30.glGetUniformLocation(program, "uTexelSize"),
            1f / max(1, imageWidth),
            1f / max(1, imageHeight)
        )

        GLES30.glUniform1i(
            GLES30.glGetUniformLocation(program, "uShowOriginal"),
            if (applyViewportTransform && showOriginal) 1 else 0
        )
        GLES30.glUniform1i(
            GLES30.glGetUniformLocation(program, "uSplitEnabled"),
            if (applyViewportTransform && splitEnabled) 1 else 0
        )
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uSplitPos"), splitPos)

        // Light uniforms
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uExposure"), r.exposure)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uContrast"), r.contrast / 100f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uHighlights"), r.highlights / 100f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uShadows"), r.shadows / 100f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uWhites"), r.whites / 100f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uBlacks"), r.blacks / 100f)

        // Color uniforms
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uTemperature"), r.temperature / 100f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uTint"), r.tint / 100f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uVibrance"), r.vibrance / 100f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uSaturation"), r.saturation / 100f)

        // HSL array (8 x vec3)
        val hslFlat = FloatArray(24)
        for (i in 0 until 8) {
            val b = r.hslBands.getOrNull(i)
            hslFlat[i * 3 + 0] = (b?.hue ?: 0f) / 100f
            hslFlat[i * 3 + 1] = (b?.saturation ?: 0f) / 100f
            hslFlat[i * 3 + 2] = (b?.luminance ?: 0f) / 100f
        }
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(program, "uHsl"), 8, hslFlat, 0)

        // Detail & Effects
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uClarity"), r.clarity / 100f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uSharpen"), r.sharpen / 100f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uVignette"), r.vignette / 100f)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uGrain"), r.grain / 100f)

        quadVertices.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, quadVertices)

        quadVertices.position(2)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, quadVertices)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
    }

    internal fun initForOffscreen() {
        program = createProgram(LumaShaders.VERTEX_SHADER, LumaShaders.FRAGMENT_SHADER)
    }

    internal fun releaseOffscreen() {
        if (photoTextureId != 0) GLES30.glDeleteTextures(1, intArrayOf(photoTextureId), 0)
        if (lutTextureId != 0) GLES30.glDeleteTextures(1, intArrayOf(lutTextureId), 0)
        if (program != 0) GLES30.glDeleteProgram(program)
        photoTextureId = 0
        lutTextureId = 0
        program = 0
    }

    private fun createProgram(vsSource: String, fsSource: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSource)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSource)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(prog)
            GLES30.glDeleteProgram(prog)
            throw IllegalStateException("Shader link error: $log")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("Shader compile error: $log")
        }
        return shader
    }
}
