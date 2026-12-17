package com.hackneyed.hekza.browser

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Lightweight network-level ad/tracker blocker for the WebView.
 *
 * The host list is a plain-text asset with one domain per line; a request is
 * blocked when its host equals an entry or is a subdomain of one. Matching is
 * intentionally host-based: it is cheap, runs on the WebView's background
 * request thread, and cannot accidentally break a page's own resources.
 */
object AdBlocker {
    private const val HOSTS_ASSET = "ad_hosts.txt"

    @Volatile
    private var hosts: Set<String>? = null

    private fun hosts(context: Context): Set<String> =
        hosts ?: synchronized(this) {
            hosts ?: runCatching {
                context.assets.open(HOSTS_ASSET).bufferedReader().useLines { lines ->
                    lines.map { it.trim().lowercase() }
                        .filter { it.isNotEmpty() && !it.startsWith('#') }
                        .toHashSet()
                }
            }.getOrDefault(emptySet()).also { hosts = it }
        }

    /** True when [url] points at a known ad or tracker host. */
    fun isBlockedHost(context: Context, url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val scheme = uri.scheme ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host ?: return false
        return matchesHost(host, hosts(context))
    }

    /**
     * A host is blocked when it, or any parent domain of it, is on the list.
     * Kept separate from [isBlockedHost] so it can be unit tested.
     */
    internal fun matchesHost(host: String, list: Set<String>): Boolean {
        var candidate = host.lowercase().trimEnd('.')
        while (candidate.isNotEmpty()) {
            if (candidate in list) return true
            val dot = candidate.indexOf('.')
            if (dot < 0) return false
            candidate = candidate.substring(dot + 1)
        }
        return false
    }

    /** An empty 204 response used to drop a blocked request. */
    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            .apply { setStatusCodeAndReasonPhrase(204, "No Content") }

    /** CSS for ad slots that survived the network filter. */
    private const val COSMETIC_CSS =
        "ins.adsbygoogle,.adsbygoogle,[id^=\"google_ads\"],[id^=\"div-gpt-ad\"]," +
            "[data-ad-slot],[data-ad-client]," +
            "iframe[src*=\"doubleclick.net\"],iframe[src*=\"googlesyndication.com\"]," +
            "iframe[src*=\"amazon-adsystem.com\"]," +
            ".ad-banner,.ad-container,.ad-slot,.ad-wrapper,.advertisement,.adsbox," +
            "[class^=\"ad-\"],[class*=\" ad-\"]," +
            "[aria-label=\"Advertisement\"]{display:none!important}"

    /** JS snippet that injects [COSMETIC_CSS] into the current document. */
    fun cosmeticScript(): String = """
        (function() {
          try {
            if (document.getElementById('hekza-adblock-style')) return;
            var style = document.createElement('style');
            style.id = 'hekza-adblock-style';
            style.textContent = '$COSMETIC_CSS';
            (document.head || document.documentElement).appendChild(style);
          } catch (e) {}
        })();
    """.trimIndent()
}
