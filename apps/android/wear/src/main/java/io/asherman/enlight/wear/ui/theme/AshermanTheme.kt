package io.asherman.enlight.wear.ui.theme

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Typography

object AshermanColors {
    val BgCanvas = Color(0xFF000000)
    val BgMain = Color(0xFF050506)
    val BgTrack = Color(0xFF161514)
    val TrackRim = Color(0x10FFFFFF)
    val Hairline = Color(0x11FFFFFF)
    val TileBorder = Color(0x73FF9E3D)

    val WarmFilament = Color(0xFFFFD48A)
    val WarmLabel = Color(0xFFF4C16F)
    val WarmText = Color(0xFFFFF6E6)
    val WarmBloomInner = Color(0x52FFC66C)
    val WarmBloomMid = Color(0x0FFFA036)
    val WarmTrackStart = Color(0x5CFFAC3E)

    val SageFilament = Color(0xFF6EE7A8)
    val SageLabel = Color(0xFF7AE2A7)
    val SageText = Color(0xFFE5FAEE)
    val SageBloomInner = Color(0x4264E09E)
    val SageBloomMid = Color(0x0D48BE7E)

    val DormantFilament = Color(0xFF242321)
    val ButtonRing = Color(0xFF484642)

    val TextHeading = Color(0xFFF7F4EE)
    val TextMain = Color(0xFFC4BFB6)
    val TextMuted = Color(0xFF6A6761)
    val TextDormant = Color(0xFF5B5852)
    val TextStateOff = Color(0xFF4A4742)
    val WarningAmber = Color(0xFFF4C16F)
    val ErrorRed = Color(0xFFEF4444)
}

private val WearColorPalette = Colors(
    primary = AshermanColors.WarmFilament,
    primaryVariant = AshermanColors.WarmLabel,
    secondary = AshermanColors.SageFilament,
    secondaryVariant = AshermanColors.SageLabel,
    background = AshermanColors.BgCanvas,
    surface = AshermanColors.BgMain,
    error = AshermanColors.ErrorRed,
    onPrimary = AshermanColors.BgCanvas,
    onSecondary = AshermanColors.BgCanvas,
    onBackground = AshermanColors.TextMain,
    onSurface = AshermanColors.TextHeading,
    onSurfaceVariant = AshermanColors.TextMuted,
    onError = Color.White
)

private val WearTypography = Typography(
    display1 = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 32.sp,
        fontFeatureSettings = "tnum",
        color = AshermanColors.WarmFilament
    ),
    title2 = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        color = AshermanColors.TextHeading
    ),
    title3 = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        color = AshermanColors.TextHeading
    ),
    body1 = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        color = AshermanColors.TextMain
    ),
    caption1 = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 10.sp,
        color = AshermanColors.TextMuted
    ),
    button = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        color = AshermanColors.TextHeading
    )
)

@Composable
fun AshermanWearTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colors = WearColorPalette,
        typography = WearTypography,
        content = content
    )
}

/**
 * Horizontal 1dp hairline that fades smoothly to transparent toward the circular watch bezel.
 */
@Composable
fun FadingHorizontalHairline(modifier: Modifier = Modifier) {
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .drawBehind {
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Transparent,
                        0.16f to AshermanColors.Hairline,
                        0.84f to AshermanColors.Hairline,
                        1f to Color.Transparent
                    )
                )
            }
    )
}
