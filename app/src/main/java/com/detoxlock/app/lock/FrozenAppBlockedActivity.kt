package com.detoxlock.app.lock

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.detoxlock.app.R
import com.detoxlock.app.data.LockPreferences
import com.detoxlock.app.ui.theme.DetoxLockTheme
import kotlinx.coroutines.delay
import java.util.Locale

class FrozenAppBlockedActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val targetPackage = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: ""
        val fallbackLabel = intent.getStringExtra(EXTRA_APP_LABEL) ?: targetPackage
        val isAntiTamper = intent.getBooleanExtra(EXTRA_ANTI_TAMPER, false)

        setContent {
            val prefs = remember { LockPreferences(this) }
            val entry = remember(targetPackage, isAntiTamper) {
                if (isAntiTamper) null else AppFreezeManager.getFrozenEntry(this, targetPackage)
            }
            val appLabel = entry?.appLabel ?: fallbackLabel
            val endTimeMs = remember(targetPackage, isAntiTamper) {
                if (isAntiTamper) {
                    val focusEnd = if (prefs.isLockActive()) prefs.getLockEndTimeMs() else 0L
                    val frozenEnd = AppFreezeManager.getActiveFrozenApps(this).maxOfOrNull { it.endTimeMs } ?: 0L
                    maxOf(focusEnd, frozenEnd)
                } else {
                    entry?.endTimeMs ?: 0L
                }
            }
            var remainingMs by remember(endTimeMs) {
                mutableLongStateOf((endTimeMs - System.currentTimeMillis()).coerceAtLeast(0L))
            }

            LaunchedEffect(endTimeMs) {
                if (endTimeMs <= 0L) {
                    finish()
                    return@LaunchedEffect
                }
                while (true) {
                    val left = (endTimeMs - System.currentTimeMillis()).coerceAtLeast(0L)
                    remainingMs = left
                    if (left <= 0L) {
                        AppFreezeManager.unfreezeExpired(this@FrozenAppBlockedActivity)
                        LockDeviceAdminReceiver.syncUninstallBlock(this@FrozenAppBlockedActivity)
                        finish()
                        break
                    }
                    delay(1000L)
                }
            }

            BackHandler {
                goHome()
            }

            DetoxLockTheme(darkTheme = true) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Block,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(68.dp)
                            )
                            Text(
                                text = if (isAntiTamper) {
                                    stringResource(R.string.anti_uninstall_title)
                                } else {
                                    stringResource(R.string.freeze_blocked_title, appLabel)
                                },
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = if (isAntiTamper) {
                                    stringResource(R.string.anti_uninstall_desc)
                                } else {
                                    stringResource(R.string.freeze_blocked_desc)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = formatCountdown(remainingMs),
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(R.string.freeze_no_bypass_note),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = { goHome() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.freeze_go_home))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun goHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { startActivity(homeIntent) }
        finish()
    }

    private fun formatCountdown(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    companion object {
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_APP_LABEL = "extra_app_label"
        const val EXTRA_ANTI_TAMPER = "extra_anti_tamper"
    }
}
