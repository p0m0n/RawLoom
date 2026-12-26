package com.devalexbyte.rawloom.ads

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.devalexbyte.rawloom.BuildConfig
import com.devalexbyte.rawloom.R
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback

/**
 * Единый менеджер рекламы Google AdMob (адаптивный нижний баннер + Interstitial при переходах),
 * аналогичный архитектуре Kodexis.
 */
object AdManager {

    private const val RELEASE_INTERSTITIAL_COOLDOWN_MS = 45_000L

    @Volatile
    private var initialized = false

    @Volatile
    private var isLoadingInterstitial = false

    @Volatile
    private var interstitialAd: InterstitialAd? = null

    @Volatile
    private var lastInterstitialShownAt = 0L

    /** Инициализирует MobileAds SDK и предзагружает межстраничное объявление. */
    fun initialize(context: Context) {
        if (!BuildConfig.ADS_ENABLED || initialized) return
        initialized = true
        val appContext = context.applicationContext
        MobileAds.initialize(appContext) {
            preloadInterstitial(appContext)
        }
    }

    /** Привязывает адаптивный нижний баннер AdMob к XML-контейнеру и его жизненному циклу. */
    fun attachBanner(activity: AppCompatActivity, container: FrameLayout) {
        if (!BuildConfig.ADS_ENABLED) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE
        container.removeAllViews()

        val adView = AdView(activity).apply {
            adUnitId = activity.getString(R.string.admob_banner_id)
            setAdSize(computeAdaptiveBannerSize(activity))
        }
        container.addView(adView)
        adView.loadAd(AdRequest.Builder().build())

        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                adView.resume()
            }

            override fun onPause(owner: LifecycleOwner) {
                adView.pause()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                adView.destroy()
            }
        })
    }

    /** Загружает следующее Interstitial-объявление в фоне. */
    fun preloadInterstitial(context: Context) {
        if (!BuildConfig.ADS_ENABLED || isLoadingInterstitial || interstitialAd != null) return
        isLoadingInterstitial = true
        val appContext = context.applicationContext
        val adUnitId = appContext.getString(R.string.admob_interstitial_id)
        InterstitialAd.load(
            appContext,
            adUnitId,
            AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    interstitialAd = ad
                    isLoadingInterstitial = false
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    interstitialAd = null
                    isLoadingInterstitial = false
                }
            }
        )
    }

    /**
     * Показывает межстраничную рекламу перед переходом на другой экран.
     * Если реклама отключена, не загружена или активен интервал паузы — сразу выполняет [onNavigate].
     */
    fun showInterstitialThen(activity: Activity, onNavigate: () -> Unit) {
        if (!BuildConfig.ADS_ENABLED) {
            onNavigate()
            return
        }

        val now = SystemClock.elapsedRealtime()
        val cooldown = if (BuildConfig.DEBUG) 0L else RELEASE_INTERSTITIAL_COOLDOWN_MS
        val ad = interstitialAd

        if (ad == null || (now - lastInterstitialShownAt) < cooldown) {
            preloadInterstitial(activity)
            onNavigate()
            return
        }

        interstitialAd = null
        var navigated = false
        val proceedOnce = {
            if (!navigated) {
                navigated = true
                preloadInterstitial(activity)
                onNavigate()
            }
        }

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                lastInterstitialShownAt = SystemClock.elapsedRealtime()
                proceedOnce()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                proceedOnce()
            }
        }
        ad.show(activity)
    }

    private fun computeAdaptiveBannerSize(activity: Activity): AdSize {
        val density = activity.resources.displayMetrics.density
        val widthPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.windowManager.currentWindowMetrics.bounds.width()
        } else {
            activity.resources.displayMetrics.widthPixels
        }
        val adWidthDp = (widthPx / density).toInt().coerceAtLeast(320)
        return AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, adWidthDp)
    }
}
