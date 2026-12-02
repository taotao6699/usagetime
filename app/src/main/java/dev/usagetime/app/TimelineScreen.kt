package dev.usagetime.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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

/** 合并后的时段：同一应用在一小时内反复开关时只留一行。 */
private data class Block(
    val app: String,
    val start: Long,
    val end: Long,
    val active: Long,
    val count: Int
)

private fun formatDuration(millis: Long): String {
    val total = millis / 1000
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    return when {
        hours > 0 && minutes > 0 -> "${hours} 小时 ${minutes} 分"
        hours > 0 -> "${hours} 小时"
        minutes > 0 -> "${minutes} 分钟"
        else -> "不到 1 分钟"
    }
}

/** 同一应用、间隔不超过 10 分钟就并成一段。 */
private fun mergeSessions(rows: List<Interval>, gapMillis: Long = 10 * 60 * 1000): List<Block> {
    val sorted = rows.sortedBy { it.start }
    val out = ArrayList<Block>()
    for (row in sorted) {
        val last = out.lastOrNull()
        if (last != null && last.app == row.app && row.start - last.end <= gapMillis) {
            out[out.size - 1] = last.copy(
                end = maxOf(last.end, row.end),
                active = last.active + (row.end - row.start),
                count = last.count + 1
            )
        } else {
            out.add(Block(row.app, row.start, row.end, row.end - row.start, 1))
        }
    }
    return out.sortedByDescending { it.start }
}

