package com.copyroute.app.ui

import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.copyroute.app.CopyRouteApp
import com.copyroute.app.ui.components.BuugooBottomBar
import com.copyroute.app.ui.components.BuugooNavTab
import com.copyroute.app.ui.theme.BuugooColors
import kotlinx.coroutines.launch

private object AppTabs {
    const val MAP_RECORD = "map_record"
    const val ROUTES = "routes"
    const val BROWSER = "browser"
    const val SETTINGS = "settings"
}

private fun tabIndex(route: String?): Int = when (route) {
    AppTabs.MAP_RECORD -> 0
    AppTabs.ROUTES -> 1
    AppTabs.BROWSER -> 2
    AppTabs.SETTINGS -> 3
    else -> 0
}

@Composable
fun CopyRouteAppUi(
    hasLocationPermission: Boolean,
    hasFineLocation: Boolean,
    hasNotificationPermission: Boolean,
    onRequestRuntimePermissions: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as CopyRouteApp
    val factory = remember(app) { CopyRouteViewModelFactory(app) }

    val mapRecordVm: MapRecordViewModel = viewModel(factory = factory)
    val routesVm: RoutesViewModel = viewModel(factory = factory)
    val playbackVm: PlaybackViewModel = viewModel(factory = factory)
    val browserVm: BrowserViewModel = viewModel(factory = factory)
    val settingsVm: SettingsViewModel = viewModel(factory = factory)

    // Activity-scoped persistent WebView kept alive across bottom-tab switches
    val persistentWebView = remember(context) {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
    }
    DisposableEffect(app.browserController, persistentWebView) {
        onDispose {
            app.browserController.detachWebView()
            persistentWebView.destroy()
        }
    }

    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 4 })

    val tabs = remember {
        listOf(
            BuugooNavTab(
                route = AppTabs.MAP_RECORD,
                label = "地图录制",
                icon = Icons.Outlined.Explore,
                selectedIcon = Icons.Rounded.Explore
            ),
            BuugooNavTab(
                route = AppTabs.ROUTES,
                label = "路线库",
                icon = Icons.Outlined.Route,
                selectedIcon = Icons.Rounded.Route
            ),
            BuugooNavTab(
                route = AppTabs.BROWSER,
                label = "浏览器",
                icon = Icons.Outlined.Language,
                selectedIcon = Icons.Rounded.Language
            ),
            BuugooNavTab(
                route = AppTabs.SETTINGS,
                label = "设置",
                icon = Icons.Outlined.Tune,
                selectedIcon = Icons.Rounded.Tune
            )
        )
    }

    val navigateToPage: (Int) -> Unit = remember(pagerState, scope) {
        { targetIndex ->
            if (targetIndex != pagerState.targetPage) {
                scope.launch {
                    pagerState.animateScrollToPage(
                        page = targetIndex,
                        animationSpec = tween(durationMillis = 200, easing = LinearEasing)
                    )
                }
            }
        }
    }

    Scaffold(
        containerColor = BuugooColors.Canvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            BuugooBottomBar(
                tabs = tabs,
                currentRoute = tabs[pagerState.targetPage].route,
                onSelect = { tab -> navigateToPage(tabIndex(tab.route)) }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
                .consumeWindowInsets(innerPadding)
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = false,
                beyondViewportPageCount = 3,
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
            ) { page ->
                when (page) {
                    0 -> MapRecordTab(
                        mapRecordVm = mapRecordVm,
                        playbackVm = playbackVm,
                        hasLocationPermission = hasLocationPermission,
                        onRequestRuntimePermissions = onRequestRuntimePermissions,
                        isTabVisible = (pagerState.currentPage == 0)
                    )

                    1 -> RoutesTab(
                        routesVm = routesVm,
                        playbackVm = playbackVm,
                        browserVm = browserVm,
                        settingsVm = settingsVm,
                        onOpenBrowserTab = { navigateToPage(2) },
                        onOpenMapRecordTab = { navigateToPage(0) }
                    )

                    2 -> BrowserTab(
                        persistentWebView = persistentWebView,
                        browserVm = browserVm,
                        routesVm = routesVm,
                        playbackVm = playbackVm,
                        onRequestRuntimePermissions = onRequestRuntimePermissions,
                        isTabVisible = (pagerState.currentPage == 2)
                    )

                    else -> SettingsTab(
                        playbackVm = playbackVm,
                        settingsVm = settingsVm,
                        hasLocationPermission = hasLocationPermission,
                        hasFineLocation = hasFineLocation,
                        hasNotificationPermission = hasNotificationPermission,
                        onRequestRuntimePermissions = onRequestRuntimePermissions
                    )
                }
            }
        }
    }
}

