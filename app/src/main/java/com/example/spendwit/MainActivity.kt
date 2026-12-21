package com.example.spendwit

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.spendwit.data.ProfileState
import com.example.spendwit.data.ThemeMode
import com.example.spendwit.ui.theme.SpendWitTheme
import kotlinx.coroutines.launch

enum class Screen { PROFILE, HOME, INSIGHTS, INSIGHTS_FAMILY, BUDGET, FAMILY, SETTINGS, ADD_EXPENSE, ADD_INCOME, ADD_BUDGET, WHATS_NEW, HELP_FEEDBACK, APP_INFO }

// FragmentActivity (instead of ComponentActivity) is what the fingerprint prompt needs
class MainActivity : FragmentActivity() {

    // true = the lock screen is covering the app
    private var locked by mutableStateOf(true)
    private var requestedScreen by mutableStateOf<Screen?>(null)

    private fun unlock() {
        unlockedInThisProcess = true
        locked = false
    }

    private fun handleIntentScreen(intent: Intent?) {
        val targetName = intent?.getStringExtra(ReminderManager.EXTRA_OPEN_SCREEN) ?: return
        requestedScreen = runCatching { Screen.valueOf(targetName) }.getOrNull()
        intent.removeExtra(ReminderManager.EXTRA_OPEN_SCREEN)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentScreen(intent)
    }

