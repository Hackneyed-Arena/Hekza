package com.hackneyed.hekza.browser

import android.view.View
import android.webkit.WebChromeClient
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Holds the fullscreen view that the WebView hands over for a fullscreen
 * video. The view itself is owned by the WebView; we only parent it into a
 * container while the user is in fullscreen.
 */
@Stable
class FullscreenState {

    var view: View? by mutableStateOf(null)
        private set

    private var callback: WebChromeClient.CustomViewCallback? = null

    internal fun show(view: View, callback: WebChromeClient.CustomViewCallback) {
        this.view = view
        this.callback = callback
    }

    /** The WebView left fullscreen on its own. */
    internal fun hide() {
        view = null
        callback = null
    }

    /** Ask the WebView to leave fullscreen (back button / our exit). */
    fun exit() {
        callback?.onCustomViewHidden()
    }
}