@Composable
internal fun TimelineScreen(model: UsageModel, onOpenReminders: () -> Unit) {
    val colors = hindsightColors()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val clock = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
    var day by remember { mutableStateOf(today) }
    var intervals by remember { mutableStateOf<List<Interval>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    val collapsed = remember { mutableStateListOf<Int>() }

    LaunchedEffect(day) {
        loaded = false
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        intervals = runCatching { model.store.read(Window(start, end)).intervals }
            .getOrDefault(emptyList())
            .filter { it.end > it.start }
        loaded = true
    }

    val label: (String) -> String = { pkg ->
        model.store.cachedLabel(pkg) ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }
    val blocks = remember(intervals) { mergeSessions(intervals) }
    val totals = remember(blocks) {
        blocks.groupBy { it.app }.mapValues { entry -> entry.value.sumOf { it.active } }
            .entries.sortedByDescending { it.value }
    }
    val grandTotal = totals.sumOf { it.value }
    val shown = totals.take(5)
    val otherTotal = totals.drop(5).sumOf { it.value }
    val dayTitle = when (day) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> DateTimeFormatter.ofPattern("M月d日").format(day)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("时间轴", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.textStrong,
                modifier = Modifier.weight(1f))
            Box(Modifier.background(colors.accent.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                .clickable { onOpenReminders() }
                .padding(horizontal = 14.dp, vertical = 7.dp)) {
                Text("活动提醒", fontSize = 13.sp, color = colors.accent)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DayArrow("‹") { if (day > today.minusDays(89)) { day = day.minusDays(1) } }
            Text(dayTitle, fontSize = 17.sp, color = colors.textStrong, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            DayArrow("›") { if (day < today) { day = day.plusDays(1) } }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Column(Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(16.dp)).padding(16.dp)) {
                    Text("应用占比", fontSize = 14.sp, color = colors.textMuted)
                    Spacer(Modifier.height(10.dp))
                    if (grandTotal <= 0L) {
                        Text("这一天没有记录", fontSize = 13.sp, color = colors.textMuted)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DonutChart(
                                values = shown.map { it.value } + listOfNotNull(otherTotal.takeIf { it > 0 }),
                                segments = shown.indices.map { timelinePalette[it % timelinePalette.size] }
                                    .let { list -> if (otherTotal > 0) list + Color(0xFFC8C4DC) else list },
                                total = grandTotal
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                shown.forEachIndexed { index, entry ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(9.dp).background(timelinePalette[index % timelinePalette.size], RoundedCornerShape(3.dp)))
                                        Spacer(Modifier.width(8.dp))
                                        Text(label(entry.key), fontSize = 13.sp, color = colors.textStrong,
                                            modifier = Modifier.weight(1f), maxLines = 1)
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
            }
            if (!loaded) {
                item { Text("正在读取…", fontSize = 13.sp, color = colors.textMuted, modifier = Modifier.padding(vertical = 18.dp)) }
            } else if (blocks.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("这一天没有记录", fontSize = 15.sp, color = colors.textStrong)
                        Spacer(Modifier.height(6.dp))
                        Text("系统只保留约 7 天，更早的日期可能没有数据", fontSize = 12.sp, color = colors.textMuted)
                    }
                }
            } else {
                val byHour = blocks.groupBy { Instant.ofEpochMilli(it.start).atZone(zone).hour }
                    .toSortedMap(compareByDescending { it })
                byHour.forEach { (hour, rows) ->
                    val isCollapsed = collapsed.contains(hour)
                    val sum = rows.sumOf { it.active }
                    item(key = "h$hour") {
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (isCollapsed) collapsed.remove(hour) else collapsed.add(hour)
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(if (isCollapsed) "▸" else "▾", fontSize = 12.sp, color = colors.accent)
                            Spacer(Modifier.width(6.dp))
                            Text("$hour 点", fontSize = 14.sp, color = colors.accent)
                            Spacer(Modifier.width(8.dp))
                            Text("${rows.size} 段 · ${formatDuration(sum)}", fontSize = 12.sp, color = colors.textMuted)
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.weight(1f).height(1.dp).background(colors.border))
                        }
                    }
                    if (!isCollapsed) {
                        items(rows, key = { it.app + it.start }) { row ->
                            Row(
                                Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        label(row.app) + if (row.count > 1) "  ×${row.count}" else "",
                                        fontSize = 15.sp, color = colors.textStrong, maxLines = 1
                                    )
                                    Text(
                                        clock.format(Instant.ofEpochMilli(row.start)) + "–" +
                                            clock.format(Instant.ofEpochMilli(row.end)),
                                        fontSize = 12.sp, color = colors.textMuted
                                    )
                                }
                                Text(formatDuration(row.active), fontSize = 14.sp, color = colors.textStrong)
                            }
                        }
                    }
                }
                item(key = "sum") {
                    Text(
                        "共 ${blocks.sumOf { it.count }} 次打开 · 合并为 ${blocks.size} 段 · 合计 ${formatDuration(grandTotal)}",
                        fontSize = 12.sp, color = colors.textMuted, modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DayArrow(text: String, onClick: () -> Unit) {
    val colors = hindsightColors()
    Box(
        Modifier.size(34.dp).background(colors.card, RoundedCornerShape(10.dp)).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 18.sp, color = colors.textStrong)
    }
}

@Composable
private fun DonutChart(values: List<Long>, segments: List<Color>, total: Long) {
    val palette = hindsightColors()
    Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(104.dp)) {
            if (total <= 0L) return@Canvas
            val stroke = 20f
            var startAngle = -90f
            values.forEachIndexed { index, value ->
                val sweep = if (index == values.lastIndex) 360f - (startAngle + 90f)
                else value.toFloat() / total.toFloat() * 360f
                if (sweep > 0f) {
                    drawArc(
                        color = segments.getOrElse(index) { Color(0xFFC8C4DC) },
                        startAngle = startAngle, sweepAngle = sweep, useCenter = false,
                        style = Stroke(width = stroke)
                    )
                }
                startAngle += sweep
            }
            drawCircle(color = palette.card, radius = size.minDimension / 2f - stroke / 2f)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("合计", fontSize = 10.sp, color = palette.textMuted)
            Text(formatDuration(total), fontSize = 12.sp, color = palette.textStrong, fontWeight = FontWeight.SemiBold)
        }
    }
}
