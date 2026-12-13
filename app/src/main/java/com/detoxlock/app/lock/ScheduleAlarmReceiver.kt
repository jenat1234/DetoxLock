package com.detoxlock.app.lock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.detoxlock.app.data.DetoxDatabase
import com.detoxlock.app.data.LockPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ScheduleAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val scheduleId = intent.getLongExtra(ScheduleAlarmHelper.EXTRA_SCHEDULE_ID, -1L)
        if (scheduleId <= 0L) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = DetoxDatabase.getInstance(context).scheduleDao()
                val schedule = dao.getById(scheduleId)
                if (schedule != null && schedule.enabled) {
                    val prefs = LockPreferences(context)
                    if (!prefs.isLockActive()) {
                        val durationMs = schedule.durationMinutes * 60_000L
                        LockGuardService.startLock(context, durationMs)
                    }
                    ScheduleAlarmHelper.scheduleNextOccurrence(context, schedule)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
