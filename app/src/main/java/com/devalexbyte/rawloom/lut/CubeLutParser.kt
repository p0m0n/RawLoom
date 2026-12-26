package com.devalexbyte.rawloom.lut

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader

data class CubeLut3D(
    val name: String,
    val size: Int,
    val rgbaData: FloatArray // size * size * size * 4 (RGBA for universal GL_RGBA16F alignment)
)

object CubeLutParser {
    private val WHITESPACE = Regex("\\s+")

    suspend fun parse(context: Context, uri: Uri, name: String): CubeLut3D = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Не удалось открыть .cube файл")

        var lutSize = 0
        val values = ArrayList<Float>(33 * 33 * 33 * 4)

        BufferedReader(InputStreamReader(input)).use { reader ->
            reader.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEach
                when {
                    line.startsWith("LUT_3D_SIZE", ignoreCase = true) -> {
                        lutSize = line.split(WHITESPACE).getOrNull(1)?.toIntOrNull() ?: 0
                    }
                    line.startsWith("TITLE", ignoreCase = true) ||
                        line.startsWith("DOMAIN_MIN", ignoreCase = true) ||
                        line.startsWith("DOMAIN_MAX", ignoreCase = true) ||
                        line.startsWith("LUT_1D_SIZE", ignoreCase = true) -> {
                        // Metadata headers
                    }
                    else -> {
                        val parts = line.split(WHITESPACE)
                        if (parts.size >= 3) {
                            val r = parts[0].toFloatOrNull()
                            val g = parts[1].toFloatOrNull()
                            val b = parts[2].toFloatOrNull()
                            if (r != null && g != null && b != null) {
                                values.add(r.coerceIn(0f, 1f))
                                values.add(g.coerceIn(0f, 1f))
                                values.add(b.coerceIn(0f, 1f))
                                values.add(1f)
                            }
                        }
                    }
                }
            }
        }

        require(lutSize in 2..65) { "Некорректный LUT_3D_SIZE: $lutSize" }
        val expected = lutSize * lutSize * lutSize * 4
        require(values.size >= expected) {
            "Недостаточно данных в .cube файле (ожидалось ${expected / 4} триплетов, найдено ${values.size / 4})"
        }

        val data = FloatArray(expected)
        for (i in 0 until expected) {
            data[i] = values[i]
        }
        CubeLut3D(name = name, size = lutSize, rgbaData = data)
    }
}
