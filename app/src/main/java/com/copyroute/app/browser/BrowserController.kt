package com.copyroute.app.browser

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.copyroute.app.data.AppPreferences
import com.copyroute.app.data.RouteRepository
import com.copyroute.app.engine.PassthroughPhase
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.NeuRunFilterCatalog
import com.copyroute.app.model.RunFilterConfig
import com.copyroute.app.model.RunFilterTelemetry
import com.copyroute.app.model.SiteConfig
import com.copyroute.app.model.VirtualLocationState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.util.Locale

data class WebViewCapabilityReport(
    val packageName: String,
    val versionName: String,
    val documentStartScriptSupported: Boolean,
    val injectionModeLabel: String,
    val isLikelyHarmonyContainer: Boolean
)

/**
 * Coordinates the built-in anti-detection [WebView] with live [VirtualLocationState] ticks,
 * per-host [SiteConfig] overrides, coordinate transformations, and UI state flows.
 */
class BrowserController(
    private val context: Context,
    private val virtualLocationFlow: StateFlow<VirtualLocationState?>,
    private val preferences: AppPreferences,
    private val repository: RouteRepository,
    parentScope: CoroutineScope? = null,
    private val realLocationFlow: StateFlow<VirtualLocationState?> = MutableStateFlow(null),
    private val isUsingRealLocationFlow: StateFlow<Boolean> = MutableStateFlow(false),
    private val isRealTransitioningFlow: StateFlow<Boolean> = MutableStateFlow(false),
    private val passthroughPhaseFlow: StateFlow<PassthroughPhase> = MutableStateFlow(PassthroughPhase.INACTIVE)
) {
    private val ownsScope = parentScope == null
    private val scope: CoroutineScope =
        parentScope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _currentUrl = MutableStateFlow(preferences.lastBrowserUrl.value)
    val currentUrl: StateFlow<String> = _currentUrl.asStateFlow()

    private val _pageTitle = MutableStateFlow("")
    val pageTitle: StateFlow<String> = _pageTitle.asStateFlow()

    private val _progress = MutableStateFlow(0)
    val progress: StateFlow<Int> = _progress.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _canGoBack = MutableStateFlow(false)
    val canGoBack: StateFlow<Boolean> = _canGoBack.asStateFlow()

    private val _canGoForward = MutableStateFlow(false)
    val canGoForward: StateFlow<Boolean> = _canGoForward.asStateFlow()

    private val _activeSiteConfig = MutableStateFlow(
        RouteRepository.defaultSiteConfigFor(extractHost(_currentUrl.value))
    )
    val activeSiteConfig: StateFlow<SiteConfig> = _activeSiteConfig.asStateFlow()

    private val _antiDetectOptions = MutableStateFlow(BrowserAntiDetectOptions())
    val antiDetectOptions: StateFlow<BrowserAntiDetectOptions> = _antiDetectOptions.asStateFlow()

    private val _capabilities = MutableStateFlow(detectWebViewCapabilities(context))
    val capabilities: StateFlow<WebViewCapabilityReport> = _capabilities.asStateFlow()

    private val _runFilterTelemetry = MutableStateFlow(
        RunFilterTelemetry(enabled = preferences.runFilterConfig.value.enabled)
    )
    val runFilterTelemetry: StateFlow<RunFilterTelemetry> = _runFilterTelemetry.asStateFlow()

    var onShowFileChooser: ((ValueCallback<Array<Uri>>?, WebChromeClient.FileChooserParams?) -> Boolean)? = null
    var dialogHandler: BrowserDialogHandler? = null

    private var webView: WebView? = null
    private var webViewClient: CopyRouteWebViewClient? = null
    private var defaultCoordSystem: CoordinateSystem = CoordinateSystem.WGS84
    private var defaultUserAgent: String = ""
    private var globalCustomUserAgent: String = ""
    private var locationObserverJob: Job? = null
    private var hostObserverJob: Job? = null
    private var runFilterObserverJob: Job? = null
    private var lastScriptSyncAtMs: Long = 0L

    init {
        refreshSiteConfigForUrl(_currentUrl.value)
        startObservingLocation()
        startObservingRunFilterConfig()
    }

    fun detectWebViewCapabilities(): WebViewCapabilityReport {
        val report = detectWebViewCapabilities(context)
        _capabilities.value = report
        return report
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun attachWebView(target: WebView) {
        if (webView === target) return
        detachWebView()

        webView = target
        defaultUserAgent = runCatching {
            WebSettings.getDefaultUserAgent(target.context)
        }.getOrElse { target.settings.userAgentString.orEmpty() }

        configureWebSettings(target)

        val client = CopyRouteWebViewClient(
            scriptProvider = { buildCurrentInjectionScript() },
            userAgentProvider = { resolveEffectiveUserAgent() },
            diagnosticsHtmlProvider = {
                BrowserTestPage.buildHtml(
                    coordSystem = _activeSiteConfig.value.outputCoordSystem
                )
            },
            onPageStartCallback = { url ->
                _isLoading.value = true
                handleUrlChanged(url)
            },
            onPageFinishCallback = { url ->
                _isLoading.value = false
                _progress.value = 100
                handleUrlChanged(url)
                refreshRunFilterTelemetry()
            },
            onNavigationStateChanged = { back, forward ->
                _canGoBack.value = back
                _canGoForward.value = forward
            }
        )
        webViewClient = client

        target.webViewClient = client
        target.webChromeClient = CopyRouteWebChromeClient(
            onProgressChangedCallback = { prog ->
                _progress.value = prog
                _isLoading.value = prog in 1..99
            },
            onTitleChangedCallback = { title ->
                _pageTitle.value = title
            },
            onShowFileChooserCallback = { cb, params ->
                onShowFileChooser?.invoke(cb, params) ?: false
            },
            dialogHandler = dialogHandler,
            isUsingRealLocationProvider = { isNativeRealPassthroughActive() }
        )

        client.syncDocumentStartScript(target, forceRefresh = true)
        applyUserAgentToWebView(target)
        _canGoBack.value = target.canGoBack()
        _canGoForward.value = target.canGoForward()

        val initialUrl = _currentUrl.value.ifBlank { AppPreferences.DEFAULT_BROWSER_URL }
        val existingUrl = target.url
        if (existingUrl.isNullOrBlank()) {
            loadUrl(initialUrl)
        } else {
            _currentUrl.value = existingUrl
            target.title?.let { _pageTitle.value = it }
            _canGoBack.value = target.canGoBack()
            _canGoForward.value = target.canGoForward()
            _isLoading.value = target.progress in 1..99
            _progress.value = target.progress
            refreshSiteConfigForUrl(existingUrl)
            pushLocationUpdateToWebView()
            refreshRunFilterTelemetry()
        }
    }

    fun detachWebView() {
        webViewClient?.clearDocumentStartScript()
        webViewClient = null
        webView = null
    }

    fun loadUrl(rawInput: String) {
        val targetUrl = normalizeNavigationInput(rawInput)
        _currentUrl.value = targetUrl
        if (!targetUrl.startsWith(DIAGNOSTICS_URL, ignoreCase = true)) {
            preferences.setLastBrowserUrl(targetUrl)
        }
        refreshSiteConfigForUrl(targetUrl)

        val wv = webView ?: return
        webViewClient?.syncDocumentStartScript(wv, forceRefresh = true)
        applyUserAgentToWebView(wv)
        wv.loadUrl(targetUrl)
    }

    fun loadDiagnosticsPage() {
        loadUrl(DIAGNOSTICS_URL)
    }

    fun goBack() {
        val wv = webView ?: return
        if (wv.canGoBack()) {
            wv.goBack()
        }
        _canGoBack.value = wv.canGoBack()
        _canGoForward.value = wv.canGoForward()
    }

    fun goForward() {
        val wv = webView ?: return
        if (wv.canGoForward()) {
            wv.goForward()
        }
        _canGoBack.value = wv.canGoBack()
        _canGoForward.value = wv.canGoForward()
    }

    fun reload() {
        val wv = webView ?: return
        webViewClient?.syncDocumentStartScript(wv, forceRefresh = true)
        applyUserAgentToWebView(wv)
        wv.reload()
    }

    fun stopLoading() {
        webView?.stopLoading()
        _isLoading.value = false
    }

    fun applySiteConfig(config: SiteConfig) {
        val cleanHost = RouteRepository.normalizeHost(config.host).ifEmpty {
            extractHost(_currentUrl.value)
        }
        val normalized = config.copy(host = cleanHost)
        _activeSiteConfig.value = normalized
        syncOptionsFromSiteConfig(normalized)

        scope.launch {
            if (cleanHost.isNotEmpty()) {
                repository.saveSiteConfig(normalized)
            }
        }

        webView?.let { wv ->
            applyUserAgentToWebView(wv)
            webViewClient?.syncDocumentStartScript(wv, forceRefresh = true)
            pushLocationUpdateToWebView()
        }
    }

    fun setDefaultCoordSystem(system: CoordinateSystem) {
        defaultCoordSystem = system
        _antiDetectOptions.value = _antiDetectOptions.value.copy(targetCoordSystem = system)
        refreshSiteConfigForUrl(_currentUrl.value)
    }

    fun toggleCoordinateSystem(system: CoordinateSystem) {
        val current = _activeSiteConfig.value
        if (current.outputCoordSystem == system) return
        applySiteConfig(current.copy(outputCoordSystem = system))
    }

    fun updateAntiDetectOptions(transform: (BrowserAntiDetectOptions) -> BrowserAntiDetectOptions) {
        val updated = transform(_antiDetectOptions.value)
        defaultCoordSystem = updated.targetCoordSystem
        globalCustomUserAgent = updated.customUserAgent
        _antiDetectOptions.value = updated
        webView?.let { wv ->
            applyUserAgentToWebView(wv)
            webViewClient?.syncDocumentStartScript(wv, forceRefresh = true)
            pushLocationUpdateToWebView()
        }
    }

    fun clearBrowserData() {
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            webView?.clearCache(true)
            webView?.clearHistory()
        }
    }

    fun destroy() {
        locationObserverJob?.cancel()
        hostObserverJob?.cancel()
        runFilterObserverJob?.cancel()
        detachWebView()
        if (ownsScope) {
            scope.cancel()
        }
    }

    fun refreshRunFilterTelemetry() {
        val enabled = preferences.runFilterConfig.value.enabled
        val wv = webView
        val url = _currentUrl.value
        if (wv == null || !NeuRunFilterCatalog.isNeuRunUrl(url)) {
            _runFilterTelemetry.value = RunFilterTelemetry(
                activeOnPage = false,
                enabled = enabled
            )
            return
        }
        wv.evaluateJavascript(AntiDetectJsGenerator.RUN_FILTER_DUMP_JS) { raw ->
            val decoded = decodeRunFilterTelemetry(raw)
            val currentEnabled = preferences.runFilterConfig.value.enabled
            _runFilterTelemetry.value = if (decoded != null) {
                decoded.copy(enabled = currentEnabled)
            } else {
                _runFilterTelemetry.value.copy(
                    activeOnPage = true,
                    enabled = currentEnabled
                )
            }
        }
    }

    private fun startObservingRunFilterConfig() {
        runFilterObserverJob?.cancel()
        runFilterObserverJob = scope.launch {
            var previous: RunFilterConfig? = null
            preferences.runFilterConfig.collectLatest { cfg ->
                if (previous == null) {
                    previous = cfg
                    _runFilterTelemetry.value = _runFilterTelemetry.value.copy(enabled = cfg.enabled)
                    return@collectLatest
                }
                if (previous == cfg) return@collectLatest
                previous = cfg

                val wv = webView
                if (wv != null) {
                    wv.evaluateJavascript(AntiDetectJsGenerator.buildRunFilterUpdateCall(cfg), null)
                    webViewClient?.syncDocumentStartScript(wv, forceRefresh = true)
                    delay(250L)
                    refreshRunFilterTelemetry()
                } else {
                    _runFilterTelemetry.value = RunFilterTelemetry(
                        activeOnPage = false,
                        enabled = cfg.enabled
                    )
                }
            }
        }
    }

    private fun isPassthroughControllingLocation(): Boolean =
        passthroughPhaseFlow.value != PassthroughPhase.INACTIVE || isUsingRealLocationFlow.value

    private fun isNativeRealPassthroughActive(): Boolean =
        if (passthroughPhaseFlow.value != PassthroughPhase.INACTIVE) {
            passthroughPhaseFlow.value == PassthroughPhase.REAL_LIVE
        } else {
            isUsingRealLocationFlow.value && !isRealTransitioningFlow.value
        }

    private fun effectiveLocation(): VirtualLocationState? =
        if (isPassthroughControllingLocation()) realLocationFlow.value else virtualLocationFlow.value

    private fun startObservingLocation() {
        locationObserverJob?.cancel()
        locationObserverJob = scope.launch {
            var previousNativeReal = isNativeRealPassthroughActive()
            combine(
                virtualLocationFlow,
                realLocationFlow,
                isUsingRealLocationFlow,
                isRealTransitioningFlow,
                passthroughPhaseFlow
            ) { virtual, real, useReal, transitioning, phase ->
                val controlling = phase != PassthroughPhase.INACTIVE || useReal
                val nativeReal = if (phase != PassthroughPhase.INACTIVE) {
                    phase == PassthroughPhase.REAL_LIVE
                } else {
                    useReal && !transitioning
                }
                Pair(if (controlling) real else virtual, nativeReal)
            }.collectLatest { (_, nativeReal) ->
                val modeChanged = nativeReal != previousNativeReal
                if (modeChanged) {
                    previousNativeReal = nativeReal
                    if (!nativeReal) {
                        runCatching { GeolocationPermissions.getInstance().clearAll() }
                    }
                }
                pushLocationUpdateToWebView(forceScriptSync = modeChanged)
            }
        }
    }

    private fun handleUrlChanged(url: String) {
        val prevHost = extractHost(_currentUrl.value)
        _currentUrl.value = url
        if (!url.startsWith(DIAGNOSTICS_URL, ignoreCase = true) &&
            (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))
        ) {
            preferences.setLastBrowserUrl(url)
        }
        val nextHost = extractHost(url)
        if (nextHost != prevHost) {
            refreshSiteConfigForUrl(url)
        }
        refreshRunFilterTelemetry()
    }

    private fun refreshSiteConfigForUrl(url: String) {
        val host = extractHost(url)
        hostObserverJob?.cancel()
        if (host.isEmpty()) {
            val fallback = RouteRepository.defaultSiteConfigFor(DIAGNOSTICS_HOST, defaultCoordSystem)
            _activeSiteConfig.value = fallback
            syncOptionsFromSiteConfig(fallback)
            webView?.let { wv ->
                applyUserAgentToWebView(wv)
                webViewClient?.syncDocumentStartScript(wv, forceRefresh = true)
                pushLocationUpdateToWebView()
            }
            return
        }
        hostObserverJob = scope.launch {
            val effective = repository.getEffectiveSiteConfig(host, defaultCoordSystem)
            _activeSiteConfig.value = effective
            syncOptionsFromSiteConfig(effective)
            webView?.let { wv ->
                applyUserAgentToWebView(wv)
                webViewClient?.syncDocumentStartScript(wv, forceRefresh = true)
                pushLocationUpdateToWebView()
            }
        }
    }

    private fun syncOptionsFromSiteConfig(config: SiteConfig) {
        val prev = _antiDetectOptions.value
        _antiDetectOptions.value = prev.copy(
            spoofEnabled = config.spoofEnabled,
            targetCoordSystem = config.outputCoordSystem,
            injectSensorMock = config.injectSensorMock,
            customUserAgent = if (config.injectUaOverride && config.customUserAgent.isNotBlank()) {
                config.customUserAgent
            } else {
                globalCustomUserAgent
            }
        )
    }

    private fun currentEffectiveOptions(): BrowserAntiDetectOptions {
        val cfg = _activeSiteConfig.value
        val globalSensor = preferences.playbackConfig.value.antiDetect.sensorSimulationEnabled
        val nativeReal = isNativeRealPassthroughActive()
        return _antiDetectOptions.value.copy(
            spoofEnabled = cfg.spoofEnabled,
            useRealLocation = nativeReal,
            targetCoordSystem = cfg.outputCoordSystem,
            injectSensorMock = !nativeReal && cfg.injectSensorMock && globalSensor,
            customUserAgent = if (cfg.injectUaOverride && cfg.customUserAgent.isNotBlank()) {
                cfg.customUserAgent
            } else {
                globalCustomUserAgent
            },
            runFilter = preferences.runFilterConfig.value
        )
    }

    private fun buildCurrentInjectionScript(): String {
        val profile = preferences.playbackConfig.value.antiDetect
        val loc = effectiveLocation()
        return AntiDetectJsGenerator.buildInjectionScript(
            initialLocation = loc,
            profile = profile,
            options = currentEffectiveOptions()
        )
    }

    private fun pushLocationUpdateToWebView(forceScriptSync: Boolean = false) {
        val wv = webView ?: return
        val profile = preferences.playbackConfig.value.antiDetect
        val loc = effectiveLocation()
        val options = currentEffectiveOptions()

        val updateJs = AntiDetectJsGenerator.buildUpdateCall(
            location = loc,
            profile = profile,
            options = options
        )
        wv.evaluateJavascript(updateJs, null)

        val now = System.currentTimeMillis()
        if (forceScriptSync || now - lastScriptSyncAtMs >= DOCUMENT_SCRIPT_REFRESH_INTERVAL_MS) {
            lastScriptSyncAtMs = now
            webViewClient?.syncDocumentStartScript(wv, forceRefresh = true)
        }
    }

    private fun resolveEffectiveUserAgent(): String {
        val opts = currentEffectiveOptions()
        return UserAgentSanitizer.sanitizeUserAgent(
            defaultUa = defaultUserAgent,
            stripWebViewUa = opts.stripWebViewUa,
            desktopMode = opts.desktopMode,
            customUa = opts.customUserAgent
        )
    }

    private fun applyUserAgentToWebView(wv: WebView) {
        val effectiveUa = resolveEffectiveUserAgent()
        if (effectiveUa.isNotBlank() && wv.settings.userAgentString != effectiveUa) {
            wv.settings.userAgentString = effectiveUa
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    private fun configureWebSettings(wv: WebView) {
        val settings = wv.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        // Enable WebView geolocation engine so real-location passthrough can delegate natively when toggled on;
        // simulation mode still denies permission prompts in CopyRouteWebChromeClient and shims navigator.geolocation.
        settings.setGeolocationEnabled(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        }
        settings.allowFileAccess = false
        settings.allowContentAccess = true
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.mediaPlaybackRequiresUserGesture = false

        runCatching {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        }
    }

    companion object {
        const val DIAGNOSTICS_URL = "copyroute://diagnostics"
        private const val DIAGNOSTICS_HOST = "copyroute.diagnostics"
        private const val DOCUMENT_SCRIPT_REFRESH_INTERVAL_MS = 2_000L

        private val telemetryJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        internal fun decodeRunFilterTelemetry(raw: String?): RunFilterTelemetry? {
            if (raw.isNullOrBlank() || raw == "null") return null
            return runCatching {
                val jsonText = if (raw.startsWith("\"")) {
                    telemetryJson.decodeFromString<String>(raw)
                } else {
                    raw
                }
                if (jsonText.isBlank() || jsonText == "null") {
                    null
                } else {
                    telemetryJson.decodeFromString<RunFilterTelemetry>(jsonText)
                }
            }.getOrNull()
        }

        fun detectWebViewCapabilities(context: Context): WebViewCapabilityReport {
            val pkg = runCatching { WebViewCompat.getCurrentWebViewPackage(context) }.getOrNull()
            val pkgName = pkg?.packageName ?: "unknown"
            val versionName = pkg?.versionName ?: "unknown"
            val docStartSupported = runCatching {
                WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
            }.getOrDefault(false)

            val manufacturer = Build.MANUFACTURER.orEmpty().lowercase(Locale.US)
            val brand = Build.BRAND.orEmpty().lowercase(Locale.US)
            val isHarmonyContainer = manufacturer.contains("huawei") ||
                brand.contains("huawei") ||
                pkgName.contains("huawei", ignoreCase = true) ||
                pkgName.contains("arkweb", ignoreCase = true)

            val modeLabel = if (docStartSupported) {
                "DOCUMENT_START_SCRIPT (Native)"
            } else {
                "HTML Interception + onPageStarted (Fallback)"
            }

            return WebViewCapabilityReport(
                packageName = pkgName,
                versionName = versionName,
                documentStartScriptSupported = docStartSupported,
                injectionModeLabel = modeLabel,
                isLikelyHarmonyContainer = isHarmonyContainer
            )
        }

        fun extractHost(url: String): String {
            val trimmed = url.trim()
            if (trimmed.isEmpty() || trimmed.startsWith(DIAGNOSTICS_URL, ignoreCase = true)) {
                return ""
            }
            return runCatching {
                val uri = Uri.parse(if ("://" in trimmed) trimmed else "https://$trimmed")
                RouteRepository.normalizeHost(uri.host.orEmpty())
            }.getOrDefault("")
        }

        fun normalizeNavigationInput(rawInput: String): String {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return AppPreferences.DEFAULT_BROWSER_URL
            if (trimmed.equals(DIAGNOSTICS_URL, ignoreCase = true) ||
                trimmed.startsWith("$DIAGNOSTICS_URL/", ignoreCase = true)
            ) {
                return DIAGNOSTICS_URL
            }
            if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("about:", ignoreCase = true)
            ) {
                return trimmed
            }
            val looksLikeHost = !trimmed.contains(' ') &&
                (trimmed.contains('.') || trimmed.startsWith("localhost", ignoreCase = true))
            if (looksLikeHost) {
                return "https://$trimmed"
            }
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            return "https://cn.bing.com/search?q=$encoded"
        }
    }
}
