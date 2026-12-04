package com.copyroute.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.copyroute.app.data.io.RouteSerializer
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.LoopMode
import com.copyroute.app.model.PlaybackConfig
import com.copyroute.app.model.PlaybackSnapshot
import com.copyroute.app.model.PlaybackStatus
import com.copyroute.app.model.RouteSummary
import com.copyroute.app.ui.components.BuugooBadgePill
import com.copyroute.app.ui.components.BuugooCard
import com.copyroute.app.ui.components.BuugooChipNote
import com.copyroute.app.ui.components.BuugooCompactIconButton
import com.copyroute.app.ui.components.BuugooDivider
import com.copyroute.app.ui.components.BuugooOutlineButton
import com.copyroute.app.ui.components.BuugooPrimaryButton
import com.copyroute.app.ui.components.BuugooProgressBar
import com.copyroute.app.ui.components.BuugooSegmentedSwitch
import com.copyroute.app.ui.components.BuugooSnackbarHost
import com.copyroute.app.ui.components.BuugooTextField
import com.copyroute.app.ui.components.CopyRouteTopBar
import com.copyroute.app.ui.components.FormatUtils
import com.copyroute.app.ui.components.PlaybackConfigBottomSheet
import com.copyroute.app.ui.theme.BuugooColors
import com.copyroute.app.ui.theme.BuugooType
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutesScreen(
    routes: List<RouteSummary>,
    activeRouteId: Long?,
    playbackSnapshot: PlaybackSnapshot,
    playbackConfig: PlaybackConfig,
    defaultCoordSystem: CoordinateSystem,
    onImportContent: suspend (String, String) -> Result<String>,
    onImportText: suspend (rawText: String, customName: String, inputCoordSystem: CoordinateSystem) -> Result<String> = { _, _, _ ->
        Result.failure(IllegalStateException("未绑定导入处理器"))
    },
    onExportGpx: suspend (Long) -> String?,
    onExportJson: suspend (Long) -> String?,
    onRenameRoute: (Long, String) -> Unit,
    onDuplicateRoute: (Long) -> Unit,
    onDeleteRoute: (Long) -> Unit,
    onStartPlaybackAndOpenBrowser: (Long, PlaybackConfig, CoordinateSystem) -> Unit,
    onStartPlaybackOnly: (Long, PlaybackConfig, CoordinateSystem) -> Unit,
    onNavigateToMapRecord: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var importMenuExpanded by remember { mutableStateOf(false) }
    var showPasteSheet by remember { mutableStateOf(false) }
    var routeForSheet by remember { mutableStateOf<RouteSummary?>(null) }
    var routeForRename by remember { mutableStateOf<RouteSummary?>(null) }
    var renameText by remember { mutableStateOf("") }
    var routeForDelete by remember { mutableStateOf<RouteSummary?>(null) }
    var pendingExport by remember { mutableStateOf<Pair<Long, Boolean>?>(null) } // (routeId, isGpx)

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val content = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (content.isNullOrBlank()) {
                snackbarHostState.showSnackbar("无法读取所选文件内容")
                return@launch
            }
            val displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "导入路线"
            val result = onImportContent(content, displayName)
            result.onSuccess { name ->
                snackbarHostState.showSnackbar("已导入路线：$name")
            }.onFailure { err ->
                snackbarHostState.showSnackbar("导入失败：${err.message ?: "格式不支持"}")
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        val exportTarget = pendingExport
        pendingExport = null
        if (uri == null || exportTarget == null) return@rememberLauncherForActivityResult
        val (routeId, isGpx) = exportTarget
        scope.launch {
            val text = if (isGpx) onExportGpx(routeId) else onExportJson(routeId)
            if (text == null) {
                snackbarHostState.showSnackbar("导出失败：未找到路线数据")
                return@launch
            }
            val writeOk = runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(text)
                }
            }.isSuccess
            snackbarHostState.showSnackbar(
                if (writeOk) "路线已导出" else "写入文件失败"
            )
        }
    }

    fun copyRouteText(routeId: Long, isGpx: Boolean) {
        scope.launch {
            val text = if (isGpx) onExportGpx(routeId) else onExportJson(routeId)
            if (text == null) {
                snackbarHostState.showSnackbar("导出失败：未找到路线数据")
                return@launch
            }
            val copied = copyTextToClipboard(context, text)
            if (copied) {
                snackbarHostState.showSnackbar(
                    if (isGpx) "已复制 GPX 文本到剪贴板" else "已复制 JSON 文本到剪贴板"
                )
            } else {
                snackbarHostState.showSnackbar("无法访问系统剪贴板")
            }
        }
    }

    val topHeaderPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 66.dp

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = BuugooColors.Canvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { BuugooSnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (routes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = topHeaderPadding,
                            start = 16.dp,
                            end = 16.dp,
                            bottom = 16.dp
                        ),
                    contentAlignment = Alignment.TopCenter
                ) {
                    BuugooCard(contentPadding = PaddingValues(24.dp)) {
                        Text(
                            text = "尚无已保存路线",
                            style = BuugooType.SectionSerif
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "你可以在地图页实地录制轨迹、手绘航点，或直接粘贴 QQ、微信收到的轨迹文本与路线文件。",
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = BuugooColors.TextSecondary
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            BuugooPrimaryButton(
                                text = "前往地图录制",
                                onClick = onNavigateToMapRecord
                            )
                            BuugooOutlineButton(
                                text = "粘贴纯文本导入",
                                icon = Icons.Rounded.ContentPaste,
                                onClick = { showPasteSheet = true },
                                height = 42.dp
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = topHeaderPadding,
                        start = 16.dp,
                        end = 16.dp,
                        bottom = 16.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(routes, key = { it.id }) { route ->
                        val isCurrent = route.id == activeRouteId || route.id == playbackSnapshot.routeId
                        val isPlaying = isCurrent && playbackSnapshot.status == PlaybackStatus.PLAYING
                        val isPaused = isCurrent && playbackSnapshot.status == PlaybackStatus.PAUSED

                        RouteLibraryCard(
                            route = route,
                            isCurrent = isCurrent,
                            isPlaying = isPlaying,
                            isPaused = isPaused,
                            progress = if (isCurrent) playbackSnapshot.progressFraction else 0f,
                            activeLoopMode = if (isCurrent) playbackConfig.loopMode else null,
                            onConfigureAndPlay = { routeForSheet = route },
                            onRename = {
                                renameText = route.name
                                routeForRename = route
                            },
                            onDuplicate = {
                                onDuplicateRoute(route.id)
                                scope.launch { snackbarHostState.showSnackbar("已创建路线副本") }
                            },
                            onCopyJsonText = { copyRouteText(route.id, isGpx = false) },
                            onCopyGpxText = { copyRouteText(route.id, isGpx = true) },
                            onExportGpx = {
                                pendingExport = route.id to true
                                exportLauncher.launch("${safeFileName(route.name)}.gpx")
                            },
                            onExportJson = {
                                pendingExport = route.id to false
                                exportLauncher.launch("${safeFileName(route.name)}.json")
                            },
                            onDelete = { routeForDelete = route }
                        )
                    }
                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
            }

            CopyRouteTopBar(
                eyebrow = "ROUTE LIBRARY",
                title = "路线库",
                overlayFade = true,
                modifier = Modifier.align(Alignment.TopCenter),
                actions = {
                    Box {
                        BuugooOutlineButton(
                            text = "导入",
                            icon = Icons.Rounded.FileUpload,
                            onClick = { importMenuExpanded = true },
                            height = 36.dp
                        )
                        DropdownMenu(
                            expanded = importMenuExpanded,
                            onDismissRequest = { importMenuExpanded = false },
                            shape = RoundedCornerShape(16.dp),
                            containerColor = BuugooColors.SurfaceContainerLowest
                        ) {
                            DropdownMenuItem(
                                text = { Text("粘贴纯文本导入", color = BuugooColors.Ink) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentPaste,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    importMenuExpanded = false
                                    showPasteSheet = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("从文件导入 (GPX / JSON)", color = BuugooColors.Ink) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    importMenuExpanded = false
                                    importLauncher.launch(
                                        arrayOf(
                                            "application/gpx+xml",
                                            "application/xml",
                                            "text/xml",
                                            "application/json",
                                            "text/plain",
                                            "*/*"
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
            )
        }
    }

    if (showPasteSheet) {
        PasteImportBottomSheet(
            initialCoordSystem = defaultCoordSystem,
            onDismiss = { showPasteSheet = false },
            onConfirmImport = { rawText, customName, coordSystem ->
                onImportText(rawText, customName, coordSystem)
            },
            onImportSuccess = { summaryMsg ->
                showPasteSheet = false
                scope.launch {
                    snackbarHostState.showSnackbar("已导入路线：$summaryMsg")
                }
            }
        )
    }

    routeForSheet?.let { selected ->
        PlaybackConfigBottomSheet(
            route = selected,
            initialConfig = playbackConfig,
            defaultCoordSystem = defaultCoordSystem,
            onDismiss = { routeForSheet = null },
            onStartPlaybackAndOpenBrowser = { config, coord ->
                routeForSheet = null
                onStartPlaybackAndOpenBrowser(selected.id, config, coord)
            },
            onApplyConfigOnly = { config, coord ->
                routeForSheet = null
                onStartPlaybackOnly(selected.id, config, coord)
                scope.launch {
                    snackbarHostState.showSnackbar("已启动模拟：${selected.name}")
                }
            }
        )
    }

    routeForRename?.let { target ->
        AlertDialog(
            onDismissRequest = { routeForRename = null },
            shape = RoundedCornerShape(28.dp),
            containerColor = BuugooColors.Canvas,
            titleContentColor = BuugooColors.Ink,
            textContentColor = BuugooColors.TextSecondary,
            title = { Text(text = "重命名路线", style = BuugooType.SectionSerif) },
            text = {
                BuugooTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    placeholder = "输入新的路线名称"
                )
            },
            confirmButton = {
                BuugooPrimaryButton(
                    text = "保存",
                    onClick = {
                        val clean = renameText.trim()
                        if (clean.isNotEmpty()) {
                            onRenameRoute(target.id, clean)
                        }
                        routeForRename = null
                    },
                    height = 36.dp
                )
            },
            dismissButton = {
                TextButton(onClick = { routeForRename = null }) {
                    Text(text = "取消", color = BuugooColors.TextSecondary)
                }
            }
        )
    }

    routeForDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { routeForDelete = null },
            shape = RoundedCornerShape(28.dp),
            containerColor = BuugooColors.Canvas,
            titleContentColor = BuugooColors.Ink,
            textContentColor = BuugooColors.TextSecondary,
            title = { Text(text = "删除路线", style = BuugooType.SectionSerif) },
            text = {
                Text(
                    text = "确认删除“${target.name}”及其全部航点记录吗。此操作不可撤销。",
                    fontSize = 14.sp,
                    color = BuugooColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteRoute(target.id)
                        routeForDelete = null
                    }
                ) {
                    Text(text = "确认删除", color = BuugooColors.Danger, fontWeight = FontWeight.Medium)
                }
            },
            dismissButton = {
                TextButton(onClick = { routeForDelete = null }) {
                    Text(text = "取消", color = BuugooColors.TextSecondary)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PasteImportBottomSheet(
    initialCoordSystem: CoordinateSystem,
    onDismiss: () -> Unit,
    onConfirmImport: suspend (String, String, CoordinateSystem) -> Result<String>,
    onImportSuccess: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var rawText by remember { mutableStateOf("") }
    var nameInput by remember { mutableStateOf("") }
    var inputCoordSystem by remember(initialCoordSystem) { mutableStateOf(initialCoordSystem) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isImporting by remember { mutableStateOf(false) }

    val previewResult = remember(rawText, inputCoordSystem) {
        if (rawText.isBlank()) {
            null
        } else {
            runCatching {
                RouteSerializer.importFromText(
                    rawText = rawText,
                    fallbackName = "粘贴导入路线",
                    inputCoordSystem = inputCoordSystem
                )
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BuugooColors.Canvas,
        contentColor = BuugooColors.Ink,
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
                Text(
                    text = "TEXT & CLIPBOARD IMPORT",
                    style = BuugooType.Eyebrow
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "粘贴纯文本导入路线",
                    style = BuugooType.SectionSerif
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "支持 GPX、JSON、GeoJSON 或每行一组经纬度坐标，适合从 QQ、微信复制后直接导入。",
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = BuugooColors.TextSecondary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BuugooOutlineButton(
                    text = "从剪贴板粘贴",
                    icon = Icons.Rounded.ContentPaste,
                    onClick = {
                        val clipText = readTextFromClipboard(context)
                        if (clipText.isNullOrBlank()) {
                            statusMessage = "剪贴板为空，请先复制轨迹文本"
                        } else {
                            rawText = clipText
                            statusMessage = null
                        }
                    },
                    height = 38.dp
                )
                BuugooOutlineButton(
                    text = "清空",
                    enabled = rawText.isNotEmpty() && !isImporting,
                    onClick = {
                        rawText = ""
                        statusMessage = null
                    },
                    height = 38.dp
                )
            }

            MultilineMonospaceField(
                value = rawText,
                onValueChange = {
                    rawText = it
                    statusMessage = null
                },
                placeholder = "粘贴 GPX / JSON / GeoJSON 或每行 纬度,经度"
            )

            BuugooTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                label = "路线名称（留空则自动识别）",
                placeholder = "例如：朝阳公园跑步路线",
                singleLine = true
            )

            BuugooCard(contentPadding = PaddingValues(14.dp)) {
                Text(
                    text = "输入文本坐标系",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = BuugooColors.Ink
                )
                Spacer(modifier = Modifier.height(8.dp))
                BuugooSegmentedSwitch(
                    options = listOf(
                        CoordinateSystem.WGS84 to "WGS-84",
                        CoordinateSystem.GCJ02 to "GCJ-02",
                        CoordinateSystem.BD09 to "BD-09"
                    ),
                    selected = inputCoordSystem,
                    onSelect = { inputCoordSystem = it }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "纯经纬度或未标明坐标系的文本将按此转换至 WGS-84 存储",
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = BuugooColors.TextSecondary
                )
            }

            when {
                previewResult != null && previewResult.isSuccess -> {
                    val parsed = previewResult.getOrThrow()
                    BuugooChipNote(
                        text = "已识别 ${parsed.format.label} · ${parsed.detail.points.size} 点 · ${
                            FormatUtils.formatDistance(parsed.detail.summary.totalDistanceMeters)
                        }",
                        active = true,
                        leadingDot = true
                    )
                }
                previewResult != null && previewResult.isFailure -> {
                    BuugooChipNote(
                        text = previewResult.exceptionOrNull()?.message ?: "未能识别有效轨迹坐标",
                        active = false
                    )
                }
                else -> {
                    BuugooChipNote(
                        text = "等待粘贴或输入轨迹文本",
                        active = false
                    )
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = statusMessage.orEmpty(),
                    fontSize = 12.sp,
                    color = BuugooColors.Danger
                )
            }

            BuugooPrimaryButton(
                text = if (isImporting) "正在导入..." else "确认导入路线",
                enabled = rawText.isNotBlank() && !isImporting,
                onClick = {
                    scope.launch {
                        isImporting = true
                        statusMessage = null
                        val result = onConfirmImport(rawText, nameInput.trim(), inputCoordSystem)
                        isImporting = false
                        result.onSuccess { summaryMsg ->
                            onImportSuccess(summaryMsg)
                        }.onFailure { err ->
                            statusMessage = err.message ?: "导入失败，请检查文本格式"
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                height = 46.dp
            )
        }
    }
}

@Composable
private fun MultilineMonospaceField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor = if (focused) BuugooColors.Accent else BuugooColors.OutlineVariant
    val borderWidth = if (focused) 1.5.dp else 1.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp, max = 200.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(BuugooColors.SurfaceContainerLowest)
            .border(borderWidth, borderColor, RoundedCornerShape(12.dp))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.TopStart
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                color = BuugooColors.Tertiary
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = false,
            textStyle = TextStyle(
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontFamily = FontFamily.Monospace,
                color = BuugooColors.Ink
            ),
            cursorBrush = SolidColor(BuugooColors.Accent),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 100.dp)
                .onFocusChanged { focused = it.isFocused }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouteLibraryCard(
    route: RouteSummary,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isPaused: Boolean,
    progress: Float,
    activeLoopMode: LoopMode?,
    onConfigureAndPlay: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onCopyJsonText: () -> Unit,
    onCopyGpxText: () -> Unit,
    onExportGpx: () -> Unit,
    onExportJson: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var exportMenuExpanded by remember { mutableStateOf(false) }

    BuugooCard(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onConfigureAndPlay),
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = route.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = BuugooColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isPlaying) {
                        BuugooChipNote(text = "模拟中", active = true, leadingDot = true)
                    } else if (isPaused) {
                        BuugooChipNote(text = "已暂停", active = false, leadingDot = true)
                    } else if (isCurrent) {
                        BuugooChipNote(text = "已就绪", active = true, leadingDot = false)
                    }
                }
                if (route.description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = route.description,
                        fontSize = 13.sp,
                        color = BuugooColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box {
                BuugooCompactIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = "更多操作",
                    onClick = { menuExpanded = true },
                    size = 32.dp,
                    iconSize = 18.dp,
                    contentColor = BuugooColors.TextSecondary
                )
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    shape = RoundedCornerShape(16.dp),
                    containerColor = BuugooColors.SurfaceContainerLowest
                ) {
                    DropdownMenuItem(
                        text = { Text("重命名", color = BuugooColors.Ink) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("创建副本", color = BuugooColors.Ink) },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            menuExpanded = false
                            onDuplicate()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("复制 JSON 文本", color = BuugooColors.Ink) },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            menuExpanded = false
                            onCopyJsonText()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("复制 GPX 文本", color = BuugooColors.Ink) },
                        leadingIcon = { Icon(Icons.Rounded.Description, null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            menuExpanded = false
                            onCopyGpxText()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("导出 GPX 文件", color = BuugooColors.Ink) },
                        leadingIcon = { Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            menuExpanded = false
                            onExportGpx()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("导出 JSON 文件", color = BuugooColors.Ink) },
                        leadingIcon = { Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            menuExpanded = false
                            onExportJson()
                        }
                    )
                    BuugooDivider()
                    DropdownMenuItem(
                        text = { Text("删除路线", color = BuugooColors.Danger) },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                null,
                                tint = BuugooColors.Danger,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BuugooBadgePill(
                text = FormatUtils.formatDistance(route.totalDistanceMeters),
                monospace = true
            )
            BuugooBadgePill(
                text = "${route.pointCount} 点",
                monospace = true
            )
            BuugooBadgePill(
                text = FormatUtils.formatDuration(route.durationMs),
                monospace = true
            )
            BuugooBadgePill(
                text = FormatUtils.coordSystemLabel(route.coordSystem),
                monospace = true
            )
            if (isCurrent && activeLoopMode != null) {
                val isLooping = activeLoopMode != LoopMode.ONCE
                BuugooBadgePill(
                    text = FormatUtils.loopModeLabel(activeLoopMode),
                    containerColor = if (isLooping) BuugooColors.AccentTint else BuugooColors.CanvasSoft,
                    contentColor = if (isLooping) BuugooColors.AccentActive else BuugooColors.TextSecondary
                )
            }
        }

        if (isCurrent && (isPlaying || isPaused)) {
            Spacer(modifier = Modifier.height(10.dp))
            BuugooProgressBar(progress = progress)
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = FormatUtils.formatDateTime(route.updatedAtMs),
                fontSize = 11.sp,
                color = BuugooColors.Muted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    BuugooOutlineButton(
                        text = "导出",
                        onClick = { exportMenuExpanded = true },
                        height = 36.dp
                    )
                    DropdownMenu(
                        expanded = exportMenuExpanded,
                        onDismissRequest = { exportMenuExpanded = false },
                        shape = RoundedCornerShape(16.dp),
                        containerColor = BuugooColors.SurfaceContainerLowest
                    ) {
                        DropdownMenuItem(
                            text = { Text("复制 JSON 文本", color = BuugooColors.Ink) },
                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                exportMenuExpanded = false
                                onCopyJsonText()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("复制 GPX 文本", color = BuugooColors.Ink) },
                            leadingIcon = { Icon(Icons.Rounded.Description, null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                exportMenuExpanded = false
                                onCopyGpxText()
                            }
                        )
                        BuugooDivider()
                        DropdownMenuItem(
                            text = { Text("导出 GPX 文件", color = BuugooColors.Ink) },
                            leadingIcon = { Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                exportMenuExpanded = false
                                onExportGpx()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("导出 JSON 文件", color = BuugooColors.Ink) },
                            leadingIcon = { Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                exportMenuExpanded = false
                                onExportJson()
                            }
                        )
                    }
                }
                BuugooPrimaryButton(
                    text = if (isPlaying) "调整模拟" else "配置并模拟",
                    icon = Icons.Rounded.PlayArrow,
                    onClick = onConfigureAndPlay,
                    height = 36.dp
                )
            }
        }
    }
}

private fun readTextFromClipboard(context: Context): String? {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return null
    val clip = manager.primaryClip ?: return null
    if (clip.itemCount <= 0) return null
    return clip.getItemAt(0)?.coerceToText(context)?.toString()
}

private fun copyTextToClipboard(context: Context, text: String): Boolean {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return false
    manager.setPrimaryClip(ClipData.newPlainText("CopyRoute", text))
    return true
}

private fun safeFileName(name: String): String {
    val cleaned = name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
    return cleaned.ifEmpty { "copyroute_route" }
}
