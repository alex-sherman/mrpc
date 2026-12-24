package io.asherman.enlight.wear.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.scrollAway
import com.google.gson.JsonElement
import io.asherman.enlight.wear.R
import io.asherman.enlight.wear.data.ControlItem
import io.asherman.enlight.wear.data.ControlType
import io.asherman.enlight.wear.data.IndexedControl
import io.asherman.enlight.wear.data.WatchRow
import io.asherman.enlight.wear.data.WearJson
import io.asherman.enlight.wear.data.buildWatchRows
import io.asherman.enlight.wear.ui.theme.AshermanColors
import io.asherman.enlight.wear.ui.theme.FadingHorizontalHairline
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun ControlsScreen(
    uiState: EnlightWatchUiState,
    onToggle: (ControlItem) -> Unit,
    onButton: (ControlItem) -> Unit,
    onSliderStep: (ControlItem, Float) -> Unit,
    onOpenSlider: (Int) -> Unit,
    onOpenColor: (Int) -> Unit,
    onRefresh: () -> Unit,
    onDismissStatus: () -> Unit
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 1)
    val focusRequester = rememberActiveFocusRequester()
    val haptics = LocalHapticFeedback.current
    val rows = remember(uiState.controls) { buildWatchRows(uiState.controls) }

    Scaffold(
        timeText = {
            TimeText(modifier = Modifier.scrollAway(listState))
        },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AshermanColors.BgCanvas)
        ) {
            ScalingLazyColumn(
                state = listState,
                autoCentering = AutoCenteringParams(itemIndex = 1),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .rotaryScrollable(
                        behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                        focusRequester = focusRequester
                    )
            ) {
                item(key = "header") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HeaderStatusRow(
                            phoneConnected = uiState.phoneConnected,
                            isSyncing = uiState.isSyncing
                        )
                        FadingHorizontalHairline()
                    }
                }

                if (rows.isEmpty()) {
                    item(key = "empty") {
                        EmptyControlsSection(
                            phoneConnected = uiState.phoneConnected,
                            isSyncing = uiState.isSyncing,
                            onSyncClick = onRefresh
                        )
                    }
                } else {
                    itemsIndexed(
                        items = rows,
                        key = { _, row -> row.key }
                    ) { index, row ->
                        val prevIsPair = index > 0 && rows[index - 1] is WatchRow.PairRow
                        val nextIsPair = index < rows.lastIndex && rows[index + 1] is WatchRow.PairRow

                        when (row) {
                            is WatchRow.PairRow -> {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .drawBehind {
                                                // Central vertical 1dp spine hairline fading at open top/bottom ends
                                                val strokeW = 1.dp.toPx()
                                                val x = (size.width - strokeW) / 2f
                                                val topColor = if (prevIsPair) AshermanColors.Hairline else Color.Transparent
                                                val bottomColor = if (nextIsPair) AshermanColors.Hairline else Color.Transparent
                                                drawRect(
                                                    brush = Brush.verticalGradient(
                                                        0f to topColor,
                                                        0.28f to AshermanColors.Hairline,
                                                        0.72f to AshermanColors.Hairline,
                                                        1f to bottomColor
                                                    ),
                                                    topLeft = Offset(x, 0f),
                                                    size = Size(strokeW, size.height)
                                                )
                                            }
                                    ) {
                                        MirroredTileSlot(
                                            entry = row.left,
                                            isLeftColumn = true,
                                            stateValue = uiState.states[row.left.item.path],
                                            isPending = uiState.pendingPaths.contains(row.left.item.path),
                                            onToggle = {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onToggle(it)
                                            },
                                            onButton = {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onButton(it)
                                            },
                                            onOpenColor = onOpenColor,
                                            modifier = Modifier.weight(1f)
                                        )
                                        val right = row.right
                                        if (right != null) {
                                            MirroredTileSlot(
                                                entry = right,
                                                isLeftColumn = false,
                                                stateValue = uiState.states[right.item.path],
                                                isPending = uiState.pendingPaths.contains(right.item.path),
                                                onToggle = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    onToggle(it)
                                                },
                                                onButton = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    onButton(it)
                                                },
                                                onOpenColor = onOpenColor,
                                                modifier = Modifier.weight(1f)
                                            )
                                        } else {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                    FadingHorizontalHairline()
                                }
                            }

                            is WatchRow.FullRow -> {
                                val item = row.control.item
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    SliderControlRow(
                                        item = item,
                                        progress = WearJson.asFloatState(uiState.states[item.path]) ?: 0f,
                                        isPending = uiState.pendingPaths.contains(item.path),
                                        onStep = { next ->
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onSliderStep(item, next)
                                        },
                                        onOpenDetail = { onOpenSlider(row.control.index) }
                                    )
                                    FadingHorizontalHairline()
                                }
                            }
                        }
                    }

                    item(key = "refresh_footer") {
                        RefreshFooterButton(
                            isSyncing = uiState.isSyncing,
                            onClick = onRefresh
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = uiState.statusMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp, start = 18.dp, end = 18.dp)
            ) {
                uiState.statusMessage?.let { msg ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(AshermanColors.BgMain)
                            .border(1.dp, AshermanColors.Hairline, RoundedCornerShape(50))
                            .clickable(onClick = onDismissStatus)
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = msg,
                            color = AshermanColors.TextHeading,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MirroredTileSlot(
    entry: IndexedControl,
    isLeftColumn: Boolean,
    stateValue: JsonElement?,
    isPending: Boolean,
    onToggle: (ControlItem) -> Unit,
    onButton: (ControlItem) -> Unit,
    onOpenColor: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    when (entry.item.type) {
        ControlType.toggle -> MirroredToggleCell(
            item = entry.item,
            isLeftColumn = isLeftColumn,
            checked = WearJson.asBooleanState(stateValue) ?: false,
            isPending = isPending,
            onClick = { onToggle(entry.item) },
            modifier = modifier
        )

        ControlType.button -> MirroredButtonCell(
            item = entry.item,
            isLeftColumn = isLeftColumn,
            isPending = isPending,
            onClick = { onButton(entry.item) },
            modifier = modifier
        )

        ControlType.color -> MirroredColorCell(
            item = entry.item,
            isLeftColumn = isLeftColumn,
            stateValue = stateValue,
            isPending = isPending,
            onClick = { onOpenColor(entry.index) },
            modifier = modifier
        )

        else -> Spacer(modifier = modifier)
    }
}

@Composable
private fun HeaderStatusRow(
    phoneConnected: Boolean,
    isSyncing: Boolean
) {
    val statusDotColor = when {
        isSyncing -> AshermanColors.WarmFilament
        phoneConnected -> AshermanColors.SageFilament
        else -> AshermanColors.TextStateOff
    }
    val statusText = when {
        isSyncing -> "Syncing"
        phoneConnected -> "Linked"
        else -> "Offline"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Enlight",
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            color = AshermanColors.TextHeading
        )
        Spacer(modifier = Modifier.height(2.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(statusDotColor)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = statusText,
                fontSize = 10.sp,
                color = AshermanColors.TextMuted
            )
        }
    }
}

@Composable
private fun MirroredToggleCell(
    item: ControlItem,
    isLeftColumn: Boolean,
    checked: Boolean,
    isPending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val isLock = item.isLock

    val filamentColor = when {
        checked && isLock -> AshermanColors.SageFilament
        checked -> AshermanColors.WarmFilament
        else -> AshermanColors.DormantFilament
    }
    val bloomInner = if (isLock) AshermanColors.SageBloomInner else AshermanColors.WarmBloomInner
    val bloomMid = if (isLock) AshermanColors.SageBloomMid else AshermanColors.WarmBloomMid
    val nameColor = when {
        checked && isLock -> AshermanColors.SageText
        else -> AshermanColors.WarmText
    }
    val stateColor = when {
        checked && isLock -> AshermanColors.SageLabel
        checked -> AshermanColors.WarmLabel
        else -> AshermanColors.TextStateOff
    }
    val stateText = if (isLock) {
        if (checked) "Locked" else "Unlocked"
    } else {
        if (checked) "On" else "Off"
    }

    Box(
        modifier = modifier
            .height(66.dp)
            .drawBehind {
                val spinePad = 10.dp.toPx()
                val topPad = 12.dp.toPx()
                val filamentRadius = 3.dp.toPx() // 6dp diameter
                val fx = if (isLeftColumn) size.width - spinePad else spinePad
                val fy = topPad

                if (checked) {
                    val bloomRadius = max(size.width, size.height) * (if (isLock) 0.72f else 0.86f)
                    drawRect(
                        brush = Brush.radialGradient(
                            0f to bloomInner,
                            0.44f to bloomMid,
                            1f to Color.Transparent,
                            center = Offset(fx, fy),
                            radius = bloomRadius
                        )
                    )
                    // Soft glow halo around 6dp filament
                    val haloRadius = 11.dp.toPx()
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to filamentColor.copy(alpha = 0.55f),
                            0.48f to filamentColor.copy(alpha = 0.14f),
                            1f to Color.Transparent,
                            center = Offset(fx, fy),
                            radius = haloRadius
                        ),
                        radius = haloRadius,
                        center = Offset(fx, fy)
                    )
                }

                if (pressed) {
                    drawRect(Color(0x0AFFFFFF))
                }

                // 6dp circular filament dot along center spine
                drawCircle(
                    color = filamentColor,
                    radius = filamentRadius,
                    center = Offset(fx, fy)
                )
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch,
                onClick = onClick
            )
            .padding(
                start = if (isLeftColumn) 12.dp else 10.dp,
                end = if (isLeftColumn) 10.dp else 12.dp,
                top = 8.dp,
                bottom = 9.dp
            )
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = if (isLeftColumn) Alignment.Start else Alignment.End
        ) {
            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(10.dp),
                    indicatorColor = if (isLock) AshermanColors.SageFilament else AshermanColors.WarmFilament,
                    trackColor = AshermanColors.BgTrack,
                    strokeWidth = 1.5.dp
                )
            } else {
                Text(
                    text = stateText,
                    fontSize = 9.5.sp,
                    color = stateColor,
                    textAlign = if (isLeftColumn) TextAlign.Start else TextAlign.End,
                    maxLines = 1
                )
            }

            Text(
                text = item.name,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium,
                color = nameColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (isLeftColumn) TextAlign.Start else TextAlign.End
            )
        }
    }
}

