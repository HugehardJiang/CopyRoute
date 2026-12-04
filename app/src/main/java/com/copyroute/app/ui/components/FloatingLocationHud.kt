package com.copyroute.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.LoopMode
import com.copyroute.app.model.PlaybackConfig
import com.copyroute.app.model.PlaybackSnapshot
import com.copyroute.app.model.PlaybackStatus
import com.copyroute.app.model.SpeedMode
import com.copyroute.app.model.VirtualLocationState
import com.copyroute.app.ui.theme.BuugooColors
import com.copyroute.app.ui.theme.BuugooType
import java.util.Locale
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FloatingLocationHud(
    virtualLocation: VirtualLocationState?,
    snapshot: PlaybackSnapshot,
    playbackConfig: PlaybackConfig,
    siteCoordSystem: CoordinateSystem,
    spoofEnabled: Boolean,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onSeek: (Float) -> Unit,
    @Suppress("UNUSED_PARAMETER") onAdjustSpeed: (Float) -> Unit,
    onSelectSpeedMps: (Float) -> Unit,
    onSelectSpeedMultiplier: (Float) -> Unit,
    onSetSpeedMode: (SpeedMode) -> Unit,
    onChangeCoordSystem: (CoordinateSystem) -> Unit,
    onSwitchRouteClick: () -> Unit,
    onSelectLoopMode: (LoopMode) -> Unit = {},
    onSelectRepeatCount: (Int) -> Unit = {},
    isUsingRealLocation: Boolean = false,
    realPassthroughLocation: VirtualLocationState? = null,
    isTransitioningToReal: Boolean = false,
    isReturningToSim: Boolean = false,
    willResumeOnArrival: Boolean = false,
    realTransitionProgress: Float = 0f,
    remainingTransitMeters: Double = 0.0,
    dragModifier: Modifier = Modifier,
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    onToggleRealLocation: () -> Unit = {},
    excludedCheckpointCount: Int = 0,
    onOpenCheckpointFilter: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var internalExpanded by remember { mutableStateOf(false) }
    val isHudExpanded = expanded ?: internalExpanded
    val setHudExpanded: (Boolean) -> Unit = { next ->
        if (onExpandedChange != null) {
            onExpandedChange(next)
        } else {
            internalExpanded = next
        }
    }

    val isPlaying = snapshot.status == PlaybackStatus.PLAYING
    val effectiveLocation = if (isUsingRealLocation || isReturningToSim) realPassthroughLocation else virtualLocation
    val isEffectiveActive = effectiveLocation?.active == true
    val dotColor = when {
        isUsingRealLocation -> BuugooColors.Danger
        isReturningToSim -> BuugooColors.Accent
        !spoofEnabled -> BuugooColors.Danger
        isPlaying -> BuugooColors.Accent
        isEffectiveActive -> BuugooColors.Warning
        else -> BuugooColors.Muted
    }

    val (lat, lon) = effectiveLocation?.latLonFor(siteCoordSystem) ?: (0.0 to 0.0)
    val simulatedSpeedLabel = when {
        isPlaying -> FormatUtils.formatSpeedCompact(effectiveLocation?.speedMps ?: snapshot.currentSpeedMps)
        isEffectiveActive -> "驻留"
        else -> "未定位"
    }
    val collapsedLabel = when {
        isUsingRealLocation && isTransitioningToReal ->
            "去真实 ${FormatUtils.formatDistance(remainingTransitMeters)}"
        isUsingRealLocation -> {
            val realLoc = realPassthroughLocation
            if (realLoc != null && realLoc.active && realLoc.speedMps > 0.2f) {
                "真实 ${FormatUtils.formatSpeedCompact(realLoc.speedMps)}"
            } else {
                "真实位置"
            }
        }
        isReturningToSim ->
            "回模拟 ${FormatUtils.formatDistance(remainingTransitMeters)}"
        else -> simulatedSpeedLabel
    }

    val cornerRadius by animateDpAsState(
        targetValue = if (isHudExpanded) 24.dp else 20.dp,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 340f),
        label = "hud_corner_radius"
    )
    val containerBg by animateColorAsState(
        targetValue = when {
            isUsingRealLocation && !isHudExpanded -> BuugooColors.Danger
            isUsingRealLocation && isHudExpanded -> BuugooColors.DangerTint
            else -> BuugooColors.SurfaceContainerLowest
        },
        animationSpec = spring(stiffness = 380f),
        label = "hud_bg"
    )
    val containerBorder by animateColorAsState(
        targetValue = when {
            isUsingRealLocation -> BuugooColors.Danger
            isReturningToSim -> BuugooColors.Accent
            else -> BuugooColors.OutlineVariant
        },
        animationSpec = spring(stiffness = 380f),
        label = "hud_border"
    )

    var hasInitialized by remember { mutableStateOf(false) }
    var scaleImpulse by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(isHudExpanded) {
        if (!hasInitialized) {
            hasInitialized = true
        } else {
            scaleImpulse = if (isHudExpanded) 1.035f else 0.95f
            delay(55L)
            scaleImpulse = 1f
        }
    }
    val bounceScale by animateFloatAsState(
        targetValue = scaleImpulse,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 460f),
        label = "hud_bounce_scale"
    )

    val containerShape = RoundedCornerShape(cornerRadius)
    val borderWidth = if (isUsingRealLocation && isHudExpanded) 1.5.dp else 1.dp

    // Single persistent morphing container with 8dp outer shadow room and zero Modifier.shadow()
    Box(
        modifier = modifier
            .padding(8.dp)
            .graphicsLayer {
                scaleX = bounceScale
                scaleY = bounceScale
            }
            .then(if (!isHudExpanded) dragModifier else Modifier)
    ) {
        Box(
            modifier = Modifier
                .drawBehind {
                    val baseColor = if (isUsingRealLocation) BuugooColors.Danger else Color(0xFF141413)
                    val radiusPx = cornerRadius.toPx()
                    val layers = if (isUsingRealLocation) {
                        listOf(
                            Triple(6.dp.toPx(), 2.5.dp.toPx(), 0.04f),
                            Triple(3.5.dp.toPx(), 1.5.dp.toPx(), 0.08f),
                            Triple(1.5.dp.toPx(), 0.75.dp.toPx(), 0.14f)
                        )
                    } else {
                        listOf(
                            Triple(6.dp.toPx(), 2.5.dp.toPx(), 0.018f),
                            Triple(3.5.dp.toPx(), 1.5.dp.toPx(), 0.035f),
                            Triple(1.5.dp.toPx(), 0.75.dp.toPx(), 0.06f)
                        )
                    }
                    layers.forEach { (spreadPx, offsetYPx, alpha) ->
                        val r = radiusPx + spreadPx
                        drawRoundRect(
                            color = baseColor.copy(alpha = alpha),
                            topLeft = Offset(-spreadPx, -spreadPx * 0.4f + offsetYPx),
                            size = Size(
                                width = size.width + spreadPx * 2f,
                                height = size.height + spreadPx * 2f
                            ),
                            cornerRadius = CornerRadius(r, r)
                        )
                    }
                }
                .clip(containerShape)
                .background(containerBg)
                .border(width = borderWidth, color = containerBorder, shape = containerShape)
                .animateContentSize(
                    animationSpec = spring(dampingRatio = 0.62f, stiffness = 310f)
                )
        ) {
            AnimatedContent(
                targetState = isHudExpanded,
                transitionSpec = {
                    (fadeIn(tween(durationMillis = 160, delayMillis = 40)) +
                        scaleIn(
                            initialScale = 0.92f,
                            animationSpec = spring(dampingRatio = 0.66f, stiffness = 400f)
                        ))
                        .togetherWith(
                            fadeOut(tween(durationMillis = 80)) +
                                scaleOut(
                                    targetScale = 0.95f,
                                    animationSpec = tween(durationMillis = 80)
                                )
                        )
                        .using(SizeTransform(clip = false) { _, _ -> snap() })
                },
                label = "hud_collapse"
            ) { targetExpanded ->
                if (!targetExpanded) {
                    // Compact non-obstructing collapsed capsule
                    Row(
                        modifier = Modifier
                            .height(40.dp)
                            .clickable { setHudExpanded(true) }
                            .padding(start = 10.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isUsingRealLocation) BuugooColors.Surface else dotColor)
                        )
                        Text(
                            text = collapsedLabel,
                            style = BuugooType.MonoData.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = if (isUsingRealLocation) BuugooColors.Surface else BuugooColors.Ink,
                            maxLines = 1,
                            softWrap = false
                        )

                        if (snapshot.routeId != null) {
                            BuugooCompactIconButton(
                                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "暂停" else "播放",
                                onClick = onPlayPause,
                                size = 28.dp,
                                iconSize = 16.dp,
                                shape = CircleShape,
                                containerColor = if (isUsingRealLocation) {
                                    BuugooColors.Surface.copy(alpha = 0.22f)
                                } else {
                                    BuugooColors.Ink
                                },
                                contentColor = BuugooColors.Surface
                            )
                        }

                        BuugooCompactIconButton(
                            icon = Icons.Rounded.MyLocation,
                            contentDescription = if (isUsingRealLocation) "退出真实位置" else "临时使用真实位置",
                            onClick = onToggleRealLocation,
                            size = 28.dp,
                            iconSize = 15.dp,
                            shape = CircleShape,
                            containerColor = if (isUsingRealLocation) {
                                BuugooColors.SurfaceContainerLowest
                            } else {
                                BuugooColors.SurfaceContainer
                            },
                            contentColor = if (isUsingRealLocation) BuugooColors.Danger else BuugooColors.Ink
                        )

                        BuugooCompactIconButton(
                            icon = Icons.Rounded.ExpandLess,
                            contentDescription = "展开面板",
                            onClick = { setHudExpanded(true) },
                            size = 22.dp,
                            iconSize = 16.dp,
                            shape = CircleShape,
                            containerColor = Color.Transparent,
                            contentColor = if (isUsingRealLocation) BuugooColors.Surface else BuugooColors.TextSecondary
                        )
                    }
                } else {
                    // Expanded HUD card
                    var showLoopPicker by remember { mutableStateOf(false) }
                    val isLooping = playbackConfig.loopMode != LoopMode.ONCE

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Header
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = when {
                                                isUsingRealLocation && isTransitioningToReal ->
                                                    "前往真实位置 · 剩 ${FormatUtils.formatDistance(remainingTransitMeters)}"
                                                isUsingRealLocation -> "正在使用真实位置"
                                                isReturningToSim ->
                                                    "返回模拟位置 · 剩 ${FormatUtils.formatDistance(remainingTransitMeters)}"
                                                else -> snapshot.routeName.ifEmpty { "静态虚拟定位" }
                                            },
                                            fontSize = 14.sp,
                                            fontWeight = if (isUsingRealLocation || isReturningToSim) FontWeight.SemiBold else FontWeight.Medium,
                                            color = when {
                                                isUsingRealLocation -> BuugooColors.Danger
                                                isReturningToSim -> BuugooColors.AccentActive
                                                else -> BuugooColors.Ink
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(
                                                    when {
                                                        isUsingRealLocation -> BuugooColors.DangerTintSoft
                                                        isReturningToSim -> BuugooColors.PrimaryContainer
                                                        else -> BuugooColors.SurfaceContainer
                                                    }
                                                )
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = FormatUtils.coordSystemLabel(siteCoordSystem),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = when {
                                                    isUsingRealLocation -> BuugooColors.Danger
                                                    isReturningToSim -> BuugooColors.OnPrimaryContainer
                                                    else -> BuugooColors.TextSecondary
                                                },
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                    Text(
                                        text = when {
                                            isEffectiveActive -> "${FormatUtils.formatCoord(lat, lon)}  ·  航向 ${FormatUtils.formatBearing(effectiveLocation?.bearingDeg ?: 0f)}"
                                            isUsingRealLocation || isReturningToSim -> "等待设备 GPS 定位"
                                            else -> "当前未激活虚拟位置"
                                        },
                                        style = BuugooType.MonoMuted,
                                        color = if (isUsingRealLocation) BuugooColors.Danger.copy(alpha = 0.85f) else BuugooColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (snapshot.routeId != null) {
                                    val loopText = formatLoopCounter(snapshot, playbackConfig.loopMode)
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(if (isLooping) BuugooColors.PrimaryContainer else BuugooColors.SurfaceContainer)
                                            .clickable { showLoopPicker = !showLoopPicker }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = hudLoopModeIcon(playbackConfig.loopMode),
                                            contentDescription = "循环模式",
                                            tint = if (isLooping) BuugooColors.OnPrimaryContainer else BuugooColors.TextSecondary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = loopText,
                                            style = BuugooType.MonoData.copy(
                                                fontSize = 11.sp,
                                                fontWeight = if (isLooping) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (isLooping) BuugooColors.OnPrimaryContainer else BuugooColors.TextSecondary
                                            ),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        Icon(
                                            imageVector = if (showLoopPicker) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = null,
                                            tint = if (isLooping) BuugooColors.OnPrimaryContainer else BuugooColors.TextSecondary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(4.dp))
                                }
                                BuugooCompactIconButton(
                                    icon = Icons.Rounded.ExpandMore,
                                    contentDescription = "收起面板",
                                    onClick = { setHudExpanded(false) },
                                    size = 28.dp,
                                    iconSize = 20.dp,
                                    containerColor = Color.Transparent,
                                    contentColor = if (isUsingRealLocation) BuugooColors.Danger else BuugooColors.TextSecondary
                                )
                            }
                        }

                        // Route seek slider
                        if (snapshot.routeId != null && snapshot.totalPoints >= 2) {
                            Column {
                                BuugooSlider(
                                    value = snapshot.progressFraction.coerceIn(0f, 1f),
                                    onValueChange = onSeek
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${FormatUtils.formatDistance(snapshot.elapsedDistanceMeters)} / ${FormatUtils.formatDistance(snapshot.totalDistanceMeters)}",
                                        style = BuugooType.MonoMuted
                                    )
                                    Text(
                                        text = "${(snapshot.progressFraction * 100).toInt()}%",
                                        style = BuugooType.MonoMuted
                                    )
                                }
                            }
                        }

                        // Transport controls + loop quick button + speed mode toggle
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FlowRow(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (snapshot.routeId != null) {
                                    BuugooCompactIconButton(
                                        icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlaying) "暂停" else "开始",
                                        onClick = onPlayPause,
                                        size = 34.dp,
                                        iconSize = 18.dp,
                                        shape = CircleShape,
                                        containerColor = BuugooColors.Ink,
                                        contentColor = BuugooColors.Canvas
                                    )
                                    BuugooCompactIconButton(
                                        icon = Icons.Rounded.Stop,
                                        contentDescription = "停止回起点",
                                        onClick = onStop,
                                        size = 34.dp,
                                        iconSize = 18.dp,
                                        shape = CircleShape,
                                        containerColor = BuugooColors.SurfaceContainer,
                                        contentColor = BuugooColors.Ink
                                    )
                                }

                                BuugooOutlineButton(
                                    text = "路线",
                                    icon = Icons.Rounded.Route,
                                    onClick = onSwitchRouteClick,
                                    height = 34.dp,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                                )

                                if (isUsingRealLocation) {
                                    Row(
                                        modifier = Modifier
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(BuugooColors.Danger)
                                            .clickable(onClick = onToggleRealLocation)
                                            .padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MyLocation,
                                            contentDescription = "切回模拟",
                                            tint = BuugooColors.SurfaceContainerLowest,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = "切回模拟",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = BuugooColors.SurfaceContainerLowest,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                } else {
                                    BuugooOutlineButton(
                                        text = "真实位置",
                                        icon = Icons.Rounded.MyLocation,
                                        onClick = onToggleRealLocation,
                                        height = 34.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                                    )
                                }

                                val hasExcluded = excludedCheckpointCount > 0
                                Row(
                                    modifier = Modifier
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (hasExcluded) BuugooColors.PrimaryContainer else BuugooColors.SurfaceContainer)
                                        .clickable(onClick = onOpenCheckpointFilter)
                                        .padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.VideocamOff,
                                        contentDescription = "打卡点位过滤",
                                        tint = if (hasExcluded) BuugooColors.OnPrimaryContainer else BuugooColors.TextSecondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = if (hasExcluded) "已排 $excludedCheckpointCount 点" else "点位过滤",
                                        fontSize = 12.sp,
                                        fontWeight = if (hasExcluded) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (hasExcluded) BuugooColors.OnPrimaryContainer else BuugooColors.TextSecondary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }

                                if (snapshot.routeId != null) {
                                    val chipLabel = when (playbackConfig.loopMode) {
                                        LoopMode.REPEAT_N -> "重复${playbackConfig.repeatCount}次"
                                        LoopMode.PING_PONG_N -> "往返${playbackConfig.repeatCount}次"
                                        else -> FormatUtils.loopModeLabel(playbackConfig.loopMode)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(if (isLooping) BuugooColors.PrimaryContainer else BuugooColors.SurfaceContainer)
                                            .clickable { showLoopPicker = !showLoopPicker }
                                            .padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = hudLoopModeIcon(playbackConfig.loopMode),
                                            contentDescription = "切换循环模式",
                                            tint = if (isLooping) BuugooColors.OnPrimaryContainer else BuugooColors.TextSecondary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = chipLabel,
                                            fontSize = 12.sp,
                                            fontWeight = if (isLooping) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isLooping) BuugooColors.OnPrimaryContainer else BuugooColors.TextSecondary,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }

                            if (snapshot.routeId != null) {
                                val isMultiplier = playbackConfig.speedMode == SpeedMode.MULTIPLIER
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(BuugooColors.SurfaceContainer)
                                        .padding(3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Speed,
                                        contentDescription = null,
                                        tint = BuugooColors.Accent,
                                        modifier = Modifier
                                            .padding(start = 5.dp, end = 3.dp)
                                            .size(13.dp)
                                    )
                                    SpeedModePillOption(
                                        label = "m/s",
                                        selected = !isMultiplier,
                                        onClick = { onSetSpeedMode(SpeedMode.CONSTANT_MPS) }
                                    )
                                    SpeedModePillOption(
                                        label = "倍率",
                                        selected = isMultiplier,
                                        onClick = { onSetSpeedMode(SpeedMode.MULTIPLIER) }
                                    )
                                }
                            }
                        }

                        // Inline Loop Mode Panel
                        AnimatedVisibility(visible = showLoopPicker && snapshot.routeId != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(BuugooColors.SurfaceContainerLow)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "循环模式",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = BuugooColors.Ink
                                    )
                                    Text(
                                        text = FormatUtils.loopModeLabel(playbackConfig.loopMode),
                                        style = BuugooType.MonoData
                                    )
                                }
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    LoopMode.entries.forEach { mode ->
                                        SelectableChip(
                                            label = FormatUtils.loopModeLabel(mode),
                                            icon = hudLoopModeIcon(mode),
                                            selected = playbackConfig.loopMode == mode,
                                            onClick = { onSelectLoopMode(mode) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                                if (playbackConfig.loopMode == LoopMode.REPEAT_N ||
                                    playbackConfig.loopMode == LoopMode.PING_PONG_N
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "重复次数",
                                            fontSize = 12.sp,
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
                                                    onSelectRepeatCount((playbackConfig.repeatCount - 1).coerceAtLeast(1))
                                                },
                                                size = 28.dp,
                                                iconSize = 15.dp,
                                                shape = CircleShape,
                                                containerColor = BuugooColors.SurfaceContainerLowest,
                                                borderColor = BuugooColors.OutlineVariant
                                            )
                                            Text(
                                                text = "${playbackConfig.repeatCount} 次",
                                                style = BuugooType.MonoData,
                                                modifier = Modifier.padding(horizontal = 4.dp)
                                            )
                                            BuugooCompactIconButton(
                                                icon = Icons.Rounded.Add,
                                                contentDescription = "增加",
                                                onClick = {
                                                    onSelectRepeatCount((playbackConfig.repeatCount + 1).coerceAtMost(99))
                                                },
                                                size = 28.dp,
                                                iconSize = 15.dp,
                                                shape = CircleShape,
                                                containerColor = BuugooColors.SurfaceContainerLowest,
                                                borderColor = BuugooColors.OutlineVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Bidirectional passthrough / smooth transit status banner
                        if (isUsingRealLocation) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(BuugooColors.Danger)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MyLocation,
                                        contentDescription = null,
                                        tint = BuugooColors.Surface,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (isTransitioningToReal) {
                                            "正按设定速度平滑移向真实位置，可随时调节下方速度滑块，点击播放可平滑返回模拟。"
                                        } else {
                                            "当前正在向网页提供设备真实位置，路径模拟已暂停。点击「切回模拟」或播放按钮即可平滑返回。"
                                        },
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        color = BuugooColors.Surface
                                    )
                                }
                                if (isTransitioningToReal) {
                                    val clampedProgress = realTransitionProgress.coerceIn(0f, 1f)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(BuugooColors.Surface.copy(alpha = 0.28f))
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(clampedProgress)
                                                .fillMaxHeight()
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(BuugooColors.Surface)
                                        )
                                    }
                                }
                            }
                        } else if (isReturningToSim) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(BuugooColors.PrimaryContainer)
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Route,
                                        contentDescription = null,
                                        tint = BuugooColors.OnPrimaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (willResumeOnArrival) {
                                            "正按设定速度返回模拟路线，到达后将自动继续回放。"
                                        } else {
                                            "正按设定速度返回模拟位置，点击播放可在到达后自动继续。"
                                        },
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        color = BuugooColors.OnPrimaryContainer
                                    )
                                }
                                val clampedProgress = realTransitionProgress.coerceIn(0f, 1f)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(BuugooColors.Accent.copy(alpha = 0.22f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(clampedProgress)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(BuugooColors.Accent)
                                    )
                                }
                            }
                        }

                        // Speed Control Panel
                        if (snapshot.routeId != null && !(isUsingRealLocation && !isTransitioningToReal)) {
                            val isMultiplier = playbackConfig.speedMode == SpeedMode.MULTIPLIER
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(BuugooColors.SurfaceContainerLow)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    if (isMultiplier) {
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
                                                text = "录制倍率",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = BuugooColors.Ink,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                        Text(
                                            text = String.format(Locale.US, "%.1fx", playbackConfig.speedMultiplier),
                                            style = BuugooType.MonoData,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    } else {
                                        val (regimeIcon, regimeLabel) = speedRegimeIconAndLabel(playbackConfig.constantSpeedMps)
                                        Row(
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
                                                text = regimeLabel,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = BuugooColors.Ink,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                        Text(
                                            text = FormatUtils.formatSpeedMps(playbackConfig.constantSpeedMps),
                                            style = BuugooType.MonoData,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                if (isMultiplier) {
                                    BuugooSlider(
                                        value = playbackConfig.speedMultiplier.coerceIn(0.25f, 5.0f),
                                        onValueChange = onSelectSpeedMultiplier,
                                        valueRange = 0.25f..5.0f
                                    )
                                } else {
                                    val sliderMax = maxOf(20.0f, playbackConfig.constantSpeedMps)
                                    BuugooSlider(
                                        value = playbackConfig.constantSpeedMps.coerceIn(0.5f, sliderMax),
                                        onValueChange = onSelectSpeedMps,
                                        valueRange = 0.5f..sliderMax
                                    )
                                }

                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (isMultiplier) {
                                        listOf(0.5f, 1.0f, 1.5f, 2.0f, 3.0f).forEach { mult ->
                                            val selected = kotlin.math.abs(playbackConfig.speedMultiplier - mult) < 0.05f
                                            SelectableChip(
                                                label = String.format(Locale.US, "%.1fx", mult),
                                                selected = selected,
                                                onClick = { onSelectSpeedMultiplier(mult) },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
                                            )
                                        }
                                    } else {
                                        val quickSpeedPresets = listOf(
                                            Triple("走路", 1.4f, Icons.AutoMirrored.Rounded.DirectionsWalk),
                                            Triple("跑步", 3.2f, Icons.AutoMirrored.Rounded.DirectionsRun),
                                            Triple("骑行", 6.0f, Icons.AutoMirrored.Rounded.DirectionsBike),
                                            Triple("博尔特", 10.4f, Icons.Rounded.Bolt),
                                            Triple("驾车", 13.9f, Icons.Rounded.DirectionsCar)
                                        )
                                        quickSpeedPresets.forEach { (label, mps, icon) ->
                                            val selected = kotlin.math.abs(playbackConfig.constantSpeedMps - mps) < 0.15f
                                            SelectableChip(
                                                label = label,
                                                icon = icon,
                                                selected = selected,
                                                onClick = { onSelectSpeedMps(mps) },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        BuugooDivider()

                        // Quick coordinate system & sensor status
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FlowRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    CoordinateSystem.WGS84,
                                    CoordinateSystem.GCJ02,
                                    CoordinateSystem.BD09
                                ).forEach { cs ->
                                    SelectableChip(
                                        label = FormatUtils.coordSystemLabel(cs),
                                        selected = siteCoordSystem == cs,
                                        onClick = { onChangeCoordSystem(cs) },
                                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
                            Text(
                                text = if (playbackConfig.antiDetect.sensorSimulationEnabled) {
                                    "IMU 模拟开"
                                } else {
                                    "IMU 模拟关"
                                },
                                style = BuugooType.MonoMuted,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedModePillOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) BuugooColors.PrimaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) BuugooColors.OnPrimaryContainer else BuugooColors.TextSecondary,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun formatLoopCounter(snapshot: PlaybackSnapshot, loopMode: LoopMode): String {
    val dir = if (snapshot.isReversed) "返程 " else ""
    return when (loopMode) {
        LoopMode.INFINITE, LoopMode.PING_PONG_INFINITE -> "${dir}第 ${snapshot.currentLoop} 轮"
        LoopMode.ONCE -> "单次"
        LoopMode.REPEAT_N, LoopMode.PING_PONG_N -> "${dir}${snapshot.currentLoop}/${snapshot.targetLoops}"
    }
}

private fun hudLoopModeIcon(mode: LoopMode): ImageVector = when (mode) {
    LoopMode.ONCE -> Icons.Rounded.RepeatOne
    LoopMode.REPEAT_N -> Icons.Rounded.Repeat
    LoopMode.INFINITE -> Icons.Rounded.AllInclusive
    LoopMode.PING_PONG_N -> Icons.Rounded.SwapHoriz
    LoopMode.PING_PONG_INFINITE -> Icons.Rounded.SyncAlt
}
