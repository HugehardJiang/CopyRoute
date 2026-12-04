package com.copyroute.app.ui

import android.net.Uri
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import com.copyroute.app.browser.BrowserController
import com.copyroute.app.browser.BrowserDialogHandler
import com.copyroute.app.model.BookmarkItem
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.LoopMode
import com.copyroute.app.model.PlaybackConfig
import com.copyroute.app.model.PlaybackSnapshot
import com.copyroute.app.model.RouteSummary
import com.copyroute.app.model.RunFilterConfig
import com.copyroute.app.model.RunFilterTelemetry
import com.copyroute.app.model.SiteConfig
import com.copyroute.app.model.SpeedMode
import com.copyroute.app.model.VirtualLocationState
import com.copyroute.app.ui.components.BuugooBadgePill
import com.copyroute.app.ui.components.BuugooCard
import com.copyroute.app.ui.components.BuugooChipNote
import com.copyroute.app.ui.components.BuugooCompactIconButton
import com.copyroute.app.ui.components.BuugooDivider
import com.copyroute.app.ui.components.BuugooEmptyState
import com.copyroute.app.ui.components.BuugooOutlineButton
import com.copyroute.app.ui.components.BuugooPrimaryButton
import com.copyroute.app.ui.components.BuugooSegmentedSwitch
import com.copyroute.app.ui.components.BuugooSnackbarHost
import com.copyroute.app.ui.components.BuugooTextField
import com.copyroute.app.ui.components.CheckpointFilterSheet
import com.copyroute.app.ui.components.FloatingLocationHud
import com.copyroute.app.ui.components.FormatUtils
import com.copyroute.app.ui.components.ToggleOptionRow
import com.copyroute.app.ui.theme.BuugooColors
import com.copyroute.app.ui.theme.BuugooType

private const val NEU_PORTAL_URL = "https://pass.neu.edu.cn/"

private sealed interface JsDialogState {
    data class Alert(val message: String, val result: JsResult) : JsDialogState
    data class Confirm(val message: String, val result: JsResult) : JsDialogState
    data class Prompt(val message: String, val defaultVal: String, val result: JsPromptResult) : JsDialogState
}

