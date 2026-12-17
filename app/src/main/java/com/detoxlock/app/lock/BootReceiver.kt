package com.detoxlock.app.lock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import com.detoxlock.app.data.DetoxDatabase
import com.detoxlock.app.data.LockMode
import com.detoxlock.app.data.LockPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_USER_UNLOCKED &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != "com.htc.intent.action.QUICKBOOT_POWERON" &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        // Always reconcile hard-locked frozen apps immediately on boot (works in Direct Boot storage)
        runCatching { AppFreezeManager.reconcileOnBoot(context) }
        runCatching { LockDeviceAdminReceiver.syncUninstallBlock(context) }

        val prefs = LockPreferences(context)
        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
        val isUserUnlocked = userManager?.isUserUnlocked != false

        if (prefs.keepAfterReboot.value && prefs.isLockActive()) {
            LockEndAlarmReceiver.scheduleLockEnd(context, prefs.getLockEndTimeMs())
            if (isUserUnlocked) {
                runCatching { LockGuardService.resumeExistingLock(context) }
                if (prefs.lockMode.value != LockMode.HARD_LOCK) {
                    val lockIntent = Intent(context, LockScreenActivity::class.java).apply {
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        )
                    }
                    runCatching { context.startActivity(lockIntent) }
                }
            }
        } else if (prefs.hasExpiredPendingLock()) {
            prefs.clearLock(completedNaturally = true)
            if (isUserUnlocked) {
                LockDeviceAdminReceiver.applyKioskPolicies(context, enable = false)
            }
        }

        if (!isUserUnlocked) return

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
