package io.asherman.enlight.wear.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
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
import io.asherman.enlight.wear.ui.theme.AshermanCard
import io.asherman.enlight.wear.ui.theme.AshermanColors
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
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 30.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .rotaryScrollable(
                        behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                        focusRequester = focusRequester
                    )
            ) {
                item(key = "header") {
                    HeaderStatusRow(
                        phoneConnected = uiState.phoneConnected,
                        isSyncing = uiState.isSyncing
                    )
                }

                if (rows.isEmpty()) {
                    item(key = "empty") {
                        EmptyControlsCard(
                            phoneConnected = uiState.phoneConnected,
                            isSyncing = uiState.isSyncing,
                            onSyncClick = onRefresh
                        )
                    }
                } else {
                    items(
                        items = rows,
                        key = { it.key }
                    ) { row ->
                        when (row) {
                            is WatchRow.PairRow -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    CompactTileSlot(
                                        entry = row.left,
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
                                        CompactTileSlot(
                                            entry = right,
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
                            }

                            is WatchRow.FullRow -> {
                                val item = row.control.item
                                SliderControlCard(
                                    item = item,
                                    progress = WearJson.asFloatState(uiState.states[item.path]) ?: 0f,
                                    isPending = uiState.pendingPaths.contains(item.path),
                                    onStep = { next ->
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSliderStep(item, next)
                                    },
                                    onOpenDetail = { onOpenSlider(row.control.index) }
                                )
                            }
                        }
                    }

                    item(key = "refresh_footer") {
                        RefreshFooterChip(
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
                            .border(1.dp, AshermanColors.GreenPrimary, RoundedCornerShape(50))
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
private fun CompactTileSlot(
    entry: IndexedControl,
    stateValue: JsonElement?,
    isPending: Boolean,
    onToggle: (ControlItem) -> Unit,
    onButton: (ControlItem) -> Unit,
    onOpenColor: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    when (entry.item.type) {
        ControlType.toggle -> CompactToggleTile(
            item = entry.item,
            checked = WearJson.asBooleanState(stateValue) ?: false,
            isPending = isPending,
            onClick = { onToggle(entry.item) },
            modifier = modifier
        )

        ControlType.button -> CompactButtonTile(
            item = entry.item,
            isPending = isPending,
            onClick = { onButton(entry.item) },
            modifier = modifier
        )

        ControlType.color -> CompactColorTile(
            item = entry.item,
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
        isSyncing -> AshermanColors.GreenBright
        phoneConnected -> AshermanColors.GreenBright
        else -> AshermanColors.WarningAmber
    }
    val statusText = when {
        isSyncing -> "SYNCING"
        phoneConnected -> "LINKED"
        else -> "OFFLINE"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "ENLIGHT",
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            letterSpacing = 1.2.sp,
            color = AshermanColors.GreenBright
        )
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(statusDotColor)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = statusText,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            color = AshermanColors.TextMuted
        )
    }
}

@Composable
private fun CompactToggleTile(
    item: ControlItem,
    checked: Boolean,
    isPending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AshermanCard(
        active = checked,
        onClick = onClick,
        role = Role.Switch,
        modifier = modifier.height(64.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = item.name,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
                color = if (checked) Color.White else AshermanColors.TextHeading,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(3.dp))
            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(11.dp),
                    indicatorColor = AshermanColors.GreenBright,
                    trackColor = AshermanColors.BgCanvas,
                    strokeWidth = 1.8.dp
                )
            } else {
                Text(
                    text = if (item.isLock) {
                        if (checked) "LOCKED" else "UNLOCKED"
                    } else {
                        if (checked) "ON" else "OFF"
                    },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (checked) AshermanColors.GreenBright else AshermanColors.TextMuted
                )
            }
        }
    }
}

@Composable
private fun CompactButtonTile(
    item: ControlItem,
    isPending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val subtitle = (item.formattedArgument() ?: "Trigger").uppercase()
    AshermanCard(
        active = false,
        onClick = onClick,
        role = Role.Button,
        modifier = modifier.height(64.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = item.name,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
                color = AshermanColors.TextHeading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(3.dp))
            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(11.dp),
                    indicatorColor = AshermanColors.GreenBright,
                    trackColor = AshermanColors.BgCanvas,
                    strokeWidth = 1.8.dp
                )
            } else {
                Text(
                    text = subtitle,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AshermanColors.GreenBright,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun CompactColorTile(
    item: ControlItem,
    stateValue: JsonElement?,
    isPending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rgb = WearJson.asRgbState(stateValue)
    val swatchColor = if (rgb != null) {
        Color(rgb[0], rgb[1], rgb[2], 1f)
    } else {
        AshermanColors.GreenBright
    }

    AshermanCard(
        active = false,
        onClick = onClick,
        role = Role.Button,
        modifier = modifier.height(64.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = item.name,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
                color = AshermanColors.TextHeading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(11.dp),
                    indicatorColor = AshermanColors.GreenBright,
                    trackColor = AshermanColors.BgCanvas,
                    strokeWidth = 1.8.dp
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(swatchColor)
                        .border(1.dp, AshermanColors.BorderSubtle, CircleShape)
                )
            }
        }
    }
}

@Composable
private fun SliderControlCard(
    item: ControlItem,
    progress: Float,
    isPending: Boolean,
    onStep: (Float) -> Unit,
    onOpenDetail: () -> Unit
) {
    val clamped = progress.coerceIn(0f, 1f)
    val percent = (clamped * 100f).roundToInt()

    AshermanCard(
        active = clamped > 0.01f,
        onClick = onOpenDetail,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.title3,
                    color = AshermanColors.TextHeading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                if (isPending) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        indicatorColor = AshermanColors.GreenBright,
                        trackColor = AshermanColors.BgCanvas,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(
                        text = "$percent%",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = if (clamped > 0.01f) AshermanColors.GreenBright else AshermanColors.TextMuted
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
                    label = "-",
                    enabled = clamped > 0f,
                    onClick = { onStep((clamped - 0.10f).coerceIn(0f, 1f)) }
                )

                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(50))
                ) {
                    drawRoundRect(
                        color = AshermanColors.BgCanvas,
                        topLeft = Offset.Zero,
                        size = size,
                        cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                    )
                    val activeWidth = (size.width * clamped).coerceAtLeast(0f)
                    if (activeWidth > 0f) {
                        drawRoundRect(
                            color = AshermanColors.GreenBright,
                            topLeft = Offset.Zero,
                            size = Size(activeWidth, size.height),
                            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                        )
                    }
                }

                StepPillButton(
                    label = "+",
                    enabled = clamped < 1f,
                    onClick = { onStep((clamped + 0.10f).coerceIn(0f, 1f)) }
                )
            }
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
            .size(width = 30.dp, height = 24.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(AshermanColors.BgCanvas)
            .border(
                1.dp,
                if (enabled) AshermanColors.GreenPrimary else AshermanColors.BorderSubtle,
                RoundedCornerShape(8.dp)
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            color = if (enabled) AshermanColors.TextHeading else AshermanColors.TextMuted
        )
    }
}

