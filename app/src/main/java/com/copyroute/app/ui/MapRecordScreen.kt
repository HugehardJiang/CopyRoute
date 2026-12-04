package com.copyroute.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.copyroute.app.engine.DeviceLocationResult
import com.copyroute.app.geo.GeoMath
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.PlaybackSnapshot
import com.copyroute.app.model.PlaybackStatus
import com.copyroute.app.model.RecordingState
import com.copyroute.app.model.RouteDetail
import com.copyroute.app.model.RoutePoint
import com.copyroute.app.model.StaticPin
import com.copyroute.app.model.VirtualLocationState
import com.copyroute.app.model.VirtualSource
import com.copyroute.app.ui.components.BuugooBadgePill
import com.copyroute.app.ui.components.BuugooCard
import com.copyroute.app.ui.components.BuugooChipNote
import com.copyroute.app.ui.components.BuugooDangerButton
import com.copyroute.app.ui.components.BuugooOutlineButton
import com.copyroute.app.ui.components.BuugooPrimaryButton
import com.copyroute.app.ui.components.BuugooSegmentedSwitch
import com.copyroute.app.ui.components.BuugooSnackbarHost
import com.copyroute.app.ui.components.BuugooTextField
import com.copyroute.app.ui.components.CopyRouteTopBar
import com.copyroute.app.ui.components.FormatUtils
import com.copyroute.app.ui.map.CopyRouteTileSources
import com.copyroute.app.ui.map.MapTileSourceOption
import com.copyroute.app.ui.theme.BuugooColors
import com.copyroute.app.ui.theme.BuugooType
import kotlinx.coroutines.launch
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class MapEditorMode {
    FIELD_RECORD,
    HAND_DRAW
}

