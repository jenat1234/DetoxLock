package com.detoxlock.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

enum class LockMode(val key: String) {
    FOCUS_SHIELD("shield"),
    KIOSK("kiosk"),
    HARD_LOCK("hard_lock");

    companion object {
        fun fromKey(key: String?): LockMode = entries.firstOrNull { it.key == key } ?: FOCUS_SHIELD
    }
}

enum class ThemeMode(val key: String) {
    DARK("dark"),
    LIGHT("light"),
    SYSTEM("system");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: DARK
    }
}

class LockPreferences(context: Context) {
    private val prefs = run {
        val appCtx = context.applicationContext
        val deCtx = appCtx.createDeviceProtectedStorageContext()
        runCatching { deCtx.moveSharedPreferencesFrom(appCtx, PREFS_NAME) }
        deCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val _lockEndTimeMs = MutableStateFlow(prefs.getLong(KEY_LOCK_END_MS, 0L))
    val lockEndTimeMs: StateFlow<Long> = _lockEndTimeMs.asStateFlow()

    private val _lockDurationMs = MutableStateFlow(prefs.getLong(KEY_LOCK_DURATION_MS, 0L))
    val lockDurationMs: StateFlow<Long> = _lockDurationMs.asStateFlow()

    private val _lockMode = MutableStateFlow(LockMode.fromKey(prefs.getString(KEY_LOCK_MODE, null)))
    val lockMode: StateFlow<LockMode> = _lockMode.asStateFlow()

    private val _allowParachute = MutableStateFlow(prefs.getBoolean(KEY_ALLOW_PARACHUTE, true))
    val allowParachute: StateFlow<Boolean> = _allowParachute.asStateFlow()

    private val _keepAfterReboot = MutableStateFlow(prefs.getBoolean(KEY_KEEP_AFTER_REBOOT, true))
    val keepAfterReboot: StateFlow<Boolean> = _keepAfterReboot.asStateFlow()

    private val _totalLockedSeconds = MutableStateFlow(prefs.getLong(KEY_TOTAL_SECONDS, 0L))
    val totalLockedSeconds: StateFlow<Long> = _totalLockedSeconds.asStateFlow()

    private val _sessionsCompleted = MutableStateFlow(prefs.getInt(KEY_SESSIONS_COUNT, 0))
    val sessionsCompleted: StateFlow<Int> = _sessionsCompleted.asStateFlow()

    private val _streakDays = MutableStateFlow(prefs.getInt(KEY_STREAK_DAYS, 0))
    val streakDays: StateFlow<Int> = _streakDays.asStateFlow()

    private val _themeMode = MutableStateFlow(ThemeMode.fromKey(prefs.getString(KEY_THEME, null)))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _languageTag = MutableStateFlow(prefs.getString(KEY_LANGUAGE, "") ?: "")
    val languageTag: StateFlow<String> = _languageTag.asStateFlow()

    fun isLockActive(): Boolean {
        val end = prefs.getLong(KEY_LOCK_END_MS, 0L)
        return end > System.currentTimeMillis()
    }

    fun hasExpiredPendingLock(): Boolean {
        val end = prefs.getLong(KEY_LOCK_END_MS, 0L)
        return end in 1L..System.currentTimeMillis()
    }

    fun getLockEndTimeMs(): Long = prefs.getLong(KEY_LOCK_END_MS, 0L)

    fun startLock(durationMs: Long) {
        val now = System.currentTimeMillis()
        val end = now + durationMs
        prefs.edit()
            .putLong(KEY_LOCK_END_MS, end)
            .putLong(KEY_LOCK_DURATION_MS, durationMs)
            .commit()
        _lockEndTimeMs.value = end
        _lockDurationMs.value = durationMs
    }

    fun clearLock(completedNaturally: Boolean) {
        val plannedSeconds = (prefs.getLong(KEY_LOCK_DURATION_MS, 0L) / 1000L).coerceAtLeast(0L)
        prefs.edit()
            .putLong(KEY_LOCK_END_MS, 0L)
            .putLong(KEY_LOCK_DURATION_MS, 0L)
            .commit()
        _lockEndTimeMs.value = 0L
        _lockDurationMs.value = 0L

        if (completedNaturally && plannedSeconds > 0L) {
            val newTotal = prefs.getLong(KEY_TOTAL_SECONDS, 0L) + plannedSeconds
            val newCount = prefs.getInt(KEY_SESSIONS_COUNT, 0) + 1
            val todayEpoch = LocalDate.now().toEpochDay()
            val lastDay = prefs.getLong(KEY_LAST_DAY_EPOCH, -1L)
            val currentStreak = prefs.getInt(KEY_STREAK_DAYS, 0)
            val nextStreak = when {
                lastDay == todayEpoch -> currentStreak.coerceAtLeast(1)
                lastDay == todayEpoch - 1L -> currentStreak + 1
                else -> 1
            }
            prefs.edit()
                .putLong(KEY_TOTAL_SECONDS, newTotal)
                .putInt(KEY_SESSIONS_COUNT, newCount)
                .putLong(KEY_LAST_DAY_EPOCH, todayEpoch)
                .putInt(KEY_STREAK_DAYS, nextStreak)
                .commit()
            _totalLockedSeconds.value = newTotal
            _sessionsCompleted.value = newCount
            _streakDays.value = nextStreak
        }
    }

    fun setLockMode(mode: LockMode) {
        prefs.edit().putString(KEY_LOCK_MODE, mode.key).apply()
        _lockMode.value = mode
    }

    fun setAllowParachute(allow: Boolean) {
        prefs.edit().putBoolean(KEY_ALLOW_PARACHUTE, allow).apply()
        _allowParachute.value = allow
    }

    fun setKeepAfterReboot(keep: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_AFTER_REBOOT, keep).apply()
        _keepAfterReboot.value = keep
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.key).apply()
        _themeMode.value = mode
    }

    fun setLanguageTag(tag: String) {
        prefs.edit().putString(KEY_LANGUAGE, tag).apply()
        _languageTag.value = tag
    }

    companion object {
        private const val PREFS_NAME = "detoxlock_prefs"
        private const val KEY_LOCK_END_MS = "lock_end_ms"
        private const val KEY_LOCK_DURATION_MS = "lock_duration_ms"
        private const val KEY_LOCK_MODE = "lock_mode"
        private const val KEY_ALLOW_PARACHUTE = "allow_parachute"
        private const val KEY_KEEP_AFTER_REBOOT = "keep_after_reboot"
        private const val KEY_TOTAL_SECONDS = "total_locked_seconds"
        private const val KEY_SESSIONS_COUNT = "sessions_completed"
        private const val KEY_LAST_DAY_EPOCH = "last_day_epoch"
        private const val KEY_STREAK_DAYS = "streak_days"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_LANGUAGE = "language_tag"
    }
}
