package com.hackneyed.hekza.browser

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface

/**
 * Lets the page ask the app to open a link in a real tab. Used for
 * `target="_blank"` anchors, which Chrome opens as a new tab so the original
 * page stays in history.
 */
class NewTabBridge(private val onOpen: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun open(url: String) {
        if (url.startsWith("http://") || url.startsWith("https://")) {
            // The JS bridge calls this on a background thread; UI state must
            // be touched on the main thread.
            main.post { onOpen(url) }
        }
    }

    companion object {
        const val JS_NAME = "HekzaTabs"
    }
}