enum class HandDrawInputMode {
    CROSSHAIR,
    TAP
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MapRecordScreen(
    recordingState: RecordingState,
    virtualLocation: VirtualLocationState?,
    playbackSnapshot: PlaybackSnapshot,
    activeRouteDetail: RouteDetail?,
    staticPin: StaticPin?,
    selectedTileSourceId: String,
    editorMode: MapEditorMode,
    drawInputMode: HandDrawInputMode,
    drawnPoints: List<RoutePoint>,
    realLocation: DeviceLocationResult?,
    isLocating: Boolean,
    locateMessage: String?,
    locatePulse: Int,
    savedCameraCenterWgs84: Pair<Double, Double>?,
    savedCameraZoom: Double?,
    hasLocationPermission: Boolean,
    onSelectTileSource: (String) -> Unit,
    onSelectEditorMode: (MapEditorMode) -> Unit,
    onSelectDrawInputMode: (HandDrawInputMode) -> Unit,
    onAddDrawnPoint: (Double, Double) -> Unit,
    onUpdateDrawnPoint: (Int, Double, Double) -> Unit,
    onCloseDrawnLoop: () -> Unit,
    onUndoDrawnPoint: () -> Unit,
    onClearDrawnPoints: () -> Unit,
    onSaveCameraState: (Double, Double, Double) -> Unit,
    onLocateRealDevice: () -> Unit,
    onAutoLocateIfNeeded: () -> Unit,
    onConsumeLocateMessage: () -> Unit,
    onStartRecording: () -> Unit,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onStopAndSaveRecording: (name: String, description: String) -> Unit,
    onDiscardRecording: () -> Unit,
    onSaveDrawnRoute: (name: String, description: String, points: List<RoutePoint>) -> Unit,
    onSetStaticPin: (lat: Double, lon: Double) -> Unit,
    onRequestLocationPermission: () -> Unit,
    isTabVisible: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val tileOption = remember(selectedTileSourceId) { MapTileSourceOption.fromId(selectedTileSourceId) }
    var tileMenuExpanded by remember { mutableStateOf(false) }

    // Save dialog state (shared for recorded or drawn route)
    var showSaveDialog by remember { mutableStateOf(false) }
    var saveDialogForDraw by remember { mutableStateOf(false) }
    var routeNameInput by remember { mutableStateOf("") }
    var routeDescInput by remember { mutableStateOf("") }

    val mapView = remember {
        MapView(context).apply {
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 3.0
            maxZoomLevel = 19.5
            controller.setZoom(savedCameraZoom ?: 15.5)
            val initialLat = savedCameraCenterWgs84?.first
                ?: virtualLocation?.wgs84Lat
                ?: staticPin?.lat
                ?: realLocation?.wgs84Lat
                ?: 39.908722
            val initialLon = savedCameraCenterWgs84?.second
                ?: virtualLocation?.wgs84Lon
                ?: staticPin?.lon
                ?: realLocation?.wgs84Lon
                ?: 116.397499
            controller.setCenter(CopyRouteTileSources.wgs84ToMapGeoPoint(initialLat, initialLon, tileOption))
        }
    }

    val mapContainer = remember(context, mapView) {
        FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            clipChildren = true
            clipToPadding = true
            outlineProvider = ViewOutlineProvider.BOUNDS
            clipToOutline = true
            (mapView.parent as? ViewGroup)?.removeView(mapView)
            addView(
                mapView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
    }

    val currentModeState by rememberUpdatedState(editorMode)
    val currentDrawInputModeState by rememberUpdatedState(drawInputMode)
    val currentTileOptionState by rememberUpdatedState(tileOption)
    val currentAddDrawnPoint by rememberUpdatedState(onAddDrawnPoint)
    val currentUpdateDrawnPoint by rememberUpdatedState(onUpdateDrawnPoint)
    val currentSetStaticPin by rememberUpdatedState(onSetStaticPin)
    val currentSaveCameraState by rememberUpdatedState(onSaveCameraState)

    var previewCenterGeo by remember { mutableStateOf<GeoPoint?>(null) }

    // Track previous tile option to keep viewport anchored across WGS84 <-> GCJ02 tile switches
    var previousTileOption by remember { mutableStateOf(tileOption) }
    LaunchedEffect(tileOption) {
        val oldCenter = mapView.mapCenter
        val (wgsLat, wgsLon) = CopyRouteTileSources.mapGeoPointToWgs84(
            GeoPoint(oldCenter.latitude, oldCenter.longitude),
            previousTileOption
        )
        mapView.setTileSource(CopyRouteTileSources.resolveTileSource(tileOption))
        if (previousTileOption.usesGcj02 != tileOption.usesGcj02) {
            mapView.controller.setCenter(CopyRouteTileSources.wgs84ToMapGeoPoint(wgsLat, wgsLon, tileOption))
        }
        previousTileOption = tileOption
        val updatedCenter = mapView.mapCenter
        previewCenterGeo = GeoPoint(updatedCenter.latitude, updatedCenter.longitude)
        mapView.invalidate()
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        val mapListener = object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                if (currentModeState == MapEditorMode.HAND_DRAW &&
                    currentDrawInputModeState == HandDrawInputMode.CROSSHAIR
                ) {
                    val center = mapView.mapCenter
                    previewCenterGeo = GeoPoint(center.latitude, center.longitude)
                }
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean {
                if (currentModeState == MapEditorMode.HAND_DRAW &&
                    currentDrawInputModeState == HandDrawInputMode.CROSSHAIR
                ) {
                    val center = mapView.mapCenter
                    previewCenterGeo = GeoPoint(center.latitude, center.longitude)
                }
                return false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        mapView.addMapListener(mapListener)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.removeMapListener(mapListener)
            val center = mapView.mapCenter
            val (wgsLat, wgsLon) = CopyRouteTileSources.mapGeoPointToWgs84(
                GeoPoint(center.latitude, center.longitude),
                currentTileOptionState
            )
            currentSaveCameraState(wgsLat, wgsLon, mapView.zoomLevelDouble)
            mapContainer.removeView(mapView)
            mapView.onDetach()
        }
    }

    // One-time silent auto locate on entry when permission granted and no target position exists
    LaunchedEffect(hasLocationPermission) {
        if (hasLocationPermission &&
            virtualLocation?.active != true &&
            staticPin == null &&
            savedCameraCenterWgs84 == null
        ) {
            onAutoLocateIfNeeded()
        }
    }

    // Animate to real device location when locatePulse increments
    var lastHandledPulse by remember { mutableIntStateOf(locatePulse) }
    LaunchedEffect(locatePulse) {
        if (locatePulse > lastHandledPulse && realLocation != null) {
            lastHandledPulse = locatePulse
            val target = CopyRouteTileSources.wgs84ToMapGeoPoint(
                realLocation.wgs84Lat,
                realLocation.wgs84Lon,
                tileOption
            )
            if (mapView.zoomLevelDouble < 16.0) {
                mapView.controller.setZoom(16.0)
            }
            mapView.controller.animateTo(target)
        }
    }

    // Observe locate status snackbar messages
    LaunchedEffect(locateMessage) {
        val msg = locateMessage ?: return@LaunchedEffect
        onConsumeLocateMessage()
        snackbarHostState.showSnackbar(msg)
    }

    val realLocationDrawable = remember(context) { createRealLocationDrawable(context) }
    val virtualMarkerDrawable = remember(context) { createVirtualBeaconDrawable(context, isMoving = true) }
    val pinMarkerDrawable = remember(context) { createVirtualBeaconDrawable(context, isMoving = false) }
    val waypointMarkerCache = remember(context) { mutableMapOf<Int, BitmapDrawable>() }
    val previewPolyline = remember(mapView) {
        Polyline(mapView).apply {
            outlinePaint.color = BuugooColors.Accent.copy(alpha = 0.55f).toArgb()
            outlinePaint.strokeWidth = 7f
            outlinePaint.pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
            infoWindow = null
            setOnClickListener { _, _, _ -> false }
        }
    }

    // Update map overlays cleanly whenever visible and mode, route, recording, drawn points, location, or tile changes
    LaunchedEffect(
        isTabVisible,
        tileOption,
        editorMode,
        drawInputMode,
        recordingState.points,
        drawnPoints,
        activeRouteDetail,
        virtualLocation,
        staticPin,
        realLocation
    ) {
        if (!isTabVisible) return@LaunchedEffect
        mapView.overlays.clear()

        // 1. Tap / long-press receiver
        mapView.overlays.add(
            MapEventsOverlay(object : MapEventsReceiver {
                override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                    if (currentModeState == MapEditorMode.HAND_DRAW &&
                        currentDrawInputModeState == HandDrawInputMode.TAP
                    ) {
                        val (wgsLat, wgsLon) = CopyRouteTileSources.mapGeoPointToWgs84(p, currentTileOptionState)
                        currentAddDrawnPoint(wgsLat, wgsLon)
                        return true
                    }
                    return false
                }

                override fun longPressHelper(p: GeoPoint): Boolean {
                    if (currentModeState != MapEditorMode.FIELD_RECORD) {
                        return false
                    }
                    val (wgsLat, wgsLon) = CopyRouteTileSources.mapGeoPointToWgs84(p, currentTileOptionState)
                    currentSetStaticPin(wgsLat, wgsLon)
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            "已设置静态虚拟坐标：${FormatUtils.formatCoord(wgsLat, wgsLon)}"
                        )
                    }
                    return true
                }
            })
        )

