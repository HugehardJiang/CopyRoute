package com.copyroute.app.browser

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.util.Locale

/**
 * Pure-Kotlin User-Agent sanitizer that strips WebView fingerprint markers (`; wv`, `Version/x.x`),
 * applies desktop UA overrides, or returns a custom per-site UA.
 */
object UserAgentSanitizer {

    private val WV_TOKEN_REGEX = Regex(""";\s*wv\b""", RegexOption.IGNORE_CASE)
    private val VERSION_TOKEN_REGEX = Regex("""\s*Version/\d+(?:\.\d+)*\b""", RegexOption.IGNORE_CASE)
    private val CHROME_MAJOR_REGEX = Regex("""Chrome/(\d+)""")
    private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")

    fun sanitizeUserAgent(
        defaultUa: String,
        stripWebViewUa: Boolean,
        desktopMode: Boolean,
        customUa: String = ""
    ): String {
        val trimmedCustom = customUa.trim()
        if (trimmedCustom.isNotEmpty()) {
            return trimmedCustom
        }
        if (desktopMode) {
            val major = CHROME_MAJOR_REGEX.find(defaultUa)?.groupValues?.getOrNull(1) ?: "124"
            return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36"
        }
        if (!stripWebViewUa) {
            return defaultUa
        }
        return defaultUa
            .replace(WV_TOKEN_REGEX, "")
            .replace(VERSION_TOKEN_REGEX, "")
            .replace("(;", "(")
            .replace("; )", ")")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }
}

/**
 * Hardened [WebViewClient] with dual-insurance HarmonyOS 卓易通 compatibility:
 * 1. When [WebViewFeature.DOCUMENT_START_SCRIPT] is supported, registers native
 *    [WebViewCompat.addDocumentStartJavaScript].
 * 2. When unsupported (older HarmonyOS container WebViews), intercepts `GET` HTML document
 *    requests in [shouldInterceptRequest], preserves cookies/headers, injects `<script>...</script>`
 *    directly after `<head>` (or at document start), and executes an idempotent fallback in [onPageStarted].
 */
