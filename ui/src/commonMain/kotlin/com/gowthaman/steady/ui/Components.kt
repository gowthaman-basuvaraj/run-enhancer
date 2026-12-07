package com.gowthaman.steady.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gowthaman.steady.ui.theme.MonoNumber
import kotlin.math.max
import kotlin.math.min

/**
 * The small pieces every screen is built from.
 *
 * Each of them exists because the same shape appears three or more times. Nothing here is a
 * wrapper for its own sake, and nothing here holds state.
 */

/** A short label above a value, which is most of this app. */
@Composable
fun Field(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(value, style = MonoNumber, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Label on the left, value on the right, for a list of facts. */
@Composable
fun Line(label: String, value: String, emphasis: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Text(
            value,
            style = MonoNumber,
            textAlign = TextAlign.End,
            color = if (emphasis) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun Pill(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

/** A dot in the effort colour, so a session's hardness reads before the words do. */
@Composable
fun EffortDot(color: Color, size: Int = 8) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(color))
}

/** How far through something. A percentage alone does not show how far there is to go. */
@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier, height: Int = 6) {
    val track = MaterialTheme.colorScheme.outlineVariant
    val fill = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(RoundedCornerShape(height.dp))
            .background(track),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .clip(RoundedCornerShape(height.dp))
                .background(fill),
        )
    }
}

/**
 * Runs per month, as bars, with the band the plan asks for drawn across them.
 *
 * The band is the point of the chart: eight to twelve is the user's own commitment, and a
 * bar below the line is the only thing in this app that ever looks like a judgement -- so it
 * is shown as a line to clear rather than as a colour to feel bad about.
 */
@Composable
fun MonthBars(
    values: List<Int>,
    labels: List<String>,
    bandMin: Int,
    bandMax: Int,
    modifier: Modifier = Modifier,
) {
    if (values.isEmpty()) return
    val peak = max(values.max(), bandMax).coerceAtLeast(1)
    val barColor = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.outline
    val band = MaterialTheme.colorScheme.secondary

    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(96.dp)) {
            val gap = size.width / (values.size * 4f)
            val barWidth = (size.width - gap * (values.size - 1)) / values.size
            val minY = size.height * (1f - bandMin / peak.toFloat())
            val maxY = size.height * (1f - bandMax / peak.toFloat())

            // The band first, so the bars sit over it.
            drawRect(
                color = band.copy(alpha = 0.14f),
                topLeft = Offset(0f, maxY),
                size = androidx.compose.ui.geometry.Size(size.width, minY - maxY),
            )
            drawLine(
                color = band.copy(alpha = 0.55f),
                start = Offset(0f, minY),
                end = Offset(size.width, minY),
                strokeWidth = 1.5f,
            )

            values.forEachIndexed { i, value ->
                val height = size.height * (value / peak.toFloat())
                val x = i * (barWidth + gap)
                drawRect(
                    color = if (value >= bandMin) barColor else dim,
                    topLeft = Offset(x, size.height - height),
                    size = androidx.compose.ui.geometry.Size(barWidth, max(height, 1.5f)),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            labels.forEach {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Check-up times over the plan, with the goal drawn as a line to reach.
 *
 * Inverted, because faster is lower in seconds and higher in achievement: the line goes up
 * as the times come down, which is the direction people expect progress to point.
 */
@Composable
fun PaceTrend(
    secPerKm: List<Int>,
    goalSecPerKm: Int,
    modifier: Modifier = Modifier,
) {
    if (secPerKm.size < 2) return
    val line = MaterialTheme.colorScheme.primary
    val goal = MaterialTheme.colorScheme.secondary
    val dot = MaterialTheme.colorScheme.onSurface

    Canvas(modifier.fillMaxWidth().height(110.dp)) {
        val slowest = max(secPerKm.max(), goalSecPerKm)
        val fastest = min(secPerKm.min(), goalSecPerKm)
        val span = (slowest - fastest).coerceAtLeast(1)

        fun y(sec: Int) = size.height * ((sec - fastest) / span.toFloat()) * 0.86f + size.height * 0.07f
        fun x(i: Int) = size.width * (i / (secPerKm.size - 1).toFloat())

        drawLine(
            color = goal.copy(alpha = 0.7f),
            start = Offset(0f, y(goalSecPerKm)),
            end = Offset(size.width, y(goalSecPerKm)),
            strokeWidth = 1.5f,
        )

        secPerKm.indices.zipWithNext().forEach { (a, b) ->
            drawLine(
                color = line,
                start = Offset(x(a), y(secPerKm[a])),
                end = Offset(x(b), y(secPerKm[b])),
                strokeWidth = 3f,
                cap = StrokeCap.Round,
            )
        }
        secPerKm.indices.forEach { i ->
            drawCircle(color = dot, radius = 4f, center = Offset(x(i), y(secPerKm[i])))
        }
    }
}

/** A heading between blocks of content. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = 18.dp, bottom = 6.dp),
    )
}

/** The explanatory sentence under a heading or a number. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** A number big enough to read at arm's length, with its unit beside it. */
@Composable
fun BigNumber(value: String, unit: String? = null, color: Color = MaterialTheme.colorScheme.onSurface) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, style = MaterialTheme.typography.displaySmall, color = color)
        if (unit != null) {
            Spacer(Modifier.width(4.dp))
            Text(
                unit,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
    }
}