@Composable
private fun RefreshFooterChip(
    isSyncing: Boolean,
    onClick: () -> Unit
) {
    Chip(
        onClick = onClick,
        enabled = !isSyncing,
        label = {
            Text(
                text = if (isSyncing) "Syncing..." else "Refresh",
                color = AshermanColors.TextHeading,
                maxLines = 1
            )
        },
        icon = {
            if (isSyncing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    indicatorColor = AshermanColors.GreenBright,
                    trackColor = AshermanColors.BgCanvas,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    painter = painterResource(id = R.drawable.ic_refresh),
                    contentDescription = "Refresh",
                    tint = AshermanColors.GreenBright,
                    modifier = Modifier.size(18.dp)
                )
            }
        },
        colors = ChipDefaults.chipColors(
            backgroundColor = AshermanColors.BgCard,
            contentColor = AshermanColors.TextHeading
        ),
        border = ChipDefaults.chipBorder(
            borderStroke = BorderStroke(1.dp, AshermanColors.GreenPrimary)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
    )
}

@Composable
private fun EmptyControlsCard(
    phoneConnected: Boolean,
    isSyncing: Boolean,
    onSyncClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AshermanCard(
            active = false,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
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
                        "Add controls in Enlight on your phone, then tap Sync."
                    } else {
                        "Connect your Pixel Watch to your phone via Bluetooth."
                    },
                    style = MaterialTheme.typography.caption1,
                    color = AshermanColors.TextMuted,
                    textAlign = TextAlign.Center
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        RefreshFooterChip(isSyncing = isSyncing, onClick = onSyncClick)
    }
}
