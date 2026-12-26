package com.devalexbyte.rawloom

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.devalexbyte.rawloom.ads.AdManager
import com.devalexbyte.rawloom.databinding.ActivityAboutBinding
import com.devalexbyte.rawloom.raw.NativeRawBridge

class AboutActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAboutBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val topBase = binding.aboutToolbar.paddingTop
        val bannerBottom = binding.adBannerInclude.adBannerContainer.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.aboutToolbar.updatePadding(top = topBase + sysBars.top)
            binding.adBannerInclude.adBannerContainer.updatePadding(bottom = bannerBottom + sysBars.bottom)
            insets
        }

        AdManager.attachBanner(this, binding.adBannerInclude.adBannerContainer)

        binding.txtAboutVersion.text = getString(R.string.about_version_fmt, BuildConfig.VERSION_NAME)
        binding.txtAboutLibRaw.text = getString(R.string.about_libraw_fmt, NativeRawBridge.versionText())
        binding.btnAboutBack.setOnClickListener { finish() }
    }
}
