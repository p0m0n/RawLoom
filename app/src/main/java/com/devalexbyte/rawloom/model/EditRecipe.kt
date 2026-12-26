package com.devalexbyte.rawloom.model

import org.json.JSONArray
import org.json.JSONObject

data class HslBand(
    val hue: Float = 0f,        // -100..+100
    val saturation: Float = 0f, // -100..+100
    val luminance: Float = 0f   // -100..+100
)

enum class HslColorBand(val index: Int, val label: String, val swatchHex: Long) {
    RED(0, "Красный", 0xFFE53935),
    ORANGE(1, "Оранжевый", 0xFFFB8C00),
    YELLOW(2, "Жёлтый", 0xFFFDD835),
    GREEN(3, "Зелёный", 0xFF43A047),
    AQUA(4, "Бирюзовый", 0xFF00ACC1),
    BLUE(5, "Синий", 0xFF1E88E5),
    PURPLE(6, "Фиолет.", 0xFF8E24AA),
    MAGENTA(7, "Пурпур.", 0xFFD81B60)
}

data class EditRecipe(
    // Light
    val exposure: Float = 0f,       // -5.0..+5.0 EV
    val contrast: Float = 0f,       // -100..+100
    val highlights: Float = 0f,     // -100..+100
    val shadows: Float = 0f,        // -100..+100
    val whites: Float = 0f,         // -100..+100
    val blacks: Float = 0f,         // -100..+100

    // Color
    val temperature: Float = 0f,    // -100..+100
    val tint: Float = 0f,           // -100..+100
    val vibrance: Float = 0f,       // -100..+100
    val saturation: Float = 0f,     // -100..+100

    // 8-band HSL mixer
    val hslBands: List<HslBand> = List(8) { HslBand() },

    // Detail & Effects
    val clarity: Float = 0f,        // -100..+100
    val sharpen: Float = 0f,        // 0..100
    val vignette: Float = 0f,       // -100..+100
    val grain: Float = 0f,          // 0..100

    // Geometry
    val rotationDeg: Float = 0f,    // -45..+45
    val quarterTurns: Int = 0,      // 0..3

    // 3D LUT
    val lutName: String? = null,
    val lutIntensity: Float = 0.8f  // 0..1
) {
    fun updateHsl(index: Int, transform: (HslBand) -> HslBand): EditRecipe {
        val updated = hslBands.toMutableList()
        if (index in updated.indices) {
            updated[index] = transform(updated[index])
        }
        return copy(hslBands = updated)
    }

    fun toJson(): String {
        val root = JSONObject()
        root.put("exposure", exposure.toDouble())
        root.put("contrast", contrast.toDouble())
        root.put("highlights", highlights.toDouble())
        root.put("shadows", shadows.toDouble())
        root.put("whites", whites.toDouble())
        root.put("blacks", blacks.toDouble())
        root.put("temperature", temperature.toDouble())
        root.put("tint", tint.toDouble())
        root.put("vibrance", vibrance.toDouble())
        root.put("saturation", saturation.toDouble())
        root.put("clarity", clarity.toDouble())
        root.put("sharpen", sharpen.toDouble())
        root.put("vignette", vignette.toDouble())
        root.put("grain", grain.toDouble())
        root.put("rotationDeg", rotationDeg.toDouble())
        root.put("quarterTurns", quarterTurns)
        root.put("lutName", lutName ?: JSONObject.NULL)
        root.put("lutIntensity", lutIntensity.toDouble())

        val arr = JSONArray()
        hslBands.forEach { band ->
            val obj = JSONObject()
            obj.put("h", band.hue.toDouble())
            obj.put("s", band.saturation.toDouble())
            obj.put("l", band.luminance.toDouble())
            arr.put(obj)
        }
        root.put("hsl", arr)
        return root.toString(2)
    }

    companion object {
        fun fromJson(json: String): EditRecipe {
            val root = JSONObject(json)
            val arr = root.optJSONArray("hsl")
            val bands = MutableList(8) { HslBand() }
            if (arr != null) {
                for (i in 0 until minOf(8, arr.length())) {
                    val obj = arr.optJSONObject(i) ?: continue
                    bands[i] = HslBand(
                        hue = obj.optDouble("h", 0.0).toFloat(),
                        saturation = obj.optDouble("s", 0.0).toFloat(),
                        luminance = obj.optDouble("l", 0.0).toFloat()
                    )
                }
            }
            return EditRecipe(
                exposure = root.optDouble("exposure", 0.0).toFloat(),
                contrast = root.optDouble("contrast", 0.0).toFloat(),
                highlights = root.optDouble("highlights", 0.0).toFloat(),
                shadows = root.optDouble("shadows", 0.0).toFloat(),
                whites = root.optDouble("whites", 0.0).toFloat(),
                blacks = root.optDouble("blacks", 0.0).toFloat(),
                temperature = root.optDouble("temperature", 0.0).toFloat(),
                tint = root.optDouble("tint", 0.0).toFloat(),
                vibrance = root.optDouble("vibrance", 0.0).toFloat(),
                saturation = root.optDouble("saturation", 0.0).toFloat(),
                hslBands = bands,
                clarity = root.optDouble("clarity", 0.0).toFloat(),
                sharpen = root.optDouble("sharpen", 0.0).toFloat(),
                vignette = root.optDouble("vignette", 0.0).toFloat(),
                grain = root.optDouble("grain", 0.0).toFloat(),
                rotationDeg = root.optDouble("rotationDeg", 0.0).toFloat(),
                quarterTurns = root.optInt("quarterTurns", 0) and 3,
                lutName = if (root.isNull("lutName")) null else root.optString("lutName"),
                lutIntensity = root.optDouble("lutIntensity", 0.8).toFloat()
            )
        }
    }
}

