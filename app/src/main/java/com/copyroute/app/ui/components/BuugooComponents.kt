package com.copyroute.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.copyroute.app.ui.theme.BuugooColors
import com.copyroute.app.ui.theme.BuugooType

data class BuugooNavTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon
)

@Composable
fun CopyRouteTopBar(
    eyebrow: String,
    title: String,
    modifier: Modifier = Modifier,
    useSerifTitle: Boolean = false,
    overlayFade: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val headerContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = eyebrow.uppercase(),
                    style = BuugooType.Eyebrow,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = title,
                    style = if (useSerifTitle) BuugooType.DisplaySerif else BuugooType.TopBarTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = actions
            )
        }
    }

    if (overlayFade) {
        val fadeBrush = remember {
            Brush.verticalGradient(
                0.0f to BuugooColors.Canvas,
                0.25f to BuugooColors.Canvas.copy(alpha = 0.94f),
                0.55f to BuugooColors.Canvas.copy(alpha = 0.76f),
                0.82f to BuugooColors.Canvas.copy(alpha = 0.28f),
                1.0f to BuugooColors.Canvas.copy(alpha = 0f)
            )
        }
        Column(modifier = modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BuugooColors.Canvas)
                    .statusBarsPadding()
            ) {
                headerContent()
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .background(fadeBrush)
            )
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .background(BuugooColors.Canvas)
                .statusBarsPadding()
        ) {
            headerContent()
        }
    }
}

@Composable
fun BuugooDivider(
    modifier: Modifier = Modifier,
    color: Color = BuugooColors.Divider
) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 1.dp,
        color = color
    )
}

/**
 * M3 Filled Tonal card (20dp radius, #F2F0E8 SurfaceContainerLow, borderless by default).
 */
@Composable
fun BuugooCard(
    modifier: Modifier = Modifier,
    containerColor: Color = BuugooColors.SurfaceContainerLow,
    cornerRadius: Dp = 20.dp,
    borderColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerColor)
            .then(if (borderColor != null) Modifier.border(1.dp, borderColor, shape) else Modifier)
            .padding(contentPadding),
        content = content
    )
}

/**
 * Primary pill button in solid Ink (#141413) with Canvas (#FAF9F5) text.
 */
@Composable
fun BuugooPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    height: Dp = 42.dp
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(height),
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = BuugooColors.Ink,
            contentColor = BuugooColors.Canvas,
            disabledContainerColor = BuugooColors.SurfaceContainerHighest,
            disabledContentColor = BuugooColors.Muted
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            disabledElevation = 0.dp
        ),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = LocalContentColor.current,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = LocalContentColor.current,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Borderless M3 tonal neutral pill button on SurfaceContainer (#EBE8DE).
 */
@Composable
fun BuugooSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    height: Dp = 40.dp
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(height),
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = BuugooColors.SurfaceContainer,
            contentColor = BuugooColors.Ink,
            disabledContainerColor = BuugooColors.SurfaceContainer.copy(alpha = 0.5f),
            disabledContentColor = BuugooColors.Tertiary
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            disabledElevation = 0.dp
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = LocalContentColor.current,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = LocalContentColor.current,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * M3 brand tonal pill button (.btn-tonal) on PrimaryContainer (#DBE8D0) with OnPrimaryContainer (#1A3012).
 */
@Composable
fun BuugooTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    height: Dp = 40.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(height),
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = BuugooColors.PrimaryContainer,
            contentColor = BuugooColors.OnPrimaryContainer,
            disabledContainerColor = BuugooColors.SurfaceContainer,
            disabledContentColor = BuugooColors.Tertiary
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            disabledElevation = 0.dp
        ),
        contentPadding = contentPadding
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = LocalContentColor.current,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = LocalContentColor.current,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * M3 Outlined pill button (transparent fill + 1dp OutlineVariant border).
 */
@Composable
fun BuugooOutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    height: Dp = 40.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(height),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) BuugooColors.OutlineVariant else BuugooColors.HairlineSubtle
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color.Transparent,
            contentColor = BuugooColors.Ink,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = BuugooColors.Tertiary
        ),
        contentPadding = contentPadding
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = LocalContentColor.current,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = LocalContentColor.current,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun BuugooDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    solid: Boolean = false,
    height: Dp = 40.dp
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(height),
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (solid) BuugooColors.Danger else BuugooColors.DangerTintSoft,
            contentColor = if (solid) BuugooColors.Canvas else BuugooColors.Danger,
            disabledContainerColor = BuugooColors.DangerTintSoft,
            disabledContentColor = BuugooColors.Danger.copy(alpha = 0.45f)
        ),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = LocalContentColor.current,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = LocalContentColor.current,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Full-pill M3 Segmented Switch (#EBE8DE SurfaceContainer track, #DBE8D0 PrimaryContainer active pill).
 */
@Composable
fun <T> BuugooSegmentedSwitch(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(BuugooColors.SurfaceContainer)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isSelected) BuugooColors.PrimaryContainer else Color.Transparent)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelect(value) }
                    .padding(vertical = 7.dp, horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) BuugooColors.OnPrimaryContainer else BuugooColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Signal-olive status chip (.chip-note).
 */
