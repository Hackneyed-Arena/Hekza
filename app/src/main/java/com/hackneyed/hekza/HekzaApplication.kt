package com.hackneyed.hekza

import android.app.Application
import com.hackneyed.hekza.di.ServiceLocator

class HekzaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
    }
}