        if (editorMode == MapEditorMode.FIELD_RECORD) {
            // 2. Active playback route polyline (muted olive)
            activeRouteDetail?.points?.takeIf { it.size >= 2 }?.let { pts ->
                val poly = Polyline(mapView).apply {
                    outlinePaint.color = BuugooColors.Accent.copy(alpha = 0.55f).toArgb()
                    outlinePaint.strokeWidth = 8f
                    infoWindow = null
                    setOnClickListener { _, _, _ -> false }
                    setPoints(pts.map { CopyRouteTileSources.wgs84ToMapGeoPoint(it.lat, it.lon, tileOption) })
                }
                mapView.overlays.add(poly)
            }

            // 3. Field recording polyline (ink)
            if (recordingState.points.size >= 2) {
                val poly = Polyline(mapView).apply {
                    outlinePaint.color = BuugooColors.Ink.toArgb()
                    outlinePaint.strokeWidth = 9f
                    infoWindow = null
                    setOnClickListener { _, _, _ -> false }
                    setPoints(
                        recordingState.points.map {
                            CopyRouteTileSources.wgs84ToMapGeoPoint(it.lat, it.lon, tileOption)
                        }
                    )
                }
                mapView.overlays.add(poly)
            }
        } else {
            // 4. Hand-drawn polyline, crosshair rubber-band preview, and draggable numbered waypoints
            if (drawnPoints.isNotEmpty()) {
                if (drawnPoints.size >= 2) {
                    val poly = Polyline(mapView).apply {
                        outlinePaint.color = BuugooColors.AccentActive.toArgb()
                        outlinePaint.strokeWidth = 9f
                        infoWindow = null
                        setOnClickListener { _, _, _ -> false }
                        setPoints(
                            drawnPoints.map {
                                CopyRouteTileSources.wgs84ToMapGeoPoint(it.lat, it.lon, tileOption)
                            }
                        )
                    }
                    mapView.overlays.add(poly)
                }

                if (drawInputMode == HandDrawInputMode.CROSSHAIR) {
                    val center = mapView.mapCenter
                    val centerGeo = previewCenterGeo ?: GeoPoint(center.latitude, center.longitude)
                    previewCenterGeo = centerGeo
                    val lastPt = drawnPoints.last()
                    val lastGeo = CopyRouteTileSources.wgs84ToMapGeoPoint(lastPt.lat, lastPt.lon, tileOption)
                    previewPolyline.setPoints(listOf(lastGeo, centerGeo))
                    mapView.overlays.add(previewPolyline)
                }

                drawnPoints.forEachIndexed { idx, pt ->
                    val marker = Marker(mapView).apply {
                        position = CopyRouteTileSources.wgs84ToMapGeoPoint(pt.lat, pt.lon, tileOption)
                        icon = getOrCreateNumberedWaypointDrawable(context, waypointMarkerCache, idx)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        infoWindow = null
                        setOnMarkerClickListener { _, _ -> false }
                        isDraggable = true
                        setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
                            override fun onMarkerDragStart(marker: Marker) = Unit

                            override fun onMarkerDrag(marker: Marker) = Unit

                            override fun onMarkerDragEnd(marker: Marker) {
                                val (wgsLat, wgsLon) = CopyRouteTileSources.mapGeoPointToWgs84(
                                    marker.position,
                                    currentTileOptionState
                                )
                                currentUpdateDrawnPoint(idx, wgsLat, wgsLon)
                            }
                        })
                    }
                    mapView.overlays.add(marker)
                }
            }
        }

        // 5. Real device location blue/info marker (subtle, non-interactive in both modes)
        if (realLocation != null) {
            val marker = Marker(mapView).apply {
                position = CopyRouteTileSources.wgs84ToMapGeoPoint(
                    realLocation.wgs84Lat,
                    realLocation.wgs84Lon,
                    tileOption
                )
                icon = realLocationDrawable
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                infoWindow = null
                setOnMarkerClickListener { _, _ -> false }
            }
            mapView.overlays.add(marker)
        }

        // 6. Static pin or active virtual location marker (only in FIELD_RECORD mode)
        if (editorMode == MapEditorMode.FIELD_RECORD) {
            if (virtualLocation != null && virtualLocation.active) {
                val (lat, lon) = virtualLocation.latLonFor(tileOption.mapCoordSystem)
                val isMoving = virtualLocation.source == VirtualSource.PLAYBACK && virtualLocation.speedMps > 0.2f
                val marker = Marker(mapView).apply {
                    position = GeoPoint(lat, lon)
                    icon = if (isMoving) virtualMarkerDrawable else pinMarkerDrawable
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    rotation = if (isMoving) virtualLocation.bearingDeg else 0f
                    infoWindow = null
                    setOnMarkerClickListener { _, _ -> false }
                }
                mapView.overlays.add(marker)
            } else if (staticPin != null) {
                val marker = Marker(mapView).apply {
                    position = CopyRouteTileSources.wgs84ToMapGeoPoint(staticPin.lat, staticPin.lon, tileOption)
                    icon = pinMarkerDrawable
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    infoWindow = null
                    setOnMarkerClickListener { _, _ -> false }
                }
                mapView.overlays.add(marker)
            }
        }

        mapView.invalidate()
    }

    // Update dashed rubber-band preview smoothly during pan/zoom without rebuilding all overlays
    LaunchedEffect(isTabVisible, previewCenterGeo, editorMode, drawInputMode, drawnPoints, tileOption) {
        if (!isTabVisible) return@LaunchedEffect
        if (editorMode == MapEditorMode.HAND_DRAW &&
            drawInputMode == HandDrawInputMode.CROSSHAIR &&
            drawnPoints.isNotEmpty()
        ) {
            val centerGeo = previewCenterGeo ?: GeoPoint(
                mapView.mapCenter.latitude,
                mapView.mapCenter.longitude
            )
            val lastPt = drawnPoints.last()
            val lastGeo = CopyRouteTileSources.wgs84ToMapGeoPoint(lastPt.lat, lastPt.lon, tileOption)
            previewPolyline.setPoints(listOf(lastGeo, centerGeo))
            mapView.invalidate()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = BuugooColors.Canvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { BuugooSnackbarHost(hostState = snackbarHostState) },
        topBar = {
            CopyRouteTopBar(
                eyebrow = "ROUTE RECORDER",
                title = "地图与轨迹",
                actions = {
                    Box {
                        BuugooOutlineButton(
                            text = tileOption.label,
                            icon = Icons.Rounded.Layers,
                            onClick = { tileMenuExpanded = true },
                            height = 36.dp
                        )
                        DropdownMenu(
                            expanded = tileMenuExpanded,
                            onDismissRequest = { tileMenuExpanded = false },
                            shape = RoundedCornerShape(16.dp),
                            containerColor = BuugooColors.SurfaceContainerLowest
                        ) {
                            MapTileSourceOption.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = option.label,
                                                color = if (option == tileOption) BuugooColors.Accent else BuugooColors.Ink,
                                                fontWeight = if (option == tileOption) FontWeight.Medium else FontWeight.Normal
                                            )
                                            BuugooBadgePill(
                                                text = if (option.usesGcj02) "GCJ-02" else "WGS-84",
                                                monospace = true
                                            )
                                        }
                                    },
                                    onClick = {
                                        tileMenuExpanded = false
                                        onSelectTileSource(option.id)
                                    }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Mode switch bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(1f)
                    .background(BuugooColors.Canvas)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BuugooSegmentedSwitch(
                    options = listOf(
                        MapEditorMode.FIELD_RECORD to "实地录制",
                        MapEditorMode.HAND_DRAW to "地图手绘"
                    ),
                    selected = editorMode,
                    onSelect = onSelectEditorMode
                )
            }

            // Map viewport
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .zIndex(0f)
            ) {
                AndroidView(
                    factory = { mapContainer },
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                )

                // Touch-transparent center crosshair precision reticle
                if (editorMode == MapEditorMode.HAND_DRAW && drawInputMode == HandDrawInputMode.CROSSHAIR) {
                    ComposeCanvas(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(48.dp)
                    ) {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val ringRadius = 10.dp.toPx()
                        val dotRadius = 2.5.dp.toPx()
                        val tickInner = 13.dp.toPx()
                        val tickOuter = 21.dp.toPx()
                        val tickStroke = 1.8.dp.toPx()

                        drawLine(
                            color = BuugooColors.Ink,
                            start = Offset(cx - tickOuter, cy),
                            end = Offset(cx - tickInner, cy),
                            strokeWidth = tickStroke,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = BuugooColors.Ink,
                            start = Offset(cx + tickInner, cy),
                            end = Offset(cx + tickOuter, cy),
                            strokeWidth = tickStroke,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = BuugooColors.Ink,
                            start = Offset(cx, cy - tickOuter),
                            end = Offset(cx, cy - tickInner),
                            strokeWidth = tickStroke,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = BuugooColors.Ink,
                            start = Offset(cx, cy + tickInner),
                            end = Offset(cx, cy + tickOuter),
                            strokeWidth = tickStroke,
                            cap = StrokeCap.Round
                        )

                        drawCircle(
                            color = BuugooColors.Accent,
                            radius = ringRadius,
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.8.dp.toPx())
                        )

                        drawCircle(
                            color = BuugooColors.Accent,
                            radius = dotRadius,
                            center = Offset(cx, cy)
                        )
                    }
                }

                // Top-left map hint pill
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val previewSegmentMeters = if (
                        editorMode == MapEditorMode.HAND_DRAW &&
                        drawInputMode == HandDrawInputMode.CROSSHAIR &&
                        drawnPoints.isNotEmpty()
                    ) {
                        val centerGeo = previewCenterGeo ?: GeoPoint(
                            mapView.mapCenter.latitude,
                            mapView.mapCenter.longitude
                        )
                        val (cLat, cLon) = CopyRouteTileSources.mapGeoPointToWgs84(centerGeo, tileOption)
                        GeoMath.haversineMeters(
                            drawnPoints.last().lat,
                            drawnPoints.last().lon,
                            cLat,
                            cLon
                        )
                    } else {
                        null
                    }
                    val statusLabel = when {
                        editorMode == MapEditorMode.HAND_DRAW && drawInputMode == HandDrawInputMode.CROSSHAIR -> {
                            val base = "移动地图对准准星打点 · 长按航点可拖动"
                            if (previewSegmentMeters != null) {
                                "$base · 下段 +${FormatUtils.formatDistance(previewSegmentMeters)}"
                            } else {
                                base
                            }
                        }
                        editorMode == MapEditorMode.HAND_DRAW && drawInputMode == HandDrawInputMode.TAP ->
                            "轻触地图添加航点 · 长按航点可拖动"
                        playbackSnapshot.status == PlaybackStatus.PLAYING -> "模拟运行中"
                        recordingState.isRecording && !recordingState.isPaused -> "GPS 录制中"
                        recordingState.isRecording && recordingState.isPaused -> "录制已暂停"
                        else -> "长按地图可设定静态虚拟坐标"
                    }
                    SurfacePill(
                        text = statusLabel,
                        active = editorMode == MapEditorMode.HAND_DRAW ||
                            playbackSnapshot.status == PlaybackStatus.PLAYING ||
                            recordingState.isRecording
                    )
                }

                // Right floating map controls
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (virtualLocation?.active == true) {
                        MapControlButton(
                            icon = Icons.Rounded.Navigation,
                            contentDescription = "定位到模拟位置",
                            iconTint = BuugooColors.Accent,
                            onClick = {
                                val (lat, lon) = virtualLocation.latLonFor(tileOption.mapCoordSystem)
                                mapView.controller.animateTo(GeoPoint(lat, lon))
                            }
                        )
                    }
                    MapControlButton(
                        icon = Icons.Rounded.MyLocation,
                        contentDescription = "定位到当前位置",
                        isLoading = isLocating,
                        onClick = {
                            if (!hasLocationPermission) {
                                onRequestLocationPermission()
                                scope.launch {
                                    snackbarHostState.showSnackbar("请先授予位置权限以获取当前位置")
                                }
                            } else {
                                onLocateRealDevice()
                            }
                        }
                    )
                    MapControlButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "放大",
                        onClick = { mapView.controller.zoomIn() }
                    )
                    MapControlButton(
                        icon = Icons.Rounded.Remove,
                        contentDescription = "缩小",
                        onClick = { mapView.controller.zoomOut() }
                    )
                }
            }

            // Bottom control card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(1f)
                    .background(BuugooColors.Canvas)
                    .padding(12.dp)
            ) {
                if (editorMode == MapEditorMode.FIELD_RECORD) {
                    FieldRecordControlCard(
                        recordingState = recordingState,
                        hasLocationPermission = hasLocationPermission,
                        onRequestPermission = onRequestLocationPermission,
                        onStart = onStartRecording,
                        onPause = onPauseRecording,
                        onResume = onResumeRecording,
                        onStopAndSave = {
                            saveDialogForDraw = false
                            routeNameInput = defaultRouteName("实地轨迹")
                            routeDescInput = ""
                            showSaveDialog = true
                        },
                        onDiscard = onDiscardRecording
                    )
                } else {
                    HandDrawControlCard(
                        points = drawnPoints,
                        drawInputMode = drawInputMode,
                        onSelectDrawInputMode = onSelectDrawInputMode,
                        onAddCenterPoint = {
                            val center = mapView.mapCenter
                            val (wgsLat, wgsLon) = CopyRouteTileSources.mapGeoPointToWgs84(
                                GeoPoint(center.latitude, center.longitude),
                                tileOption
                            )
                            onAddDrawnPoint(wgsLat, wgsLon)
                        },
                        onUndo = onUndoDrawnPoint,
                        onCloseLoop = onCloseDrawnLoop,
                        onClear = onClearDrawnPoints,
                        onSave = {
                            saveDialogForDraw = true
                            routeNameInput = defaultRouteName("手绘路线")
                            routeDescInput = ""
                            showSaveDialog = true
                        }
                    )
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            shape = RoundedCornerShape(28.dp),
            containerColor = BuugooColors.Canvas,
            titleContentColor = BuugooColors.Ink,
            textContentColor = BuugooColors.TextSecondary,
            title = {
                Text(
                    text = if (saveDialogForDraw) "保存手绘路线" else "保存录制轨迹",
                    style = BuugooType.SectionSerif
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BuugooTextField(
                        value = routeNameInput,
                        onValueChange = { routeNameInput = it },
                        label = "路线名称",
                        placeholder = "输入路线名称"
                    )
                    BuugooTextField(
                        value = routeDescInput,
                        onValueChange = { routeDescInput = it },
                        label = "备注说明（可选）",
                        placeholder = "例如：园区日常通勤"
                    )
                }
            },
            confirmButton = {
                BuugooPrimaryButton(
                    text = "保存路线",
                    onClick = {
                        val finalName = routeNameInput.trim().ifEmpty {
                            defaultRouteName(if (saveDialogForDraw) "手绘路线" else "实地轨迹")
                        }
                        val finalDesc = routeDescInput.trim()
                        if (saveDialogForDraw) {
                            onSaveDrawnRoute(finalName, finalDesc, drawnPoints)
                            onClearDrawnPoints()
                            scope.launch { snackbarHostState.showSnackbar("已保存手绘路线：$finalName") }
                        } else {
                            onStopAndSaveRecording(finalName, finalDesc)
                            scope.launch { snackbarHostState.showSnackbar("已保存录制轨迹：$finalName") }
                        }
                        showSaveDialog = false
                    },
                    height = 36.dp
                )
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text(text = "取消", color = BuugooColors.TextSecondary)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FieldRecordControlCard(
    recordingState: RecordingState,
    hasLocationPermission: Boolean,
    onRequestPermission: () -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStopAndSave: () -> Unit,
    onDiscard: () -> Unit
) {
    BuugooCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "实地 GPS 轨迹录制",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = BuugooColors.Ink
            )
            BuugooChipNote(
                text = when {
                    recordingState.isRecording && !recordingState.isPaused -> "采集中"
                    recordingState.isRecording && recordingState.isPaused -> "已暂停"
                    else -> "待命"
                },
                active = recordingState.isRecording && !recordingState.isPaused,
                leadingDot = true
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Monospace telemetry row
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val accText = recordingState.lastPoint?.let {
                String.format(Locale.US, "±%.1fm", it.accuracy)
            } ?: "--"
            TelemetryItem(label = "精度", value = accText)
            TelemetryItem(label = "距离", value = FormatUtils.formatDistance(recordingState.totalDistanceMeters))
            TelemetryItem(label = "航点", value = "${recordingState.pointCount}")
            TelemetryItem(label = "时长", value = FormatUtils.formatDuration(recordingState.durationMs))
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (!hasLocationPermission) {
            BuugooPrimaryButton(
                text = "授予位置权限以开始录制",
                onClick = onRequestPermission,
                modifier = Modifier.fillMaxWidth()
            )
        } else if (!recordingState.isRecording) {
            BuugooPrimaryButton(
                text = "开始实地录制",
                icon = Icons.Rounded.PlayArrow,
                onClick = onStart,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (recordingState.isPaused) {
                    BuugooOutlineButton(
                        text = "继续",
                        icon = Icons.Rounded.PlayArrow,
                        onClick = onResume,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    BuugooOutlineButton(
                        text = "暂停",
                        icon = Icons.Rounded.Pause,
                        onClick = onPause,
                        modifier = Modifier.weight(1f)
                    )
                }
                BuugooPrimaryButton(
                    text = "结束并保存",
                    icon = Icons.Rounded.Stop,
                    onClick = onStopAndSave,
                    enabled = recordingState.pointCount >= 1,
                    modifier = Modifier.weight(1.3f)
                )
                BuugooDangerButton(
                    text = "丢弃",
                    onClick = onDiscard
                )
            }
        }
    }
}

@Composable
private fun HandDrawControlCard(
    points: List<RoutePoint>,
    drawInputMode: HandDrawInputMode,
    onSelectDrawInputMode: (HandDrawInputMode) -> Unit,
    onAddCenterPoint: () -> Unit,
    onUndo: () -> Unit,
    onCloseLoop: () -> Unit,
    onClear: () -> Unit,
    onSave: () -> Unit
) {
    val totalDistance = remember(points) { GeoMath.totalDistanceMeters(points) }
    val canCloseLoop = remember(points) {
        points.size >= 3 &&
            GeoMath.haversineMeters(
                points.first().lat,
                points.first().lon,
                points.last().lat,
                points.last().lon
            ) > 2.0
    }
    val compactPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)

    BuugooCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "地图手绘航点",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = BuugooColors.Ink
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${points.size} 个航点 · ${FormatUtils.formatDistance(totalDistance)}",
                    style = BuugooType.MonoMuted
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            BuugooSegmentedSwitch(
                options = listOf(
                    HandDrawInputMode.CROSSHAIR to "准星",
                    HandDrawInputMode.TAP to "点击"
                ),
                selected = drawInputMode,
                onSelect = onSelectDrawInputMode,
                modifier = Modifier.width(120.dp)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (drawInputMode == HandDrawInputMode.CROSSHAIR) {
            BuugooPrimaryButton(
                text = "添加中心航点",
                icon = Icons.Rounded.Add,
                onClick = onAddCenterPoint,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BuugooOutlineButton(
                    text = "撤销",
                    onClick = onUndo,
                    enabled = points.isNotEmpty(),
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f)
                )
                BuugooOutlineButton(
                    text = "闭合",
                    onClick = onCloseLoop,
                    enabled = canCloseLoop,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f)
                )
                BuugooOutlineButton(
                    text = "清空",
                    onClick = onClear,
                    enabled = points.isNotEmpty(),
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f)
                )
                BuugooOutlineButton(
                    text = "保存",
                    onClick = onSave,
                    enabled = points.size >= 2,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BuugooOutlineButton(
                    text = "撤销",
                    onClick = onUndo,
                    enabled = points.isNotEmpty(),
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f)
                )
                BuugooOutlineButton(
                    text = "闭合",
                    onClick = onCloseLoop,
                    enabled = canCloseLoop,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f)
                )
                BuugooOutlineButton(
                    text = "清空",
                    onClick = onClear,
                    enabled = points.isNotEmpty(),
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f)
                )
                BuugooPrimaryButton(
                    text = "保存",
                    onClick = onSave,
                    enabled = points.size >= 2,
                    height = 40.dp,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun TelemetryItem(label: String, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(text = label, fontSize = 11.sp, color = BuugooColors.Muted)
        Text(text = value, style = BuugooType.MonoData)
    }
}

@Composable
private fun SurfacePill(text: String, active: Boolean) {
    Row(
        modifier = Modifier
            .shadow(3.dp, RoundedCornerShape(999.dp))
            .clip(RoundedCornerShape(999.dp))
            .background(BuugooColors.SurfaceContainerLowest)
            .border(1.dp, BuugooColors.OutlineVariant, RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (active) BuugooColors.Accent else BuugooColors.Muted)
        )
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = BuugooColors.Ink
        )
    }
}

