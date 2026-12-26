package com.devalexbyte.rawloom

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.devalexbyte.rawloom.ads.AdManager
import com.devalexbyte.rawloom.databinding.ActivityMainBinding
import com.devalexbyte.rawloom.databinding.DialogExifInfoBinding
import com.devalexbyte.rawloom.databinding.DialogExportBinding
import com.devalexbyte.rawloom.gl.ExportFormat
import com.devalexbyte.rawloom.model.BuiltInPresets
import com.devalexbyte.rawloom.model.HslColorBand
import com.devalexbyte.rawloom.ui.SliderBinder
import com.devalexbyte.rawloom.viewmodel.EditorTab
import com.devalexbyte.rawloom.viewmodel.EditorUiState
import com.devalexbyte.rawloom.viewmodel.EditorViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: EditorViewModel by viewModels()

    private lateinit var sExposure: SliderBinder
    private lateinit var sContrast: SliderBinder
    private lateinit var sHighlights: SliderBinder
    private lateinit var sShadows: SliderBinder
    private lateinit var sWhites: SliderBinder
    private lateinit var sBlacks: SliderBinder

    private lateinit var sTemp: SliderBinder
    private lateinit var sTint: SliderBinder
    private lateinit var sVibrance: SliderBinder
    private lateinit var sSaturation: SliderBinder

    private lateinit var sHslHue: SliderBinder
    private lateinit var sHslSat: SliderBinder
    private lateinit var sHslLum: SliderBinder

    private lateinit var sClarity: SliderBinder
    private lateinit var sSharpen: SliderBinder
    private lateinit var sVignette: SliderBinder
    private lateinit var sGrain: SliderBinder
    private lateinit var sRotation: SliderBinder
    private lateinit var sLutIntensity: SliderBinder

    private lateinit var hslDotViews: List<View>

    private val openPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.openPhoto(uri)
    }

    private val openLutLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "Custom.cube"
            viewModel.loadCubeLut(uri, name)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyWindowInsets()
        AdManager.attachBanner(this, binding.adBannerInclude.adBannerContainer)
        setupToolbarAndActions()
        setupSliders()
        setupHslButtons()
        setupPresetButtons()
        observeState()
    }

    override fun onResume() {
        super.onResume()
        binding.glPhotoView.onResume()
    }

    override fun onPause() {
        binding.glPhotoView.onPause()
        super.onPause()
    }

    private fun applyWindowInsets() {
        val topBase = binding.topToolbar.paddingTop
        val bannerBase = binding.adBannerInclude.adBannerContainer.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.topToolbar.updatePadding(top = topBase + sysBars.top)
            binding.adBannerInclude.adBannerContainer.updatePadding(bottom = bannerBase + sysBars.bottom)
            insets
        }
    }

    private fun setupToolbarAndActions() {
        val pickPhoto = View.OnClickListener { openPhotoLauncher.launch(arrayOf("*/*")) }
        binding.btnOpen.setOnClickListener(pickPhoto)
        binding.btnEmptyOpen.setOnClickListener(pickPhoto)

        binding.btnUndo.setOnClickListener { viewModel.undo() }
        binding.btnRedo.setOnClickListener { viewModel.redo() }
        binding.btnOriginal.setOnClickListener { viewModel.toggleShowOriginal() }
        binding.btnSplit.setOnClickListener { viewModel.toggleSplitCompare() }
        binding.btnHistogram.setOnClickListener { viewModel.toggleHistogram() }
        binding.btnInfo.setOnClickListener { showExifDialog() }
        binding.btnExport.setOnClickListener { showExportDialog() }
        binding.btnSettings.setOnClickListener {
            AdManager.showInterstitialThen(this) {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        }

        binding.btnCopy.setOnClickListener { viewModel.copyRecipe() }
        binding.btnPaste.setOnClickListener { viewModel.pasteRecipe() }
        binding.btnRotate.setOnClickListener {
            viewModel.updateRecipeDiscrete { it.copy(quarterTurns = (it.quarterTurns + 1) and 3) }
        }
        binding.btnReset.setOnClickListener { viewModel.resetAll() }

        binding.tabLight.setOnClickListener { viewModel.selectTab(EditorTab.LIGHT) }
        binding.tabColor.setOnClickListener { viewModel.selectTab(EditorTab.COLOR) }
        binding.tabHsl.setOnClickListener { viewModel.selectTab(EditorTab.HSL) }
        binding.tabDetail.setOnClickListener { viewModel.selectTab(EditorTab.DETAIL) }
        binding.tabPresets.setOnClickListener { viewModel.selectTab(EditorTab.PRESETS) }

        binding.splitSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) viewModel.setSplitPos(value)
        }
    }

    private fun setupSliders() {
        val commit = viewModel::commitRecipeDrag

        val light = binding.panelLight
        sExposure = SliderBinder(
            light.sliderExposure, getString(R.string.slider_exposure), -5f, 5f, 0f,
            formatter = { String.format(Locale.US, "%+.2f", it) },
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(exposure = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(exposure = 0f) } }
        )
        sContrast = SliderBinder(
            light.sliderContrast, getString(R.string.slider_contrast), -100f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(contrast = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(contrast = 0f) } }
        )
        sHighlights = SliderBinder(
            light.sliderHighlights, getString(R.string.slider_highlights), -100f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(highlights = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(highlights = 0f) } }
        )
        sShadows = SliderBinder(
            light.sliderShadows, getString(R.string.slider_shadows), -100f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(shadows = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(shadows = 0f) } }
        )
        sWhites = SliderBinder(
            light.sliderWhites, getString(R.string.slider_whites), -100f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(whites = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(whites = 0f) } }
        )
        sBlacks = SliderBinder(
            light.sliderBlacks, getString(R.string.slider_blacks), -100f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(blacks = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(blacks = 0f) } }
        )

        val color = binding.panelColor
        sTemp = SliderBinder(
            color.sliderTemperature, getString(R.string.slider_temperature), -100f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(temperature = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(temperature = 0f) } }
        )
        sTint = SliderBinder(
            color.sliderTint, getString(R.string.slider_tint), -100f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(tint = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(tint = 0f) } }
        )
        sVibrance = SliderBinder(
            color.sliderVibrance, getString(R.string.slider_vibrance), -100f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(vibrance = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(vibrance = 0f) } }
        )
        sSaturation = SliderBinder(
            color.sliderSaturation, getString(R.string.slider_saturation), -100f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(saturation = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(saturation = 0f) } }
        )

        val hsl = binding.panelHsl
        sHslHue = SliderBinder(
            hsl.sliderHslHue, getString(R.string.slider_hsl_hue), -100f, 100f,
            onDrag = { v ->
                val idx = viewModel.uiState.value.selectedHslBand.index
                viewModel.previewRecipeDrag { it.updateHsl(idx) { b -> b.copy(hue = v) } }
            },
            onCommit = commit,
            onReset = {
                val idx = viewModel.uiState.value.selectedHslBand.index
                viewModel.updateRecipeDiscrete { it.updateHsl(idx) { b -> b.copy(hue = 0f) } }
            }
        )
        sHslSat = SliderBinder(
            hsl.sliderHslSat, getString(R.string.slider_hsl_saturation), -100f, 100f,
            onDrag = { v ->
                val idx = viewModel.uiState.value.selectedHslBand.index
                viewModel.previewRecipeDrag { it.updateHsl(idx) { b -> b.copy(saturation = v) } }
            },
            onCommit = commit,
            onReset = {
                val idx = viewModel.uiState.value.selectedHslBand.index
                viewModel.updateRecipeDiscrete { it.updateHsl(idx) { b -> b.copy(saturation = 0f) } }
            }
        )
        sHslLum = SliderBinder(
            hsl.sliderHslLum, getString(R.string.slider_hsl_luminance), -100f, 100f,
            onDrag = { v ->
                val idx = viewModel.uiState.value.selectedHslBand.index
                viewModel.previewRecipeDrag { it.updateHsl(idx) { b -> b.copy(luminance = v) } }
            },
            onCommit = commit,
            onReset = {
                val idx = viewModel.uiState.value.selectedHslBand.index
                viewModel.updateRecipeDiscrete { it.updateHsl(idx) { b -> b.copy(luminance = 0f) } }
            }
        )

        val detail = binding.panelDetail
        sClarity = SliderBinder(
            detail.sliderClarity, getString(R.string.slider_clarity), -100f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(clarity = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(clarity = 0f) } }
        )
        sSharpen = SliderBinder(
            detail.sliderSharpen, getString(R.string.slider_sharpen), 0f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(sharpen = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(sharpen = 0f) } }
        )
        sVignette = SliderBinder(
            detail.sliderVignette, getString(R.string.slider_vignette), -100f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(vignette = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(vignette = 0f) } }
        )
        sGrain = SliderBinder(
            detail.sliderGrain, getString(R.string.slider_grain), 0f, 100f,
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(grain = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(grain = 0f) } }
        )
        sRotation = SliderBinder(
            detail.sliderRotation, getString(R.string.slider_horizon), -45f, 45f, 0f,
            formatter = { String.format(Locale.US, "%+.1f°", it) },
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(rotationDeg = v) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(rotationDeg = 0f) } }
        )

        sLutIntensity = SliderBinder(
            binding.panelPresets.sliderLutIntensity,
            getString(R.string.slider_lut_intensity),
            0f, 100f, 80f,
            formatter = { String.format(Locale.US, "%.0f%%", it) },
            onDrag = { v -> viewModel.previewRecipeDrag { it.copy(lutIntensity = v / 100f) } },
            onCommit = commit,
            onReset = { viewModel.updateRecipeDiscrete { it.copy(lutIntensity = 0.8f) } }
        )
    }

    private fun setupHslButtons() {
        val hsl = binding.panelHsl
        hslDotViews = listOf(
            hsl.btnHslRed,
            hsl.btnHslOrange,
            hsl.btnHslYellow,
            hsl.btnHslGreen,
            hsl.btnHslAqua,
            hsl.btnHslBlue,
            hsl.btnHslPurple,
            hsl.btnHslMagenta
        )
        hslDotViews.forEachIndexed { idx, view ->
            val band = HslColorBand.entries[idx]
            view.setOnClickListener { viewModel.selectHslBand(band) }
        }
    }

    private fun setupPresetButtons() {
        val p = binding.panelPresets
        val byId = BuiltInPresets.all.associateBy { it.id }

        p.btnPresetReset.setOnClickListener { byId["reset"]?.let { viewModel.applyPreset(it.recipe) } }
        p.btnPresetLandscape.setOnClickListener { byId["vivid_landscape"]?.let { viewModel.applyPreset(it.recipe) } }
        p.btnPresetTealOrange.setOnClickListener { byId["cinematic_teal_orange"]?.let { viewModel.applyPreset(it.recipe) } }
        p.btnPresetGoldenHour.setOnClickListener { byId["golden_hour"]?.let { viewModel.applyPreset(it.recipe) } }
        p.btnPresetMoodyFilm.setOnClickListener { byId["moody_film"]?.let { viewModel.applyPreset(it.recipe) } }
        p.btnPresetBwDramatic.setOnClickListener { byId["bw_dramatic"]?.let { viewModel.applyPreset(it.recipe) } }

        p.btnLoadLut.setOnClickListener { openLutLauncher.launch(arrayOf("*/*")) }
        p.btnClearLut.setOnClickListener { viewModel.clearLut() }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { renderState(it) }
            }
        }
    }

    private fun renderState(state: EditorUiState) {
        val hasPhoto = state.photo != null
        binding.photoToolbarActions.isVisible = hasPhoto
        binding.emptyStateContainer.isVisible = !hasPhoto
        binding.glPhotoView.isVisible = hasPhoto
        binding.formatBadgeContainer.isVisible = hasPhoto
        binding.adjustmentDeck.isVisible = hasPhoto

        binding.txtLibRawStatus.text = getString(R.string.about_libraw_fmt, state.libRawVersion)
        binding.txtLibRawStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (state.libRawEnabled) R.color.luma_cyan else R.color.luma_text_muted
            )
        )

        binding.loadingOverlay.isVisible = state.isLoading || state.isExporting
        binding.txtLoadingLabel.setText(
            if (state.isExporting) R.string.status_exporting else R.string.status_loading_raw
        )

        val textCol = ContextCompat.getColor(this, R.color.luma_text)
        val mutedCol = ContextCompat.getColor(this, R.color.luma_text_muted)
        val disabledCol = ContextCompat.getColor(this, R.color.luma_text_disabled)
        val amberCol = ContextCompat.getColor(this, R.color.luma_amber)
        val cyanCol = ContextCompat.getColor(this, R.color.luma_cyan)
        val onAmberCol = ContextCompat.getColor(this, R.color.luma_on_amber)

        binding.btnUndo.isEnabled = state.canUndo
        binding.btnUndo.imageTintList = ColorStateList.valueOf(if (state.canUndo) textCol else disabledCol)
        binding.btnRedo.isEnabled = state.canRedo
        binding.btnRedo.imageTintList = ColorStateList.valueOf(if (state.canRedo) textCol else disabledCol)
        binding.btnOriginal.imageTintList = ColorStateList.valueOf(if (state.showOriginal) amberCol else mutedCol)
        binding.btnSplit.imageTintList = ColorStateList.valueOf(if (state.splitCompare) amberCol else textCol)
        binding.btnHistogram.imageTintList = ColorStateList.valueOf(if (state.showHistogram) cyanCol else mutedCol)

        binding.btnPaste.isEnabled = state.hasCopiedRecipe
        binding.btnPaste.imageTintList = ColorStateList.valueOf(if (state.hasCopiedRecipe) cyanCol else disabledCol)

        val tabPairs = listOf(
            EditorTab.LIGHT to (binding.tabLight to binding.panelLight.root),
            EditorTab.COLOR to (binding.tabColor to binding.panelColor.root),
            EditorTab.HSL to (binding.tabHsl to binding.panelHsl.root),
            EditorTab.DETAIL to (binding.tabDetail to binding.panelDetail.root),
            EditorTab.PRESETS to (binding.tabPresets to binding.panelPresets.root)
        )
        tabPairs.forEach { (tab, views) ->
            val (tabView, panelView) = views
            val selected = state.selectedTab == tab
            tabView.isSelected = selected
            tabView.setTextColor(if (selected) onAmberCol else textCol)
            tabView.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            panelView.isVisible = selected
        }

        val photo = state.photo
        if (photo != null) {
            binding.txtFormatBadge.text = photo.metadata.formatLabel
            binding.txtFormatBadge.setTextColor(if (photo.metadata.isRaw) amberCol else cyanCol)
            binding.txtRaw16BitBadge.isVisible = photo.metadata.decodedWithLibRaw
            binding.txtOriginalBadge.isVisible = state.showOriginal

            binding.glPhotoView.updateState(
                photo = photo.buffer,
                recipe = state.recipe,
                lut = state.activeLut,
                showOriginal = state.showOriginal,
                splitCompare = state.splitCompare,
                splitPos = state.splitPos
            )

            binding.histogramView.isVisible = state.showHistogram && state.histogram != null
            binding.histogramView.setHistogram(state.histogram)

            binding.splitSlider.isVisible = state.splitCompare
            if (binding.splitSlider.value != state.splitPos) {
                binding.splitSlider.value = state.splitPos
            }

            val r = state.recipe
            sExposure.setValue(r.exposure)
            sContrast.setValue(r.contrast)
            sHighlights.setValue(r.highlights)
            sShadows.setValue(r.shadows)
            sWhites.setValue(r.whites)
            sBlacks.setValue(r.blacks)

            sTemp.setValue(r.temperature)
            sTint.setValue(r.tint)
            sVibrance.setValue(r.vibrance)
            sSaturation.setValue(r.saturation)

            hslDotViews.forEachIndexed { idx, view ->
                view.isSelected = idx == state.selectedHslBand.index
            }
            val band = state.selectedHslBand
            val bandVals = r.hslBands[band.index]
            sHslHue.setLabel("${band.label}: ${getString(R.string.slider_hsl_hue)}")
            sHslSat.setLabel("${band.label}: ${getString(R.string.slider_hsl_saturation)}")
            sHslLum.setLabel("${band.label}: ${getString(R.string.slider_hsl_luminance)}")
            sHslHue.setValue(bandVals.hue)
            sHslSat.setValue(bandVals.saturation)
            sHslLum.setValue(bandVals.luminance)

            sClarity.setValue(r.clarity)
            sSharpen.setValue(r.sharpen)
            sVignette.setValue(r.vignette)
            sGrain.setValue(r.grain)
            sRotation.setValue(r.rotationDeg)

            val hasLut = state.activeLut != null
            binding.panelPresets.btnClearLut.isVisible = hasLut
            binding.panelPresets.sliderLutIntensity.root.isVisible = hasLut
            if (hasLut) {
                sLutIntensity.setLabel("${getString(R.string.slider_lut_intensity)} (${state.activeLut!!.name})")
                sLutIntensity.setValue(r.lutIntensity * 100f)
            }
        }

        state.statusMessage?.let { msg ->
            Snackbar.make(binding.rootCoordinator, msg, Snackbar.LENGTH_SHORT).show()
            viewModel.clearStatusMessage()
        }
    }

    private fun showExifDialog() {
        val state = viewModel.uiState.value
        val meta = state.photo?.metadata
        val dialogBinding = DialogExifInfoBinding.inflate(layoutInflater)

        dialogBinding.txtExifFile.text = meta?.displayName ?: "—"
        dialogBinding.txtExifFormat.text = if (meta != null) "${meta.formatLabel} (${meta.width}×${meta.height})" else "—"
        dialogBinding.txtExifCamera.text = meta?.cameraSummary() ?: "—"
        dialogBinding.txtExifExposure.text = meta?.exposureSummary() ?: "—"
        dialogBinding.txtExifLibRaw.text = state.libRawVersion

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogBinding.root)
            .create()
        dialogBinding.btnCloseExif.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun showExportDialog() {
        val dialogBinding = DialogExportBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.btnExportJpeg.setOnClickListener {
            dialog.dismiss()
            viewModel.exportPhoto(ExportFormat.JPEG)
        }
        dialogBinding.btnExportPng.setOnClickListener {
            dialog.dismiss()
            viewModel.exportPhoto(ExportFormat.PNG)
        }
        dialogBinding.btnExportCancel.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }
}
