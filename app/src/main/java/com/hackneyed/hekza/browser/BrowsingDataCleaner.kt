package com.hackneyed.hekza.browser

import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView

/**
 * Clears cookies, site storage and the WebView page cache. Bookmarks,
 * downloads and open tabs are untouched.
 */
object BrowsingDataCleaner {

    fun clear(webView: WebView?) {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        webView?.clearCache(true)
        webView?.clearFormData()
        webView?.clearHistory()
    }
}
