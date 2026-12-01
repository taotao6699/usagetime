package dev.usagetime.app

import android.Manifest
import android.content.Context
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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

@Composable
internal fun ReminderScreen(model: UsageModel) {
    val colors = hindsightColors()
    val context = LocalContext.current
    var master by remember { mutableStateOf(Reminders.master(context)) }
    var rules by remember { mutableStateOf(Reminders.rules(context)) }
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
        Text(
            "活动提醒", fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
            color = colors.textStrong, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
        )
        Text(
            "到点用系统通知提醒你。App 不需要一直开着。",
            fontSize = 13.sp, color = colors.textMuted
        )
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(14.dp)).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("开启提醒", fontSize = 17.sp, color = colors.textStrong)
                Text("总开关，关掉后不再弹通知", fontSize = 12.sp, color = colors.textMuted)
            }
            Switch(checked = master, onCheckedChange = { value ->
                master = value
                Reminders.setMaster(context, value)
            })
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(rules) { rule ->
                Row(
                    Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(14.dp)).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        Modifier.weight(1f).clickable { editing = rule }
                    ) {
                        Text(
                            if (rule.repeatMinutes > 0) "每 ${rule.repeatMinutes} 分钟" else String.format("%02d:%02d", rule.hour, rule.minute),
                            fontSize = 18.sp, color = colors.textStrong, fontWeight = FontWeight.Medium
                        )
                        Text(rule.label, fontSize = 14.sp, color = colors.textStrong)
                        Text(
                            if (rule.repeatMinutes > 0) "${rule.startHour}:00–${rule.endHour}:00 生效" else "每天",
                            fontSize = 12.sp, color = colors.textMuted
                        )
                    }
                    Switch(checked = rule.enabled, onCheckedChange = { value ->
                        persist(rules.map { if (it.id == rule.id) it.copy(enabled = value) else it })
                    })
                }
            }
            item {
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusLine(
                        when {
                            !permissionGranted -> "通知权限：未开启（点这里去申请）"
                            else -> "通知权限：已开启"
                        },
                        onClick = {
                            if (!permissionGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    )
                    StatusLine("精确闹钟：部分机型需在系统设置里允许「闹钟与提醒」") {}
                    StatusLine("点击上面任意一条可以修改时间") {}
                }
            }
        }
    }

    editing?.let { rule ->
        var hour by remember(rule.id) { mutableStateOf(rule.hour) }
        var minute by remember(rule.id) { mutableStateOf(rule.minute) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("调整时间") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { hour = (hour + 23) % 24 }) { Text("−") }
                    Text(String.format("%02d", hour), fontSize = 24.sp)
                    TextButton(onClick = { hour = (hour + 1) % 24 }) { Text("+") }
                    Spacer(Modifier.width(12.dp))
                    TextButton(onClick = { minute = (minute + 55) % 60 }) { Text("−") }
                    Text(String.format("%02d", minute), fontSize = 24.sp)
                    TextButton(onClick = { minute = (minute + 5) % 60 }) { Text("+") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    persist(rules.map { if (it.id == rule.id) it.copy(hour = hour, minute = minute) else it })
                    editing = null
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun StatusLine(text: String, onClick: () -> Unit) {
    val colors = hindsightColors()
    Text(
        text, fontSize = 12.sp, color = colors.textMuted,
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 4.dp)
    )
}
