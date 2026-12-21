package com.example.spendwit

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.draw.clip

enum class FingerprintStatus { AVAILABLE, NOT_ENROLLED, NO_HARDWARE, UNAVAILABLE }

fun fingerprintStatus(context: Context): FingerprintStatus =
    when (BiometricManager.from(context)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)) {
        BiometricManager.BIOMETRIC_SUCCESS -> FingerprintStatus.AVAILABLE
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> FingerprintStatus.NOT_ENROLLED
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> FingerprintStatus.NO_HARDWARE
        else -> FingerprintStatus.UNAVAILABLE
    }

// Re-checks every time the app comes back to the foreground,
// so adding a fingerprint in phone Settings is picked up straight away
@Composable
fun rememberFingerprintStatus(): FingerprintStatus {
    val context = LocalContext.current
    var status by remember { mutableStateOf(fingerprintStatus(context)) }

    DisposableEffect(context) {
        val owner = context as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) status = fingerprintStatus(context)
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    return status
}

// Fingerprint, with the phone's own PIN or pattern as a fallback on Android 11 and newer
private fun promptAuthenticators(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
    } else {
        BiometricManager.Authenticators.BIOMETRIC_STRONG
    }

fun showBiometricPrompt(activity: FragmentActivity, title: String, onSuccess: () -> Unit) {
    val callback = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            onSuccess()
        }
    }
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle("Use your fingerprint")
        .setAllowedAuthenticators(promptAuthenticators())
        .apply {
            // Older Android versions need a cancel button
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) setNegativeButtonText("Cancel")
        }
        .build()

    BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(info)
}

// The security text, the status line (same size) and the switch
// The security text, the status line (same size) and the switch
@Composable
fun FingerprintLockRow(
    status: FingerprintStatus,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val available = status == FingerprintStatus.AVAILABLE
    val statusText = when (status) {
        FingerprintStatus.AVAILABLE -> "Fingerprint is available"
        FingerprintStatus.NOT_ENROLLED -> "No fingerprint added. Add one in your phone's Settings."
        FingerprintStatus.NO_HARDWARE -> "This phone has no fingerprint sensor."
        FingerprintStatus.UNAVAILABLE -> "Fingerprint sensor is unavailable right now."
    }
    val statusColor = if (available) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.error

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Protect your data. SpendWit will ask for your fingerprint each time you open it.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Top) {
                // Round badge with a white tick or cross inside
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(statusColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (available) Icons.Filled.Check else Icons.Filled.Close,
                        contentDescription = if (available) "Available" else "Not available",
                        tint = if (available) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onError,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = statusColor,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked && available,
            onCheckedChange = onCheckedChange,
            enabled = available,
            colors = appSwitchColors()
        )
    }
}

// Covers the whole app while locked and asks for the fingerprint straight away
@Composable
fun FingerprintGate(active: Boolean, onUnlocked: () -> Unit) {
    val activity = LocalContext.current as? FragmentActivity ?: return
    // No enrolled fingerprint means nothing to ask for, so never trap the user
    if (!active || fingerprintStatus(activity) != FingerprintStatus.AVAILABLE) return

    LaunchedEffect(Unit) {
        showBiometricPrompt(activity, "Unlock SpendWit", onUnlocked)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp)
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "SpendWit is locked",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(24.dp))
            TactileButton(onClick = { showBiometricPrompt(activity, "Unlock SpendWit", onUnlocked) }) {
                Text("Unlock", fontWeight = FontWeight.Bold)
            }
        }
    }
}