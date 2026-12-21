package com.example.spendwit

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------
// 1. What's New Screen
// ---------------------------------------------------------------------------

data class ReleaseNote(
    val version: String,
    val date: String,
    val isLatest: Boolean = false,
    val highlights: List<String>
)

private val sampleReleases = listOf(
    ReleaseNote(
        version = "v3.1",
        date = "December 20, 2026",
        isLatest = true,
        highlights = listOf(
            "Custom Categories: Select 'Other' when adding or editing an expense or income to enter your own custom category. Custom categories are saved privately to your account and appear in your dropdowns, filters, and budget limits.",
            "Smarter Name-Only Registration: Improved name validation (3–40 valid characters, blocking gibberish or repeated letters) and a short escalating cooldown after repeated local sign-out and re-registration attempts."
        )
    ),
    ReleaseNote(
        version = "v3.0",
        date = "December 14, 2026",
        isLatest = false,
        highlights = listOf(
            "Offline Bill Scanning: Scan receipts with your camera or import a bill photo in Add Expense to automatically pre-fill the merchant name, amount, date, category, and bill reference using on-device text recognition.",
            "Cloud Privacy Clarity: Updated Help & Feedback and App Info to clearly describe Google Cloud Firestore encryption in transit and at rest."
        )
    ),
    ReleaseNote(
        version = "v2.2.0",
        date = "December 14, 2026",
        isLatest = false,
        highlights = listOf(
            "Family Insights: New Personal and Family dropdown under Insights in the menu to view combined spending, income, and savings across all approved family members.",
            "Family Sharing & Approvals: Add family members by Google email with automatic name lookup, approval requests, and cross-member viewing of expenses, incomes, and budgets.",
            "Day-wise & Date-Range Recurring: Schedule recurring expenses for specific weekdays (M–S) with start and end dates, and set date ranges for recurring incomes and budgets.",
            "Registration & Profile Polish: Minimum 3-character registration name, preserving your custom name when linking Google later, and clearer off-state toggles.",
            "Startup Notification Check & Refreshed Icon: Prompts for notification permission on launch if not yet granted, with a refreshed green notification icon."
        )
    ),
    ReleaseNote(
        version = "v2.1.0",
        date = "December 7, 2026",
        isLatest = false,
        highlights = listOf(
            "Dual Registration Methods: Register via Name-only for local phone storage or Google for cloud backup.",
            "Google Budget Backup: Budget limits and notifications are now fully backed up to Google Cloud alongside expenses and incomes.",
            "On-Demand Cloud Sync: Local users can link a Google account anytime in Settings to turn on Cloud Backup.",
            "Budget Planning Boundaries: Restricted forward budget creation and navigation up to current month + 1.",
            "Default Hourly Reminders: Expense reminders are now enabled by default with a 1-hour repeat option.",
            "Universal Feedback Support: Fixed feedback email intent compatibility across all Android email clients (Gmail, Outlook, Yahoo, etc.)."
        )
    ),
    ReleaseNote(
        version = "v2.0.0",
        date = "November 15, 2026",
        isLatest = false,
        highlights = listOf(
            "Category Budgets & Threshold Alerts: Set monthly category limits with recurring options and receive alert notifications at 50%, 75%, 90%, and 100% thresholds.",
            "Reminder Notifications: Customizable notification reminders with active hours settings.",
            "Recurring Expenses: Auto-deduct recurring expenses between start and end dates.",
            "Range Insights & All-Time Savings: Flexible range picker (2, 3, 6 months or custom range) and 'Total Saved Since You Joined' card."
        )
    )
)

