package com.hackneyed.hekza

import android.app.Application
import com.hackneyed.hekza.browser.ServiceWorkerProbe
import com.hackneyed.hekza.di.ServiceLocator

class HekzaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
        // Blocks the helper's internal probe header from ever reaching the
        // network, process-wide.
        ServiceWorkerProbe.install()
    }
}
