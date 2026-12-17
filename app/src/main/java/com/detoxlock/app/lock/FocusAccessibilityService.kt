package com.detoxlock.app.lock

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.detoxlock.app.data.LockMode
import com.detoxlock.app.data.LockPreferences

class FocusAccessibilityService : AccessibilityService() {

    private lateinit var prefs: LockPreferences
    private var lastRedirectMs = 0L
    private var lastAntiUninstallCheckMs = 0L

    private val settingsAndInstallerPackages = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.settings",
        "com.huawei.systemmanager",
        "com.hihonor.systemmanager",
        "com.miui.securitycenter",
        "com.coloros.safecenter",
        "com.oplus.safecenter"
    )

    private val dangerKeywords = listOf(
        "uninstall",
        "deactivate",
        "force stop",
        "clear storage",
        "clear data",
        "app info",
        "device admin",
        "accessibility",
        "আনইনস্টল",
        "নিষ্ক্রিয়",
        "ফোর্স স্টপ",
        "ডেটা মুছুন",
        "অ্যাপ তথ্য",
        "অ্যাডমিন",
        "বন্ধ",
        "disable",
        "turn off",
        "remove admin"
    )

    private val selfIdentifiers = listOf(
        "detoxlock",
        "com.detoxlock.app"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = LockPreferences(this)
        LockDeviceAdminReceiver.syncUninstallBlock(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val eventType = event.eventType
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            return
        }
        if (!::prefs.isInitialized) prefs = LockPreferences(this)

        val foregroundPkg = event.packageName?.toString() ?: return
        val now = System.currentTimeMillis()
        val hasActiveFocusLock = prefs.isLockActive()
        val activeFrozenApps = AppFreezeManager.getActiveFrozenApps(this)
        val hasAnyActiveLock = hasActiveFocusLock || activeFrozenApps.isNotEmpty()

        // Keep OS-level uninstall block synced when Device Owner is active
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            LockDeviceAdminReceiver.syncUninstallBlock(this)
        }

        // 0. Anti-Uninstall & Anti-Tamper Guard whenever ANY lock or Force Stop is active
        if (hasAnyActiveLock && foregroundPkg in settingsAndInstallerPackages) {
            if (now - lastAntiUninstallCheckMs >= 180L) {
                lastAntiUninstallCheckMs = now
                val className = event.className?.toString()?.lowercase().orEmpty()
                val isSensitiveClass = className.contains("uninstaller") ||
                    className.contains("deviceadmin") ||
                    className.contains("installedappdetails") ||
                    className.contains("appinfo")

                val rootNode = runCatching { rootInActiveWindow }.getOrNull()
                if (rootNode != null) {
                    val mentionsSelf = containsAnyText(rootNode, selfIdentifiers)
                    val isTamperAttempt = mentionsSelf && (
                        foregroundPkg.contains("packageinstaller") ||
                            isSensitiveClass ||
                            containsAnyText(rootNode, dangerKeywords)
                        )
                    if (isTamperAttempt) {
                        blockTamperAttempt(now, hasActiveFocusLock)
                        return
                    }
                } else if (foregroundPkg.contains("packageinstaller") && isSensitiveClass) {
                    blockTamperAttempt(now, hasActiveFocusLock)
                    return
                }
            }
        }

        // Remaining checks only trigger on window state changes
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        // 1. Check per-app hard Force Stop / Freeze lock (works even when full-phone lock is OFF)
        val frozenEntry = activeFrozenApps.firstOrNull { it.packageName == foregroundPkg }
        if (frozenEntry != null) {
            if (now - lastRedirectMs < 300L) return
            lastRedirectMs = now

            runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
            val blockIntent = Intent(this, FrozenAppBlockedActivity::class.java).apply {
                putExtra(FrozenAppBlockedActivity.EXTRA_PACKAGE_NAME, frozenEntry.packageName)
                putExtra(FrozenAppBlockedActivity.EXTRA_APP_LABEL, frozenEntry.appLabel)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            runCatching { startActivity(blockIntent) }
            return
        }

        // 2. Full-phone Focus Lock enforcement
        if (!hasActiveFocusLock) return
        if (prefs.lockMode.value == LockMode.HARD_LOCK) return

        if (AppWhitelistManager.isPackageAllowed(this, foregroundPkg)) {
            return
        }

        if (now - lastRedirectMs < 350L) return
        lastRedirectMs = now

        val intent = Intent(this, LockScreenActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        }
        runCatching { startActivity(intent) }
    }

    private fun blockTamperAttempt(now: Long, hasActiveFocusLock: Boolean) {
        if (now - lastRedirectMs < 250L) return
        lastRedirectMs = now
        runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }
        runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
        if (hasActiveFocusLock) {
            val intent = Intent(this, LockScreenActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            runCatching { startActivity(intent) }
        } else {
            val blockIntent = Intent(this, FrozenAppBlockedActivity::class.java).apply {
                putExtra(FrozenAppBlockedActivity.EXTRA_PACKAGE_NAME, packageName)
                putExtra(FrozenAppBlockedActivity.EXTRA_APP_LABEL, "DetoxLock")
                putExtra(FrozenAppBlockedActivity.EXTRA_ANTI_TAMPER, true)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            }
            runCatching { startActivity(blockIntent) }
        }
    }

    private fun containsAnyText(node: AccessibilityNodeInfo?, keywords: List<String>, depth: Int = 0): Boolean {
        if (node == null || depth > 14) return false
        val t = node.text?.toString()?.lowercase()
        val d = node.contentDescription?.toString()?.lowercase()
        if (t != null && keywords.any { t.contains(it) }) return true
        if (d != null && keywords.any { d.contains(it) }) return true
        val count = node.childCount
        for (i in 0 until count) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            if (containsAnyText(child, keywords, depth + 1)) return true
        }
        return false
    }

    override fun onInterrupt() {
        // No-op
    }
}