@Composable
private fun MapControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    iconTint: Color = BuugooColors.Ink,
    isLoading: Boolean = false
) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .shadow(3.dp, CircleShape)
            .clip(CircleShape)
            .background(BuugooColors.SurfaceContainerLowest)
            .border(1.dp, BuugooColors.OutlineVariant, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = BuugooColors.Accent
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun defaultRouteName(prefix: String): String {
    val stamp = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())
    return "$prefix $stamp"
}

private fun createRealLocationDrawable(context: Context): BitmapDrawable {
    val sizePx = 56
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = sizePx / 2f
    val cy = sizePx / 2f

    // Translucent info halo
    val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BuugooColors.Info.copy(alpha = 0.22f).toArgb()
    }
    canvas.drawCircle(cx, cy, 24f, haloPaint)

    // Crisp white ring
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BuugooColors.Surface.toArgb()
    }
    canvas.drawCircle(cx, cy, 15f, ringPaint)

    // Info blue core
    val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BuugooColors.Info.toArgb()
    }
    canvas.drawCircle(cx, cy, 11f, corePaint)

    return BitmapDrawable(context.resources, bmp)
}

private fun createVirtualBeaconDrawable(context: Context, isMoving: Boolean): BitmapDrawable {
    val sizePx = 72
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = sizePx / 2f
    val cy = sizePx / 2f

    // Soft outer halo
    val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BuugooColors.AccentTint.toArgb()
        alpha = 180
    }
    canvas.drawCircle(cx, cy, 30f, haloPaint)

    // Crisp white ring
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BuugooColors.Surface.toArgb()
    }
    canvas.drawCircle(cx, cy, 20f, ringPaint)

    // Olive core
    val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BuugooColors.Accent.toArgb()
    }
    canvas.drawCircle(cx, cy, 15f, corePaint)

    if (isMoving) {
        // Directional bearing arrow pointing North (0 deg)
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BuugooColors.Ink.toArgb()
            style = Paint.Style.FILL
        }
        val path = Path().apply {
            moveTo(cx, 3f)
            lineTo(cx - 8f, 18f)
            lineTo(cx, 14f)
            lineTo(cx + 8f, 18f)
            close()
        }
        canvas.drawPath(path, arrowPaint)
    }

    return BitmapDrawable(context.resources, bmp)
}

