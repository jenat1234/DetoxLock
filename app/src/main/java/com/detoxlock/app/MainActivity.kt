package com.detoxlock.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.detoxlock.app.data.ScheduleEntity
import com.detoxlock.app.data.ThemeMode
import com.detoxlock.app.lock.AppFreezeManager
import com.detoxlock.app.lock.LockDeviceAdminReceiver
import com.detoxlock.app.lock.LockGuardService
import com.detoxlock.app.lock.OemCompatibilityHelper
import com.detoxlock.app.lock.ScheduleAlarmHelper
import com.detoxlock.app.ui.screens.AppFreezeScreen
import com.detoxlock.app.ui.screens.QuickLockScreen
import com.detoxlock.app.ui.screens.SchedulesScreen
import com.detoxlock.app.ui.screens.StatsSettingsScreen
import com.detoxlock.app.ui.theme.DetoxLockTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private enum class DetoxTab(val labelRes: Int) {
    LOCK(R.string.tab_lock),
    FREEZE(R.string.tab_freeze),
    SCHEDULES(R.string.tab_schedules),
    STATS(R.string.tab_stats)
}

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as DetoxLockApplication

        setContent {
            val themeMode by app.preferences.themeMode.collectAsStateWithLifecycle()
            val languageTag by app.preferences.languageTag.collectAsStateWithLifecycle()

            LaunchedEffect(languageTag) {
                val locales = if (languageTag.isBlank()) {
                    LocaleListCompat.getEmptyLocaleList()
                } else {
                    LocaleListCompat.forLanguageTags(languageTag)
                }
                if (AppCompatDelegate.getApplicationLocales() != locales) {
                    AppCompatDelegate.setApplicationLocales(locales)
                }
            }

            val darkTheme = when (themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            DetoxLockTheme(darkTheme = darkTheme) {
                DetoxLockHome(app = app)
            }
        }
    }
}

