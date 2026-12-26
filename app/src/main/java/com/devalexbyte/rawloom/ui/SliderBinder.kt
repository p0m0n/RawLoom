package com.devalexbyte.rawloom.ui

import android.annotation.SuppressLint
import android.view.GestureDetector
import android.view.MotionEvent
import androidx.core.content.ContextCompat
import com.devalexbyte.rawloom.R
import com.devalexbyte.rawloom.databinding.ViewLumaSliderBinding
import com.google.android.material.slider.Slider
import java.util.Locale
import kotlin.math.abs

class SliderBinder(
    private val binding: ViewLumaSliderBinding,
    label: String,
    private val valueFrom: Float,
    private val valueTo: Float,
    private val defaultValue: Float = 0f,
    private val formatter: (Float) -> String = { String.format(Locale.US, "%+.0f", it) },
    private val onDrag: (Float) -> Unit,
    private val onCommit: () -> Unit,
    private val onReset: () -> Unit
) {
    private var suppressCallback = false
    private val activeColor = ContextCompat.getColor(binding.root.context, R.color.luma_amber)
    private val mutedColor = ContextCompat.getColor(binding.root.context, R.color.luma_text_muted)

    init {
        binding.sliderLabel.text = label
        binding.sliderControl.valueFrom = valueFrom
        binding.sliderControl.valueTo = valueTo
        binding.sliderControl.value = defaultValue.coerceIn(valueFrom, valueTo)
        updateValueText(defaultValue)

        binding.sliderControl.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !suppressCallback) {
                updateValueText(value)
                onDrag(value)
            }
        }

        binding.sliderControl.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) = Unit
            override fun onStopTrackingTouch(slider: Slider) {
                onCommit()
            }
        })

        attachDoubleTapReset()
    }

    fun setLabel(newLabel: String) {
        binding.sliderLabel.text = newLabel
    }

    fun setValue(value: Float) {
        val clamped = value.coerceIn(valueFrom, valueTo)
        if (abs(binding.sliderControl.value - clamped) > 0.0005f) {
            suppressCallback = true
            binding.sliderControl.value = clamped
            suppressCallback = false
        }
        updateValueText(clamped)
    }

    private fun updateValueText(value: Float) {
        binding.sliderValue.text = formatter(value)
        binding.sliderValue.setTextColor(
            if (abs(value - defaultValue) > 0.005f) activeColor else mutedColor
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDoubleTapReset() {
        val detector = GestureDetector(
            binding.root.context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    onReset()
                    return true
                }
            }
        )
        binding.sliderHeaderRow.setOnTouchListener { _, event ->
            detector.onTouchEvent(event)
        }
    }
}
