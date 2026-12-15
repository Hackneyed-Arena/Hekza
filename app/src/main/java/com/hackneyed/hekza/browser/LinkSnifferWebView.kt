package com.hackneyed.hekza.browser

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Message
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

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
 */
@Stable
class FileChooserHost {
    private var pending: ValueCallback<Array<Uri>>? = null
    internal var launch: ((Intent) -> Unit)? = null

    internal fun open(
        callback: ValueCallback<Array<Uri>>?,
        params: WebChromeClient.FileChooserParams?,
    ): Boolean {
        // Only one file chooser may be outstanding at a time.
        pending?.onReceiveValue(null)
        pending = callback

        val intent = params?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }

        val launch = launch
        if (launch == null) {
            pending = null
            callback?.onReceiveValue(null)
            return false
        }
        return try {
            launch(intent)
            true
        } catch (_: ActivityNotFoundException) {
            pending = null
            callback?.onReceiveValue(null)
            false
        }
    }

    fun onResult(resultCode: Int, data: Intent?) {
        val callback = pending ?: return
        pending = null
        callback.onReceiveValue(
            WebChromeClient.FileChooserParams.parseResult(resultCode, data),
        )
    }

    fun cancel() {
        pending?.onReceiveValue(null)
        pending = null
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
    restoredState: Bundle? = null,
    initialUrl: String? = null,
    onSaveSessionState: ((Bundle) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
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
                    setSupportMultipleWindows(true)
                    javaScriptCanOpenWindowsAutomatically = true
                    @Suppress("DEPRECATION")
                    setGeolocationEnabled(true)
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
                        var handled = false

                        fun handOff(url: String?, popup: WebView) {
                            if (handled || url.isNullOrBlank() || url == "about:blank") return
                            handled = true
                            controller.load(url)
                            popup.post { popup.destroy() }
                        }

                        val popup = WebView(popupContext).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    v: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    handOff(request?.url?.toString(), v ?: this@apply)
                                    return true
                                }

                                override fun onPageStarted(
                                    v: WebView?,
                                    url: String?,
                                    favicon: Bitmap?,
                                ) {
                                    super.onPageStarted(v, url, favicon)
                                    if (v != null) handOff(url, v)
                                }
                            }
                        }

                        transport.webView = popup
                        resultMsg.sendToTarget()
                        return true
                    }

                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        controller.onProgress(newProgress)
                    }

                    override fun onShowFileChooser(
                        webView: WebView?,
                        filePathCallback: ValueCallback<Array<Uri>>?,
                        fileChooserParams: FileChooserParams?,
                    ): Boolean = fileChooser.open(filePathCallback, fileChooserParams)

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
                        controller.onStarted(url.orEmpty())
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        controller.onFinished(url.orEmpty())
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
                        request?.url?.toString()?.let(sniffer::offerNetwork)
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val url = request?.url?.toString() ?: return false
                        // Keep web + about pages inside the WebView, block
                        // intent://, market://, mailto: and friends.
                        return !(url.startsWith("http://") ||
                            url.startsWith("https://") ||
                            url.startsWith("about:"))
                    }
                }

                // Layer 1: direct downloads / attachments.
                setDownloadListener { url, _, contentDisposition, mimeType, contentLength ->
                    sniffer.offerDownload(url, contentDisposition, mimeType, contentLength)
                }

                // Restore a previous session (tab switch or rotation), or
                // reopen the tab URL after a process restart.
                if (restoredState != null) {
                    restoreState(restoredState)
                } else {
                    initialUrl?.let(::loadUrl)
                }

                controller.bind(this)
            }
        },
        onRelease = { view ->
            fileChooser.cancel()
            permissionHost.cancel()
            jsDialogs.cancel()
            val bundle = Bundle()
            view.saveState(bundle)
            onSaveSessionState?.invoke(bundle)
            controller.unbind()
            view.stopLoading()
            view.loadUrl("about:blank")
            view.destroy()
        },
    )
}
