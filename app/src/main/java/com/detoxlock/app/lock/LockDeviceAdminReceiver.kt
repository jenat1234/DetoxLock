package com.detoxlock.app.lock

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build

class LockDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        val prefs = com.detoxlock.app.data.LockPreferences(context)
        val hasActive = prefs.isLockActive() || AppFreezeManager.getActiveFrozenApps(context).isNotEmpty()
        return if (hasActive) {
            "DetoxLock lock is currently active! You cannot disable Device Admin until the timer ends."
        } else {
            "Disabling Device Admin will reduce DetoxLock's anti-uninstall and hard-lock protection."
        }
    }

    companion object {
        fun componentName(context: Context): ComponentName {
            return ComponentName(context.applicationContext, LockDeviceAdminReceiver::class.java)
        }

        fun isAdminActive(context: Context): Boolean {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            return dpm?.isAdminActive(componentName(context)) == true
        }

        fun isDeviceOwner(context: Context): Boolean {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            return dpm?.isDeviceOwnerApp(context.packageName) == true
        }

        @Suppress("DEPRECATION")
        fun clearDeviceOwner(context: Context): Boolean {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return false
            return if (dpm.isDeviceOwnerApp(context.packageName)) {
                runCatching {
                    applyKioskPolicies(context, enable = false)
                    dpm.clearDeviceOwnerApp(context.packageName)
                    true
                }.getOrDefault(false)
            } else {
                false
            }
        }

        fun lockNowIfPermitted(context: Context): Boolean {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return false
            val admin = componentName(context)
            return if (dpm.isAdminActive(admin)) {
                dpm.lockNow()
                true
            } else {
                false
            }
        }

        fun applyKioskPolicies(context: Context, enable: Boolean) {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return
            if (!dpm.isDeviceOwnerApp(context.packageName)) return

            val admin = componentName(context)
            if (enable) {
                val allowedPackages = AppWhitelistManager.getLockTaskPackages(context)
                runCatching { dpm.setLockTaskPackages(admin, allowedPackages) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching {
                        dpm.setLockTaskFeatures(
                            admin,
                            DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS
                        )
                    }
                }
                val homeFilter = IntentFilter(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    addCategory(Intent.CATEGORY_DEFAULT)
                }
                val focusHome = ComponentName(context.applicationContext, LockScreenActivity::class.java)
                runCatching { dpm.addPersistentPreferredActivity(admin, homeFilter, focusHome) }
            } else {
                runCatching { dpm.setLockTaskPackages(admin, emptyArray()) }
                runCatching { dpm.clearPackagePersistentPreferredActivities(admin, context.packageName) }
            }
        }

        fun syncUninstallBlock(context: Context) {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return
            if (!dpm.isDeviceOwnerApp(context.packageName)) return
            val admin = componentName(context)
            val hasActiveLock = com.detoxlock.app.data.LockPreferences(context).isLockActive() ||
                AppFreezeManager.getActiveFrozenApps(context).isNotEmpty()
            runCatching {
                dpm.setUninstallBlocked(admin, context.packageName, hasActiveLock)
            }
        }

        fun createRequestAdminIntent(context: Context, explanation: String): Intent {
            return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName(context))
                putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, explanation)
            }
        }
    }
}