@Composable
private fun MapRecordTab(
    mapRecordVm: MapRecordViewModel,
    playbackVm: PlaybackViewModel,
    hasLocationPermission: Boolean,
    onRequestRuntimePermissions: () -> Unit,
    isTabVisible: Boolean
) {
    val recordingState by mapRecordVm.recordingState.collectAsStateWithLifecycle()
    val virtualLocation by playbackVm.virtualLocation.collectAsStateWithLifecycle()
    val playbackSnapshot by playbackVm.snapshot.collectAsStateWithLifecycle()
    val activeRouteDetail by mapRecordVm.activeRouteDetail.collectAsStateWithLifecycle()
    val staticPin by mapRecordVm.staticPin.collectAsStateWithLifecycle()
    val mapTileSourceId by mapRecordVm.mapTileSourceId.collectAsStateWithLifecycle()
    val editorMode by mapRecordVm.editorMode.collectAsStateWithLifecycle()
    val drawInputMode by mapRecordVm.drawInputMode.collectAsStateWithLifecycle()
    val drawnPoints by mapRecordVm.drawnPoints.collectAsStateWithLifecycle()
    val realLocation by mapRecordVm.realLocation.collectAsStateWithLifecycle()
    val isLocating by mapRecordVm.isLocating.collectAsStateWithLifecycle()
    val locateMessage by mapRecordVm.locateMessage.collectAsStateWithLifecycle()
    val locatePulse by mapRecordVm.locatePulse.collectAsStateWithLifecycle()

    MapRecordScreen(
        recordingState = recordingState,
        virtualLocation = virtualLocation,
        playbackSnapshot = playbackSnapshot,
        activeRouteDetail = activeRouteDetail,
        staticPin = staticPin,
        selectedTileSourceId = mapTileSourceId,
        editorMode = editorMode,
        drawInputMode = drawInputMode,
        drawnPoints = drawnPoints,
        realLocation = realLocation,
        isLocating = isLocating,
        locateMessage = locateMessage,
        locatePulse = locatePulse,
        savedCameraCenterWgs84 = mapRecordVm.savedCameraCenterWgs84,
        savedCameraZoom = mapRecordVm.savedCameraZoom,
        hasLocationPermission = hasLocationPermission,
        onSelectTileSource = mapRecordVm::selectTileSource,
        onSelectEditorMode = mapRecordVm::setEditorMode,
        onSelectDrawInputMode = mapRecordVm::setDrawInputMode,
        onAddDrawnPoint = mapRecordVm::addDrawnPoint,
        onUpdateDrawnPoint = mapRecordVm::updateDrawnPoint,
        onCloseDrawnLoop = mapRecordVm::closeDrawnLoop,
        onUndoDrawnPoint = mapRecordVm::undoDrawnPoint,
        onClearDrawnPoints = mapRecordVm::clearDrawnPoints,
        onSaveCameraState = mapRecordVm::saveCameraState,
        onLocateRealDevice = { mapRecordVm.requestCurrentDeviceLocation(autoSilent = false) },
        onAutoLocateIfNeeded = mapRecordVm::autoLocateIfNeeded,
        onConsumeLocateMessage = mapRecordVm::consumeLocateMessage,
        onStartRecording = mapRecordVm::startRecording,
        onPauseRecording = mapRecordVm::pauseRecording,
        onResumeRecording = mapRecordVm::resumeRecording,
        onStopAndSaveRecording = mapRecordVm::stopAndSaveRecording,
        onDiscardRecording = mapRecordVm::discardRecording,
        onSaveDrawnRoute = mapRecordVm::saveDrawnRoute,
        onSetStaticPin = mapRecordVm::setStaticPin,
        onRequestLocationPermission = onRequestRuntimePermissions,
        isTabVisible = isTabVisible
    )
}

