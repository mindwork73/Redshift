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
import androidx.compose.foundation.layout.padding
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

/** RedShift country badges do not depend on the device's emoji font. */
@Composable
fun FlagBadge(flag: String, size: Dp = 40.dp, active: Boolean = false, modifier: Modifier = Modifier) {
    val letters = flag.codePoints().filter { it in 0x1F1E6..0x1F1FF }.toArray()
    val code = if (letters.size == 2) letters.map { ('A'.code + it - 0x1F1E6).toChar() }.joinToString("") else ""
    Box(
        modifier.size(size).clip(CircleShape)
            .background(if (active) Neon.MintSoft else Color(0xFF1C3326))
            .border(if (active) 2.dp else 1.dp, if (active) Neon.Mint else Neon.CardBorder, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (code in setOf("NL", "RU", "DE", "FR", "US", "EU", "GB", "SG")) CountryFlag(code, Modifier.matchParentSize().padding(2.dp).clip(CircleShape))
        else if (code.isNotEmpty()) Text(code, fontSize = (size.value * .30f).sp, color = Color(0xFFB7E9CA), fontWeight = FontWeight.Bold, maxLines = 1)
        else Icon(ru.redpillcloud.redshift.ui.icons.AppIcons.Public, contentDescription = null,
            tint = if (active) Neon.Mint else VpnColors.TextSecondary, modifier = Modifier.size(size * .45f))
    }
}

@Composable
private fun CountryFlag(code: String, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val red = Color(0xFFD85960); val white = Color(0xFFEEF4F0); val blue = Color(0xFF396BB1)
        fun stripe(color: Color, top: Float, height: Float) = drawRect(color, Offset(0f, top * h), Size(w, height * h))
        when (code) {
            "NL", "RU", "DE" -> {
                val colors = when (code) { "NL" -> listOf(red, white, blue); "RU" -> listOf(white, blue, red); else -> listOf(Color(0xFF202B27), red, Color(0xFFEFC55F)) }
                colors.forEachIndexed { index, color -> stripe(color, index / 3f, 1f / 3f + .01f) }
            }
            "FR" -> listOf(blue, white, red).forEachIndexed { index, color -> drawRect(color, Offset(index * w / 3f, 0f), Size(w / 3f + 1f, h)) }
            "EU" -> {
                drawRect(Color(0xFF345A96))
                repeat(8) { i -> val a = i * Math.PI / 4; drawCircle(Color(0xFFF6D976), w * .045f, Offset(w * (.5f + .28f * kotlin.math.sin(a).toFloat()), h * (.5f - .28f * kotlin.math.cos(a).toFloat()))) }
            }
            "US" -> {
                drawRect(white); repeat(4) { stripe(red, it / 4f, .125f) }
                drawRect(Color(0xFF345A96), size = Size(w * .5f, h * .5f))
                listOf(.12f to .12f, .28f to .12f, .42f to .12f, .2f to .28f, .36f to .28f, .12f to .4f, .28f to .4f).forEach { (x,y) -> drawCircle(white, w * .03f, Offset(w*x,h*y)) }
            }
            "GB" -> {
                drawRect(Color(0xFF345A96))
                drawLine(white, Offset.Zero, Offset(w,h), w*.2f); drawLine(white, Offset(w,0f), Offset(0f,h), w*.2f)
                drawLine(white, Offset(w*.5f,0f), Offset(w*.5f,h), w*.2f); drawLine(white, Offset(0f,h*.5f), Offset(w,h*.5f), h*.2f)
                drawLine(red, Offset.Zero, Offset(w,h), w*.08f); drawLine(red, Offset(w,0f), Offset(0f,h), w*.08f)
                drawLine(red, Offset(w*.5f,0f), Offset(w*.5f,h), w*.1f); drawLine(red, Offset(0f,h*.5f), Offset(w,h*.5f), h*.1f)
            }
            "SG" -> { stripe(red,0f,.5f); stripe(white,.5f,.5f); drawCircle(white,w*.14f,Offset(w*.3f,h*.25f)); drawCircle(red,w*.11f,Offset(w*.35f,h*.22f)) }
        }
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
