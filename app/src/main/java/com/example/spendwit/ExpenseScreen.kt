package com.example.spendwit

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToLong

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun oneMonthFromTodayMillis(): Long {
    val zone = java.time.ZoneId.systemDefault()
    return java.time.LocalDate.now().plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
}

@Composable
fun AddExpenseScreen(
    onBack: () -> Unit,
    viewModel: ExpenseViewModel = viewModel()
) {
    val expenseCategories by viewModel.expenseCategories.collectAsState()
    AddTransactionScreen(
        headerTitle = "Add Expense",
        nameLabel = "Expense Name",
        categoryOptions = expenseCategories,
        buttonText = "Add Expense",
        addedMessage = "Expense added",
        showRecurring = true,
        recurringTitle = "Recurring Expense",
        recurringSubtitle = "Auto-apply between selected dates",
        showDayPicker = true,
        enableBillScan = true,
        onBack = onBack
    ) { name, category, cents, date, note, isRecurring, recStart, recEnd, recDays ->
        viewModel.addExpense(name, category, cents, date, note, isRecurring, recStart, recEnd, recDays)
    }
}

@Composable
fun AddIncomeScreen(
    onBack: () -> Unit,
    viewModel: ExpenseViewModel = viewModel()
) {
    val incomeCategories by viewModel.incomeCategories.collectAsState()
    AddTransactionScreen(
        headerTitle = "Add Income",
        nameLabel = "Income Name",
        categoryOptions = incomeCategories,
        buttonText = "Add Income",
        addedMessage = "Income added",
        showRecurring = true,
        recurringTitle = "Recurring Income",
        recurringSubtitle = "Auto-apply between selected dates",
        showDayPicker = false,
        onBack = onBack
    ) { name, category, cents, date, note, isRecurring, recStart, recEnd, _ ->
        viewModel.addIncome(name, category, cents, date, note, isRecurring, recStart, recEnd)
    }
}

class BudgetRowState(
    val id: String = java.util.UUID.randomUUID().toString(),
    category: String = "",
    limitAmount: String = ""
) {
    var category by mutableStateOf(category)
    var limitAmount by mutableStateOf(limitAmount)
}

