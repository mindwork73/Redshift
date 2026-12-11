package ru.redpillcloud.redshift.ui.home

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.redpillcloud.redshift.model.ConnectionState
import ru.redpillcloud.redshift.service.SpeedTest
import ru.redpillcloud.redshift.ui.RedShiftState
import ru.redpillcloud.redshift.ui.components.FlagBadge
import ru.redpillcloud.redshift.ui.components.Neon
import ru.redpillcloud.redshift.ui.components.SignalBars
import ru.redpillcloud.redshift.ui.formatDuration
import ru.redpillcloud.redshift.ui.icons.AppIcons
import ru.redpillcloud.redshift.ui.t
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** Gauge labels; the scale is piecewise-linear between them so 5 and 500 Mbit/s both read well. */
private val GaugeMarks = listOf(0f, 5f, 10f, 25f, 50f, 100f, 250f, 500f)
private const val GaugeStart = 150f
private const val GaugeSweep = 240f

internal fun gaugeFraction(mbps: Float): Float {
    if (mbps <= 0f) return 0f
    val last = GaugeMarks.lastIndex
    for (i in 0 until last) {
        val lo = GaugeMarks[i]; val hi = GaugeMarks[i + 1]
        if (mbps <= hi) return (i + (mbps - lo) / (hi - lo)) / last
    }
    return 1f
}

