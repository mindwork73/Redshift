package ru.redpillcloud.redshift.ui.profile

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.redpillcloud.redshift.model.ConnectionState
import ru.redpillcloud.redshift.service.TariffCatalog
import ru.redpillcloud.redshift.ui.RedShiftState
import ru.redpillcloud.redshift.ui.components.Neon
import ru.redpillcloud.redshift.ui.components.NeonRadio
import ru.redpillcloud.redshift.ui.icons.AppIcons
import ru.redpillcloud.redshift.ui.t

private data class Plan(val key: String, val name: String, val devicesKey: String)
private val Plans = listOf(Plan("starter", "Starter", "offers_device_1"), Plan("pro", "Pro", "offers_device_3"), Plan("family", "Family", "offers_device_6"))

/** Plans block in the style of the mockup's "premium" screen: benefits grid + period cards. */
@Composable
fun SubscriptionOffers() {
    val context = LocalContext.current
    val connected = RedShiftState.connectionState == ConnectionState.CONNECTED
    var offers by remember { mutableStateOf<List<TariffCatalog.Offer>?>(null) }
    var plan by remember { mutableStateOf("pro") }
    var months by remember { mutableIntStateOf(6) }
    LaunchedEffect(connected) { offers = TariffCatalog.load(connected) }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
        .background(Brush.verticalGradient(listOf(Color(0xFF0F2618), Color(0xFF07160D))))
        .border(1.dp, Neon.CardBorder, RoundedCornerShape(28.dp)).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFF3A5A47), Color(0xFF1A3324))))
            .border(1.dp, Neon.CardBorder, CircleShape), contentAlignment = Alignment.Center) {
            Icon(AppIcons.Crown, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(t("offers_title"), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(t("offers_subtitle"), color = Neon.Muted, fontSize = 14.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Benefit(AppIcons.EyeOff, t("offers_anon"), t("offers_anon_desc"), Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(Neon.CardBorder))
            Benefit(AppIcons.Zap, t("offers_fast"), t("offers_fast_desc"), Modifier.weight(1f))
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(1.dp).background(Neon.CardBorder))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Benefit(AppIcons.Route, t("offers_unblock"), t("offers_unblock_desc"), Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(Neon.CardBorder))
            Benefit(AppIcons.Shield, t("offers_safe"), t("offers_safe_desc"), Modifier.weight(1f))
        }
        Spacer(Modifier.height(18.dp))
        // Plan tabs.
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color(0xFF14261B)).padding(4.dp)) {
            Plans.forEach { p ->
                val selected = p.key == plan
                Box(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (selected) Neon.MintSoft else Color.Transparent)
                    .clickable { plan = p.key }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                    Text(p.name, color = if (selected) Neon.Mint else Neon.Muted, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(t(Plans.first { it.key == plan }.devicesKey), color = Neon.Muted, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        val loaded = offers
        when {
            loaded == null -> Text("…", color = Neon.Muted, modifier = Modifier.padding(vertical = 12.dp))
            loaded.none { it.key.startsWith("${plan}_") } -> Text(t("offers_unavailable"), color = Neon.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            else -> listOf(1, 3, 6, 12).forEach { count ->
                val offer = loaded.firstOrNull { it.key == "${plan}_${count}m" } ?: return@forEach
                PeriodCard(count, offer.price, selected = count == months) { months = count }
                Spacer(Modifier.height(10.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color(0xFF1C3326)).border(1.dp, Neon.CardBorder, RoundedCornerShape(50))
            .clickable {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/redpillcloudbot"))) }
            }.padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
            Text(t("offers_bot") + "  ›", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

@Composable
private fun Benefit(icon: ImageVector, title: String, desc: String, modifier: Modifier) {
    Column(modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = Neon.Mint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
        }
        Spacer(Modifier.height(4.dp))
        Text(desc, color = Neon.Muted, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun PeriodCard(months: Int, total: Int, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Row(Modifier.fillMaxWidth().clip(shape)
        .background(if (selected) Brush.horizontalGradient(listOf(Color(0xFF3B6B50), Color(0xFF24493A))) else Brush.horizontalGradient(listOf(Color(0xFF2A4335), Color(0xFF1E3329))))
        .border(if (selected) 2.dp else 1.dp, if (selected) Neon.Mint.copy(alpha = .8f) else Neon.CardBorder, shape)
        .clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(periodLabel(months), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("${t("offers_total")} $total ₽", color = Color.White.copy(alpha = .8f), fontSize = 13.sp)
        }
        Text(buildAnnotatedString {
            append("${(total + months / 2) / months}")
            withStyle(SpanStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = .85f))) {
                append("\u00A0${t("offers_per_month")}")
            }
        }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 25.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(14.dp))
        NeonRadio(selected, size = 24.dp)
    }
}

private fun periodLabel(months: Int): String = when (months) {
    1 -> t("offers_1m"); 3 -> t("offers_3m"); 6 -> t("offers_6m"); else -> t("offers_12m")
}
