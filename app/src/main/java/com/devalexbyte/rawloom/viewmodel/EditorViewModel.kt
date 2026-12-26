package com.devalexbyte.rawloom.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.devalexbyte.rawloom.data.RecipeRepository
import com.devalexbyte.rawloom.gl.ExportFormat
import com.devalexbyte.rawloom.gl.HistogramCalculator
import com.devalexbyte.rawloom.gl.HistogramData
import com.devalexbyte.rawloom.gl.LumaOffscreenExporter
import com.devalexbyte.rawloom.lut.CubeLut3D
import com.devalexbyte.rawloom.lut.CubeLutParser
import com.devalexbyte.rawloom.model.DecodedPhoto
import com.devalexbyte.rawloom.model.EditRecipe
import com.devalexbyte.rawloom.model.HslColorBand
import com.devalexbyte.rawloom.model.PhotoPixelBuffer
import com.devalexbyte.rawloom.raw.NativeRawBridge
import com.devalexbyte.rawloom.raw.RawDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class EditorTab(val label: String) {
    LIGHT("Свет"),
    COLOR("Цвет"),
    HSL("HSL"),
    DETAIL("Детали"),
    PRESETS("LUT / Пресеты")
}

data class EditorUiState(
    val photo: DecodedPhoto? = null,
    val recipe: EditRecipe = EditRecipe(),
    val activeLut: CubeLut3D? = null,
    val histogram: HistogramData? = null,
    val selectedTab: EditorTab = EditorTab.LIGHT,
    val selectedHslBand: HslColorBand = HslColorBand.RED,
    val showHistogram: Boolean = true,
    val showOriginal: Boolean = false,
    val splitCompare: Boolean = false,
    val splitPos: Float = 0.5f,
    val isLoading: Boolean = false,
    val isExporting: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val hasCopiedRecipe: Boolean = false,
    val libRawEnabled: Boolean = NativeRawBridge.isAvailable(),
    val libRawVersion: String = NativeRawBridge.versionText(),
    val statusMessage: String? = null
)

