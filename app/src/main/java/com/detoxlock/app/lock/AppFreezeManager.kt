package com.detoxlock.app.lock

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

data class FrozenAppEntry(
    val packageName: String,
    val appLabel: String,
    val endTimeMs: Long
) {
    fun remainingMs(nowMs: Long = System.currentTimeMillis()): Long =
        (endTimeMs - nowMs).coerceAtLeast(0L)
}

object AppFreezeManager {

    private const val PREFS_NAME = "detoxlock_frozen_apps"
    private const val KEY_FROZEN_LIST = "frozen_apps_json"

    private fun getPrefs(context: Context) = run {
        val appCtx = context.applicationContext
        val deCtx = appCtx.createDeviceProtectedStorageContext()
        runCatching { deCtx.moveSharedPreferencesFrom(appCtx, PREFS_NAME) }
        deCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getAllEntries(context: Context): List<FrozenAppEntry> {
        val raw = getPrefs(context).getString(KEY_FROZEN_LIST, "[]") ?: "[]"
        val list = mutableListOf<FrozenAppEntry>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val pkg = obj.optString("pkg", "")
                val label = obj.optString("label", pkg)
                val end = obj.optLong("end", 0L)
                if (pkg.isNotBlank() && end > 0L) {
                    list.add(FrozenAppEntry(pkg, label, end))
                }
            }
        }
        return list
    }

    private fun saveEntries(context: Context, entries: List<FrozenAppEntry>) {
        val arr = JSONArray()
        entries.forEach { entry ->
            arr.put(
                JSONObject().apply {
                    put("pkg", entry.packageName)
                    put("label", entry.appLabel)
                    put("end", entry.endTimeMs)
                }
            )
        }
        getPrefs(context).edit().putString(KEY_FROZEN_LIST, arr.toString()).commit()
    }

    fun getActiveFrozenApps(context: Context): List<FrozenAppEntry> {
        val now = System.currentTimeMillis()
        val all = getAllEntries(context)
        val (active, expired) = all.partition { it.endTimeMs > now }
        if (expired.isNotEmpty()) {
            saveEntries(context, active)
            applySuspendState(context, expired.map { it.packageName }, suspend = false)
        }
        return active.sortedBy { it.endTimeMs }
    }

    fun getFrozenEntry(context: Context, packageName: String): FrozenAppEntry? {
        return getActiveFrozenApps(context).firstOrNull { it.packageName == packageName }
    }

    fun isAppFrozen(context: Context, packageName: String): Boolean {
        if (packageName == context.packageName) return false
        return getFrozenEntry(context, packageName) != null
    }

    fun freezeApp(
        context: Context,
        packageName: String,
        appLabel: String,
        durationMs: Long
    ) {
        if (packageName == context.packageName || durationMs <= 0L) return
        val now = System.currentTimeMillis()
        val end = now + durationMs
        val existing = getActiveFrozenApps(context)
            .filterNot { it.packageName == packageName }
            .toMutableList()
        existing.add(FrozenAppEntry(packageName, appLabel, end))
        saveEntries(context, existing)

        applySuspendState(context, listOf(packageName), suspend = true)
        LockDeviceAdminReceiver.syncUninstallBlock(context)
        scheduleNextExpiryAlarm(context, existing)
    }

    fun unfreezeExpired(context: Context) {
        val active = getActiveFrozenApps(context)
        LockDeviceAdminReceiver.syncUninstallBlock(context)
        scheduleNextExpiryAlarm(context, active)
    }

    fun reconcileOnBoot(context: Context) {
        val active = getActiveFrozenApps(context)
        if (active.isNotEmpty()) {
            applySuspendState(context, active.map { it.packageName }, suspend = true)
        }
        LockDeviceAdminReceiver.syncUninstallBlock(context)
        scheduleNextExpiryAlarm(context, active)
    }

    private fun applySuspendState(context: Context, packages: List<String>, suspend: Boolean) {
        if (packages.isEmpty()) return
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return
        if (!dpm.isDeviceOwnerApp(context.packageName)) return
        val admin = LockDeviceAdminReceiver.componentName(context)
        runCatching {
            dpm.setPackagesSuspended(admin, packages.toTypedArray(), suspend)
        }
    }

    private fun scheduleNextExpiryAlarm(context: Context, active: List<FrozenAppEntry>) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            context.applicationContext,
            REQUEST_CODE,
            Intent(context.applicationContext, FrozenAppAlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val earliest = active.minOfOrNull { it.endTimeMs }
        if (earliest == null) {
            am.cancel(pi)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, earliest, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, earliest, pi)
            }
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, earliest, pi)
        }
    }

    private const val REQUEST_CODE = 8842
}

class FrozenAppAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AppFreezeManager.unfreezeExpired(context)
    }
}