@Composable
private fun MirroredButtonCell(
    item: ControlItem,
    isLeftColumn: Boolean,
    isPending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pulse = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val effectivePulse = max(pulse.value, if (pressed) 0.65f else 0f)
    val methodLabel = remember(item.path) {
        val method = item.path.substringAfterLast('.', "").replace('_', ' ').trim()
        if (method.isNotEmpty()) {
            method.replaceFirstChar { it.uppercaseChar() }
        } else {
            "Action"
        }
    }

    Box(
        modifier = modifier
            .height(66.dp)
            .drawBehind {
                val spinePad = 10.dp.toPx()
                val topPad = 12.dp.toPx()
                val filamentRadius = 3.dp.toPx() // 6dp diameter
                val fx = if (isLeftColumn) size.width - spinePad else spinePad
                val fy = topPad

                if (effectivePulse > 0.01f) {
                    val bloomRadius = max(size.width, size.height) * 0.80f
                    drawRect(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.22f * effectivePulse),
                            0.44f to Color.White.copy(alpha = 0.04f * effectivePulse),
                            1f to Color.Transparent,
                            center = Offset(fx, fy),
                            radius = bloomRadius
                        )
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = effectivePulse),
                        radius = filamentRadius,
                        center = Offset(fx, fy)
                    )
                }

                // Hollow ring pip (1.5dp stroke #484642)
                drawCircle(
                    color = lerp(AshermanColors.ButtonRing, Color.White, effectivePulse),
                    radius = filamentRadius - 0.75.dp.toPx(),
                    center = Offset(fx, fy),
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = {
                    scope.launch {
                        pulse.snapTo(1f)
                        pulse.animateTo(0f, animationSpec = tween(durationMillis = 360))
                    }
                    onClick()
                }
            )
            .padding(
                start = if (isLeftColumn) 12.dp else 10.dp,
                end = if (isLeftColumn) 10.dp else 12.dp,
                top = 8.dp,
                bottom = 9.dp
            )
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = if (isLeftColumn) Alignment.Start else Alignment.End
        ) {
            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(10.dp),
                    indicatorColor = Color.White,
                    trackColor = AshermanColors.BgTrack,
                    strokeWidth = 1.5.dp
                )
            } else {
                Text(
                    text = methodLabel,
                    fontSize = 9.5.sp,
                    color = lerp(AshermanColors.WarmText, Color.White, effectivePulse),
                    textAlign = if (isLeftColumn) TextAlign.Start else TextAlign.End,
                    maxLines = 1
                )
            }

            Text(
                text = item.name,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium,
                color = lerp(AshermanColors.WarmText, Color.White, effectivePulse),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (isLeftColumn) TextAlign.Start else TextAlign.End
            )
        }
    }
}

