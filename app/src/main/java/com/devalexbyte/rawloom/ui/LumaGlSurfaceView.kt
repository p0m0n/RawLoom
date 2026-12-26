package com.devalexbyte.rawloom.ui

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import com.devalexbyte.rawloom.gl.LumaGlRenderer
import com.devalexbyte.rawloom.lut.CubeLut3D
import com.devalexbyte.rawloom.model.EditRecipe
import com.devalexbyte.rawloom.model.PhotoPixelBuffer

class LumaGlSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    private val renderer = LumaGlRenderer()
    private var boundPhoto: PhotoPixelBuffer? = null
    private var boundLut: CubeLut3D? = null

    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(1f, 6f)
                if (zoom <= 1.01f) {
                    panX = 0f
                    panY = 0f
                }
                syncTransform()
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                resetViewportTransform()
                return true
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                if (zoom <= 1.01f || width <= 0 || height <= 0) return false
                val maxPan = (zoom - 1f) * 0.9f
                panX = (panX - distanceX / (width * 0.5f)).coerceIn(-maxPan, maxPan)
                panY = (panY + distanceY / (height * 0.5f)).coerceIn(-maxPan, maxPan)
                syncTransform()
                return true
            }
        }
    )

    init {
        setEGLContextClientVersion(3)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun updateState(
        photo: PhotoPixelBuffer,
        recipe: EditRecipe,
        lut: CubeLut3D?,
        showOriginal: Boolean,
        splitCompare: Boolean,
        splitPos: Float
    ) {
        if (boundPhoto !== photo) {
            boundPhoto = photo
            renderer.setPhoto(photo)
            resetViewportTransform()
        }
        if (boundLut !== lut) {
            boundLut = lut
            renderer.setLut(lut)
        }
        renderer.recipe = recipe
        renderer.showOriginal = showOriginal
        renderer.splitEnabled = splitCompare
        renderer.splitPos = splitPos
        requestRender()
    }

    fun resetViewportTransform() {
        zoom = 1f
        panX = 0f
        panY = 0f
        syncTransform()
    }

    private fun syncTransform() {
        renderer.zoom = zoom
        renderer.panX = panX
        renderer.panY = panY
        requestRender()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        return true
    }
}