@Composable
fun SpeedTestScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var runner by remember { mutableStateOf<SpeedTest?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf<SpeedTest.Progress?>(null) }
    var result by remember { mutableStateOf<SpeedTest.Result?>(null) }
    var message by remember { mutableStateOf("speed_test_ready") }
    val downSamples = remember { mutableStateListOf<Float>() }
    val upSamples = remember { mutableStateListOf<Float>() }
    val connected = RedShiftState.connectionState == ConnectionState.CONNECTED
    val selectedServerId = RedShiftState.selectedServerId
    val running = job?.isActive == true
    fun stop() { runner?.cancel(); job?.cancel(); job = null; runner = null }
    DisposableEffect(Unit) { onDispose { runner?.cancel(); job?.cancel() } }
    LaunchedEffect(connected, selectedServerId) {
        if (running) stop()
        result = null; progress = null
        message = if (connected) "speed_test_ready" else "speed_test_connect"
    }
    fun start() {
        result = null; progress = null; downSamples.clear(); upSamples.clear()
        val test = SpeedTest(); runner = test
        job = scope.launch {
            try {
                result = test.run { value ->
                    scope.launch {
                        if (runner !== test) return@launch
                        progress = value
                        when (value.phase) {
                            SpeedTest.Phase.DOWNLOAD -> if (value.mbps > 0) downSamples += value.mbps.toFloat()
                            SpeedTest.Phase.UPLOAD -> if (value.mbps > 0) upSamples += value.mbps.toFloat()
                            else -> {}
                        }
                    }
                }
                message = "speed_test_done"
            } catch (e: CancellationException) { throw e }
            catch (_: SpeedTest.HttpFailure) { message = "speed_test_rejected" }
            catch (_: Exception) { message = "speed_test_failed" }
            finally { if (runner === test) { runner = null; job = null } }
        }
    }

    val phase = progress?.phase
    val live = if (running && (phase == SpeedTest.Phase.DOWNLOAD || phase == SpeedTest.Phase.UPLOAD)) progress?.mbps ?: 0.0 else 0.0
    val shown = if (running) live else result?.downloadMbps ?: 0.0
    // A soft spring instead of a short tween: the needle glides between 200 ms samples.
    val needle by animateFloatAsState(gaugeFraction(shown.toFloat()),
        spring(dampingRatio = .85f, stiffness = Spring.StiffnessVeryLow), label = "needle")
    val number by animateFloatAsState(shown.toFloat(), spring(dampingRatio = 1f, stiffness = Spring.StiffnessLow), label = "number")

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF041A0E), Color(0xFF020B06))))
        .statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(50)).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(AppIcons.ArrowBack, contentDescription = t("cd_back"), tint = Neon.Mint, modifier = Modifier.size(24.dp))
            }
            Text(t("speed_test"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            Spacer(Modifier.size(44.dp))
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(290.dp), contentAlignment = Alignment.Center) {
            Gauge(needle, Modifier.size(280.dp))
            Column(Modifier.padding(top = 120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(String.format(Locale.getDefault(), "%.1f", number), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (phase == SpeedTest.Phase.UPLOAD && running) Icon(AppIcons.ArrowUp, null, tint = Neon.Mint, modifier = Modifier.size(16.dp))
                    else Icon(AppIcons.ArrowDown, null, tint = Neon.Mint, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(t("unit_mbit"), color = Color.White, fontSize = 18.sp)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp).heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(if (running) Color(0xFF3A1414) else if (connected) Neon.MintSoft else Color(0xFF17281D))
            .border(1.dp, if (running) Color(0x88FF6262) else if (connected) Neon.Mint.copy(alpha = .55f) else Neon.CardBorder, RoundedCornerShape(50))
            .clickable(enabled = connected || running) {
                if (running) { stop(); message = "speed_test_stopped"; progress = null } else start()
            }.padding(horizontal = 16.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
            Text(t(if (running) "speed_test_stop" else "speed_test_start"),
                color = if (running) Color(0xFFFF7777) else if (connected) Neon.Mint else Neon.Muted,
                fontWeight = FontWeight.SemiBold, fontSize = 15.sp, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (!connected) t("speed_test_connect") else if (running) when (phase) {
                SpeedTest.Phase.LATENCY -> t("speed_test_latency")
                SpeedTest.Phase.DOWNLOAD -> t("speed_test_download")
                SpeedTest.Phase.UPLOAD -> t("speed_test_upload")
                null -> t("speed_test_ready")
            } else t(message),
            color = Neon.Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(14.dp))
        ConnectionCard(connected)
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val down = result?.downloadMbps ?: progress?.downloadMbps ?: progress?.takeIf { it.phase == SpeedTest.Phase.DOWNLOAD }?.mbps
            val up = result?.uploadMbps ?: progress?.takeIf { it.phase == SpeedTest.Phase.UPLOAD }?.mbps
            ChartCard(t("speed_test_download"), AppIcons.ArrowDown, down, downSamples, Neon.Mint, Modifier.weight(1f))
            ChartCard(t("speed_test_upload"), AppIcons.ArrowUp, up, upSamples, Color(0xFF1FA463), Modifier.weight(1f))
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            val latency = result?.latencyMs ?: progress?.latencyMs
            val jitter = result?.jitterMs ?: progress?.jitterMs
            Stat(t("speed_test_latency"), latency?.let { "$it ${t("unit_ms")}" } ?: "—", Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(Neon.CardBorder))
            Stat(t("speed_test_jitter"), jitter?.let { "$it ${t("unit_ms")}" } ?: "—", Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        Text(t("speed_test_note"), color = Neon.Muted.copy(alpha = .7f), fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun Gauge(fraction: Float, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = 16.dp.toPx()
        val inset = stroke / 2 + 4.dp.toPx()
        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
        val topLeft = Offset(inset, inset)
        // Dark disc behind the dial.
        drawCircle(Brush.radialGradient(listOf(Color(0xFF173222), Color(0xFF0B1E13))), radius = size.minDimension / 2 - 2.dp.toPx())
        drawArc(Color(0xFF223B2B), GaugeStart, GaugeSweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        if (fraction > 0.001f) {
            drawArc(
                Brush.sweepGradient(listOf(Color(0xFF0E8F4E), Neon.Mint, Color(0xFFB6FFD6), Color(0xFF0E8F4E)), center),
                GaugeStart, GaugeSweep * fraction, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        val center = this.center
        val labelRadius = arcSize.width / 2 - stroke * 1.6f
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true; textSize = 14.sp.toPx(); textAlign = android.graphics.Paint.Align.CENTER
            color = Color(0xFFB9CFC1).toArgb(); typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        GaugeMarks.forEachIndexed { i, mark ->
            val a = Math.toRadians((GaugeStart + GaugeSweep * i / GaugeMarks.lastIndex).toDouble())
            val x = center.x + cos(a).toFloat() * labelRadius
            val y = center.y + sin(a).toFloat() * labelRadius + paint.textSize / 3
            drawContext.canvas.nativeCanvas.drawText(mark.toInt().toString(), x, y, paint)
        }
        // Needle.
        val a = Math.toRadians((GaugeStart + GaugeSweep * fraction).toDouble())
        val len = labelRadius * .78f
        val tip = Offset(center.x + cos(a).toFloat() * len, center.y + sin(a).toFloat() * len)
        val side = Math.toRadians(90.0)
        val base = 5.dp.toPx()
        val p1 = Offset(center.x + cos(a + side).toFloat() * base, center.y + sin(a + side).toFloat() * base)
        val p2 = Offset(center.x + cos(a - side).toFloat() * base, center.y + sin(a - side).toFloat() * base)
        drawPath(Path().apply { moveTo(p1.x, p1.y); lineTo(tip.x, tip.y); lineTo(p2.x, p2.y); close() }, Color(0xFFD9E5DD))
        drawCircle(Color(0xFFD9E5DD), radius = 9.dp.toPx(), center = center)
        drawCircle(Color(0xFF0B1E13), radius = 3.dp.toPx(), center = center)
    }
}

@Composable
private fun ConnectionCard(connected: Boolean) {
    val server = RedShiftState.getSelectedServer()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF16291D))
        .border(1.dp, Neon.CardBorder, RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        FlagBadge(RedShiftState.serverFlag(server), size = 38.dp, active = connected)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(server?.name ?: "—", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t(if (connected) "connected" else "disconnected").uppercase(), color = if (connected) Neon.Mint else Color(0xFFFF6B5E),
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        }
        if (connected) Text(formatDuration(RedShiftState.sessionDurationSeconds), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(12.dp))
        SignalBars(server?.latency ?: 0)
    }
}

@Composable
private fun ChartCard(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, value: Double?, samples: List<Float>, color: Color, modifier: Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
            Box(Modifier.size(24.dp).border(1.dp, Neon.Mint, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = Neon.Mint, modifier = Modifier.size(14.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(label, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF1A2B33))
            .border(1.dp, Neon.CardBorder, RoundedCornerShape(18.dp))) {
            Canvas(Modifier.fillMaxSize().padding(top = 30.dp)) {
                if (samples.size >= 2) {
                    val max = (samples.maxOrNull() ?: 1f).coerceAtLeast(1f) * 1.15f
                    val step = size.width / (samples.size - 1)
                    val line = Path()
                    samples.forEachIndexed { i, v ->
                        val x = i * step; val y = size.height * (1f - v / max)
                        if (i == 0) line.moveTo(x, y) else {
                            val px = (i - 1) * step; val py = size.height * (1f - samples[i - 1] / max)
                            line.cubicTo(px + step / 2, py, x - step / 2, y, x, y)
                        }
                    }
                    val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                    drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = .85f), color.copy(alpha = .25f))))
                    drawPath(line, color, style = Stroke(2.dp.toPx()))
                }
            }
            Row(Modifier.padding(start = 12.dp, top = 8.dp), verticalAlignment = Alignment.Bottom) {
                Text(value?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "—", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(4.dp))
                Text(t("unit_mbit"), color = Neon.Mint, fontSize = 10.sp, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(value, color = Color.White, fontSize = 13.sp)
    }
}
