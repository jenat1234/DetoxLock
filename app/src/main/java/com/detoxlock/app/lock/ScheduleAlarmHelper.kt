package com.detoxlock.app.lock

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.detoxlock.app.data.ScheduleEntity
import java.util.Calendar

object ScheduleAlarmHelper {
    const val EXTRA_SCHEDULE_ID = "extra_schedule_id"

    fun scheduleNextOccurrence(context: Context, schedule: ScheduleEntity) {
        cancelSchedule(context, schedule.id)
        if (!schedule.enabled || schedule.daysBitmask == 0 || schedule.durationMinutes <= 0) return

        val triggerAtMs = computeNextTriggerMs(schedule) ?: return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildPendingIntent(context, schedule.id)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
            }
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
        }
    }

    fun cancelSchedule(context: Context, scheduleId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(buildPendingIntent(context, scheduleId))
    }

    private fun buildPendingIntent(context: Context, scheduleId: Long): PendingIntent {
        val intent = Intent(context.applicationContext, ScheduleAlarmReceiver::class.java).apply {
            putExtra(EXTRA_SCHEDULE_ID, scheduleId)
        }
        return PendingIntent.getBroadcast(
            context.applicationContext,
            scheduleId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun computeNextTriggerMs(schedule: ScheduleEntity): Long? {
        val now = Calendar.getInstance()
        for (dayOffset in 0..7) {
            val candidate = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, dayOffset)
                set(Calendar.HOUR_OF_DAY, schedule.startHour)
                set(Calendar.MINUTE, schedule.startMinute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (candidate.timeInMillis <= now.timeInMillis) continue
            val dayBit = candidate.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY // 0=Sun..6=Sat
            if ((schedule.daysBitmask and (1 shl dayBit)) != 0) {
                return candidate.timeInMillis
            }
        }
        return null
    }
}
