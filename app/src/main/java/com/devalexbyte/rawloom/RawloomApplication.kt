package com.devalexbyte.rawloom

import android.app.Application
import com.devalexbyte.rawloom.ads.AdManager

/**
 * Точка входа приложения Rawloom: инициализирует Google AdMob и предзагружает Interstitial-рекламу.
 */
class RawloomApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AdManager.initialize(this)
    }
}
