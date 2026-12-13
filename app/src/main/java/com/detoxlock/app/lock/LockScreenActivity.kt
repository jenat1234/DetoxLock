package com.detoxlock.app.lock

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Paragliding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.detoxlock.app.R
import com.detoxlock.app.data.LockPreferences
import com.detoxlock.app.ui.theme.DetoxLockTheme
import kotlinx.coroutines.delay

class LockScreenActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        activeInstance = this
        val prefs = LockPreferences(this)

        setContent {
            DetoxLockTheme(darkTheme = true) {
                LockShieldScreen(
                    prefs = prefs,
                    onEmergencyCall = {
                        LockGuardService.grantDialerGrace(this)
                        runCatching {
                            startActivity(Intent(Intent.ACTION_DIAL))
                        }
                    },
                    onParachuteUnlock = {
                        LockGuardService.emergencyExit(this)
                        finish()
                    },
                    onTimerFinished = {
                        finish()
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isVisible = true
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
private fun LockShieldScreen(
    prefs: LockPreferences,
    onEmergencyCall: () -> Unit,
    onParachuteUnlock: () -> Unit,
    onTimerFinished: () -> Unit
) {
    BackHandler(enabled = true) {
        // Intentionally blocked during lock session
    }

    var remainingMs by remember {
        mutableLongStateOf((prefs.lockEndTimeMs.value - System.currentTimeMillis()).coerceAtLeast(0L))
    }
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
                .padding(horizontal = 28.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(modifier = Modifier.height(24.dp))
                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF2196F3).copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = Color(0xFF2196F3),
                        modifier = Modifier.size(42.dp)
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = stringResource(R.string.stay_focused),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.phone_is_locked),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color(0xFF9AA4B2),
                    textAlign = TextAlign.Center
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.remaining_time).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFF2196F3),
                    letterSpacing = 2.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = LockGuardService.formatDurationHms(remainingMs),
                    fontSize = 52.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontFeatureSettings = "tnum"
                    )
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.calls_allowed_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF6B7280)
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onEmergencyCall,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF1A2433),
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    Icon(Icons.Rounded.Call, contentDescription = null, tint = Color(0xFF4CAF50))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.emergency_call),
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                if (allowParachute) {
                    OutlinedButton(
                        onClick = {
                            typedPhrase = ""
                            showParachuteDialog = true
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Paragliding,
                            contentDescription = null,
                            tint = Color(0xFFFFA726),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.parachute_exit_unlimited),
                            color = Color(0xFFFFA726)
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.strict_mode_active),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF6B7280)
                        )
                    }
                }
            }
        }
    }
}
