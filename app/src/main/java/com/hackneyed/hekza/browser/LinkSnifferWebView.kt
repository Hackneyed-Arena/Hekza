package com.hackneyed.hekza.browser

import android.annotation.SuppressLint
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.CookieManager
import com.hackneyed.hekza.downloader.DownloadFiles
import org.json.JSONObject
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.core.content.FileProvider
import java.io.File

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/131.0.0.0 Safari/537.36"

/**
 * Opens `target="_blank"` anchor clicks as real tabs (Chrome behaviour) so the
 * original page stays reachable. File links are left alone so the download
 * flow still sees them.
 */
private fun newTabLinkScript(): String = """
    (function() {
      if (window.__hekzaTabsHook) return;
      window.__hekzaTabsHook = true;
      var downloadable = /\.(zip|img|apk|bin|dat|mp4|mp3|pdf|tar|gz|7z|rar|iso|exe|msi|deb|xz|bz2|wav|mkv|webm|epub)$/i;
      document.addEventListener('click', function(e) {
        var el = e.target;
        while (el && el.tagName !== 'A') el = el.parentElement;
        if (!el || !el.href) return;
        if ((el.getAttribute('target') || '').toLowerCase() !== '_blank') return;
        if (!/^https?:/i.test(el.href)) return;
        var path = el.href.split('?')[0].split('#')[0];
        if (downloadable.test(path)) return;
        e.preventDefault();
        e.stopPropagation();
        window.HekzaTabs.open(el.href);
      }, true);
    })();
""".trimIndent()

/**
 * Registers the media JS bridge. Kept as its own function so lint sees the
 * concrete type instead of the inlined type parameter from `remember`.
 */
private fun WebView.installMediaJsBridge(bridge: MediaJsBridge) {
    addJavascriptInterface(bridge, MediaJsBridge.JS_NAME)
}

/** Pulls a blob URL out of the page and streams it into [BlobDownloadBridge]. */
private fun blobFetchScript(
    blobUrl: String,
    suggestedName: String?,
    mimeType: String?,
): String {
    val url = JSONObject.quote(blobUrl)
    val name = JSONObject.quote(suggestedName.orEmpty())
    val mime = JSONObject.quote(mimeType.orEmpty())
    val bridge = BlobDownloadBridge.JS_NAME
    return """
        (async function() {
          const url = $url;
          try {
            const response = await fetch(url);
            const blob = await response.blob();
            let name = $name;
            if (!name) {
              const el = document.activeElement;
              if (el && el.download) name = el.download;
            }
            if (!name) name = 'download_' + Date.now();
            $bridge.start(name, $mime || blob.type || 'application/octet-stream', url);
            const chunkSize = 1024 * 1024;
            for (let start = 0; start < blob.size; start += chunkSize) {
              const slice = blob.slice(start, start + chunkSize);
              const reader = new FileReader();
              const dataUrl = await new Promise(function(resolve, reject) {
                reader.onload = function() { resolve(reader.result); };
                reader.onerror = function() { reject(reader.error); };
                reader.readAsDataURL(slice);
              });
              $bridge.append(String(dataUrl).split(',')[1]);
            }
            $bridge.finish();
          } catch (e) {
            $bridge.fail(String(e));
          }
        })();
    """.trimIndent()
}

/**
 * Injected on every page: intercepts blob: download anchors (user or
 * programmatic clicks), because WebView does not report them to the download
 * listener on all devices.
 */
