package com.detoxlock.app.lock

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.TextUtils

object OemCompatibilityHelper {

    fun getManufacturerDisplayName(): String {
        val raw = Build.MANUFACTURER.orEmpty().trim()
        if (raw.isEmpty()) return "Android"
        return raw.replaceFirstChar { it.uppercase() }
    }

    fun isChineseOrAggressiveOem(): Boolean {
        val m = Build.MANUFACTURER.orEmpty().lowercase()
        return m.contains("xiaomi") ||
            m.contains("redmi") ||
            m.contains("poco") ||
            m.contains("oppo") ||
            m.contains("realme") ||
            m.contains("oneplus") ||
            m.contains("vivo") ||
            m.contains("huawei") ||
            m.contains("honor") ||
            m.contains("samsung")
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expectedComponent = ComponentName(context, FocusAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val componentStr = splitter.next()
            val parsed = ComponentName.unflattenFromString(componentStr)
            if (parsed == expectedComponent) {
                return true
            }
        }
        return false
    }

    fun openAccessibilitySettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun openOemAutoStartOrAppSettings(context: Context) {
        val m = Build.MANUFACTURER.orEmpty().lowercase()
        val candidates = mutableListOf<Intent>()

        if (m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")) {
            candidates.add(
                Intent().setComponent(
                    ComponentName(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity"
                    )
                )
            )
        } else if (m.contains("oppo") || m.contains("realme") || m.contains("oneplus")) {
            candidates.add(
                Intent().setComponent(
                    ComponentName(
                        "com.coloros.safecenter",
                        "com.coloros.safecenter.permission.startup.StartupAppListActivity"
                    )
                )
            )
            candidates.add(
                Intent().setComponent(
                    ComponentName(
                        "com.oplus.safecenter",
                        "com.oplus.safecenter.permission.startup.StartupAppListActivity"
                    )
                )
            )
        } else if (m.contains("vivo")) {
            candidates.add(
                Intent().setComponent(
                    ComponentName(
                        "com.iqoo.secure",
                        "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"
                    )
                )
            )
        } else if (m.contains("honor") || m.contains("huawei")) {
            candidates.add(
                Intent().setComponent(
                    ComponentName(
                        "com.huawei.systemmanager",
                        "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                    )
                )
            )
        } else if (m.contains("samsung")) {
            candidates.add(
                Intent().setComponent(
                    ComponentName(
                        "com.samsung.android.lool",
                        "com.samsung.android.sm.ui.battery.BatteryActivity"
                    )
                )
            )
        }

        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = context.packageManager.resolveActivity(intent, 0)
            if (resolved != null) {
                val started = runCatching {
                    context.startActivity(intent)
                    true
                }.getOrDefault(false)
                if (started) return
            }
        }

        // Universal fallback: App Info screen
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
