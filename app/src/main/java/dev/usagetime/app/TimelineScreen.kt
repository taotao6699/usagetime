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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.usagetime.app.data.StoredEvent
import dev.usagetime.core.Interval
import dev.usagetime.core.Window
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timelinePalette = listOf(
    Color(0xFF6C5CE7), Color(0xFF4CAF50), Color(0xFF2C2C40), Color(0xFFF0506E),
    Color(0xFF468CF0), Color(0xFFED9B3A), Color(0xFF23A6A6), Color(0xFFB06CD6)
)

private const val MIN_VISIBLE_MILLIS = 5L * 60 * 1000
private const val MERGE_GAP_MILLIS = 10L * 60 * 1000

private data class Block(val app: String, val start: Long, val end: Long, val active: Long, val count: Int)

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

private fun mergeSessions(rows: List<Interval>): List<Block> {
    val sorted = rows.sortedBy { it.start }
    val out = ArrayList<Block>()
    for (row in sorted) {
        val last = out.lastOrNull()
        if (last != null && last.app == row.app && row.start - last.end <= MERGE_GAP_MILLIS) {
            out[out.size - 1] = last.copy(
                end = maxOf(last.end, row.end),
                active = last.active + (row.end - row.start),
                count = last.count + 1
            )
        } else {
            out.add(Block(row.app, row.start, row.end, row.end - row.start, 1))
        }
    }
    return out.sortedBy { it.start }
}

@Composable
internal fun TimelineScreen(model: UsageModel, onOpenReminders: () -> Unit) {
    val colors = hindsightColors()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val clock = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
    var day by remember { mutableStateOf(today) }
    var picker by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    var intervals by remember { mutableStateOf<List<Interval>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var debug by remember { mutableStateOf("") }

    LaunchedEffect(day) {
        loaded = false
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        intervals = runCatching {
            val events = model.store.rawEvents(start, end)
            val fallback = model.store.read(Window(start, end)).intervals
            debug = "事件 ${events.size} 条 · 区间 ${fallback.size} 条"
            if (events.isNotEmpty()) sessionsFromEvents(events) else fallback
        }.getOrElse {
            debug = "读取失败：${it.message}"
            emptyList()
        }.filter { it.end > it.start }
        loaded = true
    }

    val label: (String) -> String = { pkg ->
        model.store.cachedLabel(pkg) ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }
    val allBlocks = remember(intervals) { mergeSessions(intervals) }
    // 今天倒序（最近的在上），历史日期正序（从早看到晚）
    val orderedBlocks = remember(allBlocks, day, today) {
        if (day == today) allBlocks.sortedByDescending { it.start } else allBlocks
    }
    val visible = remember(orderedBlocks, showAll) {
        if (showAll) orderedBlocks else orderedBlocks.filter { it.active >= MIN_VISIBLE_MILLIS }
    }
    val shortMillis = allBlocks.filter { it.active < MIN_VISIBLE_MILLIS }.sumOf { it.active }
    val total = allBlocks.sumOf { it.active }
    val byApp = allBlocks.groupBy { it.app }
        .map { entry -> entry.key to entry.value.sumOf { it.active } }
        .sortedByDescending { it.second }
    val shown = byApp.take(5)
    val otherTotal = byApp.drop(5).sumOf { it.second }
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
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DayArrow("‹") { if (day > today.minusDays(89)) day = day.minusDays(1) }
            Box(
                Modifier.weight(1f).clickable { picker = true }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(dayTitle + "  ⌄", fontSize = 17.sp, color = colors.textStrong,
                    fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            }
            DayArrow("›") { if (day < today) day = day.plusDays(1) }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "donut") {
                Column(
                    Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(18.dp)).padding(16.dp)
                ) {
                    Text("应用占比", fontSize = 13.sp, color = colors.textMuted)
                    Spacer(Modifier.height(6.dp))
                    if (total <= 0L) {
                        Text("这一天没有记录", fontSize = 13.sp, color = colors.textMuted)
                    } else {
                        DonutChart(
                            values = shown.map { it.second } + listOfNotNull(otherTotal.takeIf { it > 0 }),
                            segments = shown.indices.map { timelinePalette[it % timelinePalette.size] }
                                .let { list -> if (otherTotal > 0) list + Color(0xFFC8C4DC) else list },
                            total = total
                        )
                        Spacer(Modifier.height(8.dp))
                        val names = shown.map { it.first to it.second } +
                            listOfNotNull(("其他" to otherTotal).takeIf { otherTotal > 0 })
                        names.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                pair.forEach { entry ->
                                    val index = names.indexOf(entry)
                                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            Modifier.size(9.dp).background(
                                                timelinePalette.getOrElse(index) { Color(0xFFC8C4DC) },
                                                RoundedCornerShape(3.dp)
                                            )
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(label(entry.first), fontSize = 13.sp, color = colors.textStrong,
                                            modifier = Modifier.weight(1f), maxLines = 1)
                                        Text(formatDuration(entry.second), fontSize = 12.sp, color = colors.textMuted)
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            item(key = "filter") {
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("只看：", fontSize = 12.sp, color = colors.textMuted)
                    FilterChip("≥5 分钟", !showAll) { showAll = false }
                    Spacer(Modifier.width(8.dp))
                    FilterChip("全部", showAll) { showAll = true }
                }
            }
            if (!loaded) {
                item { Text("正在读取…", fontSize = 13.sp, color = colors.textMuted, modifier = Modifier.padding(vertical = 20.dp)) }
            } else if (allBlocks.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("这一天没有记录", fontSize = 15.sp, color = colors.textStrong)
                        Spacer(Modifier.height(6.dp))
                        Text("系统只保留约 7 天，更早的日期可能没有数据", fontSize = 12.sp, color = colors.textMuted)
                        if (debug.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(debug, fontSize = 11.sp, color = colors.textMuted)
                        }
                    }
                }
            } else {
                items(visible, key = { it.app + it.start }) { row ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(clock.format(Instant.ofEpochMilli(row.start)), fontSize = 12.sp, color = colors.textMuted)
                        }
                        Row(
                            Modifier.weight(1f).background(colors.card, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    label(row.app),
                                    fontSize = 16.sp, color = colors.textStrong, maxLines = 1
                                )
                                Text(
                                    clock.format(Instant.ofEpochMilli(row.start)) + "–" + clock.format(Instant.ofEpochMilli(row.end)),
                                    fontSize = 12.sp, color = colors.textMuted
                                )
                            }
                            Text(formatDuration(row.active), fontSize = 15.sp, color = colors.textStrong)
                        }
                    }
                }
                item {
                    Column(Modifier.padding(top = 2.dp)) {
                        if (!showAll && shortMillis > 0L) {
                            Text("另有短时使用 ${formatDuration(shortMillis)}（已计入合计）",
                                fontSize = 12.sp, color = colors.textMuted)
                        }
                        Text("合计 ${formatDuration(total)} · 显示 ${visible.size} 段",
                            fontSize = 12.sp, color = colors.textMuted, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }

    if (picker) {
        DayPicker(selected = day, today = today, onDismiss = { picker = false }) { picked ->
            day = picked
            picker = false
        }
    }
}

@Composable
private fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = hindsightColors()
    Text(
        text, fontSize = 12.sp,
        color = if (selected) Color.White else colors.textMuted,
        modifier = Modifier.background(if (selected) colors.accent else colors.card, RoundedCornerShape(14.dp))
            .clickable { onClick() }.padding(horizontal = 12.dp, vertical = 5.dp)
    )
}

