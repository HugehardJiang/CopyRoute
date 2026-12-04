package com.copyroute.app.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.LoopMode
import com.copyroute.app.model.PlaybackConfig
import com.copyroute.app.model.RouteSummary
import com.copyroute.app.model.SpeedMode
import com.copyroute.app.ui.theme.BuugooColors
import com.copyroute.app.ui.theme.BuugooType
import java.util.Locale

private data class SpeedPreset(val label: String, val mps: Float)

private val ConstantSpeedPresets = listOf(
    SpeedPreset("走路", 1.4f),
    SpeedPreset("跑步", 3.2f),
    SpeedPreset("骑行", 6.0f),
    SpeedPreset("博尔特模式", 10.4f),
    SpeedPreset("驾车", 13.9f)
)

private val MultiplierPresets = listOf(0.5f, 1.0f, 1.5f, 2.0f, 3.0f)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaybackConfigBottomSheet(
    route: RouteSummary,
    initialConfig: PlaybackConfig,
    defaultCoordSystem: CoordinateSystem,
    onDismiss: () -> Unit,
    onStartPlaybackAndOpenBrowser: (PlaybackConfig, CoordinateSystem) -> Unit,
    onApplyConfigOnly: ((PlaybackConfig, CoordinateSystem) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var config by remember(route.id, initialConfig) { mutableStateOf(initialConfig) }
    var selectedCoordSystem by remember(route.id, defaultCoordSystem) {
        mutableStateOf(defaultCoordSystem)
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column {
                Text(
                    text = "PLAYBACK CONFIGURATION",
                    style = BuugooType.Eyebrow
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = route.name,
                    style = BuugooType.SectionSerif
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${FormatUtils.formatDistance(route.totalDistanceMeters)}  ·  ${route.pointCount} 个航点  ·  ${FormatUtils.formatDuration(route.durationMs)}",
                    style = BuugooType.MonoMuted
                )
            }

            // Speed mode card
            BuugooCard(contentPadding = PaddingValues(14.dp)) {
                Text(
                    text = "速度模式",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = BuugooColors.Ink
                )
                Spacer(modifier = Modifier.height(10.dp))
                BuugooSegmentedSwitch(
                    options = listOf(
                        SpeedMode.CONSTANT_MPS to "恒速 (m/s)",
                        SpeedMode.MULTIPLIER to "倍率模式"
                    ),
                    selected = config.speedMode,
                    onSelect = { mode -> config = config.copy(speedMode = mode) }
                )
                Spacer(modifier = Modifier.height(12.dp))

                if (config.speedMode == SpeedMode.MULTIPLIER) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = BuugooColors.Accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "录制速度倍率",
                                fontSize = 13.sp,
                                color = BuugooColors.TextSecondary
                            )
                        }
                        Text(
                            text = String.format(Locale.US, "%.1fx", config.speedMultiplier),
                            style = BuugooType.MonoData
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    BuugooSlider(
                        value = config.speedMultiplier.coerceIn(0.25f, 5.0f),
                        onValueChange = {
                            config = config.copy(speedMultiplier = kotlin.math.round(it * 10f) / 10f)
                        },
                        valueRange = 0.25f..5.0f
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MultiplierPresets.forEach { mult ->
                            val selected = kotlin.math.abs(config.speedMultiplier - mult) < 0.05f
                            SelectableChip(
                                label = String.format(Locale.US, "%.1fx", mult),
                                selected = selected,
                                onClick = { config = config.copy(speedMultiplier = mult) }
                            )
                        }
                    }
                } else {
                    val (regimeIcon, regimeLabel) = speedRegimeIconAndLabel(config.constantSpeedMps)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = regimeIcon,
                                contentDescription = null,
                                tint = BuugooColors.Accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "目标恒定速度 · $regimeLabel",
                                fontSize = 13.sp,
                                color = BuugooColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = FormatUtils.formatSpeedMps(config.constantSpeedMps),
                            style = BuugooType.MonoData,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    BuugooSlider(
                        value = config.constantSpeedMps.coerceIn(0.5f, 30.0f),
                        onValueChange = {
                            config = config.copy(
                                constantSpeedMps = kotlin.math.round(it * 10f) / 10f
                            )
                        },
                        valueRange = 0.5f..30.0f
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ConstantSpeedPresets.forEach { preset ->
                            val selected = kotlin.math.abs(config.constantSpeedMps - preset.mps) < 0.2f
                            SelectableChip(
                                label = "${preset.label} ${preset.mps}",
                                icon = speedRegimeIconAndLabel(preset.mps).first,
                                selected = selected,
                                onClick = { config = config.copy(constantSpeedMps = preset.mps) }
                            )
                        }
                    }
                }
            }

            // Loop mode card
            BuugooCard(contentPadding = PaddingValues(14.dp)) {
                Text(
                    text = "循环模式",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = BuugooColors.Ink
                )
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LoopMode.entries.forEach { mode ->
                        SelectableChip(
                            label = FormatUtils.loopModeLabel(mode),
                            icon = loopModeIcon(mode),
                            selected = config.loopMode == mode,
                            onClick = { config = config.copy(loopMode = mode) }
                        )
                    }
                }
                if (config.loopMode == LoopMode.REPEAT_N || config.loopMode == LoopMode.PING_PONG_N) {
                    Spacer(modifier = Modifier.height(12.dp))
                    BuugooDivider()
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "重复次数",
                            fontSize = 13.sp,
                            color = BuugooColors.TextSecondary
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BuugooCompactIconButton(
                                icon = Icons.Rounded.Remove,
                                contentDescription = "减少",
                                onClick = {
                                    config = config.copy(repeatCount = (config.repeatCount - 1).coerceAtLeast(1))
                                },
                                size = 32.dp,
                                iconSize = 16.dp,
                                shape = CircleShape,
                                containerColor = BuugooColors.SurfaceContainerLowest,
                                borderColor = BuugooColors.OutlineVariant
                            )
                            Text(
                                text = "${config.repeatCount} 次",
                                style = BuugooType.MonoData,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                            BuugooCompactIconButton(
                                icon = Icons.Rounded.Add,
                                contentDescription = "增加",
                                onClick = {
                                    config = config.copy(repeatCount = (config.repeatCount + 1).coerceAtMost(99))
                                },
                                size = 32.dp,
                                iconSize = 16.dp,
                                shape = CircleShape,
                                containerColor = BuugooColors.SurfaceContainerLowest,
                                borderColor = BuugooColors.OutlineVariant
                            )
                        }
                    }
                }
            }

            // Anti-detect & Coordinate system card
            BuugooCard(contentPadding = PaddingValues(14.dp)) {
                Text(
                    text = "防检测与坐标输出",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = BuugooColors.Ink
                )
                Spacer(modifier = Modifier.height(10.dp))

                ToggleOptionRow(
                    title = "定位微抖动",
                    subtitle = "在轨迹上叠加小幅度 GPS 漂移与精度波动",
                    checked = config.antiDetect.gpsJitterEnabled,
                    onCheckedChange = { enabled ->
                        config = config.copy(
                            antiDetect = config.antiDetect.copy(
                                gpsJitterEnabled = enabled,
                                accuracyRandomizationEnabled = enabled
                            )
                        )
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
                BuugooDivider()
                Spacer(modifier = Modifier.height(8.dp))
                ToggleOptionRow(
                    title = "步频传感器模拟",
                    subtitle = "同步生成加速度计、陀螺仪与朝向角数据",
                    checked = config.antiDetect.sensorSimulationEnabled,
                    onCheckedChange = { enabled ->
                        config = config.copy(
                            antiDetect = config.antiDetect.copy(sensorSimulationEnabled = enabled)
                        )
                    }
                )
                Spacer(modifier = Modifier.height(12.dp))
                BuugooDivider()
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "目标站点输出坐标系",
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
                    selected = selectedCoordSystem,
                    onSelect = { selectedCoordSystem = it }
                )
            }

            // Action buttons
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BuugooPrimaryButton(
                    text = "开始模拟并在浏览器打开",
                    onClick = { onStartPlaybackAndOpenBrowser(config, selectedCoordSystem) },
                    modifier = Modifier.fillMaxWidth(),
                    height = 46.dp
                )
                if (onApplyConfigOnly != null) {
                    BuugooOutlineButton(
                        text = "仅保存配置并开始后台模拟",
                        onClick = { onApplyConfigOnly(config, selectedCoordSystem) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

private fun loopModeIcon(mode: LoopMode): ImageVector = when (mode) {
    LoopMode.ONCE -> Icons.Rounded.RepeatOne
    LoopMode.REPEAT_N -> Icons.Rounded.Repeat
    LoopMode.INFINITE -> Icons.Rounded.AllInclusive
    LoopMode.PING_PONG_N -> Icons.Rounded.SwapHoriz
    LoopMode.PING_PONG_INFINITE -> Icons.Rounded.SyncAlt
}

@Composable
internal fun ToggleOptionRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = BuugooColors.Ink
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = BuugooColors.TextSecondary
            )
        }
        BuugooSwitch(checked = checked, onCheckedChange = null)
    }
}
