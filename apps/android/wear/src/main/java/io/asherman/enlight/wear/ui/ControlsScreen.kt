package io.asherman.enlight.wear.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.wear.compose.foundation.lazy.itemsIndexed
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
import io.asherman.enlight.wear.R
import io.asherman.enlight.wear.data.ControlItem
import io.asherman.enlight.wear.data.ControlType
import io.asherman.enlight.wear.data.WearJson
import io.asherman.enlight.wear.ui.theme.AshermanCard
import io.asherman.enlight.wear.ui.theme.AshermanColors
import com.google.gson.JsonElement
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
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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

                if (uiState.controls.isEmpty()) {
                    item(key = "empty") {
                        EmptyControlsCard(
                            phoneConnected = uiState.phoneConnected,
                            isSyncing = uiState.isSyncing,
                            onSyncClick = onRefresh
                        )
                    }
                } else {
                    itemsIndexed(
                        items = uiState.controls,
                        key = { index, item -> "$index:${item.path}:${item.type}" }
                    ) { index, item ->
                        val stateValue = uiState.states[item.path]
                        val isPending = uiState.pendingPaths.contains(item.path)

                        when (item.type) {
                            ControlType.toggle -> ToggleControlCard(
                                item = item,
                                checked = WearJson.asBooleanState(stateValue) ?: false,
                                isPending = isPending,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onToggle(item)
                                }
                            )

                            ControlType.button -> ButtonControlCard(
                                item = item,
                                isPending = isPending,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onButton(item)
                                }
                            )

                            ControlType.slider -> SliderControlCard(
                                item = item,
                                progress = WearJson.asFloatState(stateValue) ?: 0f,
                                isPending = isPending,
                                onStep = { next ->
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSliderStep(item, next)
                                },
                                onOpenDetail = { onOpenSlider(index) }
                            )

                            ControlType.color -> ColorControlCard(
                                item = item,
                                stateValue = stateValue,
                                isPending = isPending,
                                onClick = { onOpenColor(index) }
                            )

                            null -> Unit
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
            fontSize = 12.sp,
            letterSpacing = 1.2.sp,
            color = AshermanColors.GreenBright
        )
        Spacer(modifier = Modifier.width(8.dp))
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
            fontSize = 10.sp,
            color = AshermanColors.TextMuted
        )
    }
}

@Composable
private fun ToggleControlCard(
    item: ControlItem,
    checked: Boolean,
    isPending: Boolean,
    onClick: () -> Unit
) {
    AshermanCard(
        active = checked,
        onClick = onClick,
        role = Role.Switch,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.title3,
                    color = if (checked) Color.White else AshermanColors.TextHeading,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (checked) "ON" else "OFF",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (checked) AshermanColors.GreenBright else AshermanColors.TextMuted
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    indicatorColor = AshermanColors.GreenBright,
                    trackColor = AshermanColors.BgCanvas,
                    strokeWidth = 2.dp
                )
            } else {
                AshermanSwitchPill(checked = checked)
            }
        }
    }
}

@Composable
private fun AshermanSwitchPill(checked: Boolean) {
    val trackColor = if (checked) AshermanColors.GreenDark else AshermanColors.BgCanvas
    val borderColor = if (checked) AshermanColors.GreenBright else AshermanColors.BorderSubtle
    val thumbColor = if (checked) AshermanColors.GreenBright else AshermanColors.TextMuted

    Box(
        modifier = Modifier
            .width(34.dp)
            .height(20.dp)
            .clip(RoundedCornerShape(50))
            .background(trackColor)
            .border(1.dp, borderColor, RoundedCornerShape(50))
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

@Composable
private fun ButtonControlCard(
    item: ControlItem,
    isPending: Boolean,
    onClick: () -> Unit
) {
    val subtitle = item.formattedArgument() ?: "Trigger"
    AshermanCard(
        active = false,
        onClick = onClick,
        role = Role.Button,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.title3,
                    color = AshermanColors.TextHeading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = AshermanColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    indicatorColor = AshermanColors.GreenBright,
                    trackColor = AshermanColors.BgCanvas,
                    strokeWidth = 2.dp
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(AshermanColors.BgCanvas)
                        .border(1.dp, AshermanColors.GreenPrimary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_bolt),
                        contentDescription = subtitle,
                        tint = AshermanColors.GreenBright,
                        modifier = Modifier.size(16.dp)
                    )
                }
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

                // Track bar reflecting current level; tapping bar opens rotary crown dimmer.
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
private fun ColorControlCard(
    item: ControlItem,
    stateValue: JsonElement?,
    isPending: Boolean,
    onClick: () -> Unit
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
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.title3,
                    color = AshermanColors.TextHeading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Color presets",
                    fontSize = 11.sp,
                    color = AshermanColors.TextMuted
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    indicatorColor = AshermanColors.GreenBright,
                    trackColor = AshermanColors.BgCanvas,
                    strokeWidth = 2.dp
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                            .border(1.dp, AshermanColors.BorderSubtle, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        painter = painterResource(id = R.drawable.ic_palette),
                        contentDescription = "Color",
                        tint = AshermanColors.TextMain,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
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
            borderStroke = androidx.compose.foundation.BorderStroke(1.dp, AshermanColors.GreenPrimary)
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
