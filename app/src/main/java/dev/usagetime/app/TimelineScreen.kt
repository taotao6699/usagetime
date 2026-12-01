package dev.usagetime.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.usagetime.core.Interval
import dev.usagetime.core.Window
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timelinePalette = listOf(
    Color(0xFF6C5CE7), Color(0xFF4CAF50), Color(0xFF2C2C40), Color(0xFFF0506E),
    Color(0xFF468CF0), Color(0xFFED9B3A), Color(0xFF23A6A6), Color(0xFFB06CD6)
)

private fun formatDuration(millis: Long): String {
    val total = millis / 1000
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    return when {
        hours > 0 && minutes > 0 -> "${hours} 小时 ${minutes} 分"
        hours > 0 -> "${hours} 小时"
        minutes > 0 -> "${minutes} 分钟"
        else -> "不足 1 分钟"
    }
}

@Composable
internal fun TimelineScreen(model: UsageModel, onOpenReminders: () -> Unit) {
    val colors = hindsightColors()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val clock = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
    var intervals by remember(today) { mutableStateOf<List<Interval>>(emptyList()) }
    var loaded by remember(today) { mutableStateOf(false) }
    LaunchedEffect(today) {
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        intervals = runCatching { model.store.read(Window(start, end)).intervals }
            .getOrDefault(emptyList())
            .filter { it.end > it.start }
            .sortedByDescending { it.start }
        loaded = true
    }
    val label: (String) -> String = { pkg ->
        model.store.cachedLabel(pkg) ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }
    val totals = remember(intervals) {
        intervals.groupBy { it.app }
            .mapValues { entry -> entry.value.sumOf { it.end - it.start } }
            .entries.sortedByDescending { it.value }
    }
    val grandTotal = totals.sumOf { it.value }
    val shown = totals.take(5)
    val otherTotal = totals.drop(5).sumOf { it.value }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("时间轴", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.textStrong,
                modifier = Modifier.weight(1f))
            Box(
                Modifier.background(colors.accent.copy(alpha = 0.12f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text("活动提醒", fontSize = 13.sp, color = colors.accent, modifier = Modifier.clickable { onOpenReminders() })
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Column(
                    Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(16.dp)).padding(16.dp)
                ) {
                    Text("今日应用占比", fontSize = 14.sp, color = colors.textMuted)
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DonutChart(
                            values = shown.map { it.value } + listOfNotNull(otherTotal.takeIf { it > 0 }),
                            colors2 = shown.indices.map { timelinePalette[it % timelinePalette.size] }
                                .let { list -> if (otherTotal > 0) list + Color(0xFFC8C4DC) else list },
                            total = grandTotal
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            shown.forEachIndexed { index, entry ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(9.dp).background(timelinePalette[index % timelinePalette.size], RoundedCornerShape(3.dp)))
                                    Spacer(Modifier.width(8.dp))
                                    Text(label(entry.key), fontSize = 13.sp, color = colors.textStrong, modifier = Modifier.weight(1f), maxLines = 1)
                                    Text(formatDuration(entry.value), fontSize = 12.sp, color = colors.textMuted)
                                }
                            }
                            if (otherTotal > 0) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(9.dp).background(Color(0xFFC8C4DC), RoundedCornerShape(3.dp)))
                                    Spacer(Modifier.width(8.dp))
                                    Text("其他", fontSize = 13.sp, color = colors.textStrong, modifier = Modifier.weight(1f))
                                    Text(formatDuration(otherTotal), fontSize = 12.sp, color = colors.textMuted)
                                }
                            }
                        }
                    }
                }
            }
            if (!loaded) {
                item { Text("正在读取今天的记录…", fontSize = 13.sp, color = colors.textMuted, modifier = Modifier.padding(vertical = 18.dp)) }
            } else if (intervals.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("今天还没有记录", fontSize = 15.sp, color = colors.textStrong)
                        Spacer(Modifier.height(6.dp))
                        Text("用一会儿手机再回来看看", fontSize = 13.sp, color = colors.textMuted)
                    }
                }
            } else {
                val grouped = intervals.groupBy {
                    Instant.ofEpochMilli(it.start).atZone(zone).hour
                }.toSortedMap(compareByDescending { it })
                grouped.forEach { (hour, rows) ->
                    item(key = "h$hour") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("$hour 点", fontSize = 14.sp, color = colors.accent)
                            Spacer(Modifier.width(10.dp))
                            Box(Modifier.weight(1f).height(1.dp).background(colors.border))
                        }
                    }
                    items(rows, key = { it.start.toString() + it.app }) { row ->
                        Row(
                            Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(label(row.app), fontSize = 15.sp, color = colors.textStrong, maxLines = 1)
                                Text(
                                    clock.format(Instant.ofEpochMilli(row.start)) + "–" + clock.format(Instant.ofEpochMilli(row.end)),
                                    fontSize = 12.sp, color = colors.textMuted
                                )
                            }
                            Text(formatDuration(row.end - row.start), fontSize = 14.sp, color = colors.textStrong)
                        }
                    }
                }
                item(key = "sum") {
                    Text(
                        "共 ${intervals.size} 次打开 · 合计 ${formatDuration(grandTotal)}",
                        fontSize = 12.sp, color = colors.textMuted, modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DonutChart(values: List<Long>, colors2: List<Color>, total: Long) {
    val palette = hindsightColors()
    val hole = palette.card
    Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(112.dp)) {
            if (total <= 0L) return@Canvas
            val stroke = 22f
            var startAngle = -90f
            values.forEachIndexed { index, value ->
                val fraction = value.toFloat() / total.toFloat()
                val sweep = if (index == values.lastIndex) 360f - (startAngle + 90f) else fraction * 360f
                if (sweep > 0f) {
                    drawArc(
                        color = colors2.getOrElse(index) { Color(0xFFC8C4DC) },
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        style = Stroke(width = stroke)
                    )
                }
                startAngle += sweep
            }
            drawCircle(color = hole, radius = size.minDimension / 2f - stroke / 2f)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("合计", fontSize = 11.sp, color = palette.textMuted)
            Text(formatDuration(total), fontSize = 13.sp, color = palette.textStrong, fontWeight = FontWeight.SemiBold)
        }
    }
}