@Composable
fun BuugooChipNote(
    text: String,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    leadingDot: Boolean = false
) {
    val bg = if (active) BuugooColors.PrimaryContainer else BuugooColors.SurfaceContainer
    val fg = if (active) BuugooColors.OnPrimaryContainer else BuugooColors.TextSecondary
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (leadingDot) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (active) BuugooColors.Accent else BuugooColors.Muted)
            )
        }
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Neutral or semantic badge pill (.badge-pill).
 */
@Composable
fun BuugooBadgePill(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = BuugooColors.SurfaceContainer,
    contentColor: Color = BuugooColors.TextSecondary,
    monospace: Boolean = false
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 4dp pill progress bar using Olive Accent (#5B7A4A) over #E3E0D4 SurfaceContainerHigh track.
 */
@Composable
fun BuugooProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    trackColor: Color = BuugooColors.SurfaceContainerHigh,
    fillColor: Color = BuugooColors.Accent
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape)
            .background(trackColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(clamped)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(fillColor)
        )
    }
}

/**
 * White input field (12dp radius) with OutlineVariant border and Olive #5B7A4A focus border.
 */
@Composable
fun BuugooTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    label: String? = null,
    singleLine: Boolean = true,
    monospace: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: @Composable (() -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor = if (focused) BuugooColors.Accent else BuugooColors.OutlineVariant
    val borderWidth = if (focused) 1.5.dp else 1.dp

    Column(modifier = modifier) {
        if (!label.isNullOrEmpty()) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = BuugooColors.TextSecondary,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(BuugooColors.SurfaceContainerLowest)
                .border(borderWidth, borderColor, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = if (monospace) 13.sp else 14.sp,
                        fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif,
                        color = BuugooColors.Tertiary,
                        maxLines = if (singleLine) 1 else 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    textStyle = TextStyle(
                        fontSize = if (monospace) 13.sp else 14.sp,
                        fontFamily = if (monospace) FontFamily.Monospace else FontFamily.SansSerif,
                        color = BuugooColors.Ink
                    ),
                    cursorBrush = SolidColor(BuugooColors.Accent),
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                )
            }
            if (trailing != null) {
                Spacer(modifier = Modifier.width(8.dp))
                trailing()
            }
        }
    }
}

/**
 * Custom BUUGOO M3 variable-diameter switch (.switch): 44x26dp pill track with animated knob.
 */
@Composable
fun BuugooSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) BuugooColors.Accent else BuugooColors.SurfaceContainerHighest,
        animationSpec = tween(durationMillis = 200),
        label = "switchTrack"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) BuugooColors.Accent else Color(0x5C141413),
        animationSpec = tween(durationMillis = 200),
        label = "switchBorder"
    )
    val knobColor by animateColorAsState(
        targetValue = if (checked) BuugooColors.SurfaceContainerLowest else Color(0x8A141413),
        animationSpec = tween(durationMillis = 180),
        label = "switchKnobColor"
    )
    val knobSize by animateDpAsState(
        targetValue = if (checked) 18.dp else 12.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "switchKnobSize"
    )
    val knobOffsetX by animateDpAsState(
        targetValue = if (checked) 22.dp else 7.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "switchKnobOffset"
    )

    Box(
        modifier = modifier
            .size(width = 44.dp, height = 26.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(CircleShape)
            .background(trackColor)
            .border(1.8.dp, borderColor, CircleShape)
            .then(
                if (onCheckedChange != null) {
                    Modifier.clickable(
                        enabled = enabled,
                        role = Role.Switch,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onCheckedChange(!checked) }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = knobOffsetX)
                .size(knobSize)
                .clip(CircleShape)
                .background(knobColor)
        )
    }
}

/**
 * Borderless M3 bottom navigation bar on #F2F0E8 SurfaceContainerLow with #DBE8D0 pill indicator.
 */