@Composable
private fun MirroredColorCell(
    item: ControlItem,
    isLeftColumn: Boolean,
    stateValue: JsonElement?,
    isPending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rgb = WearJson.asRgbState(stateValue)
    val activeColor = if (rgb != null) {
        Color(rgb[0], rgb[1], rgb[2], 1f)
    } else {
        AshermanColors.WarmFilament
    }
    val isLit = rgb == null || (rgb[0] + rgb[1] + rgb[2]) > 0.05f
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    Box(
        modifier = modifier
            .height(66.dp)
            .drawBehind {
                val spinePad = 10.dp.toPx()
                val topPad = 12.dp.toPx()
                val filamentRadius = 3.dp.toPx()
                val fx = if (isLeftColumn) size.width - spinePad else spinePad
                val fy = topPad

                if (isLit) {
                    val bloomRadius = max(size.width, size.height) * 0.80f
                    drawRect(
                        brush = Brush.radialGradient(
                            0f to activeColor.copy(alpha = 0.28f),
                            0.44f to activeColor.copy(alpha = 0.05f),
                            1f to Color.Transparent,
                            center = Offset(fx, fy),
                            radius = bloomRadius
                        )
                    )
                    val haloRadius = 11.dp.toPx()
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to activeColor.copy(alpha = 0.55f),
                            0.5f to activeColor.copy(alpha = 0.14f),
                            1f to Color.Transparent,
                            center = Offset(fx, fy),
                            radius = haloRadius
                        ),
                        radius = haloRadius,
                        center = Offset(fx, fy)
                    )
                }

                if (pressed) {
                    drawRect(Color(0x0AFFFFFF))
                }

                drawCircle(
                    color = if (isLit) activeColor else AshermanColors.DormantFilament,
                    radius = filamentRadius,
                    center = Offset(fx, fy)
                )
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(
                start = if (isLeftColumn) 12.dp else 10.dp,
                end = if (isLeftColumn) 10.dp else 12.dp,
                top = 8.dp,
                bottom = 9.dp
            )
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = if (isLeftColumn) Alignment.Start else Alignment.End
        ) {
            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(10.dp),
                    indicatorColor = activeColor,
                    trackColor = AshermanColors.BgTrack,
                    strokeWidth = 1.5.dp
                )
            } else {
                Text(
                    text = "Color",
                    fontSize = 9.5.sp,
                    color = if (isLit) activeColor.copy(alpha = 0.88f) else AshermanColors.TextStateOff,
                    textAlign = if (isLeftColumn) TextAlign.Start else TextAlign.End,
                    maxLines = 1
                )
            }

            Text(
                text = item.name,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium,
                color = AshermanColors.WarmText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (isLeftColumn) TextAlign.Start else TextAlign.End
            )
        }
    }
}

