package com.copyroute.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.copyroute.app.model.NeuRunFilterCatalog
import com.copyroute.app.model.RunFilterConfig
import com.copyroute.app.model.RunFilterTelemetry
import com.copyroute.app.ui.theme.BuugooColors
import com.copyroute.app.ui.theme.BuugooType

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CheckpointFilterSheet(
    config: RunFilterConfig,
    telemetry: RunFilterTelemetry,
    onDismiss: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleCheckpoint: (Int) -> Unit,
    onSetMinKeep: (Int) -> Unit,
    onClearAll: () -> Unit,
    onReloadPage: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val excludedSet = remember(config.excludedIds) { config.excludedIds.toSet() }
    val underMin = remember(config.excludedIds) {
        NeuRunFilterCatalog.underMinimumZones(config.excludedIds)
    }
    val knownIds = remember {
        NeuRunFilterCatalog.allKnownCheckpoints.map { it.id }.toSet()
    }
    val dynamicPoints = remember(telemetry.seenPoints, knownIds) {
        telemetry.seenPoints.filter { it.id !in knownIds }.distinctBy { it.id }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BuugooColors.Canvas,
        contentColor = BuugooColors.Ink,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column {
                    Text(
                        text = "CHECKPOINT FILTER",
                        style = BuugooType.Eyebrow
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "打卡点位过滤",
                        style = BuugooType.SectionSerif
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "勾选需要排除的人脸抓拍点位，系统分配池将自动跳过已排除摄像头。",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = BuugooColors.TextSecondary
                    )
                }

                // Controls & Live Status Card
                BuugooCard(contentPadding = PaddingValues(14.dp)) {
                    ToggleOptionRow(
                        title = "启用点位过滤",
                        subtitle = "停用时保留已勾选项，随时可恢复",
                        checked = config.enabled,
                        onCheckedChange = onToggleEnabled
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    BuugooDivider()
                    Spacer(modifier = Modifier.height(10.dp))
                    ToggleOptionRow(
                        title = "每区至少保留 2 点保护",
                        subtitle = "防止单个跑区剩余点位过少导致系统提示不在跑区范围内",
                        checked = config.minKeepPerZone >= 2,
                        onCheckedChange = { checked -> onSetMinKeep(if (checked) 2 else 0) }
                    )

                    if (telemetry.activeOnPage || telemetry.cutCount > 0 || telemetry.blockedCount > 0) {
                        Spacer(modifier = Modifier.height(10.dp))
                        BuugooDivider()
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (telemetry.activeOnPage) {
                                BuugooBadgePill(
                                    text = "乐跑页已就绪",
                                    containerColor = BuugooColors.AccentTint,
                                    contentColor = BuugooColors.AccentActive
                                )
                            }
                            if (telemetry.cutCount > 0) {
                                BuugooBadgePill(
                                    text = "已拦截 ${telemetry.cutCount} 次",
                                    containerColor = BuugooColors.SuccessTint,
                                    contentColor = BuugooColors.Success,
                                    monospace = true
                                )
                            }
                            if (telemetry.blockedCount > 0) {
                                BuugooBadgePill(
                                    text = "保护跳过 ${telemetry.blockedCount} 次",
                                    containerColor = BuugooColors.WarningTint,
                                    contentColor = BuugooColors.Warning,
                                    monospace = true
                                )
                            }
                            if (telemetry.lastCutAt.isNotBlank()) {
                                BuugooBadgePill(
                                    text = "最近 ${telemetry.lastCutAt}",
                                    containerColor = BuugooColors.CanvasSoft,
                                    contentColor = BuugooColors.TextSecondary,
                                    monospace = true
                                )
                            }
                            if (telemetry.zoneName.isNotBlank()) {
                                BuugooBadgePill(
                                    text = telemetry.zoneName,
                                    containerColor = BuugooColors.CanvasSoft,
                                    contentColor = BuugooColors.Ink
                                )
                            }
                            telemetry.livePointCount?.let { count ->
                                BuugooBadgePill(
                                    text = "当前点池 $count",
                                    containerColor = BuugooColors.CanvasSoft,
                                    contentColor = BuugooColors.TextSecondary,
                                    monospace = true
                                )
                            }
                        }
                    }
                }

                // Under-minimum warning banner
                if (config.enabled && underMin.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(BuugooColors.DangerTintSoft)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = "以下跑区剩余可用点位不足 2 个，服务端可能提示当前不在跑区范围内：${underMin.joinToString("、") { it.zoneName }}",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Medium,
                            color = BuugooColors.Danger
                        )
                    }
                }

                // 3 Run-Zone Cards
                NeuRunFilterCatalog.zones.forEach { zone ->
                    val rem = NeuRunFilterCatalog.remainingInZone(zone, excludedSet)
                    BuugooCard(contentPadding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = zone.zoneName,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = BuugooColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            BuugooBadgePill(
                                text = "可用 $rem/${zone.checkpoints.size}",
                                containerColor = if (rem >= 2) BuugooColors.AccentTint else BuugooColors.DangerTint,
                                contentColor = if (rem >= 2) BuugooColors.AccentActive else BuugooColors.Danger,
                                monospace = true
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        zone.checkpoints.forEachIndexed { idx, cp ->
                            if (idx > 0) {
                                BuugooDivider(modifier = Modifier.padding(vertical = 8.dp))
                            }
                            CheckpointToggleRow(
                                title = cp.positionLabel,
                                meta = if (cp.coordLabel.isNotBlank()) {
                                    "ID ${cp.id} · ${cp.coordLabel}"
                                } else {
                                    "ID ${cp.id}"
                                },
                                excluded = cp.id in excludedSet,
                                enabled = config.enabled,
                                onClick = { onToggleCheckpoint(cp.id) }
                            )
                        }
                    }
                }

                // Dynamic Discovered Checkpoints Card
                if (dynamicPoints.isNotEmpty()) {
                    BuugooCard(contentPadding = PaddingValues(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "本次页面新发现点位",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = BuugooColors.Ink
                            )
                            BuugooBadgePill(
                                text = "${dynamicPoints.size} 个",
                                containerColor = BuugooColors.WarningTint,
                                contentColor = BuugooColors.Warning,
                                monospace = true
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        dynamicPoints.forEachIndexed { idx, sp ->
                            if (idx > 0) {
                                BuugooDivider(modifier = Modifier.padding(vertical = 8.dp))
                            }
                            CheckpointToggleRow(
                                title = NeuRunFilterCatalog.shortNameFor(sp.id, sp.address),
                                meta = if (sp.jingwei.isNotBlank()) {
                                    "ID ${sp.id} · ${sp.jingwei}"
                                } else {
                                    "ID ${sp.id}"
                                },
                                excluded = sp.id in excludedSet,
                                enabled = config.enabled,
                                onClick = { onToggleCheckpoint(sp.id) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
            }

            BuugooDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BuugooColors.Canvas)
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BuugooOutlineButton(
                    text = "清空排除",
                    onClick = onClearAll,
                    enabled = config.excludedIds.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                )
                if (onReloadPage != null) {
                    BuugooPrimaryButton(
                        text = "应用并刷新页面",
                        onClick = {
                            onReloadPage()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1.4f)
                    )
                } else {
                    BuugooPrimaryButton(
                        text = "完成",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1.4f)
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckpointToggleRow(
    title: String,
    meta: String,
    excluded: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.55f)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp)
        ) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = BuugooColors.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = meta,
                style = BuugooType.MonoMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        BuugooBadgePill(
            text = if (excluded) "已排除" else "正常分配",
            containerColor = if (excluded) BuugooColors.DangerTintSoft else BuugooColors.SurfaceContainer,
            contentColor = if (excluded) BuugooColors.Danger else BuugooColors.Muted
        )
    }
}
