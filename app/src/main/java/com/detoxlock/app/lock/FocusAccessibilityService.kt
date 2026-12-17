package com.detoxlock.app.lock

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.detoxlock.app.data.LockMode
import com.detoxlock.app.data.LockPreferences

class FocusAccessibilityService : AccessibilityService() {

    private lateinit var prefs: LockPreferences
    private var lastRedirectMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = LockPreferences(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!::prefs.isInitialized) prefs = LockPreferences(this)

        val foregroundPkg = event.packageName?.toString() ?: return
        val now = System.currentTimeMillis()

        // 1. Check per-app hard Force Stop / Freeze lock (works even when full-phone lock is OFF)
        val frozenEntry = AppFreezeManager.getFrozenEntry(this, foregroundPkg)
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
        if (!prefs.isLockActive()) return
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

    override fun onInterrupt() {
        // No-op
    }
}