@Composable
private fun SliderControlRow(
    item: ControlItem,
    progress: Float,
    isPending: Boolean,
    onStep: (Float) -> Unit,
    onOpenDetail: () -> Unit
) {
    val clamped = progress.coerceIn(0f, 1f)
    val percent = (clamped * 100f).roundToInt()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.name,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = AshermanColors.WarmText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    indicatorColor = AshermanColors.WarmFilament,
                    trackColor = AshermanColors.BgTrack,
                    strokeWidth = 1.6.dp
                )
            } else {
                Text(
                    text = "$percent%",
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.5.sp,
                    style = MaterialTheme.typography.body1.copy(fontFeatureSettings = "tnum"),
                    color = if (clamped > 0.01f) AshermanColors.WarmFilament else AshermanColors.TextStateOff
                )
            }
        }

        Spacer(modifier = Modifier.height(7.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StepPillButton(
                label = "−",
                enabled = clamped > 0f,
                onClick = { onStep((clamped - 0.10f).coerceIn(0f, 1f)) }
            )

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(50))
            ) {
                val r = size.height / 2f
                drawRoundRect(
                    color = AshermanColors.BgTrack,
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(r, r)
                )
                val activeWidth = (size.width * clamped).coerceAtLeast(0f)
                if (activeWidth > 0f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            0f to AshermanColors.WarmTrackStart,
                            1f to AshermanColors.WarmFilament,
                            startX = 0f,
                            endX = max(size.height, activeWidth)
                        ),
                        topLeft = Offset.Zero,
                        size = Size(activeWidth, size.height),
                        cornerRadius = CornerRadius(r, r)
                    )
                }
                val strokeW = 1.dp.toPx()
                val half = strokeW / 2f
                drawRoundRect(
                    color = AshermanColors.TrackRim,
                    topLeft = Offset(half, half),
                    size = Size(size.width - strokeW, size.height - strokeW),
                    cornerRadius = CornerRadius(r - half, r - half),
                    style = Stroke(width = strokeW)
                )
            }

            StepPillButton(
                label = "+",
                enabled = clamped < 1f,
                onClick = { onStep((clamped + 0.10f).coerceIn(0f, 1f)) }
            )
        }
    }
}

