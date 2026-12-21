package com.hackneyed.hekza.browser

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext

/**
 * Small pool of hidden helper WebViews used by the service-worker bridge.
 *
 * At most four contexts exist at once. Each context is created on the main
 * thread, inherits the tab's user agent and third-party cookie policy, and is
 * destroyed on release. File/content access and the HTTP cache are disabled:
 * the helper only exists to run the bridge script inside a controlled origin.
 */
class HiddenWebViewPool(
    private val context: Context,
    private val maxContexts: Int = MAX_CONTEXTS,
) {

    data class Config(
        val userAgent: String? = null,
        val acceptThirdPartyCookies: Boolean = true,
    )

    /** One acquired slot; [release] must run exactly once. */
    inner class Helper internal constructor(val view: WebView) {
        private val releaseActions = mutableListOf<() -> Unit>()

        internal fun onRelease(action: () -> Unit) {
            releaseActions += action
        }

        internal suspend fun release() {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                releaseActions.asReversed().forEach { runCatching(it) }
                releaseActions.clear()
                runCatching {
                    view.stopLoading()
                    view.loadUrl("about:blank")
                    view.destroy()
                }
                slots.release()
            }
        }
    }

    private val slots = Semaphore(maxContexts)

    /** Waits for a free slot and creates a helper on the main thread. */
    suspend fun acquire(config: Config): Helper {
        slots.acquire()
        return try {
            withContext(Dispatchers.Main.immediate) { Helper(createView(config)) }
        } catch (e: Exception) {
            slots.release()
            throw e
        }
    }

    private fun createView(config: Config): WebView {
        val view = WebView(context)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            loadsImagesAutomatically = false
            if (!config.userAgent.isNullOrBlank()) userAgentString = config.userAgent
        }
        runCatching {
            CookieManager.getInstance().setAcceptThirdPartyCookies(
                view,
                config.acceptThirdPartyCookies,
            )
        }
        view.setDownloadListener { _, _, _, _, _ -> }
        return view
    }

    companion object {
        const val MAX_CONTEXTS = 4
    }
}
