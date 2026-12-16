package com.decenterads.demo

import android.app.Application
import com.decenterads.sdk.DecenterAds

class DemoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DecenterAds.debugLogging = true
        DecenterAds.start(this, appKey = BuildConfig.APP_KEY, serverUrl = BuildConfig.SSP_URL)
    }
}