private fun blobHookScript(): String {
    val bridge = BlobDownloadBridge.JS_NAME
    return """
        (function() {
          if (window.__hekzaBlobHook) return;
          window.__hekzaBlobHook = true;
          window.__hekzaFetchBlob = async function(url, name) {
            const bridge = window.$bridge;
            if (!bridge) return;
            try {
              const response = await fetch(url);
              const blob = await response.blob();
              if (!name) name = 'download_' + Date.now();
              bridge.start(name, blob.type || 'application/octet-stream', url);
              const chunkSize = 1024 * 1024;
              for (let start = 0; start < blob.size; start += chunkSize) {
                const slice = blob.slice(start, start + chunkSize);
                const reader = new FileReader();
                const dataUrl = await new Promise(function(resolve, reject) {
                  reader.onload = function() { resolve(reader.result); };
                  reader.onerror = function() { reject(reader.error); };
                  reader.readAsDataURL(slice);
                });
                bridge.append(String(dataUrl).split(',')[1]);
              }
              bridge.finish();
            } catch (e) {
              bridge.fail(String(e));
            }
          };
          document.addEventListener('click', function(event) {
            const path = event.composedPath ? event.composedPath() : [event.target];
            for (const node of path) {
              if (node && node.tagName === 'A' && node.href && node.href.indexOf('blob:') === 0) {
                event.preventDefault();
                window.__hekzaFetchBlob(node.href, node.download || '');
                return;
              }
            }
          }, true);
        })();
    """.trimIndent()
}

/**
 * Imperative bridge to the underlying WebView, exposed as Compose state for
 * the browser toolbar.
 */
@Stable
class BrowserController {
    internal var webView: WebView? = null

    var canGoBack by mutableStateOf(false)
        private set
    var canGoForward by mutableStateOf(false)
        private set
    var currentUrl by mutableStateOf("")
        private set
    var title by mutableStateOf("")
        private set
    var isLoading by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set

    var findActive by mutableStateOf(false)
        private set
    var findQuery by mutableStateOf("")
        private set
    var findCurrent by mutableIntStateOf(0)
        private set
    var findTotal by mutableIntStateOf(0)
        private set

    fun load(url: String) {
        webView?.loadUrl(url)
    }

    fun back() {
        webView?.goBack()
    }

    fun forward() {
        webView?.goForward()
    }

    fun reload() {
        webView?.reload()
    }

    fun stopLoading() {
        webView?.stopLoading()
    }

    /** Pauses any media element, used when returning to the start page. */
    fun pauseMedia() {
        webView?.evaluateJavascript(
            "document.querySelectorAll('audio,video').forEach(function(m){m.pause()})",
            null,
        )
    }

    fun startFind() {
        findActive = true
        findQuery = ""
        findCurrent = 0
        findTotal = 0
    }

    fun updateFindQuery(query: String) {
        findQuery = query
        val view = webView ?: return
        if (query.isEmpty()) {
            view.clearMatches()
            findCurrent = 0
            findTotal = 0
        } else {
            view.findAllAsync(query)
        }
    }

    fun findNext(forward: Boolean) {
        webView?.findNext(forward)
    }

    fun stopFind() {
        findActive = false
        findQuery = ""
        findCurrent = 0
        findTotal = 0
        webView?.clearMatches()
    }

    internal fun onFindResult(current: Int, total: Int) {
        findCurrent = current
        findTotal = total
    }

    fun applyDesktopMode(enabled: Boolean) {
        val view = webView ?: return
        view.settings.userAgentString = if (enabled) DESKTOP_USER_AGENT else null
        view.reload()
    }

    /** Saves the back/forward list and current page for later restoration. */
    fun saveState(into: Bundle): Boolean {
        val view = webView ?: return false
        view.saveState(into)
        return true
    }

    internal fun bind(view: WebView) {
        webView = view
        syncHistory()
    }

    internal fun unbind() {
        webView = null
    }

    internal fun syncHistory() {
        canGoBack = webView?.canGoBack() == true
        canGoForward = webView?.canGoForward() == true
    }

    internal fun onStarted(url: String) {
        currentUrl = url
        isLoading = true
        progress = 0f
        syncHistory()
    }

    internal fun onFinished(url: String) {
        currentUrl = url
        isLoading = false
        progress = 1f
        syncHistory()
    }

    internal fun onProgress(percent: Int) {
        progress = (percent / 100f).coerceIn(0f, 1f)
    }

    internal fun onTitleChanged(value: String?) {
        if (!value.isNullOrBlank()) title = value
    }
}

/**
 * Bridges JavaScript alert/confirm/prompt calls to a Compose dialog. Each
 * callback must be resolved exactly once, so the state clears before invoking.
 */