@Composable
fun BrowserScreen(
    webView: WebView,
    browserController: BrowserController,
    currentUrl: String,
    pageTitle: String,
    progress: Int,
    isLoading: Boolean,
    canGoBack: Boolean,
    canGoForward: Boolean,
    activeSiteConfig: SiteConfig,
    bookmarks: List<BookmarkItem>,
    routes: List<RouteSummary>,
    virtualLocation: VirtualLocationState?,
    playbackSnapshot: PlaybackSnapshot,
    playbackConfig: PlaybackConfig,
    onLoadUrl: (String) -> Unit,
    onLoadDiagnostics: () -> Unit,
    onGoBack: () -> Unit,
    onGoForward: () -> Unit,
    onReload: () -> Unit,
    onStopLoading: () -> Unit,
    onToggleBookmark: () -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onSaveSiteConfig: (SiteConfig) -> Unit,
    onResetSiteConfig: (String) -> Unit,
    onToggleCoordSystem: (CoordinateSystem) -> Unit,
    onPlayPause: () -> Unit,
    onStopPlayback: () -> Unit,
    onSeekPlayback: (Float) -> Unit,
    onAdjustSpeed: (Float) -> Unit,
    onSelectSpeedMps: (Float) -> Unit,
    onSelectSpeedMultiplier: (Float) -> Unit,
    onSetSpeedMode: (SpeedMode) -> Unit,
    onSelectLoopMode: (LoopMode) -> Unit = {},
    onSelectRepeatCount: (Int) -> Unit = {},
    onSwitchRoute: (Long) -> Unit,
    isUsingRealLocation: Boolean = false,
    realPassthroughLocation: VirtualLocationState? = null,
    isTransitioningToReal: Boolean = false,
    isReturningToSim: Boolean = false,
    willResumeOnArrival: Boolean = false,
    realTransitionProgress: Float = 0f,
    remainingTransitMeters: Double = 0.0,
    onToggleRealLocation: () -> Unit = {},
    passthroughStatusMessage: String? = null,
    onConsumePassthroughMessage: () -> Unit = {},
    runFilterConfig: RunFilterConfig = RunFilterConfig(),
    runFilterTelemetry: RunFilterTelemetry = RunFilterTelemetry(),
    onToggleRunFilterEnabled: (Boolean) -> Unit = {},
    onToggleRunFilterCheckpoint: (Int) -> Unit = {},
    onSetRunFilterMinKeep: (Int) -> Unit = {},
    onClearRunFilterExclusions: () -> Unit = {},
    onRefreshRunFilterTelemetry: () -> Unit = {},
    isTabVisible: Boolean = true,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(passthroughStatusMessage) {
        val msg = passthroughStatusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
            onConsumePassthroughMessage()
        }
    }

    var addressInput by remember { mutableStateOf(currentUrl) }
    LaunchedEffect(currentUrl) {
        addressInput = currentUrl
    }

    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showSiteConfigSheet by remember { mutableStateOf(false) }
    var showSwitchRouteSheet by remember { mutableStateOf(false) }
    var showCheckpointFilterSheet by remember { mutableStateOf(false) }
    var jsDialogState by remember { mutableStateOf<JsDialogState?>(null) }
    val activeExcludedCount = if (runFilterConfig.enabled) runFilterConfig.excludedIds.size else 0

    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        pendingFileCallback?.onReceiveValue(
            if (uris.isNotEmpty()) uris.toTypedArray() else null
        )
        pendingFileCallback = null
    }

    val isBookmarked = remember(currentUrl, bookmarks) {
        bookmarks.any { it.url == currentUrl }
    }

    DisposableEffect(browserController, webView) {
        browserController.dialogHandler = object : BrowserDialogHandler {
            override fun onJsAlert(url: String?, message: String?, result: JsResult): Boolean {
                jsDialogState = JsDialogState.Alert(message.orEmpty(), result)
                return true
            }

            override fun onJsConfirm(url: String?, message: String?, result: JsResult): Boolean {
                jsDialogState = JsDialogState.Confirm(message.orEmpty(), result)
                return true
            }

            override fun onJsPrompt(
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult
            ): Boolean {
                jsDialogState = JsDialogState.Prompt(message.orEmpty(), defaultValue.orEmpty(), result)
                return true
            }
        }
        browserController.onShowFileChooser = { cb, params ->
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = cb
            val mimeTypes = params?.acceptTypes
                ?.filter { it.isNotBlank() }
                ?.toTypedArray()
                ?.takeIf { it.isNotEmpty() }
                ?: arrayOf("*/*")
            fileChooserLauncher.launch(mimeTypes)
            true
        }
        browserController.attachWebView(webView)
        onDispose {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            browserController.dialogHandler = null
            browserController.onShowFileChooser = null
        }
    }

    BackHandler(enabled = isTabVisible && canGoBack) {
        onGoBack()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = BuugooColors.Canvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            BuugooSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = 72.dp)
            )
        },
        topBar = {
            BrowserAddressBar(
                addressInput = addressInput,
                onAddressChange = { addressInput = it },
                onSubmitUrl = {
                    focusManager.clearFocus()
                    onLoadUrl(addressInput)
                },
                isLoading = isLoading,
                progress = progress,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                isBookmarked = isBookmarked,
                spoofEnabled = activeSiteConfig.spoofEnabled,
                isUsingRealLocation = isUsingRealLocation,
                excludedCheckpointCount = activeExcludedCount,
                onGoBack = onGoBack,
                onGoForward = onGoForward,
                onReloadOrStop = { if (isLoading) onStopLoading() else onReload() },
                onToggleBookmark = onToggleBookmark,
                onOpenBookmarks = { showBookmarksSheet = true },
                onOpenSiteConfig = { showSiteConfigSheet = true },
                onOpenDiagnostics = onLoadDiagnostics,
                onOpenNeuPortal = {
                    focusManager.clearFocus()
                    onLoadUrl(NEU_PORTAL_URL)
                },
                onOpenCheckpointFilter = {
                    onRefreshRunFilterTelemetry()
                    showCheckpointFilterSheet = true
                }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .clipToBounds()
        ) {
            val density = LocalDensity.current
            val scope = rememberCoroutineScope()
            val containerWidthPx = constraints.maxWidth.toFloat()
            val containerHeightPx = constraints.maxHeight.toFloat()

            var hudExpanded by remember { mutableStateOf(false) }
            var collapsedSize by remember { mutableStateOf(IntSize.Zero) }
            val offsetX = remember { Animatable(0f) }
            val offsetY = remember { Animatable(0f) }
            var savedCollapsedX by remember { mutableFloatStateOf(0f) }
            var savedCollapsedY by remember { mutableFloatStateOf(0f) }

            val marginPx = with(density) { 12.dp.toPx() }
            val minCollapsedX = -(containerWidthPx - collapsedSize.width.toFloat() - marginPx).coerceAtLeast(0f)
            val minCollapsedY = -(containerHeightPx - collapsedSize.height.toFloat() - marginPx).coerceAtLeast(0f)

            LaunchedEffect(hudExpanded, minCollapsedX, minCollapsedY) {
                val settleSpring = spring<Float>(
                    dampingRatio = 0.66f,
                    stiffness = 340f
                )
                if (hudExpanded) {
                    launch { offsetX.animateTo(0f, settleSpring) }
                    launch { offsetY.animateTo(0f, settleSpring) }
                } else {
                    val targetX = savedCollapsedX.coerceIn(minCollapsedX, 0f)
                    val targetY = savedCollapsedY.coerceIn(minCollapsedY, 0f)
                    savedCollapsedX = targetX
                    savedCollapsedY = targetY
                    launch { offsetX.animateTo(targetX, settleSpring) }
                    launch { offsetY.animateTo(targetY, settleSpring) }
                }
            }

            val hudDragModifier = if (!hudExpanded) {
                Modifier.pointerInput(minCollapsedX, minCollapsedY) {
                    val overscrollPx = with(density) { 18.dp.toPx() }
                    detectDragGestures(
                        onDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                val nextX = (offsetX.value + dragAmount.x)
                                    .coerceIn(minCollapsedX - overscrollPx, overscrollPx)
                                val nextY = (offsetY.value + dragAmount.y)
                                    .coerceIn(minCollapsedY - overscrollPx, overscrollPx)
                                offsetX.snapTo(nextX)
                                offsetY.snapTo(nextY)
                            }
                        },
                        onDragEnd = {
                            val clampedX = offsetX.value.coerceIn(minCollapsedX, 0f)
                            val clampedY = offsetY.value.coerceIn(minCollapsedY, 0f)
                            savedCollapsedX = clampedX
                            savedCollapsedY = clampedY
                            val bounceSpring = spring<Float>(
                                dampingRatio = 0.58f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                            scope.launch { offsetX.animateTo(clampedX, bounceSpring) }
                            scope.launch { offsetY.animateTo(clampedY, bounceSpring) }
                        },
                        onDragCancel = {
                            val clampedX = offsetX.value.coerceIn(minCollapsedX, 0f)
                            val clampedY = offsetY.value.coerceIn(minCollapsedY, 0f)
                            savedCollapsedX = clampedX
                            savedCollapsedY = clampedY
                            val bounceSpring = spring<Float>(
                                dampingRatio = 0.62f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                            scope.launch { offsetX.animateTo(clampedX, bounceSpring) }
                            scope.launch { offsetY.animateTo(clampedY, bounceSpring) }
                        }
                    )
                }
            } else {
                Modifier
            }

            AndroidView(
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        clipChildren = true
                        clipToPadding = true
                        outlineProvider = ViewOutlineProvider.BOUNDS
                        clipToOutline = true
                        (webView.parent as? ViewGroup)?.removeView(webView)
                        addView(
                            webView,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        )
                    }
                },
                onRelease = { container ->
                    container.removeView(webView)
                },
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
            )

            FloatingLocationHud(
                virtualLocation = virtualLocation,
                snapshot = playbackSnapshot,
                playbackConfig = playbackConfig,
                siteCoordSystem = activeSiteConfig.outputCoordSystem,
                spoofEnabled = activeSiteConfig.spoofEnabled,
                isUsingRealLocation = isUsingRealLocation,
                realPassthroughLocation = realPassthroughLocation,
                isTransitioningToReal = isTransitioningToReal,
                isReturningToSim = isReturningToSim,
                willResumeOnArrival = willResumeOnArrival,
                realTransitionProgress = realTransitionProgress,
                remainingTransitMeters = remainingTransitMeters,
                dragModifier = hudDragModifier,
                expanded = hudExpanded,
                onExpandedChange = { hudExpanded = it },
                onToggleRealLocation = onToggleRealLocation,
                onPlayPause = onPlayPause,
                onStop = onStopPlayback,
                onSeek = onSeekPlayback,
                onAdjustSpeed = onAdjustSpeed,
                onSelectSpeedMps = onSelectSpeedMps,
                onSelectSpeedMultiplier = onSelectSpeedMultiplier,
                onSetSpeedMode = onSetSpeedMode,
                onSelectLoopMode = onSelectLoopMode,
                onSelectRepeatCount = onSelectRepeatCount,
                onChangeCoordSystem = onToggleCoordSystem,
                onSwitchRouteClick = { showSwitchRouteSheet = true },
                excludedCheckpointCount = activeExcludedCount,
                onOpenCheckpointFilter = {
                    onRefreshRunFilterTelemetry()
                    showCheckpointFilterSheet = true
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        start = if (hudExpanded) 8.dp else 0.dp,
                        end = if (hudExpanded) 8.dp else 6.dp,
                        top = if (hudExpanded) 6.dp else 0.dp,
                        bottom = 6.dp
                    )
                    .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
                    .onSizeChanged { size ->
                        if (!hudExpanded) {
                            collapsedSize = size
                        }
                    }
            )
        }
    }

    if (showBookmarksSheet) {
        BookmarksBottomSheet(
            bookmarks = bookmarks,
            onDismiss = { showBookmarksSheet = false },
            onSelectUrl = { url ->
                showBookmarksSheet = false
                onLoadUrl(url)
            },
            onDeleteBookmark = onDeleteBookmark
        )
    }

    if (showSiteConfigSheet) {
        SiteConfigBottomSheet(
            siteConfig = activeSiteConfig,
            currentHost = BrowserController.extractHost(currentUrl).ifBlank { activeSiteConfig.host },
            onDismiss = { showSiteConfigSheet = false },
            onSave = { updated ->
                onSaveSiteConfig(updated)
                showSiteConfigSheet = false
            },
            onReset = { host ->
                onResetSiteConfig(host)
                showSiteConfigSheet = false
            }
        )
    }

    if (showSwitchRouteSheet) {
        SwitchRouteBottomSheet(
            routes = routes,
            activeRouteId = playbackSnapshot.routeId,
            onDismiss = { showSwitchRouteSheet = false },
            onSelectRoute = { routeId ->
                showSwitchRouteSheet = false
                onSwitchRoute(routeId)
            }
        )
    }

    if (showCheckpointFilterSheet) {
        CheckpointFilterSheet(
            config = runFilterConfig,
            telemetry = runFilterTelemetry,
            onDismiss = { showCheckpointFilterSheet = false },
            onToggleEnabled = onToggleRunFilterEnabled,
            onToggleCheckpoint = onToggleRunFilterCheckpoint,
            onSetMinKeep = onSetRunFilterMinKeep,
            onClearAll = onClearRunFilterExclusions,
            onReloadPage = onReload
        )
    }

    jsDialogState?.let { dlg ->
        var promptInput by remember(dlg) {
            mutableStateOf(if (dlg is JsDialogState.Prompt) dlg.defaultVal else "")
        }
        AlertDialog(
            onDismissRequest = {
                when (dlg) {
                    is JsDialogState.Alert -> dlg.result.cancel()
                    is JsDialogState.Confirm -> dlg.result.cancel()
                    is JsDialogState.Prompt -> dlg.result.cancel()
                }
                jsDialogState = null
            },
            shape = RoundedCornerShape(28.dp),
            containerColor = BuugooColors.Canvas,
            title = { Text(text = "网页提示", style = BuugooType.SectionSerif) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val msg = when (dlg) {
                        is JsDialogState.Alert -> dlg.message
                        is JsDialogState.Confirm -> dlg.message
                        is JsDialogState.Prompt -> dlg.message
                    }
                    Text(text = msg, fontSize = 14.sp, color = BuugooColors.TextSecondary)
                    if (dlg is JsDialogState.Prompt) {
                        BuugooTextField(
                            value = promptInput,
                            onValueChange = { promptInput = it }
                        )
                    }
                }
            },
            confirmButton = {
                BuugooPrimaryButton(
                    text = "确定",
                    onClick = {
                        when (dlg) {
                            is JsDialogState.Alert -> dlg.result.confirm()
                            is JsDialogState.Confirm -> dlg.result.confirm()
                            is JsDialogState.Prompt -> dlg.result.confirm(promptInput)
                        }
                        jsDialogState = null
                    },
                    height = 36.dp
                )
            },
            dismissButton = {
                if (dlg !is JsDialogState.Alert) {
                    TextButton(
                        onClick = {
                            when (dlg) {
                                is JsDialogState.Confirm -> dlg.result.cancel()
                                is JsDialogState.Prompt -> dlg.result.cancel()
                                is JsDialogState.Alert -> Unit
                            }
                            jsDialogState = null
                        }
                    ) {
                        Text(text = "取消", color = BuugooColors.TextSecondary)
                    }
                }
            }
        )
    }
}