class CopyRouteWebViewClient(
    private val scriptProvider: () -> String,
    private val userAgentProvider: () -> String,
    private val diagnosticsHtmlProvider: () -> String,
    private val onPageStartCallback: (url: String) -> Unit = {},
    private val onPageFinishCallback: (url: String) -> Unit = {},
    private val onNavigationStateChanged: (canGoBack: Boolean, canGoForward: Boolean) -> Unit = { _, _ -> }
) : WebViewClient() {

    private var scriptHandler: ScriptHandler? = null
    private var lastRegisteredScript: String? = null

    val isDocumentStartScriptSupported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    fun syncDocumentStartScript(webView: WebView, forceRefresh: Boolean = false) {
        if (!isDocumentStartScriptSupported) return
        val script = scriptProvider()
        if (!forceRefresh && script == lastRegisteredScript && scriptHandler != null) {
            return
        }
        runCatching {
            scriptHandler?.remove()
            scriptHandler = WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
            lastRegisteredScript = script
        }
    }

    fun clearDocumentStartScript() {
        runCatching { scriptHandler?.remove() }
        scriptHandler = null
        lastRegisteredScript = null
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val uri = request.url ?: return false
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "data" || scheme == "blob") {
            return false
        }
        if (uri.toString().startsWith(BrowserController.DIAGNOSTICS_URL, ignoreCase = true)) {
            return false
        }
        // Block external native app schemes (e.g. amapuri://, baidumap://, intent://) to avoid tracking leaks
        return true
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url?.toString().orEmpty()
        if (url.startsWith(BrowserController.DIAGNOSTICS_URL, ignoreCase = true)) {
            val rawHtml = diagnosticsHtmlProvider()
            val finalHtml = injectScriptIntoHtml(rawHtml, scriptProvider())
            return WebResourceResponse(
                "text/html",
                "UTF-8",
                200,
                "OK",
                mapOf("Cache-Control" to "no-store"),
                ByteArrayInputStream(finalHtml.toByteArray(Charsets.UTF_8))
            )
        }

        // Native DOCUMENT_START_SCRIPT handles injection without intercepting network requests
        if (isDocumentStartScriptSupported) {
            return super.shouldInterceptRequest(view, request)
        }

        if (!request.method.equals("GET", ignoreCase = true)) {
            return super.shouldInterceptRequest(view, request)
        }
        if (!shouldInterceptForHtmlFallback(request)) {
            return super.shouldInterceptRequest(view, request)
        }

        return fetchAndInjectHtmlIfNeeded(request) ?: super.shouldInterceptRequest(view, request)
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        if (!url.isNullOrBlank()) {
            onPageStartCallback(url)
        }
        if (view != null) {
            syncDocumentStartScript(view, forceRefresh = false)
            view.evaluateJavascript(scriptProvider(), null)
            onNavigationStateChanged(view.canGoBack(), view.canGoForward())
        }
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        if (view != null) {
            // Re-run idempotent push so any late frames or dynamic content get current state
            view.evaluateJavascript(scriptProvider(), null)
            onNavigationStateChanged(view.canGoBack(), view.canGoForward())
        }
        if (!url.isNullOrBlank()) {
            onPageFinishCallback(url)
        }
    }

    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        if (view != null) {
            onNavigationStateChanged(view.canGoBack(), view.canGoForward())
        }
        if (!url.isNullOrBlank()) {
            onPageStartCallback(url)
        }
    }

    private fun shouldInterceptForHtmlFallback(request: WebResourceRequest): Boolean {
        val uri = request.url ?: return false
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme != "http" && scheme != "https") return false

        if (request.isForMainFrame) return true

        val accept = request.requestHeaders?.entries
            ?.firstOrNull { it.key.equals("Accept", ignoreCase = true) }
            ?.value
            ?.lowercase(Locale.US)
            .orEmpty()
        if (accept.contains("text/html") || accept.contains("application/xhtml+xml")) {
            return true
        }

        val path = uri.path?.lowercase(Locale.US).orEmpty()
        return path.endsWith(".html") || path.endsWith(".htm") || path.endsWith(".xhtml")
    }

    private fun fetchAndInjectHtmlIfNeeded(request: WebResourceRequest): WebResourceResponse? {
        val initialUrl = request.url?.toString() ?: return null
        val cookieManager = runCatching { CookieManager.getInstance() }.getOrNull()
        val ua = userAgentProvider()

        return runCatching {
            var currentUrl = initialUrl
            var connection: HttpURLConnection? = null
            var statusCode = 200
            var reasonPhrase = "OK"

            for (hop in 0..MAX_REDIRECTS) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    useCaches = true

                    request.requestHeaders?.forEach { (k, v) ->
                        if (!k.equals("Accept-Encoding", ignoreCase = true) &&
                            !k.equals("Cookie", ignoreCase = true) &&
                            !k.equals("User-Agent", ignoreCase = true)
                        ) {
                            setRequestProperty(k, v)
                        }
                    }
                    if (ua.isNotBlank()) {
                        setRequestProperty("User-Agent", ua)
                    }
                    val cookies = cookieManager?.getCookie(currentUrl)
                    if (!cookies.isNullOrBlank()) {
                        setRequestProperty("Cookie", cookies)
                    }
                }

                statusCode = conn.responseCode
                reasonPhrase = conn.responseMessage?.takeIf { it.isNotBlank() } ?: "OK"

                // Persist any Set-Cookie headers back into WebView CookieManager
                var hasSetCookie = false
                conn.headerFields?.forEach { (headerName, values) ->
                    if (headerName != null && headerName.equals("Set-Cookie", ignoreCase = true)) {
                        values?.forEach { cookieVal ->
                            cookieManager?.setCookie(currentUrl, cookieVal)
                            hasSetCookie = true
                        }
                    }
                }
                if (hasSetCookie) {
                    cookieManager?.flush()
                }

                if (statusCode in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) {
                        return null
                    }
                    currentUrl = URL(URL(currentUrl), location).toString()
                    continue
                }

                connection = conn
                break
            }

            val finalConn = connection ?: return null
            val contentTypeHeader = finalConn.contentType.orEmpty()
            val mimeType = contentTypeHeader.substringBefore(';').trim().lowercase(Locale.US)
                .ifEmpty { "application/octet-stream" }
            val charsetName = extractCharset(contentTypeHeader) ?: "UTF-8"

            val headersOut = linkedMapOf<String, String>()
            finalConn.headerFields?.forEach { (key, values) ->
                if (!key.isNullOrBlank() &&
                    !key.equals("Content-Length", ignoreCase = true) &&
                    !key.equals("Content-Encoding", ignoreCase = true) &&
                    !key.equals("Transfer-Encoding", ignoreCase = true) &&
                    !values.isNullOrEmpty()
                ) {
                    headersOut[key] = values.joinToString(", ")
                }
            }

            val stream: InputStream = if (statusCode >= 400) {
                finalConn.errorStream ?: finalConn.inputStream
            } else {
                finalConn.inputStream
            } ?: ByteArrayInputStream(ByteArray(0))

            if (mimeType == "text/html" || mimeType == "application/xhtml+xml") {
                val rawBytes = readAllBytes(stream)
                finalConn.disconnect()
                val charset = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
                val html = String(rawBytes, charset)
                val injected = injectScriptIntoHtml(html, scriptProvider())
                val sanitizedHeaders = headersOut.filterKeys { key ->
                    !key.equals("Content-Security-Policy", ignoreCase = true) &&
                        !key.equals("Content-Security-Policy-Report-Only", ignoreCase = true)
                }
                WebResourceResponse(
                    mimeType,
                    charset.name(),
                    statusCode,
                    reasonPhrase,
                    sanitizedHeaders,
                    ByteArrayInputStream(injected.toByteArray(charset))
                )
            } else {
                // Non-HTML document or asset: stream directly without modifying bytes
                WebResourceResponse(
                    mimeType,
                    charsetName,
                    statusCode,
                    reasonPhrase,
                    headersOut,
                    stream
                )
            }
        }.getOrNull()
    }

    private fun extractCharset(contentType: String): String? {
        val parts = contentType.split(';')
        for (part in parts) {
            val trimmed = part.trim()
            if (trimmed.startsWith("charset=", ignoreCase = true)) {
                return trimmed.substringAfter('=').trim().trim('"', '\'')
            }
        }
        return null
    }

    private fun readAllBytes(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        private const val MAX_REDIRECTS = 5
        private val HEAD_OPEN_REGEX = Regex("""<head(\s[^>]*)?>""", RegexOption.IGNORE_CASE)
        private val HTML_OPEN_REGEX = Regex("""<html(\s[^>]*)?>""", RegexOption.IGNORE_CASE)
        private val DOCTYPE_REGEX = Regex("""<!doctype\s+[^>]*>""", RegexOption.IGNORE_CASE)

        /**
         * Injects `<script>...</script>` right after `<head>` (or at document start if absent).
         */
        fun injectScriptIntoHtml(html: String, script: String): String {
            val scriptTag = "<script>$script</script>"
            val headMatch = HEAD_OPEN_REGEX.find(html)
            if (headMatch != null) {
                val insertAt = headMatch.range.last + 1
                return buildString(html.length + scriptTag.length) {
                    append(html, 0, insertAt)
                    append(scriptTag)
                    append(html, insertAt, html.length)
                }
            }
            val htmlMatch = HTML_OPEN_REGEX.find(html)
            if (htmlMatch != null) {
                val insertAt = htmlMatch.range.last + 1
                return buildString(html.length + scriptTag.length + 13) {
                    append(html, 0, insertAt)
                    append("<head>")
                    append(scriptTag)
                    append("</head>")
                    append(html, insertAt, html.length)
                }
            }
            val doctypeMatch = DOCTYPE_REGEX.find(html)
            if (doctypeMatch != null) {
                val insertAt = doctypeMatch.range.last + 1
                return buildString(html.length + scriptTag.length) {
                    append(html, 0, insertAt)
                    append(scriptTag)
                    append(html, insertAt, html.length)
                }
            }
            return scriptTag + html
        }
    }
}
