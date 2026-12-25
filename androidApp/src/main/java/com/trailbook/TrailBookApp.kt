package com.trailbook

import android.app.Application
import com.skydoves.snitcher.Snitcher
import com.skydoves.snitcher.install

class TrailBookApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Snitcher.install(application = this)
    }
}