enum class JsDialogType { ALERT, CONFIRM, PROMPT }

data class JsDialog(
    val type: JsDialogType,
    val message: String,
    val defaultValue: String = "",
    val onConfirm: (String?) -> Unit,
    val onCancel: () -> Unit,
)

@Stable
class JsDialogState {
    var current by mutableStateOf<JsDialog?>(null)
        private set

    fun show(dialog: JsDialog) {
        current?.onCancel()
        current = dialog
    }

    fun dismiss(confirmed: Boolean, promptValue: String? = null) {
        val dialog = current ?: return
        current = null
        if (confirmed) dialog.onConfirm(promptValue) else dialog.onCancel()
    }

    /** The page/WebView is going away: unblock any waiting JavaScript. */
    fun cancel() {
        val dialog = current ?: return
        current = null
        dialog.onCancel()
    }
}

/**
 * Bridges `<input type="file">` from the WebView to an ActivityResult
 * launcher owned by the Compose screen.
 *
 * Handles the `capture` attribute by offering the camera next to the normal
 * picker (including the Android CAMERA runtime permission) and the accept-type
 * edge cases (image, video, anything).
 */
@Stable
class FileChooserHost {
    private var pending: ValueCallback<Array<Uri>>? = null
    private var cameraOutput: Uri? = null
    private var pendingPickerIntent: Intent? = null
    private var pendingCaptureIntent: Intent? = null

    internal var launch: ((Intent) -> Unit)? = null
    internal var requestCameraPermission: (() -> Unit)? = null

    fun open(
        context: Context,
        callback: ValueCallback<Array<Uri>>?,
        params: WebChromeClient.FileChooserParams?,
    ): Boolean {
        // Only one file chooser may be outstanding at a time.
        pending?.onReceiveValue(null)
        pending = callback
        cameraOutput = null
        pendingPickerIntent = null
        pendingCaptureIntent = null

        val pickerIntent = params?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }

        if (params?.isCaptureEnabled == true) {
            val captureIntent = buildCaptureIntent(context, params)
            if (captureIntent != null) {
                val cameraGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED

                if (cameraGranted) {
                    return launchCapture(pickerIntent, captureIntent)
                }

                val request = requestCameraPermission
                if (request != null) {
                    pendingPickerIntent = pickerIntent
                    pendingCaptureIntent = captureIntent
                    request()
                    return true
                }
            }
        }
        return launchPicker(pickerIntent)
    }

    /** Called with the CAMERA runtime permission result. */
    fun onCameraPermissionResult(granted: Boolean) {
        val picker = pendingPickerIntent ?: return
        val capture = pendingCaptureIntent
        pendingPickerIntent = null
        pendingCaptureIntent = null
        if (granted && capture != null) {
            launchCapture(picker, capture)
        } else {
            // Denied: still let the user pick an existing file.
            launchPicker(picker)
        }
    }

    fun onResult(resultCode: Int, data: Intent?) {
        val callback = pending ?: return
        pending = null
        val output = cameraOutput
        cameraOutput = null

        val parsed = WebChromeClient.FileChooserParams.parseResult(resultCode, data)
        // A camera capture with EXTRA_OUTPUT returns no data Intent.
        val result = parsed
            ?: if (resultCode == Activity.RESULT_OK) output?.let { arrayOf(it) } else null
        callback.onReceiveValue(result)
    }

    fun cancel() {
        pending?.onReceiveValue(null)
        pending = null
        cameraOutput = null
        pendingPickerIntent = null
        pendingCaptureIntent = null
    }

    private fun buildCaptureIntent(
        context: Context,
        params: WebChromeClient.FileChooserParams,
    ): Intent? {
        val accepts = params.acceptTypes.filter { it.isNotBlank() }
        val acceptsVideo = accepts.any { it.startsWith("video/") }
        val acceptsImage = accepts.isEmpty() ||
            accepts.any { it.startsWith("image/") || it == "*/*" }

        // A video-capable input gets the camcorder, otherwise the camera.
        if (acceptsVideo) {
            return createOutput(context, "mp4")?.let { uri ->
                Intent(MediaStore.ACTION_VIDEO_CAPTURE).apply {
                    putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    addFlags(
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }.takeIf { it.resolveActivity(context.packageManager) != null }
            }
        }
        if (acceptsImage) {
            return createOutput(context, "jpg")?.let { uri ->
                Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                    putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    addFlags(
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }.takeIf { it.resolveActivity(context.packageManager) != null }
            }
        }
        return null
    }

    private fun createOutput(context: Context, extension: String): Uri? = runCatching {
        val directory = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(directory, "capture_${System.currentTimeMillis()}.$extension")
        cameraOutput = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        cameraOutput
    }.getOrNull()

    private fun launchCapture(pickerIntent: Intent, captureIntent: Intent): Boolean {
        val chooser = Intent.createChooser(pickerIntent, "Choose file").apply {
            putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(captureIntent))
        }
        return launchIntent(chooser)
    }

    private fun launchPicker(intent: Intent): Boolean = launchIntent(intent)

    private fun launchIntent(intent: Intent): Boolean {
        val launch = launch
        if (launch == null) {
            pending = null
            cameraOutput = null
            return false
        }
        return try {
            launch(intent)
            true
        } catch (_: Exception) {
            pending = null
            cameraOutput = null
            false
        }
    }
}