@Composable
fun WhatsNewScreen(
    onMenu: () -> Unit
) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ScreenHeader(
                title = "What's New",
                subtitle = "Latest updates & release notes",
                onMenu = onMenu
            )

            sampleReleases.forEachIndexed { index, release ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .staggeredEntrance(index = index, key = release.version),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    release.version,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (release.isLatest) {
                                    Spacer(Modifier.width(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            "Latest",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            Text(
                                release.date,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(12.dp))

                        release.highlights.forEach { bullet ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    "• ",
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    bullet,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 2. Help & Feedback Screen
// ---------------------------------------------------------------------------

data class FaqItem(val question: String, val answer: String)

private val faqList = listOf(
    FaqItem(
        "How do Cloud Backups work?",
        "When signed in with Google, backups run automatically a few seconds after each change. Your data is encrypted in transit and at rest via Google Cloud Firestore and restricted to your account."
    ),
    FaqItem(
        "How do Recurring Expenses work?",
        "Toggle the 'Recurring Expense' switch when adding an expense and select a start and end date. SpendWit will automatically include it in your monthly calculations and deduct it from your balance during those months."
    ),
    FaqItem(
        "How does App Security (Fingerprint) work?",
        "You can turn on App Security in Settings or Profile. Once enabled, SpendWit requires biometric authentication whenever the app is opened."
    ),
    FaqItem(
        "How do Savings & Investments affect Net Saved?",
        "Expenses logged under 'Savings & Investments' or 'Investments' categories are treated as saved money rather than pure spending, preserving your Net Saved total."
    ),
    FaqItem(
        "How do I delete my account or data?",
        "Navigate to Settings > Account > Delete Account. This permanently removes all your cloud backups and local data."
    )
)

@Composable
fun HelpFeedbackScreen(
    onMenu: () -> Unit
) {
    val context = LocalContext.current

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ScreenHeader(
                title = "Help & Feedback",
                subtitle = "Frequently asked questions & support",
                onMenu = onMenu
            )

            // Feedback Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .staggeredEntrance(index = 0, key = "feedback_card"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                "Have a question or suggestion?",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "We'd love to hear from you!",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    TactileButton(
                        onClick = {
                            val appVersion = runCatching {
                                context.packageManager.getPackageInfo(context.packageName, 0).versionName
                            }.getOrNull() ?: "2.0.0"

                            val subject = "SpendWit Feedback ($appVersion)"
                            val body = "App Version: $appVersion\n" +
                                    "Android Version: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                                    "Device: ${Build.MANUFACTURER} ${Build.MODEL}\n\n" +
                                    "Write your feedback or question below:\n"

                            val mailtoUri = Uri.parse(
                                "mailto:elegidoporeldios@outlook.com" +
                                        "?subject=" + Uri.encode(subject) +
                                        "&body=" + Uri.encode(body)
                            )

                            val intent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
                                putExtra(Intent.EXTRA_EMAIL, arrayOf("elegidoporeldios@outlook.com"))
                                putExtra(Intent.EXTRA_SUBJECT, subject)
                                putExtra(Intent.EXTRA_TEXT, body)
                            }
                            runCatching { context.startActivity(Intent.createChooser(intent, "Send Email")) }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text("Send Feedback", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // FAQs Section
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .staggeredEntrance(index = 1, key = "faq_card"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Frequently Asked Questions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(12.dp))

                    faqList.forEachIndexed { index, faq ->
                        FaqExpandableRow(faq = faq)
                        if (index < faqList.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 8.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FaqExpandableRow(faq: FaqItem) {
    var expanded by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = easeOutTween(MOTION_DURATION_SHORT),
        label = "faqArrowRotation"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interactionSource, pressedScale = 0.985f)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple()
            ) { expanded = !expanded }
            .padding(vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                faq.question,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.rotate(arrowRotation)
            )
        }
        SpendWitAnimatedVisibility(visible = expanded) {
            Column {
                Spacer(Modifier.height(6.dp))
                Text(
                    faq.answer,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 3. App Info Screen
// ---------------------------------------------------------------------------

@Composable
fun AppInfoScreen(
    onMenu: () -> Unit
) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ScreenHeader(
                title = "App Info",
                subtitle = "About SpendWit",
                onMenu = onMenu
            )

            // Header Card with Logo
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .staggeredEntrance(index = 0, key = "app_info_logo"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "SW",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "SpendWit",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Track smart. Spend wiser.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    val context = LocalContext.current
                    val appVersionText = remember(context) {
                        runCatching {
                            "Version ${context.packageManager.getPackageInfo(context.packageName, 0).versionName}"
                        }.getOrDefault("Version 2.0.0")
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            appVersionText,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Info Sections Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .staggeredEntrance(index = 1, key = "app_info_details"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Information",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(12.dp))

                    InfoRow(label = "Category", value = "Personal Finance")
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    InfoRow(label = "Security", value = "Biometric & Cloud Sync")
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    InfoRow(label = "Privacy", value = "Protected & Private")
                }
            }

            // Privacy Guarantee
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .staggeredEntrance(index = 2, key = "app_info_privacy"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(
                            "Your Privacy Comes First",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "SpendWit never sells or shares your personal financial data. Your records belong strictly to you.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}