    override fun onStart() {
        super.onStart()
        // Debug builds only: loads or clears the optional test-data file
        lifecycleScope.launch { TestData.sync(applicationContext) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LOCKED, locked)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntentScreen(intent)

        // onCreate runs on a fresh start (the app was closed), so that's when we lock.
        // Coming back from recent apps doesn't run it, and a screen rotation keeps its state.
        locked = savedInstanceState == null ||
                !unlockedInThisProcess ||
                savedInstanceState.getBoolean(KEY_LOCKED, true)

        // Headers are dark teal in both themes, so status bar icons stay white
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            val viewModel: ExpenseViewModel = viewModel()
            val user by viewModel.currentUser.collectAsState()

            // Light and Dark are fixed choices; Follow System Settings tracks the phone
            val themeMode by viewModel.themeMode.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            // The sign-in page is always dark, so the bottom bar icons stay light there too
            val darkBars = isDark || user == null
            DisposableEffect(darkBars) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (darkBars) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    }
                )
                onDispose {}
            }

            SpendWitTheme(darkTheme = isDark) {
                val profileState by viewModel.profileState.collectAsState()
                val profile = (profileState as? ProfileState.Ready)?.profile
                val fingerprintLock by viewModel.fingerprintLock.collectAsState()
                val localRegisterCooldownUntilMs by viewModel.localRegisterCooldownUntilMs.collectAsState()
                val hasUnreadWhatsNew by viewModel.hasUnreadWhatsNew.collectAsState()
                val incomingFamilyRequests by viewModel.incomingFamilyRequests.collectAsState()
                val hasPendingFamilyRequests = incomingFamilyRequests.isNotEmpty()

                val drawerState = rememberDrawerState(DrawerValue.Closed)
                val scope = rememberCoroutineScope()
                val openMenu: () -> Unit = { scope.launch { drawerState.open() } }

                val isFingerprintGateActive =
                    user != null &&
                        profile != null &&
                        fingerprintLock == true &&
                        locked &&
                        fingerprintStatus(this@MainActivity) == FingerprintStatus.AVAILABLE

                var askedNotificationPermission by rememberSaveable { mutableStateOf(false) }
                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { isGranted ->
                    if (isGranted) {
                        ReminderManager.createNotificationChannel(applicationContext)
                    }
                }

                LaunchedEffect(profileState, fingerprintLock, isFingerprintGateActive) {
                    if (
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !askedNotificationPermission &&
                        profileState !is ProfileState.Loading &&
                        fingerprintLock != null &&
                        !isFingerprintGateActive
                    ) {
                        val granted = ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                        askedNotificationPermission = true
                        if (!granted) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }

                // null = still loading what to show first
                var screen by rememberSaveable { mutableStateOf<Screen?>(null) }

                // Wait until both the profile and the lock setting have loaded
                LaunchedEffect(profileState, fingerprintLock, requestedScreen) {
                    if (profileState !is ProfileState.Loading && fingerprintLock != null) {
                        val pendingTarget = requestedScreen
                        if (pendingTarget != null) {
                            screen = pendingTarget
                            requestedScreen = null
                        } else if (screen == null) {
                            screen = Screen.HOME
                        }
                    }
                }

                // Signed in, but this phone has no saved profile (for example, data was cleared):
                // fill it in from the Google account
                LaunchedEffect(user, profileState) {
                    val signedInUser = user
                    if (signedInUser != null && profileState is ProfileState.Missing) {
                        viewModel.saveProfile(GoogleAuth.profileOf(signedInUser))
                    }
                }

                BackHandler(
                    enabled = user != null && (
                            screen == Screen.ADD_EXPENSE ||
                                    screen == Screen.ADD_INCOME ||
                                    screen == Screen.ADD_BUDGET ||
                                    screen == Screen.INSIGHTS ||
                                    screen == Screen.INSIGHTS_FAMILY ||
                                    screen == Screen.BUDGET ||
                                    screen == Screen.FAMILY ||
                                    screen == Screen.SETTINGS ||
                                    screen == Screen.PROFILE ||
                                    screen == Screen.WHATS_NEW ||
                                    screen == Screen.HELP_FEEDBACK ||
                                    screen == Screen.APP_INFO)
                ) {
                    screen = Screen.HOME
                }

                // Registered last, so it wins: back closes an open drawer first
                BackHandler(enabled = drawerState.isOpen) {
                    scope.launch { drawerState.close() }
                }

                val navigate: (Screen) -> Unit = { target ->
                    scope.launch { drawerState.close() }
                    screen = target
                }

                if (user == null && profile == null && profileState !is ProfileState.Loading) {
                    LaunchedEffect(Unit) {
                        screen = Screen.HOME
                    }
                    // Not registered yet: the sign-in / registration screen
                    SignInScreen(
                        localRegisterCooldownUntilMs = localRegisterCooldownUntilMs,
                        onSignedIn = { newProfile, lockEnabled ->
                            viewModel.register(newProfile, lockEnabled)
                            unlock() // just registered, so no need to unlock
                            screen = Screen.HOME
                        }
                    )
                } else {
                    when (screen) {
                        null -> Box(
                            Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                        )

                        Screen.PROFILE -> ProfileScreen(
                            existing = profile,
                            onSave = { viewModel.saveProfile(it) },
                            fingerprintLock = fingerprintLock == true,
                            onFingerprintLockChange = { viewModel.setFingerprintLock(it) },
                            onBack = { screen = Screen.HOME }
                        )

                        Screen.HOME -> AppDrawer(
                            drawerState = drawerState,
                            current = Screen.HOME,
                            profile = profile,
                            hasUnreadWhatsNew = hasUnreadWhatsNew,
                            hasPendingFamilyRequests = hasPendingFamilyRequests,
                            onNavigate = navigate
                        ) {
                            ExpensesListScreen(
                                profile = profile,
                                onAddExpense = { screen = Screen.ADD_EXPENSE },
                                onAddIncome = { screen = Screen.ADD_INCOME },
                                onMenu = openMenu
                            )
                        }

                        Screen.INSIGHTS -> AppDrawer(
                            drawerState = drawerState,
                            current = Screen.INSIGHTS,
                            profile = profile,
                            hasUnreadWhatsNew = hasUnreadWhatsNew,
                            hasPendingFamilyRequests = hasPendingFamilyRequests,
                            onNavigate = navigate
                        ) {
                            InsightsScreen(
                                scope = InsightsScope.PERSONAL,
                                onMenu = openMenu
                            )
                        }

                        Screen.INSIGHTS_FAMILY -> AppDrawer(
                            drawerState = drawerState,
                            current = Screen.INSIGHTS_FAMILY,
                            profile = profile,
                            hasUnreadWhatsNew = hasUnreadWhatsNew,
                            hasPendingFamilyRequests = hasPendingFamilyRequests,
                            onNavigate = navigate
                        ) {
                            InsightsScreen(
                                scope = InsightsScope.FAMILY,
                                onMenu = openMenu
                            )
                        }

                        Screen.BUDGET -> AppDrawer(
                            drawerState = drawerState,
                            current = Screen.BUDGET,
                            profile = profile,
                            hasUnreadWhatsNew = hasUnreadWhatsNew,
                            hasPendingFamilyRequests = hasPendingFamilyRequests,
                            onNavigate = navigate
                        ) {
                            BudgetScreen(
                                onMenu = openMenu,
                                onSetBudget = { screen = Screen.ADD_BUDGET }
                            )
                        }

                        Screen.FAMILY -> AppDrawer(
                            drawerState = drawerState,
                            current = Screen.FAMILY,
                            profile = profile,
                            hasUnreadWhatsNew = hasUnreadWhatsNew,
                            hasPendingFamilyRequests = hasPendingFamilyRequests,
                            onNavigate = navigate
                        ) {
                            FamilyScreen(onMenu = openMenu)
                        }

                        Screen.SETTINGS -> AppDrawer(
                            drawerState = drawerState,
                            current = Screen.SETTINGS,
                            profile = profile,
                            hasUnreadWhatsNew = hasUnreadWhatsNew,
                            hasPendingFamilyRequests = hasPendingFamilyRequests,
                            onNavigate = navigate
                        ) {
                            SettingsScreen(
                                themeMode = themeMode,
                                onThemeModeChange = { viewModel.setThemeMode(it) },
                                onMenu = openMenu
                            )
                        }

                        Screen.WHATS_NEW -> {
                            LaunchedEffect(Unit) {
                                viewModel.markWhatsNewViewed()
                            }
                            AppDrawer(
                                drawerState = drawerState,
                                current = Screen.WHATS_NEW,
                                profile = profile,
                                hasUnreadWhatsNew = hasUnreadWhatsNew,
                                hasPendingFamilyRequests = hasPendingFamilyRequests,
                                onNavigate = navigate
                            ) {
                                WhatsNewScreen(onMenu = openMenu)
                            }
                        }

                        Screen.HELP_FEEDBACK -> AppDrawer(
                            drawerState = drawerState,
                            current = Screen.HELP_FEEDBACK,
                            profile = profile,
                            hasUnreadWhatsNew = hasUnreadWhatsNew,
                            hasPendingFamilyRequests = hasPendingFamilyRequests,
                            onNavigate = navigate
                        ) {
                            HelpFeedbackScreen(onMenu = openMenu)
                        }

                        Screen.APP_INFO -> AppDrawer(
                            drawerState = drawerState,
                            current = Screen.APP_INFO,
                            profile = profile,
                            hasUnreadWhatsNew = hasUnreadWhatsNew,
                            hasPendingFamilyRequests = hasPendingFamilyRequests,
                            onNavigate = navigate
                        ) {
                            AppInfoScreen(onMenu = openMenu)
                        }

                        Screen.ADD_EXPENSE -> AddExpenseScreen(onBack = { screen = Screen.HOME })

                        Screen.ADD_INCOME -> AddIncomeScreen(onBack = { screen = Screen.HOME })

                        Screen.ADD_BUDGET -> SetBudgetScreen(onBack = { screen = Screen.HOME })
                    }
                }

                // Sits on top of everything while locked
                FingerprintGate(
                    active = isFingerprintGateActive,
                    onUnlocked = { unlock() }
                )
            }
        }
    }

    companion object {
        private const val KEY_LOCKED = "locked"

        // Resets whenever Android starts a new process for the app
        private var unlockedInThisProcess = false
    }
}