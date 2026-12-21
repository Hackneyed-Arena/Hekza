package com.hackneyed.hekza.di

import android.content.Context
import com.hackneyed.hekza.browser.ServiceWorkerFetchBridge
import com.hackneyed.hekza.data.DownloadRepository
import com.hackneyed.hekza.data.HekzaDatabase
import com.hackneyed.hekza.data.SettingsStore
import com.hackneyed.hekza.downloader.DownloadManagerEngine

/**
 * Minimal manual dependency graph. Initialised once from HekzaApplication.
 */
object ServiceLocator {

    @Volatile
    private var services: Services? = null

    fun init(context: Context) {
        if (services != null) return
        synchronized(this) {
            if (services != null) return
            val app = context.applicationContext
            val database = HekzaDatabase.build(app)
            val repository = DownloadRepository(database.downloadDao())
            val settings = SettingsStore(app)
            val engine = DownloadManagerEngine(app, repository, settings)
            val serviceWorkerBridge = ServiceWorkerFetchBridge(app)
            services = Services(database, repository, settings, engine, serviceWorkerBridge)
        }
    }

    private fun requireServices(): Services =
        services ?: error("ServiceLocator.init() has not been called")

    val database: HekzaDatabase get() = requireServices().database
    val repository: DownloadRepository get() = requireServices().repository
    val settings: SettingsStore get() = requireServices().settings
    val engine: DownloadManagerEngine get() = requireServices().engine
    val serviceWorkerBridge: ServiceWorkerFetchBridge
        get() = requireServices().serviceWorkerBridge
}

private class Services(
    val database: HekzaDatabase,
    val repository: DownloadRepository,
    val settings: SettingsStore,
    val engine: DownloadManagerEngine,
    val serviceWorkerBridge: ServiceWorkerFetchBridge,
)