@Composable
private fun DetoxLockHome(app: DetoxLockApplication) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var activeTab by remember { mutableStateOf(DetoxTab.LOCK) }
    var permissionTick by remember { mutableIntStateOf(0) }

    val lockMode by app.preferences.lockMode.collectAsStateWithLifecycle()
    val allowParachute by app.preferences.allowParachute.collectAsStateWithLifecycle()
    val keepAfterReboot by app.preferences.keepAfterReboot.collectAsStateWithLifecycle()
    val totalLockedSeconds by app.preferences.totalLockedSeconds.collectAsStateWithLifecycle()
    val sessionsCompleted by app.preferences.sessionsCompleted.collectAsStateWithLifecycle()
    val streakDays by app.preferences.streakDays.collectAsStateWithLifecycle()
    val themeMode by app.preferences.themeMode.collectAsStateWithLifecycle()
    val languageTag by app.preferences.languageTag.collectAsStateWithLifecycle()
    val schedules by app.database.scheduleDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        permissionTick++
    }

    val phoneStateLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        permissionTick++
    }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            phoneStateLauncher.launch(Manifest.permission.READ_PHONE_STATE)
        }
        if (app.preferences.isLockActive()) {
            LockGuardService.resumeExistingLock(context)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionTick++
                AppFreezeManager.unfreezeExpired(context)
                if (app.preferences.isLockActive()) {
                    LockGuardService.resumeExistingLock(context)
                } else if (app.preferences.hasExpiredPendingLock()) {
                    app.preferences.clearLock(completedNaturally = true)
                    LockDeviceAdminReceiver.applyKioskPolicies(context, enable = false)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hasAccessibility = remember(permissionTick) {
        OemCompatibilityHelper.isAccessibilityServiceEnabled(context)
    }
    val isAdminActive = remember(permissionTick) { LockDeviceAdminReceiver.isAdminActive(context) }
    val isDeviceOwner = remember(permissionTick) { LockDeviceAdminReceiver.isDeviceOwner(context) }
    val hasOverlay = remember(permissionTick) { Settings.canDrawOverlays(context) }
    val hasNotif = remember(permissionTick) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
    val isBatteryIgnored = remember(permissionTick) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    val manufacturerName = remember { OemCompatibilityHelper.getManufacturerDisplayName() }
    val showOemAutoStart = remember { OemCompatibilityHelper.isChineseOrAggressiveOem() }

    BackHandler(enabled = activeTab != DetoxTab.LOCK) {
        activeTab = DetoxTab.LOCK
    }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DetoxTab.entries.forEach { tab ->
                        val isSelected = activeTab == tab
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { activeTab = tab }
                        ) {
                            Text(
                                text = stringResource(tab.labelRes),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
        ) {
            when (activeTab) {
                DetoxTab.LOCK -> QuickLockScreen(
                    lockMode = lockMode,
                    isDeviceOwner = isDeviceOwner,
                    onLockModeChange = app.preferences::setLockMode,
                    onStartLock = { durationMs ->
                        LockGuardService.startLock(context, durationMs)
                    }
                )

                DetoxTab.FREEZE -> AppFreezeScreen(
                    hasAccessibilityPermission = hasAccessibility,
                    onRequestAccessibility = {
                        OemCompatibilityHelper.openAccessibilitySettings(context)
                    }
                )

                DetoxTab.SCHEDULES -> SchedulesScreen(
                    schedules = schedules,
                    onAddSchedule = { name, hour, min, durMin, daysBitmask ->
                        scope.launch(Dispatchers.IO) {
                            val entity = ScheduleEntity(
                                name = name,
                                startHour = hour,
                                startMinute = min,
                                durationMinutes = durMin,
                                daysBitmask = daysBitmask,
                                enabled = true
                            )
                            val newId = app.database.scheduleDao().insert(entity)
                            ScheduleAlarmHelper.scheduleNextOccurrence(
                                context,
                                entity.copy(id = newId)
                            )
                        }
                    },
                    onToggleSchedule = { schedule, enabled ->
                        scope.launch(Dispatchers.IO) {
                            val updated = schedule.copy(enabled = enabled)
                            app.database.scheduleDao().update(updated)
                            if (enabled) {
                                ScheduleAlarmHelper.scheduleNextOccurrence(context, updated)
                            } else {
                                ScheduleAlarmHelper.cancelSchedule(context, updated.id)
                            }
                        }
                    },
                    onDeleteSchedule = { id ->
                        scope.launch(Dispatchers.IO) {
                            ScheduleAlarmHelper.cancelSchedule(context, id)
                            app.database.scheduleDao().deleteById(id)
                        }
                    }
                )

                DetoxTab.STATS -> StatsSettingsScreen(
                    totalLockedSeconds = totalLockedSeconds,
                    sessionsCompleted = sessionsCompleted,
                    streakDays = streakDays,
                    hasAccessibilityPermission = hasAccessibility,
                    isAdminActive = isAdminActive,
                    isDeviceOwner = isDeviceOwner,
                    hasOverlayPermission = hasOverlay,
                    hasNotificationPermission = hasNotif,
                    isBatteryOptimizationIgnored = isBatteryIgnored,
                    manufacturerName = manufacturerName,
                    showOemAutoStart = showOemAutoStart,
                    allowParachute = allowParachute,
                    keepAfterReboot = keepAfterReboot,
                    themeMode = themeMode,
                    languageTag = languageTag,
                    onRequestAccessibility = {
                        OemCompatibilityHelper.openAccessibilitySettings(context)
                    },
                    onRequestAdmin = {
                        val explanation = context.getString(R.string.device_admin_desc)
                        runCatching {
                            context.startActivity(
                                LockDeviceAdminReceiver.createRequestAdminIntent(context, explanation)
                            )
                        }
                    },
                    onRequestOverlay = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        }
                    },
                    onRequestNotification = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onRequestBatteryIgnore = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        }
                    },
                    onOpenOemAutoStart = {
                        OemCompatibilityHelper.openOemAutoStartOrAppSettings(context)
                    },
                    onRemoveDeviceOwner = {
                        if (!app.preferences.isLockActive()) {
                            LockDeviceAdminReceiver.clearDeviceOwner(context)
                            permissionTick++
                        }
                    },
                    onAllowParachuteChange = app.preferences::setAllowParachute,
                    onKeepAfterRebootChange = app.preferences::setKeepAfterReboot,
                    onThemeModeChange = app.preferences::setThemeMode,
                    onLanguageChange = app.preferences::setLanguageTag
                )
            }
        }
    }
}