class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val decoder = RawDecoder(application)
    private val recipeRepo = RecipeRepository(application)

    private val undoStack = ArrayDeque<EditRecipe>()
    private val redoStack = ArrayDeque<EditRecipe>()
    private var preDragRecipe: EditRecipe? = null
    private var histogramJob: Job? = null

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    fun openPhoto(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, statusMessage = null) }
            try {
                val decoded = decoder.decode(uri, fullResolution = false)
                val savedRecipe = recipeRepo.load(uri) ?: EditRecipe()
                undoStack.clear()
                redoStack.clear()
                preDragRecipe = null

                _uiState.update {
                    it.copy(
                        photo = decoded,
                        recipe = savedRecipe,
                        isLoading = false,
                        canUndo = false,
                        canRedo = false,
                        statusMessage = if (decoded.metadata.isRaw && !decoded.metadata.decodedWithLibRaw) {
                            "Открыт RAW в режиме превью. Для 16-bit проявки добавьте LibRaw."
                        } else null
                    )
                }
                scheduleHistogram(decoded, savedRecipe)
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = "Ошибка открытия: ${t.message ?: "неизвестный формат"}"
                    )
                }
            }
        }
    }

    /** Called continuously while dragging a slider — zero disk I/O and no undo stack flood. */
    fun previewRecipeDrag(transform: (EditRecipe) -> EditRecipe) {
        val current = _uiState.value
        if (preDragRecipe == null) {
            preDragRecipe = current.recipe
        }
        val next = transform(current.recipe)
        if (next == current.recipe) return
        _uiState.update { it.copy(recipe = next) }
        current.photo?.let { scheduleHistogram(it, next) }
    }

    /** Called once when the user lifts their finger from a slider. */
    fun commitRecipeDrag() {
        val before = preDragRecipe ?: return
        preDragRecipe = null
        val current = _uiState.value
        if (before == current.recipe) return

        pushUndo(before)
        persistCurrentRecipe(current.photo?.metadata?.uri, current.recipe)
        _uiState.update {
            it.copy(canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty())
        }
    }

    /** Discrete single-step edit (preset, rotate 90°, double-tap slider reset, paste). */
    fun updateRecipeDiscrete(transform: (EditRecipe) -> EditRecipe) {
        preDragRecipe = null
        val current = _uiState.value
        val next = transform(current.recipe)
        if (next == current.recipe) return

        pushUndo(current.recipe)
        persistCurrentRecipe(current.photo?.metadata?.uri, next)
        _uiState.update {
            it.copy(
                recipe = next,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
        current.photo?.let { scheduleHistogram(it, next) }
    }

    fun applyPreset(presetRecipe: EditRecipe) {
        updateRecipeDiscrete { current ->
            presetRecipe.copy(
                rotationDeg = current.rotationDeg,
                quarterTurns = current.quarterTurns,
                lutName = current.lutName,
                lutIntensity = current.lutIntensity
            )
        }
    }

    fun loadCubeLut(uri: Uri, name: String) {
        viewModelScope.launch {
            try {
                val lut = CubeLutParser.parse(getApplication(), uri, name)
                _uiState.update {
                    it.copy(activeLut = lut, statusMessage = "LUT загружен: $name (${lut.size}³)")
                }
                updateRecipeDiscrete { it.copy(lutName = name) }
            } catch (t: Throwable) {
                _uiState.update { it.copy(statusMessage = "Ошибка LUT: ${t.message}") }
            }
        }
    }

    fun clearLut() {
        _uiState.update { it.copy(activeLut = null) }
        updateRecipeDiscrete { it.copy(lutName = null) }
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        val current = _uiState.value
        redoStack.addLast(current.recipe)
        persistCurrentRecipe(current.photo?.metadata?.uri, prev)
        _uiState.update {
            it.copy(recipe = prev, canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty())
        }
        current.photo?.let { scheduleHistogram(it, prev) }
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        val current = _uiState.value
        undoStack.addLast(current.recipe)
        persistCurrentRecipe(current.photo?.metadata?.uri, next)
        _uiState.update {
            it.copy(recipe = next, canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty())
        }
        current.photo?.let { scheduleHistogram(it, next) }
    }

    fun resetAll() {
        updateRecipeDiscrete { EditRecipe() }
        _uiState.update { it.copy(activeLut = null) }
    }

    fun copyRecipe() {
        recipeRepo.copyToClipboard(_uiState.value.recipe)
        _uiState.update { it.copy(hasCopiedRecipe = true, statusMessage = "Настройки скопированы") }
    }

    fun pasteRecipe() {
        val copied = recipeRepo.copiedRecipe ?: return
        updateRecipeDiscrete { copied }
        _uiState.update { it.copy(statusMessage = "Настройки применены") }
    }

    fun selectTab(tab: EditorTab) = _uiState.update { it.copy(selectedTab = tab) }
    fun selectHslBand(band: HslColorBand) = _uiState.update { it.copy(selectedHslBand = band) }
    fun toggleHistogram() = _uiState.update { it.copy(showHistogram = !it.showHistogram) }
    fun toggleShowOriginal() = _uiState.update { it.copy(showOriginal = !it.showOriginal) }
    fun toggleSplitCompare() = _uiState.update { it.copy(splitCompare = !it.splitCompare) }
    fun setSplitPos(pos: Float) = _uiState.update { it.copy(splitPos = pos.coerceIn(0.05f, 0.95f)) }
    fun clearStatusMessage() = _uiState.update { it.copy(statusMessage = null) }

    fun exportPhoto(format: ExportFormat = ExportFormat.JPEG) {
        val current = _uiState.value
        val photo = current.photo ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true, statusMessage = null) }
            var tempFullDecoded: DecodedPhoto? = null
            try {
                val exportBuffer = if (photo.metadata.isRaw && photo.metadata.decodedWithLibRaw) {
                    tempFullDecoded = decoder.decode(photo.metadata.uri, fullResolution = true)
                    tempFullDecoded.buffer
                } else {
                    photo.buffer
                }
                val savedName = LumaOffscreenExporter.exportToGallery(
                    context = getApplication(),
                    buffer = exportBuffer,
                    recipe = current.recipe,
                    lut = current.activeLut,
                    baseFileName = photo.metadata.displayName,
                    format = format,
                    quality = 95
                )
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        statusMessage = "Сохранено в Pictures/RawLoom/$savedName"
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        statusMessage = "Ошибка экспорта: ${t.message}"
                    )
                }
            } finally {
                tempFullDecoded?.let { tmp ->
                    tmp.previewBitmapForHistogram.recycle()
                    (tmp.buffer as? PhotoPixelBuffer.BitmapRgba8)?.bitmap?.recycle()
                }
            }
        }
    }

    private fun pushUndo(snapshot: EditRecipe) {
        if (undoStack.size >= 40) undoStack.removeFirst()
        undoStack.addLast(snapshot)
        redoStack.clear()
    }

    private fun persistCurrentRecipe(uri: Uri?, recipe: EditRecipe) {
        if (uri == null) return
        viewModelScope.launch {
            recipeRepo.save(uri, recipe)
        }
    }

    private fun scheduleHistogram(photo: DecodedPhoto, recipe: EditRecipe) {
        histogramJob?.cancel()
        histogramJob = viewModelScope.launch(Dispatchers.Default) {
            delay(45)
            val data = HistogramCalculator.compute(photo.previewBitmapForHistogram, recipe)
            _uiState.update { it.copy(histogram = data) }
        }
    }
}