@Composable
private fun DayArrow(text: String, onClick: () -> Unit) {
    val colors = hindsightColors()
    Box(
        Modifier.size(32.dp).background(colors.card, RoundedCornerShape(10.dp)).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) { Text(text, fontSize = 17.sp, color = colors.textStrong) }
}

@Composable
private fun DayPicker(selected: LocalDate, today: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val colors = hindsightColors()
    var month by remember { mutableStateOf(YearMonth.from(selected)) }
    val earliest = today.minusDays(89)
    val first = month.atDay(1)
    val offset = (first.dayOfWeek.value + 6) % 7
    val days = month.lengthOfMonth()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("‹", fontSize = 20.sp, color = colors.accent,
                    modifier = Modifier.clickable { month = month.minusMonths(1) }.padding(horizontal = 10.dp))
                Text("${month.year} 年 ${month.monthValue} 月", fontSize = 16.sp, color = colors.textStrong,
                    modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                Text("›", fontSize = 20.sp, color = colors.accent,
                    modifier = Modifier.clickable {
                        if (month < YearMonth.from(today)) month = month.plusMonths(1)
                    }.padding(horizontal = 10.dp))
            }
        },
        text = {
            Column {
                Row(Modifier.fillMaxWidth()) {
                    listOf("一", "二", "三", "四", "五", "六", "日").forEach { name ->
                        Text(name, fontSize = 11.sp, color = colors.textMuted,
                            modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    }
                }
                Spacer(Modifier.height(6.dp))
                var index = 0
                repeat(((offset + days + 6) / 7)) { week ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        repeat(7) { slot ->
                            val dayNumber = week * 7 + slot - offset + 1
                            if (dayNumber in 1..days) {
                                val date = month.atDay(dayNumber)
                                val enabled = !date.isAfter(today) && !date.isBefore(earliest)
                                val isSelected = date == selected
                                Box(
                                    Modifier.weight(1f).height(36.dp)
                                        .background(
                                            if (isSelected) colors.accent else Color.Transparent,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable(enabled) { onPick(date) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "$dayNumber", fontSize = 13.sp,
                                        color = when {
                                            isSelected -> Color.White
                                            enabled -> colors.textStrong
                                            else -> colors.border
                                        }
                                    )
                                }
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    index++
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun DonutChart(values: List<Long>, segments: List<Color>, total: Long) {
    val palette = hindsightColors()
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(210.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(210.dp)) {
                if (total <= 0L) return@Canvas
                val stroke = 44f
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
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("今日", fontSize = 12.sp, color = palette.textMuted)
                Text(formatDuration(total), fontSize = 17.sp, color = palette.textStrong, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** 把原始事件拼成“哪个应用从几点用到几点”。 */
private fun sessionsFromEvents(events: List<StoredEvent>): List<Interval> {
    val out = ArrayList<Interval>()
    var currentApp: String? = null
    var startAt = 0L
    fun close(at: Long) {
        val app = currentApp
        if (app != null && at > startAt) out.add(Interval(app, startAt, at))
        currentApp = null
    }
    events.forEach { event ->
        val signal = event.signal
        val app = event.app
        when {
            signal == "SCREEN_OFF" || signal == "LOCK" || signal == "SHUTDOWN" || signal == "NON_INTERACTIVE" -> close(event.time)
            app.isBlank() || app == "dev.usagetime.app" || app == "android" -> close(event.time)
            app != currentApp -> { close(event.time); currentApp = app; startAt = event.time }
        }
    }
    close(events.lastOrNull()?.time ?: 0L)
    return out.filter { it.end - it.start >= 15_000L }
}
