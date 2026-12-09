package com.gpsalarm.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpsalarm.app.presence.Verdict

@Composable
fun verdictColor(v: Verdict): Color = when (v) {
    Verdict.GOOD -> Color(0xFF2E8B57)
    Verdict.BAD -> MaterialTheme.colorScheme.error
    Verdict.UNSURE -> Color(0xFFC88A12)
    Verdict.NONE -> MaterialTheme.colorScheme.outline
}

@Composable
fun Gauge(
    min: Float,
    max: Float,
    value: Float?,
    threshold: Float,
    thresholdLabel: String,
    ticks: List<Pair<Float, String>>,
    verdict: Verdict,
    band: ClosedFloatingPointRange<Float>? = null,
) {
    val barColor = verdictColor(verdict)
    val track = MaterialTheme.colorScheme.surfaceVariant
    val lineColor = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    fun frac(v: Float) = ((v - min) / (max - min)).coerceIn(0f, 1f)

    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
            val w = with(LocalDensity.current) { maxWidth.toPx() }
            val x = frac(threshold) * w
            val labelW = with(LocalDensity.current) { 96.dp.toPx() }
            val left = (x - labelW / 2).coerceIn(0f, (w - labelW).coerceAtLeast(0f))
            Box(Modifier.offset(x = with(LocalDensity.current) { left.toDp() })) {
                Text(
                    thresholdLabel, fontSize = 10.sp, color = lineColor,
                    modifier = Modifier.width(96.dp), maxLines = 1, textAlign = TextAlign.Center,
                )
            }
        }
        Canvas(Modifier.fillMaxWidth().height(22.dp)) {
            val h = size.height
            val barH = h * 0.55f
            val top = (h - barH) / 2
            drawRoundRect(track, Offset(0f, top), Size(size.width, barH), CornerRadius(4.dp.toPx()))
            if (band != null) {
                val a = frac(band.start) * size.width
                val b = frac(band.endInclusive) * size.width
                drawRect(barColor.copy(alpha = 0.22f), Offset(a, top - 3.dp.toPx()), Size((b - a).coerceAtLeast(1f), barH + 6.dp.toPx()))
            }
            if (value != null) {
                val end = frac(value) * size.width
                drawRoundRect(barColor, Offset(0f, top), Size(end.coerceAtLeast(4.dp.toPx()), barH), CornerRadius(4.dp.toPx()))
            }
            val tx = frac(threshold) * size.width
            drawLine(lineColor, Offset(tx, 0f), Offset(tx, h), strokeWidth = 2.dp.toPx())
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
            val w = with(LocalDensity.current) { maxWidth.toPx() }
            val tickW = with(LocalDensity.current) { 48.dp.toPx() }
            for ((v, label) in ticks) {
                val x = (frac(v) * w - tickW / 2).coerceIn(0f, (w - tickW).coerceAtLeast(0f))
                Box(Modifier.offset(x = with(LocalDensity.current) { x.toDp() })) {
                    Text(label, fontSize = 10.sp, color = muted, maxLines = 1, modifier = Modifier.width(48.dp), textAlign = TextAlign.Center)
                }
            }
        }
    }
}
