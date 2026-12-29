package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.example.core.model.GridOverlay
import com.example.core.model.LiveTelemetry
import com.example.core.model.ScopeMode
import com.example.core.model.StabilizationLevel
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.GlassPanel
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.OpticalWhite
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.TitaniumMuted
import com.example.ui.theme.TungstenAmber
import kotlin.math.abs

@Composable
fun GridAndSafeAreaOverlay(
    grid: GridOverlay,
    stabilization: StabilizationLevel,
    isVideo: Boolean,
    showLevel: Boolean,
    rollDegrees: Float,
    modifier: Modifier = Modifier
) {
    val smoothedRoll by animateFloatAsState(
        targetValue = rollDegrees.coerceIn(-45f, 45f),
        animationSpec = spring(stiffness = 280f, dampingRatio = 0.85f),
        label = "horizon_roll"
    )
    val isLevel = abs(rollDegrees) < 1.2f

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val lineCol = OpticalWhite.copy(alpha = 0.28f)
        val stroke = 1.dp.toPx()

        when (grid) {
            GridOverlay.THIRDS -> {
                drawLine(lineCol, Offset(w / 3f, 0f), Offset(w / 3f, h), stroke)
                drawLine(lineCol, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), stroke)
                drawLine(lineCol, Offset(0f, h / 3f), Offset(w, h / 3f), stroke)
                drawLine(lineCol, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), stroke)
            }
            GridOverlay.GOLDEN -> {
                val g1 = 0.382f
                val g2 = 0.618f
                drawLine(lineCol, Offset(w * g1, 0f), Offset(w * g1, h), stroke)
                drawLine(lineCol, Offset(w * g2, 0f), Offset(w * g2, h), stroke)
                drawLine(lineCol, Offset(0f, h * g1), Offset(w, h * g1), stroke)
                drawLine(lineCol, Offset(0f, h * g2), Offset(w, h * g2), stroke)
            }
            GridOverlay.SAFE_16_9 -> {
                val targetH = (w * 9f / 16f).coerceAtMost(h * 0.9f)
                val top = (h - targetH) / 2f
                drawRect(
                    color = TungstenAmber.copy(alpha = 0.55f),
                    topLeft = Offset(w * 0.03f, top),
                    size = Size(w * 0.94f, targetH),
                    style = Stroke(width = 1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
                )
            }
            GridOverlay.SAFE_2_39 -> {
                val targetH = (w / 2.39f).coerceAtMost(h * 0.7f)
                val top = (h - targetH) / 2f
                drawRect(
                    color = TungstenAmber.copy(alpha = 0.65f),
                    topLeft = Offset(0f, top),
                    size = Size(w, targetH),
                    style = Stroke(width = 1.4.dp.toPx())
                )
                // Subtle letterbox mask
                drawRect(Color.Black.copy(alpha = 0.35f), Offset.Zero, Size(w, top))
                drawRect(Color.Black.copy(alpha = 0.35f), Offset(0f, top + targetH), Size(w, h - top - targetH))
            }
            GridOverlay.NONE -> Unit
        }

        // EIS stabilization crop boundary indicator in video mode
        if (isVideo && stabilization != StabilizationLevel.OFF && stabilization != StabilizationLevel.STANDARD) {
            val cropRatio = 1f / stabilization.cropFactor
            val cw = w * cropRatio
            val ch = h * cropRatio
            val left = (w - cw) / 2f
            val top = (h - ch) / 2f
            drawRect(
                color = OpticalCyan.copy(alpha = 0.45f),
                topLeft = Offset(left, top),
                size = Size(cw, ch),
                style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)))
            )
        }

        // Electronic horizon level indicator
        if (showLevel) {
            val cx = w / 2f
            val cy = h / 2f
            val fixedSpan = 28.dp.toPx()
            val gap = 14.dp.toPx()
            val levelCol = if (isLevel) SignalEmerald else OpticalWhite.copy(alpha = 0.6f)
            // Fixed center reference ticks
            drawLine(levelCol, Offset(cx - gap - fixedSpan, cy), Offset(cx - gap, cy), 1.5.dp.toPx(), StrokeCap.Round)
            drawLine(levelCol, Offset(cx + gap, cy), Offset(cx + gap + fixedSpan, cy), 1.5.dp.toPx(), StrokeCap.Round)

            // Rotating horizon line
            rotate(degrees = -smoothedRoll, pivot = Offset(cx, cy)) {
                val dynCol = if (isLevel) SignalEmerald else TungstenAmber.copy(alpha = 0.85f)
                drawLine(dynCol, Offset(cx - 26.dp.toPx(), cy), Offset(cx + 26.dp.toPx(), cy), 2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@Composable
fun LiveScopeOverlay(
    scopeMode: ScopeMode,
    telemetry: LiveTelemetry,
    modifier: Modifier = Modifier
) {
    if (scopeMode == ScopeMode.OFF) return

    Column(
        modifier = modifier
            .width(116.dp)
            .background(GlassPanel, RoundedCornerShape(8.dp))
            .border(0.8.dp, SlateBorder, RoundedCornerShape(8.dp))
            .padding(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = scopeMode.label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = TungstenAmber
            )
            Text(
                text = "${String.format("%.0f", telemetry.highlightClipPercent)}%",
                style = MaterialTheme.typography.labelSmall,
                color = if (telemetry.highlightClipPercent > 2f) CinemaCrimson else TitaniumMuted
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(top = 3.dp)
        ) {
            val w = size.width
            val h = size.height
            // Subtle IRE guide lines
            drawLine(OpticalWhite.copy(alpha = 0.1f), Offset(0f, h * 0.5f), Offset(w, h * 0.5f), 0.7.dp.toPx())

            when (scopeMode) {
                ScopeMode.LUMA_HIST -> {
                    val bins = telemetry.lumaHistogram
                    if (bins.isNotEmpty()) {
                        val path = Path()
                        path.moveTo(0f, h)
                        bins.forEachIndexed { idx, v ->
                            val x = (idx.toFloat() / (bins.size - 1).coerceAtLeast(1)) * w
                            val y = h - (v.coerceIn(0f, 1f) * h)
                            path.lineTo(x, y)
                        }
                        path.lineTo(w, h)
                        path.close()
                        drawPath(path, color = OpticalWhite.copy(alpha = 0.32f))
                        drawPath(path, color = OpticalWhite.copy(alpha = 0.85f), style = Stroke(1.dp.toPx()))
                    }
                }
                ScopeMode.RGB_HIST -> {
                    drawHistCurve(telemetry.redHistogram, Color(0xCCFF453A), w, h)
                    drawHistCurve(telemetry.greenHistogram, Color(0xCC30D158), w, h)
                    drawHistCurve(telemetry.blueHistogram, Color(0xCC0A84FF), w, h)
                }
                ScopeMode.WAVEFORM -> {
                    val cols = telemetry.waveformColumns
                    if (cols.isNotEmpty()) {
                        val step = w / cols.size
                        cols.forEachIndexed { i, v ->
                            val x = i * step + step / 2f
                            val y = h - (v.coerceIn(0f, 1f) * h)
                            drawCircle(color = SignalEmerald.copy(alpha = 0.9f), radius = 1.6.dp.toPx(), center = Offset(x, y))
                            drawLine(
                                color = SignalEmerald.copy(alpha = 0.25f),
                                start = Offset(x, h),
                                end = Offset(x, y),
                                strokeWidth = 1.2.dp.toPx()
                            )
                        }
                    }
                }
                ScopeMode.OFF -> Unit
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHistCurve(
    bins: FloatArray,
    color: Color,
    w: Float,
    h: Float
) {
    if (bins.isEmpty()) return
    val path = Path()
    bins.forEachIndexed { i, v ->
        val x = (i.toFloat() / (bins.size - 1).coerceAtLeast(1)) * w
        val y = h - (v.coerceIn(0f, 1f) * h)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, color = color, style = Stroke(1.2.dp.toPx()))
}

@Composable
fun AudioMeterBars(
    leftDb: Float,
    rightDb: Float,
    modifier: Modifier = Modifier
) {
    val normL = ((leftDb + 60f) / 60f).coerceIn(0f, 1f)
    val normR = ((rightDb + 60f) / 60f).coerceIn(0f, 1f)

    Column(
        modifier = modifier
            .background(GlassPanel, RoundedCornerShape(6.dp))
            .border(0.7.dp, SlateBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        AudioChannelRow("L", normL)
        AudioChannelRow("R", normR)
    }
}

@Composable
private fun AudioChannelRow(label: String, levelNorm: Float) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TitaniumMuted)
        Box(
            modifier = Modifier
                .width(68.dp)
                .height(4.dp)
                .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(2.dp))
        ) {
            val col = when {
                levelNorm > 0.90f -> CinemaCrimson
                levelNorm > 0.72f -> TungstenAmber
                else -> SignalEmerald
            }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(levelNorm)
                    .background(col, RoundedCornerShape(2.dp))
            )
        }
    }
}

@Composable
fun FocusReticle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(64.dp)
            .border(1.5.dp, TungstenAmber, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(TungstenAmber, RoundedCornerShape(3.dp))
        )
    }
}
