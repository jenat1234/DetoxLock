package com.detoxlock.app.lock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.detoxlock.app.data.DetoxDatabase
import com.detoxlock.app.data.LockPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != "com.htc.intent.action.QUICKBOOT_POWERON" &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val prefs = LockPreferences(context)
        if (prefs.keepAfterReboot.value && prefs.isLockActive()) {
            LockEndAlarmReceiver.scheduleLockEnd(context, prefs.getLockEndTimeMs())
            LockGuardService.resumeExistingLock(context)
        } else if (prefs.hasExpiredPendingLock()) {
            prefs.clearLock(completedNaturally = true)
            LockDeviceAdminReceiver.applyKioskPolicies(context, enable = false)
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val enabledSchedules = DetoxDatabase.getInstance(context).scheduleDao().getAllEnabled()
                enabledSchedules.forEach { schedule ->
                    ScheduleAlarmHelper.scheduleNextOccurrence(context, schedule)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
