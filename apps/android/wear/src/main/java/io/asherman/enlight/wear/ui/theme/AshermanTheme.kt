package io.asherman.enlight.wear.ui.theme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Typography

object AshermanColors {
    val BgCanvas = Color(0xFF161819)
    val BgMain = Color(0xFF1B1D1E)
    val BgCard = Color(0xFF242729)
    val BgCardHover = Color(0xFF2B2F32)

    val GreenPrimary = Color(0xFF3F8946)
    val GreenDark = Color(0xFF175C35)
    val GreenBright = Color(0xFF0CCE61)
    val GreenActiveFill = Color(0xFF285C31)

    val TextHeading = Color(0xFFF1F3F5)
    val TextMain = Color(0xFFDADDE1)
    val TextMuted = Color(0xFF9AA0A6)
    val BorderSubtle = Color(0x20FFFFFF)
    val WarningAmber = Color(0xFFF59E0B)
    val ErrorRed = Color(0xFFEF4444)
}

private val WearColorPalette = Colors(
    primary = AshermanColors.GreenBright,
    primaryVariant = AshermanColors.GreenPrimary,
    secondary = AshermanColors.GreenActiveFill,
    secondaryVariant = AshermanColors.GreenDark,
    background = AshermanColors.BgCanvas,
    surface = AshermanColors.BgCard,
    error = AshermanColors.ErrorRed,
    onPrimary = AshermanColors.BgCanvas,
    onSecondary = AshermanColors.TextHeading,
    onBackground = AshermanColors.TextMain,
    onSurface = AshermanColors.TextHeading,
    onSurfaceVariant = AshermanColors.TextMuted,
    onError = Color.White
)

private val WearTypography = Typography(
    display1 = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        color = AshermanColors.GreenBright
    ),
    title2 = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        color = AshermanColors.TextHeading
    ),
    title3 = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        color = AshermanColors.TextHeading
    ),
    body1 = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        color = AshermanColors.TextMain
    ),
    caption1 = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        color = AshermanColors.TextMuted
    ),
    button = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        letterSpacing = 0.4.sp,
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
 * Signature Asherman card container: 12dp rounded charcoal/active surface, hairline border
 * (bright green when active), and a 3dp top green accent bar wrapping around the top corners.
 */
@Composable
fun AshermanCard(
    active: Boolean,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    onClick: (() -> Unit)? = null,
    role: Role? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val fillColor = when {
        active && pressed -> AshermanColors.GreenPrimary
        active -> AshermanColors.GreenActiveFill
        pressed -> AshermanColors.BgCardHover
        else -> AshermanColors.BgCard
    }
    val accentColor = if (active) AshermanColors.GreenBright else AshermanColors.GreenPrimary
    val borderColor = if (active) AshermanColors.GreenBright else AshermanColors.BorderSubtle

    Box(
        modifier = modifier
            .clip(shape)
            .drawWithCache {
                val radiusPx = cornerRadius.toPx()
                val cr = CornerRadius(radiusPx, radiusPx)
                val accentHeight = 3.dp.toPx()
                val borderWidth = (if (active) 1.5.dp else 1.dp).toPx()
                val halfStroke = borderWidth / 2f
                val borderCorner = CornerRadius(
                    (radiusPx - halfStroke).coerceAtLeast(0f),
                    (radiusPx - halfStroke).coerceAtLeast(0f)
                )
                val borderStroke = Stroke(width = borderWidth)
                val innerSize = Size(size.width, (size.height - accentHeight).coerceAtLeast(0f))
                val borderSize = Size(size.width - borderWidth, size.height - borderWidth)

                onDrawBehind {
                    // Modifier.clip(shape) already hardware-clips to the rounded card outline,
                    // so we avoid per-frame Path allocation and stencil clipPath overhead.
                    drawRect(color = accentColor)
                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset(0f, accentHeight),
                        size = innerSize,
                        cornerRadius = cr
                    )
                    drawRoundRect(
                        color = borderColor,
                        topLeft = Offset(halfStroke, halfStroke),
                        size = borderSize,
                        cornerRadius = borderCorner,
                        style = borderStroke
                    )
                }
            }
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = role,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            ),
        content = content
    )
}
