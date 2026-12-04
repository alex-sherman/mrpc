package io.asherman.enlight.wear.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.scrollAway
import io.asherman.enlight.wear.data.ColorPreset
import io.asherman.enlight.wear.data.ControlItem
import io.asherman.enlight.wear.ui.theme.AshermanColors
import kotlin.math.abs

@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun ColorDetailScreen(
    item: ControlItem,
    currentRgb: FloatArray?,
    onSelectPreset: (ColorPreset) -> Unit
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
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .rotaryScrollable(
                        behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                        focusRequester = focusRequester
                    )
            ) {
                item(key = "color_header") {
                    Text(
                        text = item.name,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = AshermanColors.GreenBright,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp)
                    )
                }

                items(
                    items = EnlightViewModel.COLOR_PRESETS,
                    key = { it.label }
                ) { preset ->
                    val isSelected = currentRgb != null &&
                        abs(currentRgb[0] - preset.rgb[0]) < 0.08f &&
                        abs(currentRgb[1] - preset.rgb[1]) < 0.08f &&
                        abs(currentRgb[2] - preset.rgb[2]) < 0.08f

                    Chip(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSelectPreset(preset)
                        },
                        label = {
                            Text(
                                text = preset.label,
                                color = if (isSelected) Color.White else AshermanColors.TextHeading,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        icon = {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(Color(preset.argb))
                                    .border(1.dp, AshermanColors.BorderSubtle, CircleShape)
                            )
                        },
                        colors = ChipDefaults.chipColors(
                            backgroundColor = if (isSelected) AshermanColors.GreenActiveFill else AshermanColors.BgCard,
                            contentColor = AshermanColors.TextHeading
                        ),
                        border = ChipDefaults.chipBorder(
                            borderStroke = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) AshermanColors.GreenBright else AshermanColors.BorderSubtle
                            )
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
