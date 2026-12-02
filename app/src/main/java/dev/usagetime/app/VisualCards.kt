package dev.usagetime.app

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.usagetime.core.AppTotal
import dev.usagetime.core.Dates
import dev.usagetime.core.UsageReport
import dev.usagetime.core.durationText

private val heatScale = listOf(
    Color(0xFFEEECFC), Color(0xFFD8D0FA), Color(0xFFB2A6F6), Color(0xFF8A78EE), Color(0xFF6C5CE7)
)

private val treemapPalette = listOf(
    Color(0xFFE93C5A), Color(0xFF5A6EDC), Color(0xFF282834),
    Color(0xFF3C788C), Color(0xFF785ABE), Color(0xFF4CAF50), Color(0xFFE8893A)
)

private fun heatLevel(millis: Long): Int = when {
    millis < 30L * 60 * 1000 -> 0
    millis < 2L * 60 * 60 * 1000 -> 1
    millis < 4L * 60 * 60 * 1000 -> 2
    millis < 6L * 60 * 60 * 1000 -> 3
    else -> 4
}

/** 30 天热力图：一格一天，颜色越深当天用机越久。 */
@Composable
internal fun HeatmapTrend(model: UsageModel, report: UsageReport) {
    val c = hindsightColors()
    val zone = model.zone
    val days = report.buckets.map { Dates.date(it.start, zone) to it.millis }
    if (days.isEmpty()) {
        Text("这段时间还没有数据", fontSize = 13.sp, color = c.textMuted)
        return
    }
    val offset = (days.first().first.dayOfWeek.value + 6) % 7
    val rows = (offset + days.size + 6) / 7
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { name ->
                Text(name, fontSize = 11.sp, color = c.textMuted,
                    modifier = Modifier.width(38.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        Spacer(Modifier.height(6.dp))
        repeat(rows) { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(7) { column ->
                    val index = row * 7 + column - offset
                    if (index !in days.indices) {
                        Spacer(Modifier.size(38.dp))
                    } else {
                        val (date, millis) = days[index]
                        Box(
                            Modifier.size(38.dp).background(heatScale[heatLevel(millis)], RoundedCornerShape(7.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${date.dayOfMonth}", fontSize = 10.sp,
                                color = if (heatLevel(millis) >= 3) Color.White else Color(0xFF74748C)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("少", fontSize = 11.sp, color = c.textMuted)
            heatScale.forEach { color -> Box(Modifier.size(12.dp).background(color, RoundedCornerShape(3.dp))) }
            Text("多", fontSize = 11.sp, color = c.textMuted)
        }
    }
}

/** 方块树图：面积对应时长，颜色区分应用。 */
@Composable
internal fun TreemapCard(model: UsageModel, report: UsageReport) {
    val c = hindsightColors()
    val apps = report.apps
    if (apps.isEmpty()) return
    val label: (String) -> String = { pkg ->
        model.store.cachedLabel(pkg) ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }
    val top = apps.sortedByDescending { it.millis }
    val shown = top.take(6)
    val restMillis = top.drop(6).sumOf { it.millis }
    HindsightCard(contentPadding = 14.dp) {
        Text("方块图 · 面积 = 使用时长", style = androidx.compose.material3.MaterialTheme.typography.labelMedium, color = c.textMuted)
        Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth().height(230.dp)) {
            val firstRow = shown.take(2)
            val secondRow = shown.drop(2)
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                firstRow.forEachIndexed { index, item ->
                    TreemapBlock(
                        label = label(item.app),
                        duration = durationText(item.millis),
                        color = treemapPalette[index % treemapPalette.size],
                        modifier = Modifier.weight(item.millis.toFloat().coerceAtLeast(1f)).fillMaxHeight()
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                secondRow.forEachIndexed { index, item ->
                    TreemapBlock(
                        label = label(item.app),
                        duration = durationText(item.millis),
                        color = treemapPalette[(index + 2) % treemapPalette.size],
                        modifier = Modifier.weight(item.millis.toFloat().coerceAtLeast(1f)).fillMaxHeight()
                    )
                }
                if (restMillis > 0) {
                    TreemapBlock(
                        label = "其他 ${top.size - shown.size} 个",
                        duration = durationText(restMillis),
                        color = Color(0xFFE2DEF6),
                        textColor = Color(0xFF5A5A70),
                        modifier = Modifier.weight(restMillis.toFloat().coerceAtLeast(1f)).fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun TreemapBlock(
    label: String,
    duration: String,
    color: Color,
    modifier: Modifier,
    textColor: Color = Color.White
) {
    Box(modifier.background(color, RoundedCornerShape(12.dp)).padding(10.dp)) {
        Column {
            Text(label, fontSize = 13.sp, color = textColor, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(duration, fontSize = 11.sp, color = textColor.copy(alpha = 0.85f), maxLines = 1)
        }
    }
}
