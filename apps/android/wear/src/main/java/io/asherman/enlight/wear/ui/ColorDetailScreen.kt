package io.asherman.enlight.wear.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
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
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.scrollAway
import io.asherman.enlight.wear.data.ColorPreset
import io.asherman.enlight.wear.data.ControlItem
import io.asherman.enlight.wear.ui.theme.AshermanColors
import io.asherman.enlight.wear.ui.theme.FadingHorizontalHairline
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
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .rotaryScrollable(
                        behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                        focusRequester = focusRequester
                    )
            ) {
                item(key = "color_header") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = item.name,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = AshermanColors.TextHeading,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        )
                        FadingHorizontalHairline()
                    }
                }

                items(
                    items = EnlightViewModel.COLOR_PRESETS,
                    key = { it.label }
                ) { preset ->
                    val isSelected = currentRgb != null &&
                        abs(currentRgb[0] - preset.rgb[0]) < 0.08f &&
                        abs(currentRgb[1] - preset.rgb[1]) < 0.08f &&
                        abs(currentRgb[2] - preset.rgb[2]) < 0.08f
                    val presetColor = Color(preset.argb)
                    val isOff = preset.rgb[0] == 0f && preset.rgb[1] == 0f && preset.rgb[2] == 0f

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .drawBehind {
                                    if (isSelected && !isOff) {
                                        drawRect(
                                            brush = Brush.radialGradient(
                                                0f to presetColor.copy(alpha = 0.24f),
                                                0.5f to presetColor.copy(alpha = 0.05f),
                                                1f to Color.Transparent,
                                                center = Offset(24.dp.toPx(), size.height / 2f),
                                                radius = size.width * 0.72f
                                            )
                                        )
                                    }
                                }
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSelectPreset(preset)
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Borderless glowing color orb
                            Canvas(modifier = Modifier.size(16.dp)) {
                                val center = Offset(size.width / 2f, size.height / 2f)
                                val orbRadius = 5.dp.toPx()
                                if (!isOff) {
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            0f to presetColor.copy(alpha = if (isSelected) 0.65f else 0.35f),
                                            0.55f to presetColor.copy(alpha = 0.12f),
                                            1f to Color.Transparent,
                                            center = center,
                                            radius = size.width / 2f
                                        ),
                                        radius = size.width / 2f,
                                        center = center
                                    )
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            0f to lerp(presetColor, Color.White, 0.55f),
                                            0.65f to presetColor,
                                            1f to lerp(presetColor, Color.Black, 0.2f),
                                            center = center,
                                            radius = orbRadius
                                        ),
                                        radius = orbRadius,
                                        center = center
                                    )
                                } else {
                                    drawCircle(
                                        color = AshermanColors.DormantFilament,
                                        radius = orbRadius,
                                        center = center
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = preset.label,
                                fontSize = 12.5.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isSelected) AshermanColors.TextHeading else AshermanColors.TextMain,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        FadingHorizontalHairline()
                    }
                }
            }
        }
    }
}