private fun getOrCreateNumberedWaypointDrawable(
    context: Context,
    cache: MutableMap<Int, BitmapDrawable>,
    index: Int
): BitmapDrawable {
    return cache.getOrPut(index) {
        createNumberedWaypointDrawable(context, index)
    }
}

private fun createNumberedWaypointDrawable(context: Context, index: Int): BitmapDrawable {
    val density = context.resources.displayMetrics.density.coerceAtLeast(1.5f)
    val sizePx = (28f * density).toInt().coerceAtLeast(56)
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = sizePx / 2f
    val cy = sizePx / 2f

    // Subtle outer hairline for contrast over bright map tiles
    val shadowRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BuugooColors.Ink.copy(alpha = 0.18f).toArgb()
    }
    canvas.drawCircle(cx, cy, 12.6f * density, shadowRingPaint)

    // Crisp white ring
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BuugooColors.Surface.toArgb()
    }
    canvas.drawCircle(cx, cy, 11.8f * density, borderPaint)

    // Olive #5B7A4A for start ("起"), Ink #141413 for subsequent waypoints
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (index == 0) BuugooColors.Accent.toArgb() else BuugooColors.Ink.toArgb()
    }
    canvas.drawCircle(cx, cy, 9.8f * density, fillPaint)

    val label = if (index == 0) "起" else "${index + 1}"
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BuugooColors.Surface.toArgb()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = when {
            label.length >= 3 -> 8.5f * density
            index == 0 -> 10.5f * density
            else -> 11f * density
        }
    }
    val baselineY = cy - (textPaint.fontMetrics.ascent + textPaint.fontMetrics.descent) / 2f
    canvas.drawText(label, cx, baselineY, textPaint)

    return BitmapDrawable(context.resources, bmp)
}
