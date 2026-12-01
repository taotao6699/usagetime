package dev.usagetime.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun modeText(rule: ReminderRule): String = when {
    rule.repeatMinutes > 0 -> "每隔 ${rule.repeatMinutes} 分钟"
    rule.once -> "仅一次"
    else -> "每天"
}

@Composable
internal fun ReminderScreen(model: UsageModel) {
    val colors = hindsightColors()
    val context = LocalContext.current
    var rules by remember { mutableStateOf(Reminders.rules(context)) }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ReminderRule?>(null) }
    var permissionGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
    }
    fun persist(next: List<ReminderRule>) {
        rules = next
        Reminders.update(context, next)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("活动提醒", fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
                color = colors.textStrong, modifier = Modifier.weight(1f))
            IconButton(onClick = { creating = true }) {
                Icon(Icons.Filled.Add, "新增提醒", tint = colors.accent)
            }
        }
        Text("到点用系统通知提醒你，App 不用一直开着", fontSize = 12.sp, color = colors.textMuted)
        Spacer(Modifier.height(10.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(rules, key = { it.id }) { rule ->
                Row(
                    Modifier.fillMaxWidth()
                        .background(colors.card, RoundedCornerShape(16.dp))
                        .clickable { editing = rule }
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (rule.repeatMinutes > 0) "每 ${rule.repeatMinutes} 分"
                            else String.format("%02d:%02d", rule.hour, rule.minute),
                            fontSize = 32.sp, color = if (rule.enabled) colors.textStrong else colors.textMuted,
                            fontWeight = FontWeight.Light
                        )
                        Text(modeText(rule) + if (rule.repeatMinutes > 0) "（${rule.startHour}:00–${rule.endHour}:00）" else "",
                            fontSize = 12.sp, color = colors.textMuted)
                    }
                    Switch(checked = rule.enabled, onCheckedChange = { value ->
                        persist(rules.map { if (it.id == rule.id) it.copy(enabled = value) else it })
                    })
                }
            }
            item {
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (permissionGranted) "通知权限：已开启" else "通知权限：未开启，点这里申请",
                        fontSize = 12.sp, color = if (permissionGranted) colors.textMuted else colors.accent,
                        modifier = Modifier.clickable {
                            if (!permissionGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }.padding(vertical = 4.dp)
                    )
                    Text("部分机型要把本应用加入「自启动 / 闹钟与提醒」白名单，否则可能延迟",
                        fontSize = 12.sp, color = colors.textMuted)
                    Text("点一条可修改，长按可删除", fontSize = 12.sp, color = colors.textMuted)
                }
            }
        }
    }

    if (creating) {
        RuleDialog(initial = null, onDismiss = { creating = false }) { created ->
            persist(rules + created)
            creating = false
        }
    }
    editing?.let { rule ->
        RuleDialog(initial = rule, onDismiss = { editing = null }, onDelete = {
            persist(rules.filterNot { it.id == rule.id })
            editing = null
        }) { updated ->
            persist(rules.map { if (it.id == rule.id) updated else it })
            editing = null
        }
    }
}

@Composable
private fun RuleDialog(
    initial: ReminderRule?,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (ReminderRule) -> Unit
) {
    var hour by remember { mutableStateOf(initial?.hour ?: 9) }
    var minute by remember { mutableStateOf(initial?.minute ?: 0) }
    var interval by remember { mutableStateOf(initial?.repeatMinutes ?: 0) }
    var once by remember { mutableStateOf(initial?.once ?: false) }
    val colors = hindsightColors()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新增提醒" else "修改提醒") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { hour = (hour + 23) % 24 }) { Text("−") }
                    Text(String.format("%02d", hour), fontSize = 30.sp)
                    TextButton(onClick = { hour = (hour + 1) % 24 }) { Text("+") }
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = { minute = (minute + 55) % 60 }) { Text("−") }
                    Text(String.format("%02d", minute), fontSize = 30.sp)
                    TextButton(onClick = { minute = (minute + 5) % 60 }) { Text("+") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ModeChip("每天", interval == 0 && !once) { interval = 0; once = false }
                    ModeChip("仅一次", interval == 0 && once) { interval = 0; once = true }
                    ModeChip("每隔", interval > 0) { interval = 45 }
                }
                if (interval > 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(30, 45, 60, 90).forEach { value ->
                            ModeChip("$value 分", interval == value) { interval = value }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    ReminderRule(
                        id = initial?.id ?: "r" + System.currentTimeMillis(),
                        label = initial?.label ?: (if (interval > 0) "每隔 $interval 分钟" else "活动提醒"),
                        hour = hour,
                        minute = minute,
                        enabled = initial?.enabled ?: true,
                        repeatMinutes = interval,
                        once = once
                    )
                )
            }) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("删除", color = colors.accent) }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

@Composable
private fun ModeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = hindsightColors()
    Text(
        text,
        fontSize = 13.sp,
        color = if (selected) colors.accent else colors.textMuted,
        modifier = Modifier
            .background(if (selected) colors.accent.copy(alpha = 0.14f) else colors.card, RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}
