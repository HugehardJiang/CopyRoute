package com.copyroute.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.copyroute.app.BuildConfig
import com.copyroute.app.R
import com.copyroute.app.browser.BrowserAntiDetectOptions
import com.copyroute.app.browser.WebViewCapabilityReport
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.NeuRunFilterCatalog
import com.copyroute.app.model.PlaybackConfig
import com.copyroute.app.model.RunFilterConfig
import com.copyroute.app.model.RunFilterTelemetry
import com.copyroute.app.ui.components.BuugooBadgePill
import com.copyroute.app.ui.components.BuugooCard
import com.copyroute.app.ui.components.BuugooChipNote
import com.copyroute.app.ui.components.BuugooDangerButton
import com.copyroute.app.ui.components.BuugooDivider
import com.copyroute.app.ui.components.BuugooOutlineButton
import com.copyroute.app.ui.components.BuugooPrimaryButton
import com.copyroute.app.ui.components.BuugooSegmentedSwitch
import com.copyroute.app.ui.components.BuugooSlider
import com.copyroute.app.ui.components.BuugooSnackbarHost
import com.copyroute.app.ui.components.BuugooTextField
import com.copyroute.app.ui.components.CheckpointFilterSheet
import com.copyroute.app.ui.components.CopyRouteTopBar
import com.copyroute.app.ui.components.ToggleOptionRow
import com.copyroute.app.ui.theme.BuugooColors
import com.copyroute.app.ui.theme.BuugooType
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun SettingsScreen(
    playbackConfig: PlaybackConfig,
    antiDetectOptions: BrowserAntiDetectOptions,
    defaultCoordSystem: CoordinateSystem,
    capabilities: WebViewCapabilityReport,
    hasLocationPermission: Boolean,
    hasFineLocation: Boolean,
    hasNotificationPermission: Boolean,
    onUpdatePlaybackConfig: ((PlaybackConfig) -> PlaybackConfig) -> Unit,
    onChangeDefaultCoordSystem: (CoordinateSystem) -> Unit,
    onUpdateBrowserDefaults: (stripWv: Boolean, blockWebRtc: Boolean, desktopMode: Boolean, customUa: String) -> Unit,
    onRefreshCapabilities: () -> Unit,
    onClearBrowserData: () -> Unit,
    onRequestRuntimePermissions: () -> Unit,
    keepScreenOn: Boolean = true,
    onToggleKeepScreenOn: (Boolean) -> Unit = {},
    runFilterConfig: RunFilterConfig = RunFilterConfig(),
    runFilterTelemetry: RunFilterTelemetry = RunFilterTelemetry(),
    onToggleRunFilterEnabled: (Boolean) -> Unit = {},
    onToggleRunFilterCheckpoint: (Int) -> Unit = {},
    onSetRunFilterMinKeep: (Int) -> Unit = {},
    onClearRunFilterExclusions: () -> Unit = {},
    onRefreshRunFilterTelemetry: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var customUaDraft by remember(antiDetectOptions.customUserAgent) {
        mutableStateOf(antiDetectOptions.customUserAgent)
    }

    var isIgnoringBatteryOpt by remember(context) {
        mutableStateOf(queryIgnoringBatteryOptimization(context))
    }

    var kernelTapCount by remember { mutableIntStateOf(0) }
    var lastKernelTapMs by remember { mutableLongStateOf(0L) }
    var showEasterEgg by remember { mutableStateOf(false) }
    var showCheckpointFilterSheet by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBatteryOpt = queryIgnoringBatteryOptimization(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = topHeaderPadding,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
            // 1. HarmonyOS 卓易通 compatibility diagnostics card
            item {
                BuugooCard(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(text = "COMPATIBILITY DIAGNOSTICS", style = BuugooType.Eyebrow)
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(text = "鸿蒙卓易通兼容诊断", style = BuugooType.SectionSerif)
                        }
                        BuugooChipNote(
                            text = if (capabilities.isLikelyHarmonyContainer) "鸿蒙容器环境" else "标准 Android 环境",
                            active = capabilities.isLikelyHarmonyContainer,
                            leadingDot = true
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    DiagnosticRow(
                        label = "应用版本",
                        value = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                    )
                    BuugooDivider(modifier = Modifier.padding(vertical = 8.dp))
                    DiagnosticRow(
                        label = "WebView 内核包名",
                        value = capabilities.packageName
                    )
                    BuugooDivider(modifier = Modifier.padding(vertical = 8.dp))
                    DiagnosticRow(
                        label = "WebView 内核版本",
                        value = capabilities.versionName
                    )
                    BuugooDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "DOCUMENT_START_SCRIPT",
                                fontSize = 12.sp,
                                color = BuugooColors.TextSecondary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = capabilities.injectionModeLabel,
                                style = BuugooType.MonoData
                            )
                        }
                        BuugooBadgePill(
                            text = if (capabilities.documentStartScriptSupported) "原生注入" else "HTML 回退注入",
                            containerColor = if (capabilities.documentStartScriptSupported) {
                                BuugooColors.SuccessTint
                            } else {
                                BuugooColors.WarningTint
                            },
                            contentColor = if (capabilities.documentStartScriptSupported) {
                                BuugooColors.Success
                            } else {
                                BuugooColors.Warning
                            }
                        )
                    }
                    BuugooDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "GMS 依赖检查",
                            fontSize = 12.sp,
                            color = BuugooColors.TextSecondary
                        )
                        BuugooBadgePill(
                            text = "0 GMS · 原生 LocationManager",
                            containerColor = BuugooColors.SuccessTint,
                            contentColor = BuugooColors.Success,
                            monospace = true
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "卓易通使用提示：HarmonyOS 容器内无需谷歌服务即可正常录制与模拟轨迹；若网页侧需要长期保持后台定位，建议将本应用加入卓易通后台保护并允许通知权限。系统地图和第三方应用不会受到跨应用注入，所有模拟均安全运行于内置浏览器与轨迹引擎内。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = BuugooColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    BuugooOutlineButton(
                        text = "重新检测内核状态",
                        onClick = {
                            val now = System.currentTimeMillis()
                            kernelTapCount = if (now - lastKernelTapMs > 1500L) 1 else kernelTapCount + 1
                            lastKernelTapMs = now
                            onRefreshCapabilities()
                            if (kernelTapCount >= 5) {
                                kernelTapCount = 0
                                snackbarHostState.currentSnackbarData?.dismiss()
                                showEasterEgg = true
                                Toast.makeText(context, "点击图片即可退出此彩蛋", Toast.LENGTH_SHORT).show()
                            } else if (kernelTapCount == 1) {
                                scope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar("已刷新 WebView 兼容诊断")
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 2. Global Browser Anti-Detect Defaults
            item {
                BuugooCard(contentPadding = PaddingValues(16.dp)) {
                    Text(text = "BROWSER STEALTH DEFAULTS", style = BuugooType.Eyebrow)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(text = "内置浏览器隐身默认设置", style = BuugooType.SectionSerif)
                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "默认目标坐标系",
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
                        selected = defaultCoordSystem,
                        onSelect = onChangeDefaultCoordSystem
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    BuugooDivider()
                    Spacer(modifier = Modifier.height(12.dp))

                    ToggleOptionRow(
                        title = "移除 User-Agent 中的 ; wv 标识",
                        subtitle = "避免网页识别当前运行于 Android WebView 容器",
                        checked = antiDetectOptions.stripWebViewUa,
                        onCheckedChange = { checked ->
                            onUpdateBrowserDefaults(
                                checked,
                                antiDetectOptions.blockWebRtcLocalIp,
                                antiDetectOptions.desktopMode,
                                customUaDraft
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    BuugooDivider()
                    Spacer(modifier = Modifier.height(10.dp))
                    ToggleOptionRow(
                        title = "WebRTC 内网 IP 泄漏防护",
                        subtitle = "剥离 RTCPeerConnection 候选地址中的本机局域网候选",
                        checked = antiDetectOptions.blockWebRtcLocalIp,
                        onCheckedChange = { checked ->
                            onUpdateBrowserDefaults(
                                antiDetectOptions.stripWebViewUa,
                                checked,
                                antiDetectOptions.desktopMode,
                                customUaDraft
                            )
                        }
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    BuugooDivider()
                    Spacer(modifier = Modifier.height(10.dp))
                    ToggleOptionRow(
                        title = "默认桌面端 User-Agent",
                        subtitle = "以桌面浏览器标识请求网页，适用于仅限电脑端访问的页面",
                        checked = antiDetectOptions.desktopMode,
                        onCheckedChange = { checked ->
                            onUpdateBrowserDefaults(
                                antiDetectOptions.stripWebViewUa,
                                antiDetectOptions.blockWebRtcLocalIp,
                                checked,
                                customUaDraft
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    BuugooDivider()
                    Spacer(modifier = Modifier.height(12.dp))

                    BuugooTextField(
                        value = customUaDraft,
                        onValueChange = { customUaDraft = it },
                        label = "全局自定义 User-Agent（留空则使用清洗后的默认 UA）",
                        placeholder = "Mozilla/5.0 ...",
                        monospace = true,
                        singleLine = false
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BuugooOutlineButton(
                            text = "清空 UA",
                            onClick = {
                                customUaDraft = ""
                                onUpdateBrowserDefaults(
                                    antiDetectOptions.stripWebViewUa,
                                    antiDetectOptions.blockWebRtcLocalIp,
                                    antiDetectOptions.desktopMode,
                                    ""
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                        BuugooPrimaryButton(
                            text = "应用 User-Agent",
                            onClick = {
                                onUpdateBrowserDefaults(
                                    antiDetectOptions.stripWebViewUa,
                                    antiDetectOptions.blockWebRtcLocalIp,
                                    antiDetectOptions.desktopMode,
                                    customUaDraft.trim()
                                )
                                scope.launch { snackbarHostState.showSnackbar("已更新全局 User-Agent") }
                            },
                            modifier = Modifier.weight(1.3f)
                        )
                    }
                }
            }

            // 3. NEU RunFilter Checkpoint Exclusions
            item {
                val addressMap = remember(runFilterTelemetry.seenPoints) {
                    runFilterTelemetry.seenPoints.associate { it.id to it.address }
                }
                val excludedNames = remember(runFilterConfig.excludedIds, addressMap) {
                    runFilterConfig.excludedIds.map { id ->
                        NeuRunFilterCatalog.shortNameFor(id, addressMap[id].orEmpty())
                    }
                }
                val underMinZones = remember(runFilterConfig.excludedIds) {
                    NeuRunFilterCatalog.underMinimumZones(runFilterConfig.excludedIds)
                }

                BuugooCard(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(text = "NEU CHECKPOINT FILTER", style = BuugooType.Eyebrow)
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(text = "校园乐跑打卡点位过滤", style = BuugooType.SectionSerif)
                        }
                        if (runFilterConfig.enabled && runFilterConfig.excludedIds.isNotEmpty()) {
                            BuugooBadgePill(
                                text = "已排 ${runFilterConfig.excludedIds.size} 点",
                                containerColor = BuugooColors.WarningTint,
                                contentColor = BuugooColors.Warning,
                                monospace = true
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))

                    ToggleOptionRow(
                        title = "启用点位过滤",
                        subtitle = "进入校园乐跑页面时自动跳过已排除的人脸抓拍点位",
                        checked = runFilterConfig.enabled,
                        onCheckedChange = onToggleRunFilterEnabled
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    BuugooDivider()
                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = if (excludedNames.isEmpty()) {
                            "当前未排除任何打卡点位，系统将从全部可用点位中分配。"
                        } else {
                            "已排除点位：${excludedNames.joinToString("、")}"
                        },
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = BuugooColors.TextSecondary
                    )
                    if (runFilterConfig.enabled && underMinZones.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "注意：${underMinZones.joinToString("、") { it.zoneName }} 剩余可用点位不足 2 个。",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = BuugooColors.Danger
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    BuugooOutlineButton(
                        text = "选择排除点位",
                        onClick = {
                            onRefreshRunFilterTelemetry()
                            showCheckpointFilterSheet = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 4. Engine Jitter & Sensor Spoof Defaults
            item {
                val anti = playbackConfig.antiDetect
                BuugooCard(contentPadding = PaddingValues(16.dp)) {
                    Text(text = "ENGINE & SENSOR PROFILE", style = BuugooType.Eyebrow)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(text = "定位抖动与传感器模拟参数", style = BuugooType.SectionSerif)
                    Spacer(modifier = Modifier.height(12.dp))

                    ToggleOptionRow(
                        title = "GPS 轨迹微抖动",
                        subtitle = "沿行驶轨迹平滑叠加自然测量偏移与精度波动",
                        checked = anti.gpsJitterEnabled,
                        onCheckedChange = { enabled ->
                            onUpdatePlaybackConfig { cfg ->
                                cfg.copy(
                                    antiDetect = cfg.antiDetect.copy(
                                        gpsJitterEnabled = enabled,
                                        accuracyRandomizationEnabled = enabled
                                    )
                                )
                            }
                        }
                    )
                    if (anti.gpsJitterEnabled) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "抖动半径上限", fontSize = 13.sp, color = BuugooColors.TextSecondary)
                            Text(
                                text = String.format(Locale.US, "%.1f m", anti.gpsJitterMeters),
                                style = BuugooType.MonoData
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        BuugooSlider(
                            value = anti.gpsJitterMeters.coerceIn(0.5f, 8.0f),
                            onValueChange = { v ->
                                val rounded = kotlin.math.round(v * 10f) / 10f
                                onUpdatePlaybackConfig { cfg ->
                                    cfg.copy(antiDetect = cfg.antiDetect.copy(gpsJitterMeters = rounded))
                                }
                            },
                            valueRange = 0.5f..8.0f
                        )
                    }

                    BuugooDivider(modifier = Modifier.padding(vertical = 8.dp))

                    ToggleOptionRow(
                        title = "合成惯性传感器 (IMU)",
                        subtitle = "根据当前行进速度自动合成步行/跑步/乘车三轴加速度与航向角",
                        checked = anti.sensorSimulationEnabled,
                        onCheckedChange = { enabled ->
                            onUpdatePlaybackConfig { cfg ->
                                cfg.copy(antiDetect = cfg.antiDetect.copy(sensorSimulationEnabled = enabled))
                            }
                        }
                    )
                    if (anti.sensorSimulationEnabled) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "基准步频", fontSize = 13.sp, color = BuugooColors.TextSecondary)
                            Text(
                                text = String.format(Locale.US, "%.1f Hz", anti.stepCadenceHz),
                                style = BuugooType.MonoData
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        BuugooSlider(
                            value = anti.stepCadenceHz.coerceIn(1.0f, 3.0f),
                            onValueChange = { v ->
                                val rounded = kotlin.math.round(v * 10f) / 10f
                                onUpdatePlaybackConfig { cfg ->
                                    cfg.copy(antiDetect = cfg.antiDetect.copy(stepCadenceHz = rounded))
                                }
                            },
                            valueRange = 1.0f..3.0f
                        )
                    }

                    BuugooDivider(modifier = Modifier.padding(vertical = 8.dp))

                    ToggleOptionRow(
                        title = "驻留时保持轻微静态漂移",
                        subtitle = "暂停或停留起点时模拟手持微颤，防止坐标完全冻结",
                        checked = anti.driftWhenPausedEnabled,
                        onCheckedChange = { enabled ->
                            onUpdatePlaybackConfig { cfg ->
                                cfg.copy(antiDetect = cfg.antiDetect.copy(driftWhenPausedEnabled = enabled))
                            }
                        }
                    )
                }
            }

            // 4. Permissions Checklist & Battery Optimization
            item {
                BuugooCard(contentPadding = PaddingValues(16.dp)) {
                    Text(text = "SYSTEM PERMISSIONS", style = BuugooType.Eyebrow)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(text = "权限清单与后台保活", style = BuugooType.SectionSerif)
                    Spacer(modifier = Modifier.height(12.dp))

                    PermissionStatusRow(
                        title = "精确定位权限",
                        subtitle = "用于实地轨迹录制（仅调用原生 LocationManager）",
                        granted = hasFineLocation || hasLocationPermission
                    )
                    BuugooDivider(modifier = Modifier.padding(vertical = 8.dp))
                    PermissionStatusRow(
                        title = "前台通知权限",
                        subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            "用于显示轨迹录制与虚拟定位后台通知栏控制"
                        } else {
                            "当前系统版本默认允许前台服务通知"
                        },
                        granted = hasNotificationPermission
                    )
                    BuugooDivider(modifier = Modifier.padding(vertical = 8.dp))
                    PermissionStatusRow(
                        title = "电池优化白名单",
                        subtitle = "减少后台长时间模拟被系统休眠的概率",
                        granted = isIgnoringBatteryOpt
                    )
                    BuugooDivider(modifier = Modifier.padding(vertical = 8.dp))
                    ToggleOptionRow(
                        title = "保持屏幕常亮",
                        subtitle = "应用在前台运行时防止自动熄屏，避免网页定位与回放被系统休眠中断",
                        checked = keepScreenOn,
                        onCheckedChange = onToggleKeepScreenOn
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BuugooOutlineButton(
                            text = "申请运行时权限",
                            onClick = onRequestRuntimePermissions,
                            modifier = Modifier.weight(1f)
                        )
                        BuugooOutlineButton(
                            text = "电池优化设置",
                            onClick = { openBatteryOptimizationSettings(context) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    BuugooOutlineButton(
                        text = "打开系统应用详情页",
                        onClick = { openAppDetailsSettings(context) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 5. Cache & Cookie maintenance
            item {
                BuugooCard(contentPadding = PaddingValues(16.dp)) {
                    Text(text = "BROWSER STORAGE", style = BuugooType.Eyebrow)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(text = "浏览器缓存与会话清理", style = BuugooType.SectionSerif)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "清除内置浏览器的 Cookie、WebStorage 本地存储、历史记录与网页缓存。",
                        fontSize = 13.sp,
                        color = BuugooColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    BuugooDangerButton(
                        text = "清除浏览器数据",
                        onClick = {
                            onClearBrowserData()
                            scope.launch { snackbarHostState.showSnackbar("已清除浏览器 Cookie 与缓存数据") }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
            }

            CopyRouteTopBar(
                eyebrow = "SETTINGS & DIAGNOSTICS",
                title = "防检测与系统诊断",
                overlayFade = true,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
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
            onReloadPage = null
        )
    }

    if (showEasterEgg) {
        Dialog(
            onDismissRequest = { showEasterEgg = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { showEasterEgg = false },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.easter_egg_kernel),
                    contentDescription = "彩蛋图片",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { showEasterEgg = false }
                )
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 12.sp, color = BuugooColors.TextSecondary)
        Text(text = value, style = BuugooType.MonoData)
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    subtitle: String,
    granted: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = BuugooColors.Ink
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = BuugooColors.TextSecondary
            )
        }
        BuugooBadgePill(
            text = if (granted) "已授权" else "待设置",
            containerColor = if (granted) BuugooColors.SuccessTint else BuugooColors.WarningTint,
            contentColor = if (granted) BuugooColors.Success else BuugooColors.Warning
        )
    }
}

private fun queryIgnoringBatteryOptimization(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    return pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
}

private fun openBatteryOptimizationSettings(context: Context) {
    val requestIntent = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val launched = runCatching { context.startActivity(requestIntent) }.isSuccess
    if (!launched) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

private fun openAppDetailsSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
