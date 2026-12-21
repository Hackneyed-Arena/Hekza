package com.hackneyed.hekza.browser

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface

/**
 * Receives media URLs, manifest responses and object-URL registrations from
 * the document-start JS hooks. Called on the WebView's JS thread, forwarded
 * to the main thread.
 */
class MediaJsBridge(
    private val onMedia: (url: String, pageUrl: String, title: String, mime: String) -> Unit,
    private val onObjectUrl: (url: String, mime: String, size: Long, createdAt: Long) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun media(url: String, pageUrl: String, title: String, mime: String) {
        if (!url.startsWith("http://") &&
            !url.startsWith("https://") &&
            !url.startsWith("blob:")
        ) {
            return
        }
        main.post { onMedia(url, pageUrl, title, mime) }
    }

    @JavascriptInterface
    fun objectUrl(url: String, mime: String, size: Long, createdAt: Long) {
        if (!url.startsWith("blob:")) return
        main.post { onObjectUrl(url, mime, size, createdAt) }
    }

    companion object {
        const val JS_NAME = "HekzaMediaJs"
    }
}
