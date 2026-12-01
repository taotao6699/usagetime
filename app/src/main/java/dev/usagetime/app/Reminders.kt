package dev.usagetime.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalTime

/** 一条提醒规则。repeatMinutes=0 表示每天固定时刻；>0 表示在时段内每隔 N 分钟。 */
internal data class ReminderRule(
    val id: String,
    val label: String,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean,
    val repeatMinutes: Int = 0,
    val startHour: Int = 9,
    val endHour: Int = 21,
    val once: Boolean = false
)

internal object Reminders {
    private const val PREFS = "usage-reminders"
    private const val KEY_RULES = "rules"
    private const val KEY_MASTER = "master"
    const val CHANNEL_ID = "usage-reminders"
    const val EXTRA_LABEL = "label"
    const val EXTRA_ID = "id"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun master(context: Context): Boolean = prefs(context).getBoolean(KEY_MASTER, true)

    fun defaults(): List<ReminderRule> = listOf(
        ReminderRule("sleep", "睡觉提醒", 23, 0, true),
        ReminderRule("move", "起身活动", 0, 0, true, repeatMinutes = 45),
        ReminderRule("review", "今日复盘", 21, 30, false)
    )

    fun rules(context: Context): List<ReminderRule> {
        val raw = prefs(context).getString(KEY_RULES, null) ?: return defaults()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                ReminderRule(
                    id = item.optString("id"),
                    label = item.optString("label"),
                    hour = item.optInt("hour"),
                    minute = item.optInt("minute"),
                    enabled = item.optBoolean("enabled", true),
                    repeatMinutes = item.optInt("repeatMinutes", 0),
                    startHour = item.optInt("startHour", 9),
                    endHour = item.optInt("endHour", 21),
                    once = item.optBoolean("once", false)
                )
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: defaults()
    }

    private fun write(context: Context, rules: List<ReminderRule>) {
        val array = JSONArray()
        rules.forEach { rule ->
            array.put(JSONObject().apply {
                put("id", rule.id)
                put("label", rule.label)
                put("hour", rule.hour)
                put("minute", rule.minute)
                put("enabled", rule.enabled)
                put("repeatMinutes", rule.repeatMinutes)
                put("startHour", rule.startHour)
                put("endHour", rule.endHour)
                put("once", rule.once)
            })
        }
        prefs(context).edit().putString(KEY_RULES, array.toString()).apply()
    }

    fun update(context: Context, rules: List<ReminderRule>) {
        write(context, rules)
        reschedule(context)
    }

    fun setMaster(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_MASTER, on).apply()
        reschedule(context)
    }

    private fun requestCode(rule: ReminderRule): Int = rule.id.hashCode() and 0x7fffffff

    private fun pending(context: Context, rule: ReminderRule): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(EXTRA_LABEL, rule.label)
            putExtra(EXTRA_ID, rule.id)
        }
        return PendingIntent.getBroadcast(
            context, requestCode(rule), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun nextTrigger(rule: ReminderRule, now: Long): Long {
        val zone = java.time.ZoneId.systemDefault()
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        if (rule.repeatMinutes <= 0) {
            var at = today.atTime(LocalTime.of(rule.hour, rule.minute)).atZone(zone).toInstant().toEpochMilli()
            if (at <= now) at += 24L * 60 * 60 * 1000
            return at
        }
        val from = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalTime()
        val step = rule.repeatMinutes.toLong() * 60 * 1000
        val startMinute = rule.startHour * 60
        val endMinute = rule.endHour * 60
        val nowMinute = from.hour * 60 + from.minute
        val slot = if (nowMinute < startMinute) startMinute
        else if (nowMinute >= endMinute) startMinute + 24 * 60
        else nowMinute + rule.repeatMinutes
        val dayOffset = slot / (24 * 60)
        val minuteOfDay = slot % (24 * 60)
        return today.plusDays(dayOffset.toLong())
            .atTime(LocalTime.of(minuteOfDay / 60, minuteOfDay % 60))
            .atZone(zone).toInstant().toEpochMilli()
            .let { if (it < now + 60_000L) it + step else it }
    }

    fun reschedule(context: Context) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        rules(context).forEach { rule ->
            val operation = pending(context, rule)
            manager.cancel(operation)
            if (!master(context) || !rule.enabled) return@forEach
            val at = nextTrigger(rule, System.currentTimeMillis())
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
            } catch (error: SecurityException) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
            } catch (error: Exception) {
                manager.set(AlarmManager.RTC_WAKEUP, at, operation)
            }
        }
    }

    fun disable(context: Context, id: String) {
        val next = rules(context).map { if (it.id == id) it.copy(enabled = false) else it }
        write(context, next)
        reschedule(context)
    }

    fun notify(context: Context, label: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "活动提醒", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
        }
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val open = intent?.let {
            PendingIntent.getActivity(
                context, 0, it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        @Suppress("DEPRECATION")
        val builder = android.app.Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(label)
            .setContentText("该歇一下了，看看今天用掉了多少时间。")
            .setAutoCancel(true)
        if (open != null) builder.setContentIntent(open)
        runCatching { manager.notify(label.hashCode(), builder.build()) }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val label = intent.getStringExtra(Reminders.EXTRA_LABEL) ?: "活动提醒"
        val id = intent.getStringExtra(Reminders.EXTRA_ID)
        Reminders.notify(context, label)
        val rule = id?.let { key -> Reminders.rules(context).firstOrNull { it.id == key } }
        if (rule != null && rule.once) Reminders.disable(context, rule.id)
        // 间隔型规则：排下一次
        Reminders.reschedule(context)
    }
}

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Reminders.reschedule(context)
    }
}
