package com.copyroute.app.browser

import android.net.Uri
import android.os.Message
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Optional callback hooks for JS dialogs surfaced by [CopyRouteWebChromeClient].
 */
interface BrowserDialogHandler {
    fun onJsAlert(url: String?, message: String?, result: JsResult): Boolean = false
    fun onJsConfirm(url: String?, message: String?, result: JsResult): Boolean = false
    fun onJsPrompt(url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean = false
}

/**
 * Hardened [WebChromeClient] that grants OS-level geolocation prompts only when real-location
 * passthrough is explicitly active (and unconditionally denies them in simulation mode),
 * forwards progress/title/file-chooser events, and opens `window.open` / `target="_blank"`
 * popups inside the same WebView so the anti-detection context stays intact.
 */
class CopyRouteWebChromeClient(
    private val onProgressChangedCallback: (Int) -> Unit = {},
    private val onTitleChangedCallback: (String) -> Unit = {},
    private val onShowFileChooserCallback: (ValueCallback<Array<Uri>>?, FileChooserParams?) -> Boolean = { _, _ -> false },
    private val dialogHandler: BrowserDialogHandler? = null,
    private val isUsingRealLocationProvider: () -> Boolean = { false }
) : WebChromeClient() {

    /**
     * Strict anti-leak guarantee: grant native WebView geolocation permission only while
     * real-location passthrough is active (`retain = false` so simulation mode stays denied).
     */
    override fun onGeolocationPermissionsShowPrompt(
        origin: String?,
        callback: GeolocationPermissions.Callback?
    ) {
        callback?.invoke(origin, isUsingRealLocationProvider(), false)
    }

    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        super.onProgressChanged(view, newProgress)
        onProgressChangedCallback(newProgress.coerceIn(0, 100))
    }

    override fun onReceivedTitle(view: WebView?, title: String?) {
        super.onReceivedTitle(view, title)
        if (!title.isNullOrBlank()) {
            onTitleChangedCallback(title)
        }
    }

    override fun onJsAlert(
        view: WebView?,
        url: String?,
        message: String?,
        result: JsResult?
    ): Boolean {
        if (result == null) return false
        if (dialogHandler?.onJsAlert(url, message, result) == true) {
            return true
        }
        result.confirm()
        return true
    }

    override fun onJsConfirm(
        view: WebView?,
        url: String?,
        message: String?,
        result: JsResult?
    ): Boolean {
        if (result == null) return false
        if (dialogHandler?.onJsConfirm(url, message, result) == true) {
            return true
        }
        result.cancel()
        return true
    }

    override fun onJsPrompt(
        view: WebView?,
        url: String?,
        message: String?,
        defaultValue: String?,
        result: JsPromptResult?
    ): Boolean {
        if (result == null) return false
        if (dialogHandler?.onJsPrompt(url, message, defaultValue, result) == true) {
            return true
        }
        result.cancel()
        return true
    }

    /**
     * Routes `window.open` and `target="_blank"` navigation into the main WebView cleanly.
     */
    override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?
    ): Boolean {
        if (view == null || resultMsg == null) return false

        val hitTest = view.hitTestResult
        val hitUrl = hitTest.extra
        if (!hitUrl.isNullOrBlank() &&
            (hitTest.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                hitTest.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)
        ) {
            view.loadUrl(hitUrl)
            return false
        }

        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
        val tempWebView = WebView(view.context).apply {
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    popupView: WebView,
                    request: WebResourceRequest
                ): Boolean {
                    val targetUrl = request.url?.toString()
                    if (!targetUrl.isNullOrBlank()) {
                        view.loadUrl(targetUrl)
                    }
                    popupView.destroy()
                    return true
                }

                override fun onPageStarted(
                    popupView: WebView?,
                    url: String?,
                    favicon: android.graphics.Bitmap?
                ) {
                    if (!url.isNullOrBlank() && url != "about:blank") {
                        view.loadUrl(url)
                    }
                    popupView?.stopLoading()
                    popupView?.destroy()
                }
            }
        }
        transport.webView = tempWebView
        resultMsg.sendToTarget()
        return true
    }

    override fun onShowFileChooser(
        webView: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: FileChooserParams?
    ): Boolean {
        val handled = onShowFileChooserCallback(filePathCallback, fileChooserParams)
        if (!handled) {
            filePathCallback?.onReceiveValue(null)
        }
        return handled
    }
}
