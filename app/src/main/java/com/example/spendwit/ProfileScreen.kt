package com.example.spendwit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.spendwit.data.UserProfile

@Composable
fun ProfileScreen(
    existing: UserProfile?,
    onSave: (UserProfile) -> Unit,
    fingerprintLock: Boolean,
    onFingerprintLockChange: (Boolean) -> Unit,
    onBack: (() -> Unit)? = null
) {
    var showEdit by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val status = rememberFingerprintStatus()

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ScreenHeader(
                title = "Your Profile",
                subtitle = "Your details",
                onBack = onBack
            )

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .staggeredEntrance(index = 0, key = "profile_main"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Round avatar with the first letter of the name
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            existing?.name?.take(1)?.uppercase() ?: "?",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(Modifier.height(20.dp))

                    val profileEmailText = if (existing == null || existing.email.isBlank()) "NA" else existing.email
                    ProfileInfoRow(label = "Name", value = existing?.name ?: "Not set")
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    ProfileInfoRow(label = "Email ID", value = profileEmailText)

                    Spacer(Modifier.height(20.dp))
                    TactileButton(
                        onClick = { showEdit = true },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Text("Edit Profile", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Security card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .staggeredEntrance(index = 1, key = "profile_security"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    FingerprintLockRow(
                        status = status,
                        checked = fingerprintLock,
                        onCheckedChange = { wantOn ->
                            if (wantOn) {
                                onFingerprintLockChange(true)
                            } else {
                                // Turning the lock off needs a fingerprint first
                                (context as? FragmentActivity)?.let { activity ->
                                    showBiometricPrompt(activity, "Turn off fingerprint lock") {
                                        onFingerprintLockChange(false)
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    if (showEdit) {
        EditProfileDialog(
            existing = existing,
            onDismiss = { showEdit = false },
            onSave = { updated ->
                onSave(updated)
                showEdit = false
            }
        )
    }
}

@Composable
private fun ProfileInfoRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun EditProfileDialog(
    existing: UserProfile?,
    onDismiss: () -> Unit,
    onSave: (UserProfile) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Profile") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { RequiredLabel("Name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                val displayEmail = if (existing == null || existing.email.isBlank()) "Local Account (Stored on phone)" else existing.email
                val emailSupporting = if (existing == null || existing.email.isBlank()) "Connect Google account in Settings to turn on Cloud Backup" else "Linked to your Google account"
                OutlinedTextField(
                    value = displayEmail,
                    onValueChange = {},
                    readOnly = true,
                    enabled = false,
                    label = { Text("Email ID") },
                    supportingText = { Text(emailSupporting) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TactileTextButton(
                onClick = { onSave(UserProfile(name = name.trim(), email = existing?.email ?: "")) },
                enabled = name.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = {
            TactileTextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}