@Composable
fun SetBudgetScreen(
    onBack: () -> Unit,
    viewModel: ExpenseViewModel = viewModel()
) {
    var targetYearMonth by rememberSaveable { mutableStateOf(java.time.YearMonth.now().toString()) }
    val currentYM = remember(targetYearMonth) {
        runCatching { java.time.YearMonth.parse(targetYearMonth) }.getOrDefault(java.time.YearMonth.now())
    }
    val targetMonthLabel = remember(currentYM) {
        currentYM.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.getDefault()))
    }

    val maxYearMonth = remember { java.time.YearMonth.now().plusMonths(1) }

    var isRecurring by rememberSaveable { mutableStateOf(false) }
    var recurringStartDateMillis by rememberSaveable { mutableLongStateOf(todayMillis()) }
    var recurringEndDateMillis by rememberSaveable { mutableLongStateOf(oneMonthFromTodayMillis()) }

    val budgetRows = remember { mutableStateListOf<BudgetRowState>() }

    val existingBudgets by viewModel.budgets.collectAsState()
    val expenseCategories by viewModel.expenseCategories.collectAsState()
    val zone = java.time.ZoneId.systemDefault()
    val monthStartMillis = currentYM.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

    LaunchedEffect(existingBudgets, monthStartMillis) {
        val activeBudgets = existingBudgets.filter { !it.deleted && it.monthStartMillis == monthStartMillis }
        budgetRows.clear()
        if (activeBudgets.isNotEmpty()) {
            activeBudgets.forEach { b ->
                budgetRows.add(
                    BudgetRowState(
                        category = b.category,
                        limitAmount = if (b.limitCents > 0) (b.limitCents / 100.0).toString() else ""
                    )
                )
            }
            val recurringSample = activeBudgets.firstOrNull { it.isRecurring }
            if (recurringSample != null) {
                isRecurring = true
                recurringStartDateMillis = recurringSample.recurringStartDateMillis ?: monthStartMillis
                recurringEndDateMillis = recurringSample.recurringEndDateMillis ?: oneMonthFromTodayMillis()
            } else {
                isRecurring = false
            }
        } else {
            budgetRows.add(BudgetRowState(category = expenseCategories.firstOrNull() ?: ""))
            isRecurring = false
            recurringStartDateMillis = monthStartMillis
            recurringEndDateMillis = oneMonthFromTodayMillis()
        }
    }

    var addedCount by remember { mutableStateOf<Int?>(null) }

    val validRows = budgetRows.filter { row ->
        val limitVal = row.limitAmount.toDoubleOrNull()
        row.category.isNotBlank() && limitVal != null && limitVal > 0
    }
    val canSave = validRows.isNotEmpty()

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ScreenHeader(
                title = "SpendWit",
                subtitle = "Track smart. Spend wiser.",
                onBack = onBack
            )

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Set Category Budgets",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Set budget limits for one or more categories.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                "Target Month",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TactileIconButton(onClick = {
                                    targetYearMonth = currentYM.minusMonths(1).toString()
                                }) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                        contentDescription = "Previous Month"
                                    )
                                }
                                Text(
                                    targetMonthLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                TactileIconButton(
                                    onClick = {
                                        if (currentYM < maxYearMonth) {
                                            targetYearMonth = currentYM.plusMonths(1).toString()
                                        }
                                    },
                                    enabled = currentYM < maxYearMonth
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = "Next Month"
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    Text(
                        "Category Budgets",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(8.dp))

                    budgetRows.forEachIndexed { index, row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DropdownField(
                                label = "Category",
                                options = expenseCategories,
                                selected = row.category,
                                onSelected = { row.category = it },
                                modifier = Modifier.weight(1.2f)
                            )

                            OutlinedTextField(
                                value = row.limitAmount,
                                onValueChange = { text ->
                                    if (text.matches(amountPattern)) {
                                        row.limitAmount = text
                                    }
                                },
                                label = { RequiredLabel("Limit") },
                                prefix = { Text("₹") },
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal
                                ),
                                singleLine = true,
                                colors = fieldColors(),
                                modifier = Modifier.weight(1f)
                            )

                            if (budgetRows.size > 1) {
                                TactileIconButton(
                                    onClick = { budgetRows.removeAt(index) },
                                    modifier = Modifier.padding(top = 8.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = "Remove Category",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    TactileOutlinedButton(
                        onClick = {
                            val unused = expenseCategories.firstOrNull { cat ->
                                budgetRows.none { it.category == cat }
                            } ?: expenseCategories.firstOrNull() ?: ""
                            budgetRows.add(BudgetRowState(category = unused))
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Category")
                    }

                    Spacer(Modifier.height(16.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Recurring Budget",
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text(
                                        "Automatically continue these limits between dates",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = isRecurring,
                                    onCheckedChange = { isRecurring = it },
                                    colors = appSwitchColors()
                                )
                            }

                            SpendWitAnimatedVisibility(visible = isRecurring) {
                                Column {
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        DateField(
                                            dateMillis = recurringStartDateMillis,
                                            onDateSelected = { recurringStartDateMillis = it },
                                            label = "Start Date",
                                            modifier = Modifier.weight(1f)
                                        )
                                        DateField(
                                            dateMillis = recurringEndDateMillis,
                                            onDateSelected = { recurringEndDateMillis = it },
                                            label = "End Date",
                                            allowFutureDates = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))

                    TactileButton(
                        onClick = {
                            var count = 0
                            validRows.forEach { row ->
                                val limitVal = row.limitAmount.toDoubleOrNull() ?: 0.0
                                val limitCents = (limitVal * 100).roundToLong()
                                viewModel.setBudget(
                                    category = row.category,
                                    limitCents = limitCents,
                                    monthStartMillis = monthStartMillis,
                                    isRecurring = isRecurring,
                                    recurringStartDateMillis = if (isRecurring) recurringStartDateMillis else null,
                                    recurringEndDateMillis = if (isRecurring) recurringEndDateMillis else null
                                )
                                count++
                            }
                            addedCount = count
                        },
                        enabled = canSave,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Text(
                            if (validRows.size <= 1) "Save Budget"
                            else "Save ${validRows.size} Budgets",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    addedCount?.let { count ->
        AlertDialog(
            onDismissRequest = { addedCount = null },
            icon = {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            },
            title = {
                Text("Budgets Saved", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            },
            text = {
                Text(
                    "$count category budget limit${if (count > 1) "s" else ""} saved for $targetMonthLabel.",
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TactileTextButton(onClick = {
                    addedCount = null
                    onBack()
                }) { Text("OK") }
            }
        )
    }
}

@Composable
fun AddTransactionScreen(
    headerTitle: String,
    nameLabel: String,
    categoryOptions: List<String>,
    buttonText: String,
    addedMessage: String,
    showRecurring: Boolean = false,
    recurringTitle: String = "Recurring Expense",
    recurringSubtitle: String = "Auto-apply between selected dates",
    showDayPicker: Boolean = false,
    enableBillScan: Boolean = false,
    onBack: () -> Unit,
    onSave: (
        name: String,
        category: String,
        amountCents: Long,
        dateMillis: Long,
        note: String,
        isRecurring: Boolean,
        recurringStartDateMillis: Long?,
        recurringEndDateMillis: Long?,
        recurringDays: String
    ) -> Unit
) {
    // rememberSaveable keeps half-filled text if you leave this page and come back
    var name by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var customCategory by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var dateMillis by rememberSaveable { mutableLongStateOf(todayMillis()) }
    var note by rememberSaveable { mutableStateOf("") }

    var isRecurring by rememberSaveable { mutableStateOf(false) }
    var recurringDays by rememberSaveable { mutableStateOf("") }
    var recurringStartDateMillis by rememberSaveable { mutableLongStateOf(todayMillis()) }
    var recurringEndDateMillis by rememberSaveable { mutableLongStateOf(oneMonthFromTodayMillis()) }

    // What was just added (null = no pop-up showing)
    var addedSummary by remember { mutableStateOf<Pair<String, Long>?>(null) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isScanning by remember { mutableStateOf(false) }
    var scanNotice by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    val processScannedUri: (Uri) -> Unit = { uri ->
        scope.launch {
            isScanning = true
            scanNotice = null
            BillScanner.scanFromUri(context, uri)
                .onSuccess { scanned ->
                    scanned.name?.let { name = it }
                    scanned.category?.takeIf { it in categoryOptions }?.let { category = it }
                    scanned.amountText?.let { amount = it }
                    scanned.dateMillis?.let { dateMillis = it }
                    scanned.note?.let { note = it }

                    scanNotice = if (scanned.hasAnyField) {
                        "Bill scanned — review the filled details below." to false
                    } else {
                        "Couldn't read bill details clearly. Please enter manually." to true
                    }
                }
                .onFailure {
                    scanNotice = "Couldn't read the bill image. Please try again." to true
                }
            isScanning = false
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            processScannedUri(uri)
        }
    }

    val documentScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val imageUri = scanResult?.pages?.firstOrNull()?.imageUri
            if (imageUri != null) {
                processScannedUri(imageUri)
            } else {
                scanNotice = "No bill image captured. Please try again." to true
            }
        }
    }

    val startBillScan: () -> Unit = {
        val activity = context.findActivity()
        if (activity == null) {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } else {
            val options = GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(1)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_BASE)
                .build()
            GmsDocumentScanning.getClient(options)
                .getStartScanIntent(activity)
                .addOnSuccessListener { intentSender ->
                    documentScannerLauncher.launch(
                        IntentSenderRequest.Builder(intentSender).build()
                    )
                }
                .addOnFailureListener {
                    // Fallback to system photo picker if Document Scanner is unavailable
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
        }
    }

    val amountValue = amount.toDoubleOrNull()
    val canAdd = name.isNotBlank() && category.isNotBlank() &&
            amountValue != null && amountValue > 0

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ScreenHeader(
                title = "SpendWit",
                subtitle = "Track smart. Spend wiser.",
                onBack = onBack
            )

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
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
                        Text(
                            headerTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (enableBillScan) {
                            TactileFilledTonalButton(
                                onClick = startBillScan,
                                enabled = !isScanning,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_scan_bill),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Scan Bill", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    if (isScanning) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "Reading bill details...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    } else {
                        scanNotice?.let { (message, isError) ->
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = if (isError) MaterialTheme.colorScheme.errorContainer
                                else MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isError) MaterialTheme.colorScheme.onErrorContainer
                                        else MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TactileIconButton(
                                        onClick = { scanNotice = null },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = "Dismiss",
                                            modifier = Modifier.size(16.dp),
                                            tint = if (isError) MaterialTheme.colorScheme.onErrorContainer
                                            else MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    TransactionFields(
                        nameLabel = nameLabel,
                        name = name,
                        onNameChange = { name = it },
                        categoryOptions = categoryOptions,
                        category = category,
                        onCategoryChange = {
                            category = it
                            if (!Categories.isOther(it)) customCategory = ""
                        },
                        customCategory = customCategory,
                        onCustomCategoryChange = { customCategory = it },
                        showCustomCategoryField = true,
                        amount = amount,
                        onAmountChange = { amount = it },
                        dateMillis = dateMillis,
                        onDateChange = { dateMillis = it },
                        note = note,
                        onNoteChange = { note = it },
                        showRecurring = showRecurring,
                        recurringTitle = recurringTitle,
                        recurringSubtitle = recurringSubtitle,
                        showDayPicker = showDayPicker,
                        isRecurring = isRecurring,
                        onRecurringChange = { isRecurring = it },
                        recurringDays = recurringDays,
                        onRecurringDaysChange = { recurringDays = it },
                        recurringStartDateMillis = recurringStartDateMillis,
                        onRecurringStartDateChange = { recurringStartDateMillis = it },
                        recurringEndDateMillis = recurringEndDateMillis,
                        onRecurringEndDateChange = { recurringEndDateMillis = it }
                    )
                    Spacer(Modifier.height(16.dp))

                    TactileButton(
                        onClick = {
                            val cents = (amountValue!! * 100).roundToLong()
                            val finalCategory = Categories.resolveCategory(
                                selected = category,
                                customInput = customCategory,
                                existingOptions = categoryOptions
                            )
                            onSave(
                                name.trim(),
                                finalCategory,
                                cents,
                                dateMillis,
                                note.trim(),
                                isRecurring,
                                if (isRecurring) recurringStartDateMillis else null,
                                if (isRecurring) recurringEndDateMillis else null,
                                if (isRecurring && showDayPicker) recurringDays else ""
                            )
                            addedSummary = name.trim() to cents
                            name = ""; category = ""; customCategory = ""; amount = ""
                            note = ""; dateMillis = todayMillis()
                            isRecurring = false
                            recurringDays = ""
                            recurringStartDateMillis = todayMillis()
                            recurringEndDateMillis = oneMonthFromTodayMillis()
                            scanNotice = null
                        },
                        enabled = canAdd,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Text(buttonText, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    addedSummary?.let { (addedName, addedCents) ->
        AddedPopup(
            title = addedMessage,
            name = addedName,
            amountCents = addedCents,
            onDismiss = { addedSummary = null }
        )
    }
}

@Composable
fun AddedPopup(
    title: String,
    name: String,
    amountCents: Long,
    onDismiss: () -> Unit
) {
    // Closes by itself after two seconds
    LaunchedEffect(Unit) {
        delay(2000)
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(30.dp)
                )
            }
        },
        title = {
            Text(title, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        },
        text = {
            Text(
                "\"$name\" · ${formatMoney(amountCents)}",
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TactileTextButton(onClick = onDismiss) { Text("OK") }
        }
    )
}

@Composable
fun EditTransactionDialog(
    title: String,
    nameLabel: String,
    categoryOptions: List<String>,
    initialName: String,
    initialCategory: String,
    initialAmountCents: Long,
    initialDateMillis: Long,
    initialNote: String,
    showRecurring: Boolean = false,
    recurringTitle: String = "Recurring Expense",
    recurringSubtitle: String = "Auto-apply between selected dates",
    showDayPicker: Boolean = false,
    initialIsRecurring: Boolean = false,
    initialRecurringDays: String = "",
    initialRecurringStartDateMillis: Long? = null,
    initialRecurringEndDateMillis: Long? = null,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        category: String,
        amountCents: Long,
        dateMillis: Long,
        note: String,
        isRecurring: Boolean,
        recurringStartDateMillis: Long?,
        recurringEndDateMillis: Long?,
        recurringDays: String
    ) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var category by remember { mutableStateOf(initialCategory) }
    var customCategory by remember { mutableStateOf("") }
    val effectiveCategoryOptions = remember(categoryOptions, initialCategory) {
        if (initialCategory.isBlank() || categoryOptions.any { it.equals(initialCategory, ignoreCase = true) }) {
            categoryOptions
        } else {
            Categories.mergeWithCustom(categoryOptions, listOf(initialCategory))
        }
    }
    var amount by remember {
        mutableStateOf(String.format(Locale.US, "%.2f", initialAmountCents / 100.0))
    }
    var dateMillis by remember { mutableLongStateOf(initialDateMillis) }
    var note by remember { mutableStateOf(initialNote) }

    var isRecurring by remember { mutableStateOf(initialIsRecurring) }
    var recurringDays by remember { mutableStateOf(initialRecurringDays) }
    var recurringStartDateMillis by remember {
        mutableLongStateOf(initialRecurringStartDateMillis ?: initialDateMillis)
    }
    var recurringEndDateMillis by remember {
        mutableLongStateOf(initialRecurringEndDateMillis ?: oneMonthFromTodayMillis())
    }

    val amountValue = amount.toDoubleOrNull()
    val canSave = name.isNotBlank() && category.isNotBlank() &&
            amountValue != null && amountValue > 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                TransactionFields(
                    nameLabel = nameLabel,
                    name = name,
                    onNameChange = { name = it },
                    categoryOptions = effectiveCategoryOptions,
                    category = category,
                    onCategoryChange = {
                        category = it
                        if (!Categories.isOther(it)) customCategory = ""
                    },
                    customCategory = customCategory,
                    onCustomCategoryChange = { customCategory = it },
                    showCustomCategoryField = true,
                    amount = amount,
                    onAmountChange = { amount = it },
                    dateMillis = dateMillis,
                    onDateChange = { dateMillis = it },
                    note = note,
                    onNoteChange = { note = it },
                    showRecurring = showRecurring,
                    recurringTitle = recurringTitle,
                    recurringSubtitle = recurringSubtitle,
                    showDayPicker = showDayPicker,
                    isRecurring = isRecurring,
                    onRecurringChange = { isRecurring = it },
                    recurringDays = recurringDays,
                    onRecurringDaysChange = { recurringDays = it },
                    recurringStartDateMillis = recurringStartDateMillis,
                    onRecurringStartDateChange = { recurringStartDateMillis = it },
                    recurringEndDateMillis = recurringEndDateMillis,
                    onRecurringEndDateChange = { recurringEndDateMillis = it }
                )
            }
        },
        confirmButton = {
            TactileTextButton(
                onClick = {
                    val finalCategory = Categories.resolveCategory(
                        selected = category,
                        customInput = customCategory,
                        existingOptions = effectiveCategoryOptions
                    )
                    onSave(
                        name.trim(),
                        finalCategory,
                        (amountValue!! * 100).roundToLong(),
                        dateMillis,
                        note.trim(),
                        isRecurring,
                        if (isRecurring) recurringStartDateMillis else null,
                        if (isRecurring) recurringEndDateMillis else null,
                        if (isRecurring && showDayPicker) recurringDays else ""
                    )
                },
                enabled = canSave
            ) { Text("Save") }
        },
        dismissButton = {
            TactileTextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
