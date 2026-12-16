package com.sayonara.app

import android.app.Application
import com.sayonara.app.platform.AndroidContextHolder

class SayonaraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidContextHolder.install(this)
        AndroidBackgroundJobController.install(this)
    }
}
