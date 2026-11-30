package com.yunlu.kongjian

import android.app.Application
import com.yunlu.kongjian.core.util.UiPrefs
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class AppManagerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        UiPrefs.init(this)
    }
}