@Composable
private fun StepPillButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(width = 26.dp, height = 22.dp)
            .clip(RoundedCornerShape(50))
            .background(AshermanColors.BgTrack)
            .border(1.dp, AshermanColors.TrackRim, RoundedCornerShape(50))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            color = if (enabled) AshermanColors.TextMain else AshermanColors.TextStateOff
        )
    }
}

@Composable
private fun RefreshFooterButton(
    isSyncing: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isSyncing, role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSyncing) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                indicatorColor = AshermanColors.WarmFilament,
                trackColor = AshermanColors.BgTrack,
                strokeWidth = 1.8.dp
            )
        } else {
            Icon(
                painter = painterResource(id = R.drawable.ic_refresh),
                contentDescription = "Refresh",
                tint = AshermanColors.TextMuted,
                modifier = Modifier.size(15.dp)
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = if (isSyncing) "Syncing..." else "Refresh",
            fontSize = 11.5.sp,
            color = AshermanColors.TextMuted
        )
    }
}

@Composable
private fun EmptyControlsSection(
    phoneConnected: Boolean,
    isSyncing: Boolean,
    onSyncClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "No controls synced",
            style = MaterialTheme.typography.title3,
            color = AshermanColors.TextHeading,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (phoneConnected) {
                "Add controls in Enlight on your phone, then tap Refresh."
            } else {
                "Connect your Pixel Watch to your phone via Bluetooth."
            },
            style = MaterialTheme.typography.caption1,
            color = AshermanColors.TextMuted,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        FadingHorizontalHairline()
        RefreshFooterButton(isSyncing = isSyncing, onClick = onSyncClick)
    }
}
