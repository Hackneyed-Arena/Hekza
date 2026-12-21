package com.hackneyed.hekza.browser

import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Holds the WebView created for `window.open` / target=_blank popups so it can
 * be displayed (and closed) like a real browser window. The WebView belongs to
 * the page, not to us: closing destroys it after detaching it.
 */
@Stable
class PopupWindowState {

    var view: WebView? by mutableStateOf(null)
        private set

    internal fun show(webView: WebView) {
        view = webView
    }

    /** Pauses media in the popup when the browser tab is left. */
    fun pauseMedia() {
        view?.evaluateJavascript(
            "document.querySelectorAll('audio,video').forEach(function(m){m.pause()})",
            null,
        )
    }

    fun close() {
        val current = view ?: return
        view = null
        (current.parent as? ViewGroup)?.removeView(current)
        current.stopLoading()
        current.loadUrl("about:blank")
        current.destroy()
    }
}
