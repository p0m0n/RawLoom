package com.devalexbyte.rawloom

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.devalexbyte.rawloom.ads.AdManager
import com.devalexbyte.rawloom.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {

    companion object {
        const val PREFS_NAME = "rawloom_prefs"
        const val KEY_SHOW_HISTOGRAM_DEFAULT = "show_histogram_default"
    }

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val topBase = binding.settingsToolbar.paddingTop
        val bannerBottom = binding.adBannerInclude.adBannerContainer.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.settingsToolbar.updatePadding(top = topBase + sysBars.top)
            binding.adBannerInclude.adBannerContainer.updatePadding(bottom = bannerBottom + sysBars.bottom)
            insets
        }

        AdManager.attachBanner(this, binding.adBannerInclude.adBannerContainer)

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        binding.switchHistogramDefault.isChecked = prefs.getBoolean(KEY_SHOW_HISTOGRAM_DEFAULT, true)
        binding.switchHistogramDefault.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(KEY_SHOW_HISTOGRAM_DEFAULT, isChecked).apply()
        }

        binding.btnSettingsBack.setOnClickListener { finish() }
        binding.cardAbout.setOnClickListener {
            AdManager.showInterstitialThen(this) {
                startActivity(Intent(this, AboutActivity::class.java))
            }
        }
    }
}