@Composable
private fun RoutesTab(
    routesVm: RoutesViewModel,
    playbackVm: PlaybackViewModel,
    browserVm: BrowserViewModel,
    settingsVm: SettingsViewModel,
    onOpenBrowserTab: () -> Unit,
    onOpenMapRecordTab: () -> Unit
) {
    val routes by routesVm.routes.collectAsStateWithLifecycle()
    val lastSelectedRouteId by routesVm.lastSelectedRouteId.collectAsStateWithLifecycle()
    val playbackSnapshot by playbackVm.snapshot.collectAsStateWithLifecycle()
    val playbackConfig by playbackVm.playbackConfig.collectAsStateWithLifecycle()
    val defaultCoordSystem by settingsVm.defaultCoordSystem.collectAsStateWithLifecycle()

    RoutesScreen(
        routes = routes,
        activeRouteId = lastSelectedRouteId,
        playbackSnapshot = playbackSnapshot,
        playbackConfig = playbackConfig,
        defaultCoordSystem = defaultCoordSystem,
        onImportContent = routesVm::importRoute,
        onImportText = routesVm::importRouteText,
        onExportGpx = routesVm::exportGpx,
        onExportJson = routesVm::exportJson,
        onRenameRoute = routesVm::renameRoute,
        onDuplicateRoute = routesVm::duplicateRoute,
        onDeleteRoute = routesVm::deleteRoute,
        onStartPlaybackAndOpenBrowser = { routeId, config, coord ->
            playbackVm.startRoutePlayback(routeId, config) {
                browserVm.toggleCoordinateSystem(coord)
                onOpenBrowserTab()
            }
        },
        onStartPlaybackOnly = { routeId, config, coord ->
            playbackVm.startRoutePlayback(routeId, config) {
                browserVm.toggleCoordinateSystem(coord)
            }
        },
        onNavigateToMapRecord = onOpenMapRecordTab
    )
}

@Composable
private fun BrowserTab(
    persistentWebView: WebView,
    browserVm: BrowserViewModel,
    routesVm: RoutesViewModel,
    playbackVm: PlaybackViewModel,
    onRequestRuntimePermissions: () -> Unit,
    isTabVisible: Boolean
) {
    val currentUrl by browserVm.currentUrl.collectAsStateWithLifecycle()
    val pageTitle by browserVm.pageTitle.collectAsStateWithLifecycle()
    val progress by browserVm.progress.collectAsStateWithLifecycle()
    val isLoading by browserVm.isLoading.collectAsStateWithLifecycle()
    val canGoBack by browserVm.canGoBack.collectAsStateWithLifecycle()
    val canGoForward by browserVm.canGoForward.collectAsStateWithLifecycle()
    val activeSiteConfig by browserVm.activeSiteConfig.collectAsStateWithLifecycle()
    val runFilterConfig by browserVm.runFilterConfig.collectAsStateWithLifecycle()
    val runFilterTelemetry by browserVm.runFilterTelemetry.collectAsStateWithLifecycle()
    val bookmarks by browserVm.bookmarks.collectAsStateWithLifecycle()
    val routes by routesVm.routes.collectAsStateWithLifecycle()
    val virtualLocation by playbackVm.virtualLocation.collectAsStateWithLifecycle()
    val playbackSnapshot by playbackVm.snapshot.collectAsStateWithLifecycle()
    val playbackConfig by playbackVm.playbackConfig.collectAsStateWithLifecycle()
    val isUsingRealLocation by playbackVm.isUsingRealLocation.collectAsStateWithLifecycle()
    val realPassthroughLocation by playbackVm.realPassthroughLocation.collectAsStateWithLifecycle()
    val passthroughStatusMessage by playbackVm.passthroughStatusMessage.collectAsStateWithLifecycle()
    val isTransitioningToReal by playbackVm.isTransitioningToReal.collectAsStateWithLifecycle()
    val isReturningToSim by playbackVm.isReturningToSim.collectAsStateWithLifecycle()
    val willResumeOnArrival by playbackVm.willResumeOnArrival.collectAsStateWithLifecycle()
    val realTransitionProgress by playbackVm.realTransitionProgress.collectAsStateWithLifecycle()
    val remainingTransitMeters by playbackVm.remainingTransitMeters.collectAsStateWithLifecycle()

    BrowserScreen(
        webView = persistentWebView,
        browserController = browserVm.browserController,
        currentUrl = currentUrl,
        pageTitle = pageTitle,
        progress = progress,
        isLoading = isLoading,
        canGoBack = canGoBack,
        canGoForward = canGoForward,
        activeSiteConfig = activeSiteConfig,
        bookmarks = bookmarks,
        routes = routes,
        virtualLocation = virtualLocation,
        playbackSnapshot = playbackSnapshot,
        playbackConfig = playbackConfig,
        isUsingRealLocation = isUsingRealLocation,
        realPassthroughLocation = realPassthroughLocation,
        isTransitioningToReal = isTransitioningToReal,
        isReturningToSim = isReturningToSim,
        willResumeOnArrival = willResumeOnArrival,
        realTransitionProgress = realTransitionProgress,
        remainingTransitMeters = remainingTransitMeters,
        onToggleRealLocation = {
            playbackVm.toggleRealLocation(onPermissionMissing = onRequestRuntimePermissions)
        },
        passthroughStatusMessage = passthroughStatusMessage,
        onConsumePassthroughMessage = playbackVm::consumePassthroughMessage,
        onLoadUrl = browserVm::loadUrl,
        onLoadDiagnostics = browserVm::loadDiagnostics,
        onGoBack = browserVm::goBack,
        onGoForward = browserVm::goForward,
        onReload = browserVm::reload,
        onStopLoading = browserVm::stopLoading,
        onToggleBookmark = browserVm::toggleCurrentBookmark,
        onDeleteBookmark = browserVm::deleteBookmark,
        onSaveSiteConfig = browserVm::saveSiteConfig,
        onResetSiteConfig = browserVm::resetSiteConfig,
        onToggleCoordSystem = browserVm::toggleCoordinateSystem,
        onPlayPause = playbackVm::togglePlayPause,
        onStopPlayback = playbackVm::stopPlayback,
        onSeekPlayback = playbackVm::seekTo,
        onAdjustSpeed = playbackVm::adjustSpeed,
        onSelectSpeedMps = playbackVm::setConstantSpeedMps,
        onSelectSpeedMultiplier = playbackVm::setSpeedMultiplier,
        onSetSpeedMode = playbackVm::setSpeedMode,
        onSelectLoopMode = playbackVm::setLoopMode,
        onSelectRepeatCount = playbackVm::setRepeatCount,
        onSwitchRoute = { routeId ->
            playbackVm.switchRouteHoldOrPlay(routeId, autoPlay = true)
        },
        runFilterConfig = runFilterConfig,
        runFilterTelemetry = runFilterTelemetry,
        onToggleRunFilterEnabled = browserVm::toggleRunFilterEnabled,
        onToggleRunFilterCheckpoint = browserVm::toggleRunFilterCheckpoint,
        onSetRunFilterMinKeep = browserVm::setRunFilterMinKeep,
        onClearRunFilterExclusions = browserVm::clearRunFilterExclusions,
        onRefreshRunFilterTelemetry = browserVm::refreshRunFilterTelemetry,
        isTabVisible = isTabVisible
    )
}

