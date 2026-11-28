package com.ionecho.openbtmanager.ui.device

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ionecho.openbtmanager.R
import com.ionecho.openbtmanager.core.data.BatterySample

const val CHART_WINDOW_MS = 7 * 24 * 60 * 60 * 1000L

/** Line chart of battery percent over the last 7 days, or a message when there is no data. */
@Composable
fun BatteryChart(samples: List<BatterySample>, now: Long) {
    val start = now - CHART_WINDOW_MS
    val points = samples.filter { it.timestamp in start..now }
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(stringResource(R.string.battery_chart_title), style = MaterialTheme.typography.titleSmall)
        Box(Modifier.fillMaxWidth().height(160.dp).padding(top = 8.dp), contentAlignment = Alignment.Center) {
            if (points.isEmpty()) {
                Text(
                    stringResource(R.string.no_battery_history),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val grid = MaterialTheme.colorScheme.outlineVariant
                val line = MaterialTheme.colorScheme.primary
                Canvas(Modifier.fillMaxSize()) {
                    for (pct in listOf(0, 50, 100)) {
                        val y = size.height * (1 - pct / 100f)
                        drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    }
                    val offsets = points.map {
                        Offset(
                            size.width * (it.timestamp - start) / CHART_WINDOW_MS.toFloat(),
                            size.height * (1 - it.percent / 100f),
                        )
                    }
                    val path = Path().apply {
                        moveTo(offsets[0].x, offsets[0].y)
                        offsets.drop(1).forEach { lineTo(it.x, it.y) }
                    }
                    drawPath(path, line, style = Stroke(width = 2.dp.toPx()))
                    offsets.forEach { drawCircle(line, radius = 3.dp.toPx(), center = it) }
                }
                Text("100%", style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.TopStart))
                Text("0%", style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.BottomStart))
            }
        }
    }
}
