package com.detoxlock.app.lock

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Paragliding
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.detoxlock.app.R
import com.detoxlock.app.data.LockMode
import com.detoxlock.app.data.LockPreferences
import com.detoxlock.app.ui.theme.DetoxLockTheme
import kotlinx.coroutines.delay

class LockScreenActivity : ComponentActivity() {

    private lateinit var prefs: LockPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        activeInstance = this
        prefs = LockPreferences(this)

        if (!prefs.isLockActive()) {
            finish()
            return
        }

        val isKioskActive = prefs.lockMode.value == LockMode.KIOSK &&
            LockDeviceAdminReceiver.isDeviceOwner(this)

        if (isKioskActive) {
            runCatching { startLockTask() }
        }

        setContent {
            DetoxLockTheme(darkTheme = true) {
                FocusHomeScreen(
                    prefs = prefs,
                    isKioskActive = isKioskActive,
                    onLaunchBrilliant = {
                        AppWhitelistManager.launchBrilliant(this)
                    },
                    onLaunchPhone = {
                        AppWhitelistManager.launchPhoneDialer(this)
                    },
                    onParachuteUnlock = {
                        LockGuardService.emergencyExit(this)
                        exitLockScreenCleanly()
                    },
                    onTimerFinished = {
                        exitLockScreenCleanly()
                    }
                )
            }
        }
    }

    fun exitLockScreenCleanly() {
        runCatching { stopLockTask() }
        finish()
    }

    override fun onResume() {
        super.onResume()
        isVisible = true
        if (::prefs.isInitialized && !prefs.isLockActive()) {
            exitLockScreenCleanly()
        }
    }

    override fun onPause() {
        super.onPause()
        isVisible = false
    }

    override fun onDestroy() {
        isVisible = false
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isVisible: Boolean = false
        @Volatile
        var activeInstance: LockScreenActivity? = null
    }
}

@Composable
private fun FocusHomeScreen(
    prefs: LockPreferences,
    isKioskActive: Boolean,
    onLaunchBrilliant: () -> Unit,
    onLaunchPhone: () -> Unit,
    onParachuteUnlock: () -> Unit,
    onTimerFinished: () -> Unit
) {
    BackHandler(enabled = true) {
        // Intentionally disabled during Focus Lock
    }

    val context = LocalContext.current
    val brilliantLabelFallback = stringResource(R.string.brilliant_app_label)
    val phoneLabelFallback = stringResource(R.string.phone_app_label)
    val brilliantInfo = remember { AppWhitelistManager.getBrilliantInfo(context, brilliantLabelFallback) }
    val phoneInfo = remember { AppWhitelistManager.getPhoneInfo(context, phoneLabelFallback) }

    var remainingMs by remember {
        mutableLongStateOf((prefs.lockEndTimeMs.value - System.currentTimeMillis()).coerceAtLeast(0L))
    }
    val totalDurationMs = remember { prefs.lockDurationMs.value.coerceAtLeast(1L) }

    var showParachuteDialog by remember { mutableStateOf(false) }
    var typedPhrase by remember { mutableStateOf("") }
    val targetPhrase = stringResource(R.string.parachute_phrase)
    val allowParachute = prefs.allowParachute.value

    LaunchedEffect(Unit) {
        while (true) {
            val left = (prefs.lockEndTimeMs.value - System.currentTimeMillis()).coerceAtLeast(0L)
            remainingMs = left
            if (left <= 0L) {
                onTimerFinished()
                break
            }
            delay(500L)
        }
    }

    if (showParachuteDialog) {
        AlertDialog(
            onDismissRequest = { showParachuteDialog = false },
            title = { Text(stringResource(R.string.parachute_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.parachute_desc, targetPhrase))
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = typedPhrase,
                        onValueChange = { typedPhrase = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = typedPhrase.trim().equals(targetPhrase, ignoreCase = true),
                    onClick = {
                        showParachuteDialog = false
                        onParachuteUnlock()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF5350))
                ) {
                    Text(stringResource(R.string.parachute_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showParachuteDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF000000)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Status & Countdown
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isKioskActive) Color(0xFF1B3A26) else Color(0xFF0D2847)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = if (isKioskActive) Color(0xFF4CAF50) else Color(0xFF2196F3),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (isKioskActive) R.string.badge_kiosk_mode else R.string.badge_standard_mode
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isKioskActive) Color(0xFF81C784) else Color(0xFF90CAF9),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                Text(
                    text = LockGuardService.formatDurationHms(remainingMs),
                    fontSize = 50.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontFeatureSettings = "tnum"
                    )
                )

                Spacer(modifier = Modifier.height(10.dp))

                val progress = (remainingMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    color = Color(0xFF2196F3),
                    trackColor = Color(0xFF1A1F29),
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(50))
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.phone_is_locked),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF9CA3AF),
                    textAlign = TextAlign.Center
                )
            }

            // Center: ONLY TWO Whitelisted Apps (Brilliant + Phone)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                FocusAppTile(
                    appInfo = brilliantInfo,
                    fallbackIcon = Icons.Rounded.School,
                    fallbackTint = Color(0xFF4CAF50),
                    onClick = onLaunchBrilliant,
                    modifier = Modifier.weight(1f)
                )

                FocusAppTile(
                    appInfo = phoneInfo,
                    fallbackIcon = Icons.Rounded.Call,
                    fallbackTint = Color(0xFF2196F3),
                    onClick = onLaunchPhone,
                    modifier = Modifier.weight(1f)
                )
            }

            // Bottom: Calls note + optional Parachute
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.calls_allowed_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF6B7280),
                    textAlign = TextAlign.Center
                )

                if (allowParachute) {
                    OutlinedButton(
                        onClick = {
                            typedPhrase = ""
                            showParachuteDialog = true
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Paragliding,
                            contentDescription = null,
                            tint = Color(0xFFFFA726),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.parachute_exit_unlimited),
                            color = Color(0xFFFFA726)
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.strict_mode_active),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF6B7280)
                    )
                }
            }
        }
    }
}

@Composable
private fun FocusAppTile(
    appInfo: WhitelistedAppInfo,
    fallbackIcon: ImageVector,
    fallbackTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color(0xFF12161F),
        shape = RoundedCornerShape(26.dp),
        modifier = modifier
            .height(164.dp)
            .clip(RoundedCornerShape(26.dp))
            .alpha(if (appInfo.isInstalled) 1f else 0.55f)
            .clickable(enabled = appInfo.isInstalled, onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (appInfo.icon != null) {
                Image(
                    bitmap = appInfo.icon,
                    contentDescription = appInfo.label,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(18.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(fallbackTint.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = fallbackIcon,
                        contentDescription = appInfo.label,
                        tint = fallbackTint,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = appInfo.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!appInfo.isInstalled) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.app_not_installed),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF9CA3AF)
                )
            }
        }
    }
}