data class PresetItem(
    val id: String,
    val name: String,
    val recipe: EditRecipe
)

object BuiltInPresets {
    val all: List<PresetItem> = listOf(
        PresetItem("reset", "Оригинал", EditRecipe()),
        PresetItem(
            id = "vivid_landscape",
            name = "Пейзаж Pro",
            recipe = EditRecipe(
                contrast = 18f,
                highlights = -35f,
                shadows = 28f,
                whites = 15f,
                blacks = -12f,
                vibrance = 24f,
                clarity = 22f,
                sharpen = 20f
            )
        ),
        PresetItem(
            id = "cinematic_teal_orange",
            name = "Кино T&O",
            recipe = EditRecipe(
                contrast = 22f,
                highlights = -25f,
                shadows = 15f,
                blacks = -18f,
                temperature = 10f,
                vibrance = 12f,
                hslBands = listOf(
                    HslBand(hue = 6f, saturation = 10f, luminance = 0f),
                    HslBand(hue = -4f, saturation = 18f, luminance = 6f),
                    HslBand(hue = -12f, saturation = -10f, luminance = 0f),
                    HslBand(hue = 16f, saturation = -25f, luminance = -8f),
                    HslBand(hue = -8f, saturation = 24f, luminance = -6f),
                    HslBand(hue = -16f, saturation = 20f, luminance = -12f),
                    HslBand(),
                    HslBand()
                ),
                vignette = -24f,
                grain = 12f
            )
        ),
        PresetItem(
            id = "golden_hour",
            name = "Тёплый закат",
            recipe = EditRecipe(
                exposure = 0.15f,
                contrast = 10f,
                highlights = -30f,
                shadows = 24f,
                temperature = 28f,
                tint = 6f,
                vibrance = 18f,
                vignette = -14f
            )
        ),
        PresetItem(
            id = "moody_film",
            name = "Плёнка 400",
            recipe = EditRecipe(
                contrast = 14f,
                highlights = -20f,
                shadows = 12f,
                blacks = 18f,
                temperature = 6f,
                saturation = -14f,
                clarity = 10f,
                vignette = -22f,
                grain = 26f
            )
        ),
        PresetItem(
            id = "bw_dramatic",
            name = "Ч/Б Драма",
            recipe = EditRecipe(
                contrast = 38f,
                highlights = -28f,
                shadows = 14f,
                whites = 22f,
                blacks = -26f,
                saturation = -100f,
                clarity = 30f,
                sharpen = 24f,
                vignette = -30f,
                grain = 18f
            )
        )
    )
}