@Composable
private fun BrowserAddressBar(
    addressInput: String,
    onAddressChange: (String) -> Unit,
    onSubmitUrl: () -> Unit,
    isLoading: Boolean,
    progress: Int,
    canGoBack: Boolean,
    canGoForward: Boolean,
    isBookmarked: Boolean,
    spoofEnabled: Boolean,
    isUsingRealLocation: Boolean = false,
    excludedCheckpointCount: Int = 0,
    onGoBack: () -> Unit,
    onGoForward: () -> Unit,
    onReloadOrStop: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenSiteConfig: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenNeuPortal: () -> Unit,
    onOpenCheckpointFilter: () -> Unit
) {
    var addressFocused by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BuugooColors.Canvas)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Left: circular Back button (34dp)
            BuugooCompactIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "后退",
                onClick = onGoBack,
                size = 34.dp,
                iconSize = 18.dp,
                shape = CircleShape,
                contentColor = BuugooColors.Ink,
                enabled = canGoBack
            )

            // Center: M3 capsule URL pill bar
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (addressFocused) {
                            BuugooColors.SurfaceContainerLowest
                        } else {
                            BuugooColors.SurfaceContainerLow
                        }
                    )
                    .border(
                        width = if (addressFocused) 1.5.dp else 1.dp,
                        color = if (addressFocused) BuugooColors.Accent else BuugooColors.OutlineVariant,
                        shape = RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Leading: 24dp circular shield status badge
                val badgeContainerColor = when {
                    isUsingRealLocation || !spoofEnabled -> BuugooColors.DangerTintSoft
                    else -> BuugooColors.PrimaryContainer
                }
                val badgeIconColor = when {
                    isUsingRealLocation || !spoofEnabled -> BuugooColors.Danger
                    else -> BuugooColors.OnPrimaryContainer
                }
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(badgeContainerColor)
                        .clickable(onClick = onOpenSiteConfig),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = if (isUsingRealLocation) "临时使用真实位置中" else "站点防检测配置",
                        tint = badgeIconColor,
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Middle: single-line BasicTextField
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (addressInput.isEmpty()) {
                        Text(
                            text = "输入网址或搜索内容",
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            color = BuugooColors.Tertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = addressInput,
                        onValueChange = onAddressChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            color = BuugooColors.Ink
                        ),
                        cursorBrush = SolidColor(BuugooColors.Accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { onSubmitUrl() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { addressFocused = it.isFocused }
                    )
                }

                // Trailing: compact 24dp circular Reload/Stop icon
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onReloadOrStop),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                        contentDescription = if (isLoading) "停止" else "刷新",
                        tint = BuugooColors.Ink,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Compact 1-tap tonal pill shortcut for 智慧东大
            Row(
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(BuugooColors.PrimaryContainer)
                    .clickable(onClick = onOpenNeuPortal)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.School,
                    contentDescription = "智慧东大",
                    tint = BuugooColors.OnPrimaryContainer,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "东大",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = BuugooColors.OnPrimaryContainer,
                    maxLines = 1,
                    softWrap = false
                )
            }

            // Right: 34dp circular MoreVert menu button
            Box {
                BuugooCompactIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = "更多功能",
                    onClick = { menuExpanded = true },
                    size = 34.dp,
                    iconSize = 18.dp,
                    shape = CircleShape,
                    contentColor = BuugooColors.Ink
                )

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    shape = RoundedCornerShape(16.dp),
                    containerColor = BuugooColors.SurfaceContainerLowest
                ) {
                    DropdownMenuItem(
                        text = { Text("智慧东大", color = BuugooColors.Ink) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.School,
                                contentDescription = null,
                                tint = BuugooColors.Accent,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onOpenNeuPortal()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (excludedCheckpointCount > 0) {
                                    "打卡点位过滤 · 已排 $excludedCheckpointCount 点"
                                } else {
                                    "打卡点位过滤"
                                },
                                color = BuugooColors.Ink
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.VideocamOff,
                                contentDescription = null,
                                tint = if (excludedCheckpointCount > 0) BuugooColors.Warning else BuugooColors.Accent,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onOpenCheckpointFilter()
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "前进",
                                color = if (canGoForward) BuugooColors.Ink else BuugooColors.Tertiary
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = if (canGoForward) BuugooColors.Ink else BuugooColors.Tertiary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        enabled = canGoForward,
                        onClick = {
                            menuExpanded = false
                            onGoForward()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("定位自检页", color = BuugooColors.Ink) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = BuugooColors.Accent,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onOpenDiagnostics()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("站点防检测配置", color = BuugooColors.Ink) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = if (spoofEnabled) BuugooColors.Accent else BuugooColors.Danger,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onOpenSiteConfig()
                        }
                    )
                    BuugooDivider()
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isBookmarked) "取消收藏" else "收藏当前页面",
                                color = BuugooColors.Ink
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                contentDescription = null,
                                tint = if (isBookmarked) BuugooColors.Accent else BuugooColors.Ink,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onToggleBookmark()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("书签与常用站点", color = BuugooColors.Ink) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Bookmarks,
                                contentDescription = null,
                                tint = BuugooColors.Ink,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onOpenBookmarks()
                        }
                    )
                }
            }
        }

        if (isLoading && progress in 1..99) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(BuugooColors.SurfaceContainerHigh)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((progress / 100f).coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(BuugooColors.Accent)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookmarksBottomSheet(
    bookmarks: List<BookmarkItem>,
    onDismiss: () -> Unit,
    onSelectUrl: (String) -> Unit,
    onDeleteBookmark: (Long) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val quickSites = remember {
        listOf(
            "智慧东大" to NEU_PORTAL_URL,
            "CopyRoute 自检页" to BrowserController.DIAGNOSTICS_URL,
            "高德地图网页版" to "https://m.amap.com",
            "百度地图网页版" to "https://map.baidu.com",
            "OpenStreetMap" to "https://www.openstreetmap.org"
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BuugooColors.Canvas,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(text = "BOOKMARKS & PRESETS", style = BuugooType.Eyebrow)
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = "常用站点与书签", style = BuugooType.SectionSerif)
            }

            item {
                BuugooCard(contentPadding = PaddingValues(12.dp)) {
                    Text(
                        text = "快捷入口",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = BuugooColors.Ink
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    quickSites.forEachIndexed { idx, (label, url) ->
                        if (idx > 0) BuugooDivider(modifier = Modifier.padding(vertical = 8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectUrl(url) },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = label, fontSize = 14.sp, color = BuugooColors.Ink)
                                Text(text = url, style = BuugooType.MonoMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(text = "打开", fontSize = 12.sp, color = BuugooColors.Accent, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            if (bookmarks.isEmpty()) {
                item {
                    BuugooEmptyState(
                        title = "暂无已收藏网页",
                        body = "点击浏览器右上角菜单中的收藏即可保存当前访问页面。"
                    )
                }
            } else {
                items(bookmarks, key = { it.id }) { item ->
                    BuugooCard(contentPadding = PaddingValues(12.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectUrl(item.url) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = item.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = BuugooColors.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.url,
                                    style = BuugooType.MonoMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BuugooCompactIconButton(
                                icon = Icons.Rounded.DeleteOutline,
                                contentDescription = "删除书签",
                                onClick = { onDeleteBookmark(item.id) },
                                size = 32.dp,
                                iconSize = 18.dp,
                                contentColor = BuugooColors.Muted
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SiteConfigBottomSheet(
    siteConfig: SiteConfig,
    currentHost: String,
    onDismiss: () -> Unit,
    onSave: (SiteConfig) -> Unit,
    onReset: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(siteConfig) { mutableStateOf(siteConfig.copy(host = currentHost)) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BuugooColors.Canvas,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column {
                Text(text = "SITE ANTI-DETECT POLICY", style = BuugooType.Eyebrow)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = currentHost.ifBlank { "本地诊断页面" },
                    style = BuugooType.SectionSerif
                )
            }

            BuugooCard(contentPadding = PaddingValues(14.dp)) {
                ToggleOptionRow(
                    title = "启用此站点定位模拟",
                    subtitle = "关闭后将阻断虚拟坐标推送并保留严格防泄漏状态",
                    checked = draft.spoofEnabled,
                    onCheckedChange = { draft = draft.copy(spoofEnabled = it) }
                )
                Spacer(modifier = Modifier.height(10.dp))
                BuugooDivider()
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "输出坐标系",
                    fontSize = 13.sp,
                    color = BuugooColors.TextSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                BuugooSegmentedSwitch(
                    options = listOf(
                        CoordinateSystem.WGS84 to "WGS-84",
                        CoordinateSystem.GCJ02 to "GCJ-02",
                        CoordinateSystem.BD09 to "BD-09"
                    ),
                    selected = draft.outputCoordSystem,
                    onSelect = { draft = draft.copy(outputCoordSystem = it) }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "标准网页地图如高德、百度网页版请使用 WGS-84，仅针对直接读取火星坐标的页面才切换 GCJ-02 或 BD-09",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = BuugooColors.Muted
                )
                Spacer(modifier = Modifier.height(12.dp))
                BuugooDivider()
                Spacer(modifier = Modifier.height(10.dp))
                ToggleOptionRow(
                    title = "注入合成传感器数据",
                    subtitle = "为该站点接管 DeviceMotion / Orientation 事件",
                    checked = draft.injectSensorMock,
                    onCheckedChange = { draft = draft.copy(injectSensorMock = it) }
                )
                Spacer(modifier = Modifier.height(10.dp))
                BuugooDivider()
                Spacer(modifier = Modifier.height(10.dp))
                ToggleOptionRow(
                    title = "站点独立 User-Agent",
                    subtitle = "为当前域名覆盖默认浏览器标识",
                    checked = draft.injectUaOverride,
                    onCheckedChange = { draft = draft.copy(injectUaOverride = it) }
                )
                if (draft.injectUaOverride) {
                    Spacer(modifier = Modifier.height(10.dp))
                    BuugooTextField(
                        value = draft.customUserAgent,
                        onValueChange = { draft = draft.copy(customUserAgent = it) },
                        placeholder = "输入完整 User-Agent 字符串",
                        monospace = true,
                        singleLine = false
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BuugooOutlineButton(
                    text = "恢复默认",
                    onClick = { onReset(currentHost) },
                    modifier = Modifier.weight(1f)
                )
                BuugooPrimaryButton(
                    text = "应用站点配置",
                    onClick = { onSave(draft) },
                    modifier = Modifier.weight(1.4f)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwitchRouteBottomSheet(
    routes: List<RouteSummary>,
    activeRouteId: Long?,
    onDismiss: () -> Unit,
    onSelectRoute: (Long) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BuugooColors.Canvas,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(text = "SWITCH ROUTE", style = BuugooType.Eyebrow)
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = "快速切换模拟路线", style = BuugooType.SectionSerif)
            }
            if (routes.isEmpty()) {
                item {
                    BuugooEmptyState(
                        title = "暂无可用路线",
                        body = "请先在地图录制页创建路线或在路线库导入轨迹文件。"
                    )
                }
            } else {
                items(routes, key = { it.id }) { route ->
                    val isCurrent = route.id == activeRouteId
                    BuugooCard(contentPadding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectRoute(route.id) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = route.name,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = BuugooColors.Ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isCurrent) {
                                        BuugooChipNote(text = "当前", active = true)
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${FormatUtils.formatDistance(route.totalDistanceMeters)}  ·  ${route.pointCount} 点",
                                    style = BuugooType.MonoMuted
                                )
                            }
                            BuugooBadgePill(
                                text = "立即切换",
                                containerColor = BuugooColors.Ink,
                                contentColor = BuugooColors.Surface
                            )
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}
