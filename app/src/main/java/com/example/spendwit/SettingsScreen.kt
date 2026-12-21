package com.example.spendwit

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.spendwit.data.ProfileState
import com.example.spendwit.data.ThemeMode
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    onMenu: () -> Unit,
    viewModel: ExpenseViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val user by viewModel.currentUser.collectAsState()
    val profileState by viewModel.profileState.collectAsState()
    val profile = (profileState as? ProfileState.Ready)?.profile

    val syncStatus by viewModel.syncStatus.collectAsState()
    val lastSync by viewModel.lastSync.collectAsState()
    val pending by viewModel.pendingChanges.collectAsState()

    val remindersEnabled by viewModel.remindersEnabled.collectAsState()
    val reminderIntervalHours by viewModel.reminderIntervalHours.collectAsState()
    val reminderStartHour by viewModel.reminderStartHour.collectAsState()
    val reminderEndHour by viewModel.reminderEndHour.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            viewModel.setRemindersEnabled(true)
        }
    }

    var showSignOut by remember { mutableStateOf(false) }
    var showUnsaved by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showResetLocal by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf<String?>(null) } // text for the progress pop-up
    var errorText by remember { mutableStateOf<String?>(null) }

    val themeOptions = listOf(
        Triple(ThemeMode.SYSTEM, "Follow System Settings", "Matches your phone's light or dark setting"),
        Triple(ThemeMode.LIGHT, "Light Mode", null),
        Triple(ThemeMode.DARK, "Dark Mode", null)
    )

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ScreenHeader(
                title = "Settings",
                subtitle = "Make SpendWit yours",
                onMenu = onMenu
            )

            // ---- Backup ----
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .staggeredEntrance(index = 0, key = "settings_backup"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Cloud Backup",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(12.dp))

                    if (user == null) {
                        Text(
                            "Local Account (Stored on this phone)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Your expenses, incomes, and budgets are saved locally. Connect a Google account to enable automatic Cloud Backup.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))

                        TactileButton(
                            onClick = {
                                working = "Connecting to Google…"
                                scope.launch {
                                    val result = GoogleAuth.signIn(context)
                                    working = null
                                    result.onSuccess { googleUser ->
                                        viewModel.linkGoogleAccount(googleUser)
                                    }.onFailure { e ->
                                        GoogleAuth.messageFor(e)?.let { errorText = it }
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GoogleG(boxSize = 18.dp)
                                Spacer(Modifier.width(10.dp))
                                Text("Sync with Google Account", fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        val syncing = syncStatus is SyncStatus.Syncing
                        val failed = syncStatus as? SyncStatus.Failed

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            when {
                                syncing -> {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Backing up…", style = MaterialTheme.typography.bodyMedium)
                                }
                                failed != null -> {
                                    StatusBadge(ok = false)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        failed.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                pending > 0 -> Text(
                                    "$pending ${if (pending == 1) "change is" else "changes are"} waiting to be backed up",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                else -> {
                                    StatusBadge(ok = true)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "All changes are backed up",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Last backup: " + formatLastBackup(lastSync),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))

                        TactileButton(
                            onClick = { viewModel.syncNow() },
                            enabled = !syncing,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) { Text("Back up now", fontWeight = FontWeight.Bold) }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Backups also run automatically a few seconds after each change. Only you can see your data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // ---- Reminder Notifications ----
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .staggeredEntrance(index = 1, key = "settings_reminders"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Reminder Notifications",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "Get reminders to log new expenses",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = remindersEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.setRemindersEnabled(enabled)
                                }
                            },
                            colors = appSwitchColors()
                        )
                    }

                    SpendWitAnimatedVisibility(visible = remindersEnabled) {
                        Column {
                            Spacer(Modifier.height(16.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Spacer(Modifier.height(12.dp))

                            Text(
                                "Remind every $reminderIntervalHours hour${if (reminderIntervalHours > 1) "s" else ""}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(4.dp))
                            Slider(
                                value = reminderIntervalHours.toFloat(),
                                onValueChange = { viewModel.setReminderIntervalHours(it.roundToInt()) },
                                valueRange = 1f..8f,
                                steps = 6,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("1 hr", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("8 hrs", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            Spacer(Modifier.height(16.dp))

                            Text(
                                "Active Hours: ${formatHour(reminderStartHour)} – ${formatHour(reminderEndHour)}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Notifications only trigger during active hours so you aren't disturbed at night.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TactileOutlinedButton(
                                    onClick = {
                                        val nextStart = (reminderStartHour + 1) % 24
                                        viewModel.setReminderStartHour(nextStart)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Start: ${formatHour(reminderStartHour)}")
                                }
                                TactileOutlinedButton(
                                    onClick = {
                                        val nextEnd = (reminderEndHour + 1) % 24
                                        viewModel.setReminderEndHour(nextEnd)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("End: ${formatHour(reminderEndHour)}")
                                }
                            }
                        }
                    }
                }
            }

            // ---- Display ----
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .staggeredEntrance(index = 2, key = "settings_display"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Display",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(8.dp))

                    themeOptions.forEach { (mode, label, hint) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = themeMode == mode,
                                    onClick = { onThemeModeChange(mode) },
                                    role = Role.RadioButton
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = themeMode == mode, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(label, style = MaterialTheme.typography.bodyLarge)
                                if (hint != null) {
                                    Text(
                                        hint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ---- Account ----
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .staggeredEntrance(index = 3, key = "settings_account"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Account",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(12.dp))

                    if (user != null) {
                        Text(
                            "Signed in as",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            user?.email ?: "",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(16.dp))

                        TactileOutlinedButton(
                            onClick = { showSignOut = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) { Text("Sign out", fontWeight = FontWeight.Bold) }

                        TactileTextButton(
                            onClick = { showDelete = true },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Delete account") }
                    } else {
                        Text(
                            "Local User Profile",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            profile?.name ?: "Local User",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Data stored on phone only",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(16.dp))

                        TactileButton(
                            onClick = {
                                working = "Connecting to Google…"
                                scope.launch {
                                    val result = GoogleAuth.signIn(context)
                                    working = null
                                    result.onSuccess { googleUser ->
                                        viewModel.linkGoogleAccount(googleUser)
                                    }.onFailure { e ->
                                        GoogleAuth.messageFor(e)?.let { errorText = it }
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GoogleG(boxSize = 18.dp)
                                Spacer(Modifier.width(10.dp))
                                Text("Sync with Google Account", fontWeight = FontWeight.Bold)
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        TactileTextButton(
                            onClick = { showResetLocal = true },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Reset Local Data & Exit") }
                    }
                }
            }
        }
    }

    // ---- Dialogs ----
    if (showResetLocal) {
        AlertDialog(
            onDismissRequest = { showResetLocal = false },
            title = { Text("Reset Local Data?") },
            text = {
                Text(
                    "This will remove your local profile, expenses, incomes, and budgets from this phone and return to the registration screen."
                )
            },
            confirmButton = {
                TactileTextButton(
                    onClick = {
                        showResetLocal = false
                        working = "Resetting local data…"
                        viewModel.signOut(force = true) { working = null }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("Reset & Exit") }
            },
            dismissButton = {
                TactileTextButton(onClick = { showResetLocal = false }) { Text("Cancel") }
            }
        )
    }

    if (showSignOut) {
        AlertDialog(
            onDismissRequest = { showSignOut = false },
            title = { Text("Sign out?") },
            text = {
                Text(
                    "We'll back up your latest changes first. Your data is then removed from this " +
                            "phone, and restored when you sign in again."
                )
            },
            confirmButton = {
                TactileTextButton(onClick = {
                    showSignOut = false
                    working = "Signing out…"
                    viewModel.signOut(force = false) { done ->
                        working = null
                        if (!done) showUnsaved = true
                    }
                }) { Text("Sign out") }
            },
            dismissButton = {
                TactileTextButton(onClick = { showSignOut = false }) { Text("Cancel") }
            }
        )
    }

    if (showUnsaved) {
        AlertDialog(
            onDismissRequest = { showUnsaved = false },
            title = { Text("Changes not backed up") },
            text = {
                Text(
                    "We couldn't back up your latest changes. Check your internet connection and " +
                            "try again, or sign out anyway and lose those changes."
                )
            },
            confirmButton = {
                TactileTextButton(
                    onClick = {
                        showUnsaved = false
                        working = "Signing out…"
                        viewModel.signOut(force = true) { working = null }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("Sign out anyway") }
            },
            dismissButton = {
                TactileTextButton(onClick = { showUnsaved = false }) { Text("Cancel") }
            }
        )
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Delete account?") },
            text = {
                Text(
                    "This permanently deletes your SpendWit account and all your backed-up data " +
                            "from the cloud, and removes your data from this phone. This can't be undone."
                )
            },
            confirmButton = {
                TactileTextButton(
                    onClick = {
                        showDelete = false
                        working = "Deleting your account…"
                        viewModel.deleteAccount { result ->
                            when (result) {
                                ExpenseViewModel.DeleteAccountResult.Success -> {
                                    working = null
                                }
                                ExpenseViewModel.DeleteAccountResult.NeedsReauth -> {
                                    working = null
                                    scope.launch {
                                        val confirmed = GoogleAuth.reauthenticate(context)
                                        confirmed.onFailure { e ->
                                            GoogleAuth.messageFor(e)?.let { errorText = it }
                                        }
                                        if (confirmed.isSuccess) {
                                            working = "Deleting your account…"
                                            viewModel.deleteAccount { retryResult ->
                                                working = null
                                                if (retryResult is ExpenseViewModel.DeleteAccountResult.Error) {
                                                    errorText = retryResult.message
                                                } else if (retryResult is ExpenseViewModel.DeleteAccountResult.NeedsReauth) {
                                                    errorText = "Couldn't verify your account. Please try again."
                                                }
                                            }
                                        }
                                    }
                                }
                                is ExpenseViewModel.DeleteAccountResult.Error -> {
                                    working = null
                                    errorText = result.message
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("Delete") }
            },
            dismissButton = {
                TactileTextButton(onClick = { showDelete = false }) { Text("Cancel") }
            }
        )
    }

    working?.let { message ->
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.width(16.dp))
                    Text(message)
                }
            }
        )
    }

    errorText?.let { message ->
        AlertDialog(
            onDismissRequest = { errorText = null },
            title = { Text("Something went wrong") },
            text = { Text(message) },
            confirmButton = {
                TactileTextButton(onClick = { errorText = null }) { Text("OK") }
            }
        )
    }
}

private fun formatHour(hour: Int): String {
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, 0)
    }
    return SimpleDateFormat("hh:mm a", Locale.getDefault()).format(cal.time)
}

private fun formatLastBackup(millis: Long): String =
    if (millis <= 0L) "Never"
    else SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(millis))

// Round badge with a white tick or cross, like the fingerprint status
@Composable
fun StatusBadge(ok: Boolean) {
    val color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(color),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (ok) Icons.Filled.Check else Icons.Filled.Close,
            contentDescription = if (ok) "Backed up" else "Backup problem",
            tint = if (ok) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onError,
            modifier = Modifier.size(14.dp)
        )
    }
}