@Composable
private fun SettingsTab(
    playbackVm: PlaybackViewModel,
    settingsVm: SettingsViewModel,
    hasLocationPermission: Boolean,
    hasFineLocation: Boolean,
    hasNotificationPermission: Boolean,
    onRequestRuntimePermissions: () -> Unit
) {
    val playbackConfig by playbackVm.playbackConfig.collectAsStateWithLifecycle()
    val antiDetectOptions by settingsVm.antiDetectOptions.collectAsStateWithLifecycle()
    val defaultCoordSystem by settingsVm.defaultCoordSystem.collectAsStateWithLifecycle()
    val capabilities by settingsVm.capabilities.collectAsStateWithLifecycle()
    val keepScreenOn by settingsVm.keepScreenOn.collectAsStateWithLifecycle()
    val runFilterConfig by settingsVm.runFilterConfig.collectAsStateWithLifecycle()
    val runFilterTelemetry by settingsVm.runFilterTelemetry.collectAsStateWithLifecycle()

    SettingsScreen(
        playbackConfig = playbackConfig,
        antiDetectOptions = antiDetectOptions,
        defaultCoordSystem = defaultCoordSystem,
        capabilities = capabilities,
        hasLocationPermission = hasLocationPermission,
        hasFineLocation = hasFineLocation,
        hasNotificationPermission = hasNotificationPermission,
        keepScreenOn = keepScreenOn,
        onToggleKeepScreenOn = settingsVm::setKeepScreenOn,
        onUpdatePlaybackConfig = settingsVm::updatePlaybackConfig,
        onChangeDefaultCoordSystem = settingsVm::setDefaultCoordSystem,
        onUpdateBrowserDefaults = settingsVm::updateBrowserGlobalSettings,
        onRefreshCapabilities = settingsVm::refreshCapabilities,
        onClearBrowserData = settingsVm::clearBrowserData,
        onRequestRuntimePermissions = onRequestRuntimePermissions,
        runFilterConfig = runFilterConfig,
        runFilterTelemetry = runFilterTelemetry,
        onToggleRunFilterEnabled = settingsVm::toggleRunFilterEnabled,
        onToggleRunFilterCheckpoint = settingsVm::toggleRunFilterCheckpoint,
        onSetRunFilterMinKeep = settingsVm::setRunFilterMinKeep,
        onClearRunFilterExclusions = settingsVm::clearRunFilterExclusions,
        onRefreshRunFilterTelemetry = settingsVm::refreshRunFilterTelemetry
    )
}
