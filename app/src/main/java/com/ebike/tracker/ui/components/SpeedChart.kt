package com.ebike.tracker.ui.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ebike.tracker.data.Corner
import com.ebike.tracker.data.Sample
import com.ebike.tracker.ui.formatSpeedKmh
import com.ebike.tracker.ui.theme.Accent
import com.ebike.tracker.ui.theme.GridColor
import com.ebike.tracker.ui.theme.TextMuted
import com.ebike.tracker.ui.theme.TextPrimary
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

@Composable
fun SpeedChart(
    samples: List<Sample>,
    modifier: Modifier = Modifier,
    corners: List<Corner> = emptyList(),
    selectedT: Long? = null,
    onSelect: (Long) -> Unit = {}
) {
    if (samples.size < 2) {
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Text("等待轨迹数据", color = TextMuted)
        }
        return
    }

    val startT = samples.first().t
    val endT = samples.last().t
    val span = max(endT - startT, 1000L)
    val maxSpeedKmh = max(
        30.0,
        ceil(((samples.maxOfOrNull { it.speedMps } ?: 0.0) * 3.6 * 1.1) / 10.0) * 10.0
    )
    val selectedSample = selectedT?.let { time ->
        samples.minByOrNull { abs(it.t - time) }
    }
    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8B95A5.toInt()
            textSize = 10f
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(samples, startT, endT) {
                val leftPadding = 34.dp.toPx()
                val rightPadding = 10.dp.toPx()
                fun pick(x: Float) {
                    val right = size.width - rightPadding
                    if (right <= leftPadding) return
                    val fraction = ((x - leftPadding) / (right - leftPadding)).coerceIn(0f, 1f)
                    val target = startT + (span.toFloat() * fraction).toLong()
                    val nearest = samples.minByOrNull { abs(it.t - target) }
                    if (nearest != null) onSelect(nearest.t)
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pick(down.position.x)
                    down.consume()
                    var pressed = true
                    while (pressed) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.pressed) {
                            pick(change.position.x)
                            change.consume()
                        } else {
                            pressed = false
                        }
                    }
                }
            }
    ) {
        val left = 34.dp.toPx()
        val right = size.width - 10.dp.toPx()
        val top = 10.dp.toPx()
        val bottom = size.height - 22.dp.toPx()
        if (right <= left || bottom <= top) return@Canvas

        val plotWidth = right - left
        val plotHeight = bottom - top
        labelPaint.textSize = 10.dp.toPx()
        fun xFor(t: Long): Float =
            left + ((t - startT).toFloat() / span.toFloat()) * plotWidth

        fun yFor(speedKmh: Double): Float =
            bottom - (speedKmh / maxSpeedKmh).toFloat() * plotHeight

        val gridSteps = 3
        labelPaint.textAlign = Paint.Align.RIGHT
        for (i in 0..gridSteps) {
            val value = maxSpeedKmh * i / gridSteps
            val y = yFor(value)
            drawLine(GridColor, Offset(left, y), Offset(right, y), 1.dp.toPx())
            drawContext.canvas.nativeCanvas.drawText(
                value.toInt().toString(),
                left - 6.dp.toPx(),
                y + 3.dp.toPx(),
                labelPaint
            )
        }

        corners.forEach { corner ->
            val startX = xFor(corner.startT.coerceIn(startT, endT))
            val endX = xFor(corner.endT.coerceIn(startT, endT))
            if (endX > startX) {
                drawRect(
                    color = Accent.copy(alpha = 0.12f),
                    topLeft = Offset(startX, top),
                    size = androidx.compose.ui.geometry.Size(endX - startX, plotHeight)
                )
                drawLine(
                    color = Accent.copy(alpha = 0.55f),
                    start = Offset(xFor(corner.apexT), yFor(corner.apexSpeedMps * 3.6)),
                    end = Offset(xFor(corner.apexT), bottom),
                    strokeWidth = 1.dp.toPx()
                )
            }
        }

        val path = Path()
        samples.forEachIndexed { index, sample ->
            val x = xFor(sample.t)
            val y = yFor(sample.speedMps * 3.6)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = Accent,
            style = Stroke(
                width = 2.2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        if (selectedSample != null) {
            val x = xFor(selectedSample.t)
            val y = yFor(selectedSample.speedMps * 3.6)
            drawLine(
                color = TextPrimary.copy(alpha = 0.35f),
                start = Offset(x, top),
                end = Offset(x, bottom),
                strokeWidth = 1.dp.toPx()
            )
            drawCircle(Color.White, radius = 4.dp.toPx(), center = Offset(x, y))
            drawCircle(Color(0xFF4EA8DE), radius = 7.dp.toPx(), center = Offset(x, y), style = Stroke(2.dp.toPx()))
            labelPaint.textAlign = if (x > (left + right) / 2f) Paint.Align.RIGHT else Paint.Align.LEFT
            drawContext.canvas.nativeCanvas.drawText(
                "${formatSpeedKmh(selectedSample.speedMps)} km/h",
                x + if (labelPaint.textAlign == Paint.Align.LEFT) 9.dp.toPx() else -9.dp.toPx(),
                (y - 10.dp.toPx()).coerceAtLeast(top + 10.dp.toPx()),
                labelPaint
            )
        }

        labelPaint.textAlign = Paint.Align.LEFT
        drawContext.canvas.nativeCanvas.drawText(
            "0:00",
            left,
            size.height - 5.dp.toPx(),
            labelPaint
        )
        labelPaint.textAlign = Paint.Align.RIGHT
        drawContext.canvas.nativeCanvas.drawText(
            "%d:%02d".format(span / 60000, (span / 1000) % 60),
            right,
            size.height - 5.dp.toPx(),
            labelPaint
        )
    }
}