/**
 * WebView wired for three-layer automatic download detection:
 *  1. `setDownloadListener` for direct binary/attachment downloads.
 *  2. `shouldInterceptRequest` for media/archive URLs requested by the page.
 *  3. The collected links feed the auto-sniffer banner and bottom sheet.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LinkSnifferWebView(
    controller: BrowserController,
    sniffer: LinkSnifferState,
    jsDialogs: JsDialogState,
    fileChooser: FileChooserHost,
    fullscreen: FullscreenState,
    permissionHost: PagePermissionHost,
    popupState: PopupWindowState,
    desktopMode: Boolean = false,
    privateMode: Boolean = false,
    adBlockEnabled: Boolean = true,
    blobBridge: BlobDownloadBridge? = null,
    restoredState: Bundle? = null,
    initialUrl: String? = null,
    onSaveSessionState: ((Bundle) -> Unit)? = null,
    onLinkLongPress: ((String) -> Unit)? = null,
    onOpenInNewTab: ((String) -> Unit)? = null,
    onDownloadRequest: ((SniffedLink) -> Unit)? = null,
    openBlankLinksInNewTab: Boolean = true,
    tabId: Long = -1L,
    modifier: Modifier = Modifier,
) {
    // Read at request time so toggling the setting affects the live WebView.
    val adBlockEnabledState = rememberUpdatedState(adBlockEnabled)
    // Per-tab capture state shared by the main WebView and its popups.
    val sessionHeaders = remember { SessionHeaders() }
    val mediaProbe = remember(sniffer) { MediaProbe(sniffer, sessionHeaders) }
    val supportsDocumentStart = remember {
        WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
    }
    // Explicit type: lint cannot resolve the inlined generic from remember().
    val mediaJsBridge: MediaJsBridge = remember {
        MediaJsBridge(
            onMedia = { url, _, title, _ ->
                if (url.startsWith("blob:")) {
                    sniffer.attachObjectUrl(url)
                } else {
                    sniffer.noteTitle(url, title)
                }
            },
            onObjectUrl = { url, mime, size, createdAt ->
                sniffer.noteObjectUrl(url, mime, size, createdAt)
            },
        )
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            // Re-attach a pooled WebView for this tab when possible: creating
            // one and restoring the session is the expensive part of a switch.
            val reused = if (tabId >= 0) WebViewPool.take(tabId) else null
            (reused ?: WebView(context)).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.TRANSPARENT)

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    loadsImagesAutomatically = true
                    mediaPlaybackRequiresUserGesture = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                    setSupportMultipleWindows(true)
                    javaScriptCanOpenWindowsAutomatically = true
                    @Suppress("DEPRECATION")
                    setGeolocationEnabled(true)
                    if (privateMode) {
                        domStorageEnabled = false
                        databaseEnabled = false
                        cacheMode = WebSettings.LOAD_NO_CACHE
                    }
                }
                if (privateMode) {
                    // No cookies are sent or stored while a private tab is
                    // active; the next normal tab restores cookie handling.
                    CookieManager.getInstance().setAcceptCookie(false)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                    clearFormData()
                } else {
                    CookieManager.getInstance().setAcceptCookie(true)
                }
                if (desktopMode) settings.userAgentString = DESKTOP_USER_AGENT

                blobBridge?.let { addJavascriptInterface(it, BlobDownloadBridge.JS_NAME) }
                installMediaJsBridge(mediaJsBridge)
                if (supportsDocumentStart) {
                    WebViewCompat.addDocumentStartJavaScript(
                        this,
                        mediaJsHooksScript(),
                        setOf("*"),
                    )
                }
                addJavascriptInterface(
                    NewTabBridge { url -> onOpenInNewTab?.invoke(url) },
                    NewTabBridge.JS_NAME,
                )

                setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
                    controller.onFindResult(activeMatchOrdinal, numberOfMatches)
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onShowCustomView(
                        view: View?,
                        callback: CustomViewCallback?,
                    ) {
                        if (view == null || callback == null) return
                        fullscreen.show(view, callback)
                    }

                    override fun onHideCustomView() {
                        fullscreen.hide()
                    }

                    override fun onPermissionRequest(request: PermissionRequest?) {
                        if (request == null) return
                        permissionHost.handleWebPermission(this@apply.context, request)
                    }

                    override fun onGeolocationPermissionsShowPrompt(
                        origin: String?,
                        callback: GeolocationPermissions.Callback?,
                    ) {
                        permissionHost.handleGeolocation(origin, callback)
                    }

                    override fun onCreateWindow(
                        view: WebView?,
                        isDialog: Boolean,
                        isUserGesture: Boolean,
                        resultMsg: Message?,
                    ): Boolean {
                        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                        val popupContext = view?.context ?: return false

                        val popup = WebView(popupContext).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.setSupportMultipleWindows(true)
                            settings.mediaPlaybackRequiresUserGesture = false

                            installMediaJsBridge(mediaJsBridge)
                            if (supportsDocumentStart) {
                                WebViewCompat.addDocumentStartJavaScript(
                                    this,
                                    mediaJsHooksScript(),
                                    setOf("*"),
                                )
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onCloseWindow(window: WebView?) {
                                    popupState.close()
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): WebResourceResponse? {
                                    val url = request?.url?.toString()
                                    if (url != null &&
                                        !request.isForMainFrame &&
                                        adBlockEnabledState.value &&
                                        AdBlocker.isBlockedHost(popupContext, url)
                                    ) {
                                        return AdBlocker.emptyResponse()
                                    }
                                    if (url != null) {
                                        if (request.method == "GET") {
                                            sessionHeaders.record(url, request.requestHeaders)
                                        }
                                        sniffer.onResourceLoaded(url)
                                        sniffer.offerNetwork(url)
                                        mediaProbe.onRequest(url)
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun onPageStarted(
                                    view: WebView?,
                                    url: String?,
                                    favicon: Bitmap?,
                                ) {
                                    super.onPageStarted(view, url, favicon)
                                    if (!supportsDocumentStart) {
                                        view?.evaluateJavascript(mediaJsHooksScript(), null)
                                    }
                                    // A popup whose main document is an ad is
                                    // closed instead of showing a blank sheet.
                                    if (url != null &&
                                        adBlockEnabledState.value &&
                                        AdBlocker.isBlockedHost(popupContext, url)
                                    ) {
                                        view?.stopLoading()
                                        popupState.close()
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    if (adBlockEnabledState.value) {
                                        view?.evaluateJavascript(
                                            AdBlocker.cosmeticScript(),
                                            null,
                                        )
                                    }
                                }
                            }

                            setDownloadListener { url, _, contentDisposition, mimeType, contentLength ->
                                val link = LinkSniffer.fromDownload(
                                    url,
                                    contentDisposition,
                                    mimeType,
                                    contentLength,
                                )
                                if (link != null) {
                                    if (onDownloadRequest != null) {
                                        onDownloadRequest(link)
                                    } else {
                                        sniffer.offer(link)
                                    }
                                }
                                // The popup only existed to reach the file;
                                // close it instead of leaving a blank sheet.
                                popupState.close()
                            }

                            setOnLongClickListener {
                                val result = hitTestResult ?: return@setOnLongClickListener false
                                if (result.type == WebView.HitTestResult.SRC_ANCHOR_TYPE) {
                                    val url = result.extra
                                    if (!url.isNullOrBlank()) {
                                        onLinkLongPress?.invoke(url)
                                        return@setOnLongClickListener true
                                    }
                                }
                                false
                            }
                        }

                        transport.webView = popup
                        resultMsg.sendToTarget()
                        // Show the real popup WebView, so document.write
                        // content (not just navigations) is visible.
                        popupState.show(popup)
                        return true
                    }

                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        controller.onProgress(newProgress)
                    }

                    override fun onShowFileChooser(
                        webView: WebView?,
                        filePathCallback: ValueCallback<Array<Uri>>?,
                        fileChooserParams: FileChooserParams?,
                    ): Boolean = fileChooser.open(
                        this@apply.context,
                        filePathCallback,
                        fileChooserParams,
                    )

                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        controller.onTitleChanged(title)
                    }

                    override fun onJsAlert(
                        view: WebView?,
                        url: String?,
                        message: String?,
                        result: JsResult?,
                    ): Boolean {
                        jsDialogs.show(
                            JsDialog(
                                type = JsDialogType.ALERT,
                                message = message.orEmpty(),
                                onConfirm = { result?.confirm() },
                                onCancel = { result?.confirm() },
                            ),
                        )
                        return true
                    }

                    override fun onJsConfirm(
                        view: WebView?,
                        url: String?,
                        message: String?,
                        result: JsResult?,
                    ): Boolean {
                        jsDialogs.show(
                            JsDialog(
                                type = JsDialogType.CONFIRM,
                                message = message.orEmpty(),
                                onConfirm = { result?.confirm() },
                                onCancel = { result?.cancel() },
                            ),
                        )
                        return true
                    }

                    override fun onJsPrompt(
                        view: WebView?,
                        url: String?,
                        message: String?,
                        defaultValue: String?,
                        result: JsPromptResult?,
                    ): Boolean {
                        jsDialogs.show(
                            JsDialog(
                                type = JsDialogType.PROMPT,
                                message = message.orEmpty(),
                                defaultValue = defaultValue.orEmpty(),
                                onConfirm = { value -> result?.confirm(value.orEmpty()) },
                                onCancel = { result?.cancel() },
                            ),
                        )
                        return true
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        sniffer.reset()
                        sessionHeaders.clear()
                        mediaProbe.onPageStarted()
                        if (!supportsDocumentStart) {
                            // Older WebViews: install the hooks at page start.
                            view?.evaluateJavascript(mediaJsHooksScript(), null)
                        }
                        controller.onStarted(url.orEmpty())
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        controller.onFinished(url.orEmpty())
                        if (adBlockEnabledState.value) {
                            view?.evaluateJavascript(AdBlocker.cosmeticScript(), null)
                        }
                        if (openBlankLinksInNewTab) {
                            view?.evaluateJavascript(newTabLinkScript(), null)
                        }
                        if (blobBridge != null) {
                            view?.evaluateJavascript(blobHookScript(), null)
                        }
                    }

                    override fun onPageCommitVisible(view: WebView?, url: String?) {
                        super.onPageCommitVisible(view, url)
                        // Inject as soon as the DOM exists to avoid an ad flash.
                        if (adBlockEnabledState.value) {
                            view?.evaluateJavascript(AdBlocker.cosmeticScript(), null)
                        }
                        if (openBlankLinksInNewTab) {
                            view?.evaluateJavascript(newTabLinkScript(), null)
                        }
                    }

                    override fun doUpdateVisitedHistory(
                        view: WebView?,
                        url: String?,
                        isReload: Boolean,
                    ) {
                        super.doUpdateVisitedHistory(view, url, isReload)
                        controller.syncHistory()
                    }

                    // Layer 2: inspect every outgoing request for downloadable
                    // media/archive extensions. Runs on a background thread.
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val url = request?.url?.toString()
                        // Drop ad/tracker subresources; the main document is
                        // always left alone so pages never go blank.
                        if (url != null && !request.isForMainFrame &&
                            adBlockEnabledState.value &&
                            AdBlocker.isBlockedHost(context, url)
                        ) {
                            return AdBlocker.emptyResponse()
                        }
                        val response = super.shouldInterceptRequest(view, request)
                        if (url != null) {
                            if (request.method == "GET") {
                                sessionHeaders.record(url, request.requestHeaders)
                            }
                            sniffer.onResourceLoaded(url)
                            sniffer.offerNetwork(url)
                            // Extension-less media is identified by probing
                            // the URL in the background.
                            mediaProbe.onRequest(url)
                            // Extension-less media (videoplayback, stream
                            // endpoints) is recognized by its MIME type.
                            response?.mimeType?.let { mime ->
                                sniffer.offer(LinkSniffer.sniffMime(url, mime))
                            }
                        }
                        return response
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val url = request?.url?.toString() ?: return false
                        if (adBlockEnabledState.value && AdBlocker.isBlockedHost(context, url)) {
                            return true
                        }
                        // Keep web + about pages inside the WebView, block
                        // intent://, market://, mailto: and friends.
                        return !(url.startsWith("http://") ||
                            url.startsWith("https://") ||
                            url.startsWith("about:"))
                    }
                }

                // Layer 1: direct downloads / attachments.
                setDownloadListener { url, _, contentDisposition, mimeType, contentLength ->
                    if (url.startsWith("blob:") && blobBridge != null) {
                        // Blob URLs only exist inside the page: ask the page
                        // to stream the content to the JS bridge.
                        evaluateJavascript(
                            blobFetchScript(
                                blobUrl = url,
                                suggestedName = DownloadFiles.parseContentDisposition(
                                    contentDisposition,
                                ),
                                mimeType = mimeType,
                            ),
                            null,
                        )
                    } else {
                        val link = LinkSniffer.fromDownload(
                            url,
                            contentDisposition,
                            mimeType,
                            contentLength,
                        )
                        // A clicked download link goes straight to the
                        // confirmation sheet instead of the sniffer pill.
                        if (link != null) {
                            if (onDownloadRequest != null) {
                                onDownloadRequest(link)
                            } else {
                                sniffer.offer(link)
                            }
                        }
                    }
                }

                // Long-press on a link opens the link actions sheet.
                setOnLongClickListener {
                    val result = hitTestResult ?: return@setOnLongClickListener false
                    if (result.type == WebView.HitTestResult.SRC_ANCHOR_TYPE) {
                        val url = result.extra
                        if (!url.isNullOrBlank()) {
                            onLinkLongPress?.invoke(url)
                            return@setOnLongClickListener true
                        }
                    }
                    false
                }

                // Restore a previous session (tab switch or rotation), or
                // reopen the tab URL after a process restart. A reused view
                // still has its page, so nothing to restore.
                if (reused == null) {
                    if (restoredState != null) {
                        restoreState(restoredState)
                    } else {
                        initialUrl?.let(::loadUrl)
                    }
                }

                controller.bind(this)
            }
        },
        onRelease = { view ->
            mediaProbe.shutdown()
            sessionHeaders.clear()
            fileChooser.cancel()
            permissionHost.cancel()
            jsDialogs.cancel()
            blobBridge?.discard()
            val bundle = Bundle()
            view.saveState(bundle)
            onSaveSessionState?.invoke(bundle)
            (view.parent as? ViewGroup)?.removeView(view)
            if (tabId >= 0) {
                // Keep the view for a later re-attach instead of destroying it.
                WebViewPool.put(tabId, view)
            } else {
                controller.unbind()
                view.stopLoading()
                view.loadUrl("about:blank")
                view.destroy()
            }
        },
    )
}
