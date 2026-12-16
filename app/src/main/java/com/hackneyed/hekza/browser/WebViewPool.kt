package com.hackneyed.hekza.browser

import android.webkit.WebView

/**
 * Keeps a couple of detached WebViews alive so switching between the browser
 * and the rest of the app re-attaches an existing view instead of paying for a
 * full WebView creation and session restore every time.
 *
 * Only touched from the main thread (composition).
 */
internal object WebViewPool {
    private const val MAX = 2
    private val views = LinkedHashMap<Long, WebView>(4, 0.75f, true)

    fun take(tabId: Long): WebView? = views.remove(tabId)

    fun put(tabId: Long, view: WebView) {
        views.remove(tabId)?.destroy()
        views[tabId] = view
        while (views.size > MAX) {
            val oldest = views.keys.first()
            views.remove(oldest)?.destroy()
        }
    }

    fun clear() {
        views.values.forEach { it.destroy() }
        views.clear()
    }
}