@Composable
fun BuugooBottomBar(
    tabs: List<BuugooNavTab>,
    currentRoute: String?,
    onSelect: (BuugooNavTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(BuugooColors.SurfaceContainerLow)
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val selected = currentRoute == tab.route
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelect(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 56.dp, height = 30.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (selected) BuugooColors.PrimaryContainer else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.icon,
                            contentDescription = tab.label,
                            tint = if (selected) BuugooColors.OnPrimaryContainer else BuugooColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = tab.label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) BuugooColors.Ink else BuugooColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Inverse M3 snackbar host (#292927 InverseSurface container, #F6F5F0 InverseOnSurface text, 16dp radius).
 */
@Composable
fun BuugooSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier
    ) { data ->
        Surface(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = BuugooColors.InverseSurface,
            contentColor = BuugooColors.InverseOnSurface,
            shadowElevation = 6.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = data.visuals.message,
                    color = BuugooColors.InverseOnSurface,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                val actionLabel = data.visuals.actionLabel
                if (!actionLabel.isNullOrEmpty()) {
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = actionLabel,
                        color = BuugooColors.PrimaryContainer,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { data.performAction() }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun BuugooEmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    BuugooCard(
        modifier = modifier,
        contentPadding = PaddingValues(24.dp)
    ) {
        Text(
            text = title,
            style = BuugooType.SectionSerif
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = body,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = BuugooColors.TextSecondary
        )
        if (!actionLabel.isNullOrEmpty() && onAction != null) {
            Spacer(modifier = Modifier.height(16.dp))
            BuugooPrimaryButton(
                text = actionLabel,
                onClick = onAction
            )
        }
    }
}

/**
 * Compact icon button implemented with Box so visual and layout bounds match exact [size]
 * without Material 3 IconButton's 48dp minimumInteractiveComponentSize inflation.
 */
@Composable
fun BuugooCompactIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    iconSize: Dp = 18.dp,
    shape: Shape = CircleShape,
    containerColor: Color = Color.Transparent,
    contentColor: Color = BuugooColors.Ink,
    borderColor: Color? = null,
    enabled: Boolean = true
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(containerColor)
            .then(if (borderColor != null) Modifier.border(1.dp, borderColor, shape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) contentColor else BuugooColors.Tertiary,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Editorial BUUGOO slider: 4dp rounded pill track (#E8E6DC inactive, #5B7A4A olive active)
 * and 16dp crisp white circle thumb with 2dp Ink (#141413) border and subtle 2dp shadow.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuugooSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val clampedValue = value.coerceIn(valueRange.start, valueRange.endInclusive)

    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 28.dp) {
        Slider(
            value = clampedValue,
            onValueChange = onValueChange,
            modifier = modifier
                .fillMaxWidth()
                .height(28.dp),
            enabled = enabled,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            interactionSource = interactionSource,
            thumb = {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .shadow(elevation = 2.dp, shape = CircleShape, clip = false)
                        .clip(CircleShape)
                        .background(if (enabled) BuugooColors.Surface else BuugooColors.CanvasSoft)
                        .border(
                            width = 2.dp,
                            color = if (enabled) BuugooColors.Ink else BuugooColors.Muted,
                            shape = CircleShape
                        )
                )
            },
            track = { sliderState ->
                val span = (sliderState.valueRange.endInclusive - sliderState.valueRange.start)
                    .coerceAtLeast(1e-6f)
                val fraction = ((sliderState.value - sliderState.valueRange.start) / span)
                    .coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(BuugooColors.SurfaceContainerHigh)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(if (enabled) BuugooColors.Accent else BuugooColors.Muted)
                    )
                }
            }
        )
    }
}

fun speedRegimeIconAndLabel(mps: Float): Pair<ImageVector, String> = when {
    mps < 2.3f -> Icons.AutoMirrored.Rounded.DirectionsWalk to "走路"
    mps < 5.0f -> Icons.AutoMirrored.Rounded.DirectionsRun to "跑步"
    mps < 8.5f -> Icons.AutoMirrored.Rounded.DirectionsBike to "骑行"
    mps < 12.0f -> Icons.Rounded.Bolt to "博尔特模式"
    else -> Icons.Rounded.DirectionsCar to "驾车"
}

@Composable
internal fun SelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
) {
    val bg = if (selected) BuugooColors.PrimaryContainer else BuugooColors.SurfaceContainer
    val textColor = if (selected) BuugooColors.OnPrimaryContainer else BuugooColors.TextSecondary

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            softWrap = false
        )
    }
}
