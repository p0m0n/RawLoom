package com.devalexbyte.rawloom.gl

import android.graphics.Bitmap
import com.devalexbyte.rawloom.model.EditRecipe
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

data class HistogramData(
    val red: FloatArray,
    val green: FloatArray,
    val blue: FloatArray,
    val luma: FloatArray
)

object HistogramCalculator {

    fun compute(previewBitmap: Bitmap, recipe: EditRecipe): HistogramData {
        val rBins = IntArray(64)
        val gBins = IntArray(64)
        val bBins = IntArray(64)
        val lBins = IntArray(64)

        val w = previewBitmap.width
        val h = previewBitmap.height
        val pixels = IntArray(w * h)
        previewBitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val expMul = 2.0.pow(recipe.exposure.toDouble()).toFloat()
        val temp = recipe.temperature / 100f
        val tint = recipe.tint / 100f
        val contrast = 1f + (recipe.contrast / 100f) * 0.65f
        val shadows = recipe.shadows / 100f
        val highlights = recipe.highlights / 100f
        val sat = 1f + (recipe.saturation / 100f)

        val step = max(1, pixels.size / 6000)
        var i = 0
        while (i < pixels.size) {
            val px = pixels[i]
            var r = ((px ushr 16) and 0xFF) / 255f
            var g = ((px ushr 8) and 0xFF) / 255f
            var b = (px and 0xFF) / 255f

            r = (r * expMul * (1f + temp * 0.22f + tint * 0.06f)).coerceAtLeast(0f)
            g = (g * expMul * (1f - tint * 0.14f)).coerceAtLeast(0f)
            b = (b * expMul * (1f - temp * 0.22f + tint * 0.06f)).coerceAtLeast(0f)

            val y = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val lift = shadows * 0.42f * (1f - y.coerceIn(0f, 1f)).pow(2) +
                highlights * 0.42f * y.coerceIn(0f, 1f).pow(2)

            r = ((r + lift - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)
            g = ((g + lift - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)
            b = ((b + lift - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)

            val gray = 0.2126f * r + 0.7152f * g + 0.0722f * b
            r = (gray + (r - gray) * sat).coerceIn(0f, 1f)
            g = (gray + (g - gray) * sat).coerceIn(0f, 1f)
            b = (gray + (b - gray) * sat).coerceIn(0f, 1f)
            val l = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)

            rBins[(r * 63f).roundToInt()]++
            gBins[(g * 63f).roundToInt()]++
            bBins[(b * 63f).roundToInt()]++
            lBins[(l * 63f).roundToInt()]++
            i += step
        }

        val maxVal = max(
            1,
            max(max(rBins.max(), gBins.max()), max(bBins.max(), lBins.max()))
        ).toFloat()

        return HistogramData(
            red = FloatArray(64) { rBins[it] / maxVal },
            green = FloatArray(64) { gBins[it] / maxVal },
            blue = FloatArray(64) { bBins[it] / maxVal },
            luma = FloatArray(64) { lBins[it] / maxVal }
        )
    }
}
