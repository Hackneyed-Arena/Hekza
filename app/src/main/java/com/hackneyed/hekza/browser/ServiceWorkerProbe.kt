package com.hackneyed.hekza.browser

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.util.UUID

/**
 * Process-wide service-worker request guard.
 *
 * Every helper fetch is tagged with a random per-process header. If a request
 * carrying it ever reaches the network layer (the service worker passed it
 * through instead of answering it), it is answered locally with an empty 403
 * so the tag can never leave the device.
 */
object ServiceWorkerProbe {

    /** Random name, so a page cannot forge or strip it by name. */
    val headerName: String = "X-Hekza-Probe-" +
        UUID.randomUUID().toString().replace("-", "").take(12)

    fun carriesProbeHeader(
        headers: Map<String, String>?,
        name: String = headerName,
    ): Boolean = headers?.keys?.any { it.equals(name, ignoreCase = true) } == true

    /** Installs the client when the WebView supports service-worker hooks. */
    fun install() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)) {
            return
        }
        runCatching {
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(
                object : ServiceWorkerClientCompat() {
                    override fun shouldInterceptRequest(
                        request: WebResourceRequest,
                    ): WebResourceResponse? {
                        if (!carriesProbeHeader(request.requestHeaders)) return null
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            403,
                            "Blocked",
                            mapOf("Cache-Control" to "no-store"),
                            ByteArrayInputStream(ByteArray(0)),
                        )
                    }
                },
            )
        }
    }
}
