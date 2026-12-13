package com.detoxlock.app.lock

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.detoxlock.app.MainActivity
import com.detoxlock.app.R
import com.detoxlock.app.data.LockMode
import com.detoxlock.app.data.LockPreferences

class LockGuardService : Service() {

    private lateinit var prefs: LockPreferences
    private val handler = Handler(Looper.getMainLooper())
    private var isCallActive = false
    private var dialerGraceUntilMs = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_PRESENT,
                Intent.ACTION_SCREEN_ON -> {
                    enforceLockIfNeeded()
                }
                TelephonyManager.ACTION_PHONE_STATE_CHANGED -> {
                    val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                    isCallActive = state == TelephonyManager.EXTRA_STATE_RINGING ||
                        state == TelephonyManager.EXTRA_STATE_OFFHOOK
                    if (!isCallActive) {
                        dialerGraceUntilMs = 0L
                        enforceLockIfNeeded()
                    }
                }
            }
        }
    }

    private val tickerRunnable = object : Runnable {
        override fun run() {
            val endMs = prefs.lockEndTimeMs.value
            val remainingMs = endMs - System.currentTimeMillis()
            if (remainingMs <= 0L) {
                finishLockSession(completedNaturally = true)
                return
            }

            updateNotification(remainingMs)

            if (!isInCallOrGrace()) {
                val mode = prefs.lockMode.value
                if (mode == LockMode.FOCUS_SHIELD && !LockScreenActivity.isVisible) {
                    launchLockScreenActivity()
                }
            }

            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = LockPreferences(this)
        createNotificationChannel()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_EMERGENCY_EXIT -> {
                finishLockSession(completedNaturally = false)
                return START_NOT_STICKY
            }
            ACTION_ALLOW_DIALER_GRACE -> {
                dialerGraceUntilMs = System.currentTimeMillis() + 25_000L
                return START_STICKY
            }
            ACTION_START_LOCK -> {
                val durationMs = intent.getLongExtra(EXTRA_DURATION_MS, 0L)
                if (durationMs > 0L) {
                    prefs.startLock(durationMs)
                }
            }
        }

        if (!prefs.isLockActive()) {
            stopSelf()
            return START_NOT_STICKY
        }

        val remainingMs = (prefs.lockEndTimeMs.value - System.currentTimeMillis()).coerceAtLeast(1000L)
        startForeground(NOTIF_ID, buildNotification(remainingMs))
        handler.removeCallbacks(tickerRunnable)
        handler.post(tickerRunnable)
        enforceLockIfNeeded()

        return START_STICKY
    }

    private fun isInCallOrGrace(): Boolean {
        if (isCallActive || System.currentTimeMillis() < dialerGraceUntilMs) return true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            @Suppress("DEPRECATION")
            val state = tm?.callState ?: TelephonyManager.CALL_STATE_IDLE
            if (state != TelephonyManager.CALL_STATE_IDLE) return true
        }
        return false
    }

    private fun enforceLockIfNeeded() {
        if (!prefs.isLockActive() || isInCallOrGrace()) return

        when (prefs.lockMode.value) {
            LockMode.HARD_LOCK -> {
                val locked = LockDeviceAdminReceiver.lockNowIfPermitted(this)
                if (!locked) {
                    launchLockScreenActivity()
                }
            }
            LockMode.FOCUS_SHIELD -> {
                launchLockScreenActivity()
            }
        }
    }

    private fun launchLockScreenActivity() {
        val lockIntent = Intent(this, LockScreenActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        runCatching { startActivity(lockIntent) }
    }

    private fun finishLockSession(completedNaturally: Boolean) {
        handler.removeCallbacks(tickerRunnable)
        prefs.clearLock(completedNaturally)
        LockScreenActivity.activeInstance?.finish()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(remainingMs: Long) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(remainingMs))
    }

    private fun buildNotification(remainingMs: Long): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text, formatDurationHms(remainingMs)))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingOpen)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickerRunnable)
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "detoxlock_guard_channel"
        private const val NOTIF_ID = 4041
        private const val ACTION_START_LOCK = "com.detoxlock.app.action.START_LOCK"
        private const val ACTION_RESUME_LOCK = "com.detoxlock.app.action.RESUME_LOCK"
        private const val ACTION_EMERGENCY_EXIT = "com.detoxlock.app.action.EMERGENCY_EXIT"
        private const val ACTION_ALLOW_DIALER_GRACE = "com.detoxlock.app.action.DIALER_GRACE"
        private const val EXTRA_DURATION_MS = "extra_duration_ms"

        fun startLock(context: Context, durationMs: Long) {
            val intent = Intent(context.applicationContext, LockGuardService::class.java).apply {
                action = ACTION_START_LOCK
                putExtra(EXTRA_DURATION_MS, durationMs)
            }
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun resumeExistingLock(context: Context) {
            val intent = Intent(context.applicationContext, LockGuardService::class.java).apply {
                action = ACTION_RESUME_LOCK
            }
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun emergencyExit(context: Context) {
            val intent = Intent(context.applicationContext, LockGuardService::class.java).apply {
                action = ACTION_EMERGENCY_EXIT
            }
            context.applicationContext.startService(intent)
        }

        fun grantDialerGrace(context: Context) {
            val intent = Intent(context.applicationContext, LockGuardService::class.java).apply {
                action = ACTION_ALLOW_DIALER_GRACE
            }
            context.applicationContext.startService(intent)
        }

        fun formatDurationHms(ms: Long): String {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val hours = totalSec / 3600L
            val minutes = (totalSec % 3600L) / 60L
            val seconds = totalSec % 60L
            return String.format("%02d:%02d:%02d", hours, minutes, seconds)
        }
    }
}
