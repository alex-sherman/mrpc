package io.asherman.enlight.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.InlineSlider
import androidx.wear.compose.material.InlineSliderDefaults
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import io.asherman.enlight.wear.data.ControlItem
import io.asherman.enlight.wear.ui.theme.AshermanColors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full-screen dimmer for slider controls with an edge brightness ring, inline +/- controls,
 * and Pixel Watch rotating crown adjustment.
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun SliderDetailScreen(
    item: ControlItem,
    initialProgress: Float,
    onValueChange: (Float, Boolean) -> Unit
) {
    var localProgress by remember(item.path) { mutableFloatStateOf(initialProgress.coerceIn(0f, 1f)) }
    var rotaryAccumulator by remember { mutableFloatStateOf(0f) }
    val focusRequester = rememberActiveFocusRequester()
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(initialProgress) {
        if (abs(initialProgress - localProgress) > 0.01f) {
            localProgress = initialProgress.coerceIn(0f, 1f)
        }
    }

    val percent = (localProgress * 100f).roundToInt()

    Scaffold(
        timeText = { TimeText() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AshermanColors.BgCanvas)
                .onRotaryScrollEvent { event ->
                    rotaryAccumulator += event.verticalScrollPixels
                    val stepThreshold = 34f
                    val steps = (rotaryAccumulator / stepThreshold).toInt()
                    if (steps != 0) {
                        rotaryAccumulator -= steps * stepThreshold
                        val next = (localProgress + steps * 0.05f).coerceIn(0f, 1f)
                        if (next != localProgress) {
                            localProgress = next
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onValueChange(next, false)
                        }
                    }
                    true
                }
                .focusRequester(focusRequester)
                .focusable(),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                progress = localProgress,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp),
                startAngle = 295f,
                endAngle = 245f,
                indicatorColor = AshermanColors.GreenBright,
                trackColor = AshermanColors.BgCard,
                strokeWidth = 6.dp
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = item.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = AshermanColors.TextHeading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "$percent%",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 32.sp,
                    color = if (percent > 0) AshermanColors.GreenBright else AshermanColors.TextMuted
                )
                Spacer(modifier = Modifier.height(8.dp))
                InlineSlider(
                    value = localProgress,
                    onValueChange = { next ->
                        val snapped = (next * 20f).roundToInt() / 20f
                        localProgress = snapped.coerceIn(0f, 1f)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onValueChange(localProgress, true)
                    },
                    valueRange = 0f..1f,
                    steps = 19,
                    colors = InlineSliderDefaults.colors(
                        selectedBarColor = AshermanColors.GreenBright,
                        unselectedBarColor = AshermanColors.BgMain,
                        backgroundColor = AshermanColors.BgCard,
                        spacerColor = AshermanColors.BgCanvas
                    ),
                    decreaseIcon = {
                        Icon(
                            imageVector = InlineSliderDefaults.Decrease,
                            contentDescription = "Decrease"
                        )
                    },
                    increaseIcon = {
                        Icon(
                            imageVector = InlineSliderDefaults.Increase,
                            contentDescription = "Increase"
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Turn crown or tap",
                    fontSize = 10.sp,
                    color = AshermanColors.TextMuted
                )
            }
        }
    }
}
