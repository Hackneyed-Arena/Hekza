package com.hackneyed.hekza.browser

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.hackneyed.hekza.downloader.RandomAccessTarget
import com.hackneyed.hekza.util.MediaUrls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Fetches media through a page's service worker using a hidden helper WebView.
 *
 * Some players only expose bytes inside a service-worker fetch handler. The
 * helper runs a tiny document-start script on the media origin, asks the
 * active worker for the URL, and streams the body back in ~32 KB chunks
 * (ArrayBuffer when the WebView supports it, base64 otherwise) into the
 * download target with backpressure.
 */
class ServiceWorkerFetchBridge(
    context: Context,
    private val pool: HiddenWebViewPool = HiddenWebViewPool(context.applicationContext),
) {

    data class Options(
        val userAgent: String? = null,
        val acceptThirdPartyCookies: Boolean = true,
        val requestHeaders: Map<String, String> = emptyMap(),
        val referer: String? = null,
    )

    fun isSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)

    suspend fun fetch(
        url: String,
        target: RandomAccessTarget,
        options: Options = Options(),
        onProgress: (Long) -> Unit = {},
    ): Long {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw IOException("Only HTTP media can go through a service worker")
        }
        if (!isSupported()) {
            throw IOException("This WebView cannot bridge service-worker downloads")
        }
        val origin = MediaUrls.origin(url)
        if (origin.isEmpty()) throw IOException("Unsupported media URL")

        val started = SystemClock.elapsedRealtime()
        val helper = pool.acquire(
            HiddenWebViewPool.Config(
                userAgent = options.userAgent,
                acceptThirdPartyCookies = options.acceptThirdPartyCookies,
            ),
        )
        try {
            val elapsed = SystemClock.elapsedRealtime() - started
            val remaining = (PREPARE_TIMEOUT_MS - elapsed).coerceAtLeast(1L)
            val session = try {
                withTimeout(remaining) {
                    val created = prepare(helper, origin)
                    awaitPrepared(created, url, options)
                    created
                }
            } catch (e: TimeoutCancellationException) {
                throw IOException("Timed out preparing the service worker", e)
            }
            return stream(session, target, onProgress)
        } finally {
            withContext(NonCancellable) { helper.release() }
        }
    }

    private inner class Session(
        val helper: HiddenWebViewPool.Helper,
        val origin: String,
        val supportsArrayBuffer: Boolean,
    ) {
        val chunks = Channel<ByteArray>(2)
        val controls = Channel<Control>(Channel.UNLIMITED)
        val reply = AtomicReference<JavaScriptReplyProxy?>()
        val streaming = AtomicBoolean(false)
        val streamError = AtomicReference<String?>(null)
    }

    private suspend fun prepare(
        helper: HiddenWebViewPool.Helper,
        origin: String,
    ): Session = withContext(Dispatchers.Main.immediate) {
        val session = Session(
            helper = helper,
            origin = origin,
            supportsArrayBuffer = WebViewFeature.isFeatureSupported(
                WebViewFeature.WEB_MESSAGE_ARRAY_BUFFER,
            ),
        )
        WebViewCompat.addWebMessageListener(
            helper.view,
            JS_NAME,
            setOf(origin),
            object : WebViewCompat.WebMessageListener {
                override fun onPostMessage(
                    webView: WebView,
                    message: WebMessageCompat,
                    sourceOrigin: Uri,
                    isMainFrame: Boolean,
                    replyProxy: JavaScriptReplyProxy,
                ) {
                    if (!isMainFrame) return
                    if (sourceOrigin.toString().trimEnd('/') != origin) return
                    session.reply.set(replyProxy)
                    when (message.type) {
                        WebMessageCompat.TYPE_ARRAY_BUFFER -> {
                            val data = message.arrayBuffer ?: return
                            if (session.streaming.get()) {
                                if (session.chunks.trySend(data).isFailure) {
                                    session.streamError.compareAndSet(
                                        null,
                                        "The service worker sent too much data at once",
                                    )
                                    session.chunks.close()
                                }
                            }
                        }

                        WebMessageCompat.TYPE_STRING -> {
                            val control = Control.parse(message.data ?: return) ?: return
                            when {
                                control is Control.Chunk -> {
                                    if (session.streaming.get()) {
                                        session.chunks.trySend(control.bytes)
                                    }
                                }

                                session.streaming.get() -> when (control) {
                                    Control.Done -> session.chunks.close()
                                    is Control.Error -> {
                                        session.streamError.compareAndSet(null, control.message)
                                        session.chunks.close()
                                    }

                                    else -> Unit
                                }

                                else -> session.controls.trySend(control)
                            }
                        }
                    }
                }
            },
        )
        val scriptHandler = WebViewCompat.addDocumentStartJavaScript(
            helper.view,
            serviceWorkerHelperScript(
                jsName = JS_NAME,
                supportsArrayBuffer = session.supportsArrayBuffer,
                probeHeader = ServiceWorkerProbe.headerName,
            ),
            setOf(origin),
        )
        helper.onRelease {
            WebViewCompat.removeWebMessageListener(helper.view, JS_NAME)
            scriptHandler.remove()
        }
        helper.view.loadUrl("$origin/")
        session
    }

    /**
     * Waits for a controlled document whose worker scope covers [mediaUrl],
     * reloading the discovered scope once when the origin root is not
     * controlled (registration happened after the first document loaded).
     */
    private suspend fun awaitPrepared(
        session: Session,
        mediaUrl: String,
        options: Options,
    ) {
        var reloaded = false
        var prepareSent = false
        var expectedHref: String? = null
        var ignoredReadyId: String? = null
        while (true) {
            when (val control = session.controls.receive()) {
                is Control.Ready -> {
                    if (control.id.isNotEmpty() && control.id == ignoredReadyId) continue
                    if (control.origin != session.origin) {
                        throw IOException("The helper page changed origin")
                    }
                    if (expectedHref != null && !control.href.startsWith(expectedHref)) {
                        // A late message from the document we just navigated away from.
                        continue
                    }
                    val scope = control.scope
                    val inScope = isWithinScope(mediaUrl, scope)
                    when {
                        control.controlled && inScope -> {
                            if (!prepareSent) {
                                prepareSent = true
                                withContext(Dispatchers.Main.immediate) {
                                    session.reply.get()?.postMessage(
                                        prepareMessage(mediaUrl, options),
                                    ) ?: throw IOException("The helper bridge is not ready")
                                }
                            }
                        }

                        !reloaded && scope.isNotEmpty() -> {
                            reloaded = true
                            expectedHref = scope
                            ignoredReadyId = control.id
                            withContext(Dispatchers.Main.immediate) {
                                session.helper.view.loadUrl(scope)
                            }
                        }

                        scope.isEmpty() -> throw IOException(
                            "No service worker is registered for this site",
                        )

                        else -> throw IOException(
                            "The service worker does not control this media",
                        )
                    }
                }

                is Control.Prepared -> {
                    if (control.status != 200) {
                        throw IOException("HTTP ${control.status} from the service worker")
                    }
                    return
                }

                is Control.Error -> throw IOException(control.message)
                else -> Unit
            }
        }
    }

    private suspend fun stream(
        session: Session,
        target: RandomAccessTarget,
        onProgress: (Long) -> Unit,
    ): Long = coroutineScope {
        withContext(Dispatchers.Main.immediate) {
            val reply = session.reply.get() ?: throw IOException("Helper bridge lost")
            session.streaming.set(true)
            reply.postMessage(PULL)
        }
        var offset = 0L
        val writer = async(Dispatchers.IO) {
            while (true) {
                val result = withTimeoutOrNull(INACTIVITY_TIMEOUT_MS) {
                    session.chunks.receiveCatching()
                } ?: throw IOException("The service worker stream timed out")
                val chunk = result.getOrNull() ?: break
                if (offset + chunk.size > MAX_BYTES) {
                    throw IOException("The service worker response is too large")
                }
                target.writeAt(offset, chunk, chunk.size)
                offset += chunk.size
                onProgress(offset)
                withContext(Dispatchers.Main.immediate) {
                    runCatching { session.reply.get()?.postMessage(ACK) }
                }
            }
        }
        try {
            writer.await()
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                runCatching { session.reply.get()?.postMessage(RELEASE) }
            }
            session.chunks.close()
            writer.cancel()
        }
        session.streamError.get()?.let { throw IOException(it) }
        if (offset == 0L) throw IOException("The service worker returned no data")
        offset
    }

    /** Same origin (default ports normalised) and the path is inside scope. */
    private fun isWithinScope(url: String, scope: String): Boolean {
        if (scope.isEmpty()) return false
        if (MediaUrls.origin(url) != MediaUrls.origin(scope)) return false
        val path = runCatching { java.net.URI(url).path }.getOrNull() ?: return false
        val scopePath = runCatching { java.net.URI(scope).path }.getOrNull() ?: "/"
        return path.startsWith(scopePath)
    }

    private fun prepareMessage(url: String, options: Options): String {
        val headers = JSONObject()
        options.requestHeaders.forEach { (name, value) ->
            if (name.lowercase() !in FORBIDDEN_HEADERS) headers.put(name, value)
        }
        return JSONObject()
            .put("type", "prepare")
            .put("url", url)
            .put("referer", options.referer.orEmpty())
            .put("headers", headers)
            .toString()
    }

    private sealed interface Control {
        data class Ready(
            val id: String,
            val origin: String,
            val href: String,
            val controlled: Boolean,
            val scope: String,
            val controller: String,
        ) : Control

        data class Prepared(
            val status: Int,
            val length: Long,
            val mime: String,
            val finalUrl: String,
        ) : Control

        class Chunk(val bytes: ByteArray) : Control

        data object Done : Control

        data class Error(val message: String) : Control

        companion object {
            fun parse(text: String): Control? {
                val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
                return when (json.optString("type")) {
                    "ready" -> Ready(
                        id = json.optString("id"),
                        origin = json.optString("origin"),
                        href = json.optString("href"),
                        controlled = json.optBoolean("controlled"),
                        scope = json.optString("scope"),
                        controller = json.optString("controller"),
                    )

                    "prepared" -> Prepared(
                        status = json.optInt("status"),
                        length = json.optLong("length", -1L),
                        mime = json.optString("mime"),
                        finalUrl = json.optString("finalUrl"),
                    )

                    "chunk" -> {
                        val encoded = json.optString("base64")
                        if (encoded.isEmpty()) {
                            null
                        } else {
                            Chunk(Base64.decode(encoded, Base64.DEFAULT))
                        }
                    }

                    "done" -> Done
                    "error" -> Error(
                        json.optString("message", "Service worker fetch failed"),
                    )

                    else -> null
                }
            }
        }
    }

    private companion object {
        const val JS_NAME = "HekzaSwBridge"
        const val PREPARE_TIMEOUT_MS = 8_000L
        const val INACTIVITY_TIMEOUT_MS = 30_000L
        const val MAX_BYTES = 8L * 1024 * 1024 * 1024
        const val PULL = """{"type":"pull"}"""
        const val ACK = """{"type":"ack"}"""
        const val RELEASE = """{"type":"release"}"""

        /** Headers the page's fetch sets itself (or that fetch forbids). */
        val FORBIDDEN_HEADERS = setOf(
            "referer", "cookie", "user-agent", "origin", "host",
            "content-length", "connection", "accept-encoding",
        )
    }
}
