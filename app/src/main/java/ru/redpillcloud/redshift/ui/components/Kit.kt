package ru.redpillcloud.redshift.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.redpillcloud.redshift.ui.theme.VpnColors

/** Mockup palette: deep green scene, neon-mint accent. */
object Neon {
    val Mint = Color(0xFF2BFF88)
    val MintSoft = Color(0x332BFF88)
    val Card = Color(0xFF13281C)
    val CardBorder = Color(0x1FFFFFFF)
    val Muted = Color(0xFF9BB3A4)
    val Bar = Color(0xFF1B2E22)
    val BarIdle = Color(0x33FFFFFF)
}

/** "RedShift" wordmark: first half white, second half neon (as in the mockup header). */
@Composable
fun BrandTitle(modifier: Modifier = Modifier, size: Int = 22) {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = Color.White)) { append("Red") }
            withStyle(SpanStyle(color = Neon.Mint)) { append("Shift") }
        },
        fontSize = size.sp, fontWeight = FontWeight.Medium, modifier = modifier
    )
}

/** Header row: round icon slot on each side, wordmark centred. */
@Composable
fun BrandTopBar(
    left: ImageVector?, leftDescription: String?, onLeft: () -> Unit,
    right: ImageVector?, rightDescription: String?, onRight: () -> Unit,
    rightTint: Color = Color.White
) {
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        TopBarSlot(left, leftDescription, onLeft, Color.White)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { BrandTitle() }
        TopBarSlot(right, rightDescription, onRight, rightTint)
    }
}

@Composable
private fun TopBarSlot(icon: ImageVector?, description: String?, onClick: () -> Unit, tint: Color) {
    Box(Modifier.size(44.dp).clip(CircleShape).then(if (icon != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center) {
        if (icon != null) Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(24.dp))
    }
}

/** Four rising bars; how many are lit depends on latency (0 = unknown → none lit). */
@Composable
fun SignalBars(latencyMs: Int, modifier: Modifier = Modifier, height: Dp = 16.dp) {
    val lit = when {
        latencyMs <= 0 -> 0
        latencyMs < 80 -> 4
        latencyMs < 160 -> 3
        latencyMs < 300 -> 2
        else -> 1
    }
    Canvas(modifier.width(height * 1.15f).height(height)) {
        val gap = size.width * .1f
        val w = (size.width - gap * 3) / 4
        for (i in 0 until 4) {
            val h = size.height * (0.35f + 0.65f * (i + 1) / 4f)
            drawRoundRect(
                color = if (i < lit) Neon.Mint else Neon.BarIdle,
                topLeft = Offset(i * (w + gap), size.height - h),
                size = Size(w, h),
                cornerRadius = CornerRadius(w / 3, w / 3)
            )
        }
    }
}

/** Round flag badge (emoji flag, or a pin for servers without a country). */
@Composable
fun FlagBadge(flag: String, size: Dp = 40.dp, active: Boolean = false, modifier: Modifier = Modifier) {
    val isFlag = flag.codePoints().filter { it in 0x1F1E6..0x1F1FF }.count() == 2L
    Box(
        modifier.size(size).clip(CircleShape)
            .background(if (active) Neon.MintSoft else Color(0xFF1C3326))
            .border(if (active) 2.dp else 1.dp, if (active) Neon.Mint else Neon.CardBorder, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (isFlag) Text(flag, fontSize = (size.value * .55f).sp, maxLines = 1)
        else Icon(ru.redpillcloud.redshift.ui.icons.AppIcons.ServerPin, contentDescription = null,
            tint = if (active) Neon.Mint else VpnColors.TextSecondary, modifier = Modifier.size(size * .45f))
    }
}

/** Radio indicator used in the server list and plan picker. */
@Composable
fun NeonRadio(selected: Boolean, size: Dp = 22.dp) {
    Box(Modifier.size(size).border(1.5.dp, if (selected) Neon.Mint else Neon.BarIdle, CircleShape), contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.size(size * .55f).background(Brush.radialGradient(listOf(Color.White, Neon.Mint)), CircleShape))
    }
}

/** Small uppercase label with letter spacing. */
@Composable
fun Eyebrow(text: String, color: Color = Neon.Mint, modifier: Modifier = Modifier) {
    Text(text.uppercase(), color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, modifier = modifier)
}

@Composable
fun HSpace(w: Dp) = Spacer(Modifier.width(w))

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))
