package com.example.spendwit

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.spendwit.data.Expense
import com.example.spendwit.data.FamilyMember
import com.example.spendwit.data.Income
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

private val chartColors = listOf(
    Color(0xFF115E59), Color(0xFF2DD4BF), Color(0xFFF59E0B), Color(0xFF6366F1),
    Color(0xFFEC4899), Color(0xFF84CC16), Color(0xFF0EA5E9), Color(0xFFF97316),
    Color(0xFF8B5CF6), Color(0xFF64748B)
)

private val IncomeLineColor = Color(0xFF6366F1)

private val chartLeftPad: Dp = 46.dp
private val chartRightPad: Dp = 8.dp

enum class InsightsScope(val label: String) {
    PERSONAL("Personal"),
    FAMILY("Family")
}

enum class InsightsMode(val label: String) {
    MONTHLY("Monthly"),
    YEARLY("Yearly"),
    RANGE("Range")
}

private enum class InsightsExportFormat(
    val shortName: String,
    val mimeType: String,
    val noAppMessage: String,
) {
    PDF("PDF", "application/pdf", "No PDF viewer app found"),
    EXCEL("Excel", EXCEL_MIME_TYPE, "No spreadsheet app found"),
}

enum class RangePreset(val label: String) {
    LAST_2_MONTHS("Last 2 Months"),
    LAST_3_MONTHS("Last 3 Months"),
    LAST_6_MONTHS("Last 6 Months"),
    THIS_YEAR("This Year"),
    CUSTOM("Custom")
}

@Composable
fun InsightsScreen(
    scope: InsightsScope = InsightsScope.PERSONAL,
    onMenu: () -> Unit,
    viewModel: ExpenseViewModel = viewModel()
) {
    val personalExpenses by viewModel.expenses.collectAsState()
    val personalIncomes by viewModel.incomes.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val familyMembers by viewModel.familyMembers.collectAsState()
    val familyDataState by viewModel.familyInsightsData.collectAsState()

    val approvedMemberKey = remember(familyMembers, currentUser?.uid) {
        val ids = familyMembers
            .filter { !it.deleted && it.status == FamilyMember.STATUS_APPROVED }
            .map { "${it.id}:${it.linkedUid}:${it.name}" }
            .sorted()
            .joinToString("|")
        "${currentUser?.uid.orEmpty()}#$ids"
    }

    LaunchedEffect(scope, approvedMemberKey) {
        if (scope == InsightsScope.FAMILY) {
            viewModel.loadFamilyInsightsData(force = false, memberKey = approvedMemberKey)
        }
    }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var mode by rememberSaveable(scope) { mutableStateOf(InsightsMode.MONTHLY) }
    var monthOffset by rememberSaveable(scope) { mutableIntStateOf(0) }
    var yearOffset by rememberSaveable(scope) { mutableIntStateOf(0) }
    var rangePreset by rememberSaveable(scope) { mutableStateOf(RangePreset.LAST_2_MONTHS) }
    val currentYM = YearMonth.now()
    var customStartYM by rememberSaveable(scope) {
        mutableStateOf(currentYM.minusMonths(1).toString())
    }
    var customEndYM by rememberSaveable(scope) {
        mutableStateOf(currentYM.toString())
    }

    var exportingFormat by remember { mutableStateOf<InsightsExportFormat?>(null) }
    var pendingExportRequest by remember { mutableStateOf<InsightsPdfRequest?>(null) }

    val handleExportResult: (android.net.Uri?, InsightsExportFormat) -> Unit = { uri, format ->
        val request = pendingExportRequest
        pendingExportRequest = null
        if (uri != null && request != null) {
            coroutineScope.launch {
                exportingFormat = format
                val result = when (format) {
                    InsightsExportFormat.PDF -> exportInsightsPdf(context, uri, request)
                    InsightsExportFormat.EXCEL -> exportInsightsExcel(context, uri, request)
                }
                exportingFormat = null
                if (result.isSuccess) {
                    val action = snackbarHostState.showSnackbar(
                        message = "${format.shortName} saved successfully",
                        actionLabel = "Open",
                        duration = SnackbarDuration.Long
                    )
                    if (action == SnackbarResult.ActionPerformed) {
                        val openIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, format.mimeType)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching { context.startActivity(openIntent) }.onFailure {
                            snackbarHostState.showSnackbar(format.noAppMessage)
                        }
                    }
                } else {
                    snackbarHostState.showSnackbar("Couldn't save ${format.shortName}. Please try again.")
                }
            }
        }
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(InsightsExportFormat.PDF.mimeType)
    ) { uri -> handleExportResult(uri, InsightsExportFormat.PDF) }

    val excelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(InsightsExportFormat.EXCEL.mimeType)
    ) { uri -> handleExportResult(uri, InsightsExportFormat.EXCEL) }

    val startExport: (InsightsExportFormat, List<Expense>, List<Income>, List<String>) -> Unit = { format, expList, incList, members ->
        val (rangeStart, rangeEnd) = when (rangePreset) {
            RangePreset.LAST_2_MONTHS -> currentYM.minusMonths(1) to currentYM
            RangePreset.LAST_3_MONTHS -> currentYM.minusMonths(2) to currentYM
            RangePreset.LAST_6_MONTHS -> currentYM.minusMonths(5) to currentYM
            RangePreset.THIS_YEAR -> YearMonth.of(currentYM.year, 1) to currentYM
            RangePreset.CUSTOM -> {
                val s = runCatching { YearMonth.parse(customStartYM) }.getOrDefault(currentYM.minusMonths(1))
                val e = runCatching { YearMonth.parse(customEndYM) }.getOrDefault(currentYM)
                if (s.isAfter(e)) e to s else s to e
            }
        }
        val periodLabel = when (mode) {
            InsightsMode.MONTHLY -> YearMonth.now()
                .plusMonths(monthOffset.toLong())
                .format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
            InsightsMode.YEARLY -> (LocalDate.now().year + yearOffset).toString()
            InsightsMode.RANGE -> {
                val fmt = DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())
                "${rangeStart.format(fmt)} – ${rangeEnd.format(fmt)}"
            }
        }
        val request = InsightsPdfRequest(
            scope = scope,
            mode = mode,
            periodLabel = periodLabel,
            memberNames = members,
            expenses = expList,
            incomes = incList,
            monthOffset = monthOffset,
            yearOffset = yearOffset,
            startYM = rangeStart,
            endYM = rangeEnd,
        )
        pendingExportRequest = request
        when (format) {
            InsightsExportFormat.PDF -> pdfLauncher.launch(request.suggestedFileName())
            InsightsExportFormat.EXCEL -> excelLauncher.launch(request.suggestedExcelFileName())
        }
    }

    val subtitle = when {
        scope == InsightsScope.PERSONAL -> "Where your money goes"
        familyDataState is FamilyInsightsDataState.Ready -> {
            val names = (familyDataState as FamilyInsightsDataState.Ready).memberNames
            if (names.isEmpty()) "All family members"
            else "Family · ${names.joinToString(", ")}"
        }
        else -> "Combined insights across all family members"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ScreenHeader(
                title = if (scope == InsightsScope.PERSONAL) "Personal Insights" else "Family Insights",
                subtitle = subtitle,
                onMenu = onMenu,
                trailing = {
                    if (scope == InsightsScope.FAMILY) {
                        TactileIconButton(
                            onClick = {
                                viewModel.loadFamilyInsightsData(
                                    force = true,
                                    memberKey = approvedMemberKey
                                )
                            }
                        ) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "Refresh family insights",
                                tint = Color.White
                            )
                        }
                    }
                }
            )

            when (scope) {
                InsightsScope.PERSONAL -> {
                    InsightsBody(
                        scope = scope,
                        expenses = personalExpenses,
                        incomes = personalIncomes,
                        mode = mode,
                        onModeChange = { mode = it },
                        monthOffset = monthOffset,
                        onMonthOffsetChange = { monthOffset = it },
                        yearOffset = yearOffset,
                        onYearOffsetChange = { yearOffset = it },
                        rangePreset = rangePreset,
                        onRangePresetChange = { rangePreset = it },
                        customStartYM = customStartYM,
                        onCustomStartYMChange = { customStartYM = it },
                        customEndYM = customEndYM,
                        onCustomEndYMChange = { customEndYM = it },
                        exportingFormat = exportingFormat,
                        onDownloadPdf = { startExport(InsightsExportFormat.PDF, personalExpenses, personalIncomes, emptyList()) },
                        onDownloadExcel = { startExport(InsightsExportFormat.EXCEL, personalExpenses, personalIncomes, emptyList()) },
                    )
                }

                InsightsScope.FAMILY -> {
                    when (val state = familyDataState) {
                        FamilyInsightsDataState.Idle,
                        FamilyInsightsDataState.Loading -> {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    CircularProgressIndicator()
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        "Loading family insights...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        is FamilyInsightsDataState.Info -> {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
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
                                    Text(
                                        state.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        state.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(14.dp))
                                    TactileButton(
                                        onClick = {
                                            viewModel.loadFamilyInsightsData(
                                                force = true,
                                                memberKey = approvedMemberKey
                                            )
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text("Refresh")
                                    }
                                }
                            }
                        }

                        is FamilyInsightsDataState.Ready -> {
                            InsightsBody(
                                scope = scope,
                                expenses = state.expenses,
                                incomes = state.incomes,
                                mode = mode,
                                onModeChange = { mode = it },
                                monthOffset = monthOffset,
                                onMonthOffsetChange = { monthOffset = it },
                                yearOffset = yearOffset,
                                onYearOffsetChange = { yearOffset = it },
                                rangePreset = rangePreset,
                                onRangePresetChange = { rangePreset = it },
                                customStartYM = customStartYM,
                                onCustomStartYMChange = { customStartYM = it },
                                customEndYM = customEndYM,
                                onCustomEndYMChange = { customEndYM = it },
                                exportingFormat = exportingFormat,
                                onDownloadPdf = { startExport(InsightsExportFormat.PDF, state.expenses, state.incomes, state.memberNames) },
                                onDownloadExcel = { startExport(InsightsExportFormat.EXCEL, state.expenses, state.incomes, state.memberNames) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InsightsBody(
    scope: InsightsScope,
    expenses: List<Expense>,
    incomes: List<Income>,
    mode: InsightsMode,
    onModeChange: (InsightsMode) -> Unit,
    monthOffset: Int,
    onMonthOffsetChange: (Int) -> Unit,
    yearOffset: Int,
    onYearOffsetChange: (Int) -> Unit,
    rangePreset: RangePreset,
    onRangePresetChange: (RangePreset) -> Unit,
    customStartYM: String,
    onCustomStartYMChange: (String) -> Unit,
    customEndYM: String,
    onCustomEndYMChange: (String) -> Unit,
    exportingFormat: InsightsExportFormat?,
    onDownloadPdf: () -> Unit,
    onDownloadExcel: () -> Unit,
) {
    val incomePairs = remember(incomes) {
        incomes.filter { !it.deleted }.map { it.dateMillis to it.amountCents }
    }

    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
        InsightsToggle(selected = mode, onSelect = onModeChange)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        ExportReportButton(
            exportingFormat = exportingFormat,
            onDownloadPdf = onDownloadPdf,
            onDownloadExcel = onDownloadExcel,
        )
    }

    when (mode) {
        InsightsMode.MONTHLY -> MonthlyInsights(
            expenses = expenses,
            monthOffset = monthOffset,
            onOffsetChange = onMonthOffsetChange
        )

        InsightsMode.YEARLY -> YearlyInsights(
            expenses = expenses,
            incomes = incomePairs,
            yearOffset = yearOffset,
            onOffsetChange = onYearOffsetChange
        )

        InsightsMode.RANGE -> RangeInsights(
            expenses = expenses,
            incomes = incomePairs,
            preset = rangePreset,
            onPresetChange = onRangePresetChange,
            customStartYM = customStartYM,
            onCustomStartYMChange = onCustomStartYMChange,
            customEndYM = customEndYM,
            onCustomEndYMChange = onCustomEndYMChange,
        )
    }

    AllTimeSavingsCard(
        scope = scope,
        expenses = expenses,
        incomes = incomePairs
    )
}

@Composable
private fun InsightsToggle(
    selected: InsightsMode,
    onSelect: (InsightsMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp)
    ) {
        InsightsMode.entries.forEach { mode ->
            val isSelected = selected == mode
            val bgColor by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                animationSpec = easeOutTween(MOTION_DURATION_SHORT),
                label = "insightsTabBg"
            )
            val textColor by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = easeOutTween(MOTION_DURATION_SHORT),
                label = "insightsTabFg"
            )
            val tabInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .pressScale(tabInteraction, pressedScale = 0.96f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(bgColor)
                    .clickable(
                        interactionSource = tabInteraction,
                        indication = ripple()
                    ) { onSelect(mode) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    mode.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    color = textColor
                )
            }
        }
    }
}

@Composable
private fun MonthlyInsights(
    expenses: List<Expense>,
    monthOffset: Int,
    onOffsetChange: (Int) -> Unit
) {
    val selectedMonth = remember(monthOffset) {
        YearMonth.now().plusMonths(monthOffset.toLong())
    }
    val monthLabel = remember(selectedMonth) {
        selectedMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
    }
    val monthExpenses = remember(expenses, selectedMonth) {
        val zone = ZoneId.systemDefault()
        val start = selectedMonth.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = selectedMonth.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        expenses.filter { !it.deleted && it.dateMillis in start until end }
    }

    CategoryCards(
        expenses = monthExpenses,
        emptyText = "No expenses in $monthLabel.",
        periodWord = "month's"
    ) {
        MonthSwitcher(
            label = monthLabel,
            canGoNext = monthOffset < 0,
            onPrevious = { onOffsetChange(monthOffset - 1) },
            onNext = { if (monthOffset < 0) onOffsetChange(monthOffset + 1) },
            onJumpToCurrent = { onOffsetChange(0) }
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun YearlyInsights(
    expenses: List<Expense>,
    incomes: List<Pair<Long, Long>>,
    yearOffset: Int,
    onOffsetChange: (Int) -> Unit
) {
    val today = LocalDate.now()
    val year = today.year + yearOffset
    val lastIndex = if (year == today.year) today.monthValue - 1 else 11

    val spentByMonth = remember(expenses, year) {
        monthlyTotals(
            expenses.filter { !it.deleted && it.category !in Categories.savingsCategories }
                .map { it.dateMillis to it.amountCents },
            year
        )
    }
    val incomeByMonth = remember(incomes, year) { monthlyTotals(incomes, year) }

    var selected by remember(year, lastIndex) { mutableIntStateOf(lastIndex) }
    val monthNames = remember {
        (1..12).map { Month.of(it).getDisplayName(JTextStyle.SHORT, Locale.getDefault()) }
    }

    val totalSpent = spentByMonth.take(lastIndex + 1).sum()
    val totalIncome = incomeByMonth.take(lastIndex + 1).sum()
    val net = totalIncome - totalSpent

    val zone = ZoneId.systemDefault()
    val earliestExpense = expenses.filter { !it.deleted }.minOfOrNull { it.dateMillis }
    val earliestIncome = incomes.minOfOrNull { it.first }
    val earliestMillis = listOfNotNull(earliestExpense, earliestIncome).minOrNull()

    val activeMonths = remember(year, lastIndex, earliestMillis) {
        if (earliestMillis == null) {
            lastIndex + 1
        } else {
            val date = Instant.ofEpochMilli(earliestMillis).atZone(zone).toLocalDate()
            val startYM = YearMonth.of(date.year, date.month)
            val yearStartYM = YearMonth.of(year, 1)
            val yearEndYM = YearMonth.of(year, lastIndex + 1)
            val effectiveStart = if (startYM.isAfter(yearStartYM)) startYM else yearStartYM
            if (effectiveStart.isAfter(yearEndYM)) 1
            else (yearEndYM.year - effectiveStart.year) * 12 + (yearEndYM.monthValue - effectiveStart.monthValue) + 1
        }
    }

    val avgSpent = totalSpent / maxOf(1, activeMonths)
    val peakIndex = (0..lastIndex)
        .filter { spentByMonth[it] > 0 }
        .maxByOrNull { spentByMonth[it] }
    val savingsRate = if (totalIncome > 0) net * 100.0 / totalIncome else null

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            MonthSwitcher(
                label = year.toString(),
                canGoNext = yearOffset < 0,
                onPrevious = { onOffsetChange(yearOffset - 1) },
                onNext = { if (yearOffset < 0) onOffsetChange(yearOffset + 1) },
                onJumpToCurrent = { onOffsetChange(0) }
            )
            Spacer(Modifier.height(8.dp))

            val sel = selected.coerceIn(0, lastIndex)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "${monthNames[sel]} $year",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Tap or drag on the chart",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "Spent  ${formatMoney(spentByMonth[sel])}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Income  ${formatMoney(incomeByMonth[sel])}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = IncomeLineColor
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            TradingChart(
                spent = spentByMonth,
                income = incomeByMonth,
                lastIndex = lastIndex,
                selected = sel,
                onSelect = { selected = it }
            )

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(MaterialTheme.colorScheme.primary, "Spent")
                Spacer(Modifier.width(20.dp))
                LegendDot(IncomeLineColor, "Income")
            }

            if (totalSpent == 0L && totalIncome == 0L) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "No transactions in $year.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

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
                "$year at a Glance",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(12.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                MeterStat(
                    label = "Total Income",
                    value = formatMoney(totalIncome),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                MeterStat(
                    label = "Total Spent",
                    value = formatMoney(totalSpent),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                MeterStat(
                    label = if (net < 0) "Overspent" else "Net Saved",
                    value = formatMoney(kotlin.math.abs(net)),
                    valueColor = if (net < 0) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                MeterStat(
                    label = "Avg / Month",
                    value = formatMoney(avgSpent),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                MeterStat(
                    label = if (peakIndex != null) "Peak (${monthNames[peakIndex]})" else "Peak Month",
                    value = if (peakIndex != null) formatMoney(spentByMonth[peakIndex]) else "—",
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                MeterStat(
                    label = "Savings Rate",
                    value = savingsRate?.let { String.format(Locale.getDefault(), "%.0f%%", it) } ?: "—",
                    valueColor = if (savingsRate != null && savingsRate < 0)
                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    val yearExpenses = remember(expenses, year) {
        expenses.filter {
            !it.deleted && Instant.ofEpochMilli(it.dateMillis).atZone(zone).toLocalDate().year == year
        }
    }
    CategoryCards(
        expenses = yearExpenses,
        emptyText = "No expenses in $year.",
        periodWord = "year's"
    ) {
        Text(
            "Spending by Category · $year",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun RangeInsights(
    expenses: List<Expense>,
    incomes: List<Pair<Long, Long>>,
    preset: RangePreset,
    onPresetChange: (RangePreset) -> Unit,
    customStartYM: String,
    onCustomStartYMChange: (String) -> Unit,
    customEndYM: String,
    onCustomEndYMChange: (String) -> Unit,
) {
    val currentYM = YearMonth.now()

    val (startYM, endYM) = remember(preset, customStartYM, customEndYM, currentYM) {
        when (preset) {
            RangePreset.LAST_2_MONTHS -> currentYM.minusMonths(1) to currentYM
            RangePreset.LAST_3_MONTHS -> currentYM.minusMonths(2) to currentYM
            RangePreset.LAST_6_MONTHS -> currentYM.minusMonths(5) to currentYM
            RangePreset.THIS_YEAR -> YearMonth.of(currentYM.year, 1) to currentYM
            RangePreset.CUSTOM -> {
                val s = runCatching { YearMonth.parse(customStartYM) }.getOrDefault(currentYM.minusMonths(1))
                val e = runCatching { YearMonth.parse(customEndYM) }.getOrDefault(currentYM)
                if (s.isAfter(e)) e to s else s to e
            }
        }
    }

    val periodLabel = remember(startYM, endYM) {
        val fmt = DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())
        "${startYM.format(fmt)} – ${endYM.format(fmt)}"
    }

    val monthsInRange = remember(startYM, endYM) {
        val list = mutableListOf<YearMonth>()
        var curr = startYM
        while (!curr.isAfter(endYM)) {
            list.add(curr)
            curr = curr.plusMonths(1)
        }
        list
    }

    val zone = ZoneId.systemDefault()
    val rangeStartMillis = remember(startYM) {
        startYM.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }
    val rangeEndMillis = remember(endYM) {
        endYM.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    val rangeExpenses = remember(expenses, rangeStartMillis, rangeEndMillis) {
        expenses.filter { !it.deleted && it.dateMillis in rangeStartMillis until rangeEndMillis }
    }
    val rangeIncomes = remember(incomes, rangeStartMillis, rangeEndMillis) {
        incomes.filter { it.first in rangeStartMillis until rangeEndMillis }
    }

    val totalIncome = remember(rangeIncomes) { rangeIncomes.sumOf { it.second } }
    val (effectiveSpent, totalInvested) = remember(rangeExpenses) {
        var spent = 0L
        var invested = 0L
        rangeExpenses.forEach { e ->
            if (e.category in Categories.savingsCategories) {
                invested += e.amountCents
            } else {
                spent += e.amountCents
            }
        }
        spent to invested
    }

    val netSaved = totalIncome - effectiveSpent
    val savingsRate = if (totalIncome > 0) netSaved * 100.0 / totalIncome else null

    val earliestExpense = expenses.filter { !it.deleted }.minOfOrNull { it.dateMillis }
    val earliestIncome = incomes.minOfOrNull { it.first }
    val earliestMillis = listOfNotNull(earliestExpense, earliestIncome).minOrNull()

    val activeMonthsInRange = remember(startYM, endYM, earliestMillis) {
        if (earliestMillis == null) {
            monthsInRange.size
        } else {
            val date = Instant.ofEpochMilli(earliestMillis).atZone(zone).toLocalDate()
            val earliestYM = YearMonth.of(date.year, date.month)
            val effectiveStart = if (earliestYM.isAfter(startYM)) earliestYM else startYM
            if (effectiveStart.isAfter(endYM)) 1
            else (endYM.year - effectiveStart.year) * 12 + (endYM.monthValue - effectiveStart.monthValue) + 1
        }
    }

    val avgSpentPerMonth = effectiveSpent / maxOf(1, activeMonthsInRange)

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RangePreset.entries.forEach { item ->
                FilterChip(
                    selected = preset == item,
                    onClick = { onPresetChange(item) },
                    label = { Text(item.label) }
                )
            }
        }

        if (preset == RangePreset.CUSTOM) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Start Month", style = MaterialTheme.typography.labelMedium)
                        MonthSwitcher(
                            label = startYM.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())),
                            canGoNext = startYM.isBefore(endYM),
                            onPrevious = { onCustomStartYMChange(startYM.minusMonths(1).toString()) },
                            onNext = { if (startYM.isBefore(endYM)) onCustomStartYMChange(startYM.plusMonths(1).toString()) }
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("End Month", style = MaterialTheme.typography.labelMedium)
                        MonthSwitcher(
                            label = endYM.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())),
                            canGoNext = endYM.isBefore(currentYM),
                            onPrevious = { if (endYM.isAfter(startYM)) onCustomEndYMChange(endYM.minusMonths(1).toString()) },
                            onNext = { if (endYM.isBefore(currentYM)) onCustomEndYMChange(endYM.plusMonths(1).toString()) }
                        )
                    }
                }
            }
        }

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
                    periodLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(12.dp))

                Row(modifier = Modifier.fillMaxWidth()) {
                    MeterStat(
                        label = "Total Income",
                        value = formatMoney(totalIncome),
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    MeterStat(
                        label = "Total Spent",
                        value = formatMoney(effectiveSpent),
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    MeterStat(
                        label = if (netSaved < 0) "Overspent" else "Net Saved",
                        value = formatMoney(kotlin.math.abs(netSaved)),
                        valueColor = if (netSaved < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    MeterStat(
                        label = "Avg / Month",
                        value = formatMoney(avgSpentPerMonth),
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    MeterStat(
                        label = "Invested / Saved",
                        value = if (totalInvested > 0) formatMoney(totalInvested) else "—",
                        valueColor = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    MeterStat(
                        label = "Savings Rate",
                        value = savingsRate?.let { String.format(Locale.getDefault(), "%.0f%%", it) } ?: "—",
                        valueColor = if (savingsRate != null && savingsRate < 0)
                            MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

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
                    "Monthly Breakdown",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(12.dp))

                monthsInRange.forEachIndexed { index, ym ->
                    val mStart = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                    val mEnd = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

                    val mIncomes = incomes.filter { it.first in mStart until mEnd }.sumOf { it.second }
                    var mSpent = 0L
                    var mInvested = 0L
                    expenses.filter { !it.deleted && it.dateMillis in mStart until mEnd }.forEach { e ->
                        if (e.category in Categories.savingsCategories) mInvested += e.amountCents
                        else mSpent += e.amountCents
                    }

                    val mNet = mIncomes - mSpent
                    val monthFmt = ym.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault()))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .staggeredEntrance(index = index, key = "${startYM}_${endYM}_${ym}")
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (mNet >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            monthFmt,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                if (mNet >= 0) "+${formatMoney(mNet)}" else "-${formatMoney(kotlin.math.abs(mNet))}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (mNet >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                            Text(
                                "In: ${formatMoney(mIncomes)}  Out: ${formatMoney(mSpent)}" +
                                        if (mInvested > 0) "  Saved: ${formatMoney(mInvested)}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}

@Composable
private fun AllTimeSavingsCard(
    scope: InsightsScope,
    expenses: List<Expense>,
    incomes: List<Pair<Long, Long>>
) {
    val zone = ZoneId.systemDefault()
    val earliestExpense = expenses.filter { !it.deleted }.minOfOrNull { it.dateMillis }
    val earliestIncome = incomes.minOfOrNull { it.first }
    val earliestMillis = listOfNotNull(earliestExpense, earliestIncome).minOrNull()

    val joinedLabel = remember(earliestMillis) {
        if (earliestMillis == null) {
            "No transactions yet"
        } else {
            val date = Instant.ofEpochMilli(earliestMillis).atZone(zone).toLocalDate()
            val startYM = YearMonth.of(date.year, date.month)
            val currentYM = YearMonth.now()
            val months = maxOf(
                1,
                (currentYM.year - startYM.year) * 12 + (currentYM.monthValue - startYM.monthValue) + 1
            )
            val formatted = date.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault()))
            "Since $formatted · $months active month${if (months > 1) "s" else ""}"
        }
    }

    val totalIncome = remember(incomes) { incomes.sumOf { it.second } }
    val (effectiveSpent, totalInvested) = remember(expenses) {
        var spent = 0L
        var invested = 0L
        expenses.filter { !it.deleted }.forEach { e ->
            if (e.category in Categories.savingsCategories) {
                invested += e.amountCents
            } else {
                spent += e.amountCents
            }
        }
        spent to invested
    }

    val netSaved = totalIncome - effectiveSpent
    val savingsRate = if (totalIncome > 0) netSaved * 100.0 / totalIncome else null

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
                if (scope == InsightsScope.PERSONAL) "Total Saved Since You Joined"
                else "Total Saved Across Family",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                joinedLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            Text(
                formatMoney(netSaved),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = if (netSaved < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )

            if (totalInvested > 0) {
                Spacer(Modifier.height(2.dp))
                Text(
                    "Includes ${formatMoney(totalInvested)} in Savings & Investments",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(12.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                MeterStat(
                    label = "All-Time Income",
                    value = formatMoney(totalIncome),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                MeterStat(
                    label = "All-Time Spent",
                    value = formatMoney(effectiveSpent),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                MeterStat(
                    label = "All-Time Rate",
                    value = savingsRate?.let { String.format(Locale.getDefault(), "%.0f%%", it) } ?: "—",
                    valueColor = if (savingsRate != null && savingsRate < 0)
                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun MonthSwitcher(
    label: String,
    canGoNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onJumpToCurrent: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TactileIconButton(onClick = onPrevious) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous")
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable(enabled = onJumpToCurrent != null) { onJumpToCurrent?.invoke() }
        ) {
            Text(
                label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        TactileIconButton(onClick = onNext, enabled = canGoNext) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Next",
                tint = if (canGoNext) LocalContentColor.current else LocalContentColor.current.copy(alpha = 0.38f)
            )
        }
    }
}

private fun formatShortMoney(cents: Long): String {
    val rupees = cents / 100.0
    return when {
        rupees >= 1_00_000 -> String.format(Locale.getDefault(), "₹%.1fL", rupees / 1_00_000)
        rupees >= 1_000 -> String.format(Locale.getDefault(), "₹%.1fk", rupees / 1_00_000)
        else -> String.format(Locale.getDefault(), "₹%.0f", rupees)
    }
}

private fun monthlyTotals(entries: List<Pair<Long, Long>>, year: Int): List<Long> {
    val zone = ZoneId.systemDefault()
    val totals = LongArray(12)
    entries.forEach { (millis, cents) ->
        val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        if (date.year == year) totals[date.monthValue - 1] += cents
    }
    return totals.toList()
}

@Composable
private fun TradingChart(
    spent: List<Long>,
    income: List<Long>,
    lastIndex: Int,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    val spentColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val strongLabelColor = MaterialTheme.colorScheme.onSurface
    val surfaceColor = MaterialTheme.colorScheme.surface
    val crosshairColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)

    val textMeasurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 10.sp, color = labelColor)
    val selectedLabelStyle = TextStyle(
        fontSize = 10.sp, color = strongLabelColor, fontWeight = FontWeight.Bold
    )
    val monthNames = remember {
        (1..12).map { Month.of(it).getDisplayName(JTextStyle.SHORT, Locale.getDefault()) }
    }

    val maxCents = remember(spent, income, lastIndex) {
        val highest = maxOf(
            spent.take(lastIndex + 1).maxOrNull() ?: 0L,
            income.take(lastIndex + 1).maxOrNull() ?: 0L
        )
        niceMaxCents(highest)
    }

    val progress = remember { Animatable(0f) }
    LaunchedEffect(spent, income, lastIndex) {
        progress.snapTo(0f)
        progress.animateTo(1f, easeOutTween(durationMillis = MOTION_DURATION_LONG))
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
            .pointerInput(lastIndex) {
                detectTapGestures { offset ->
                    onSelect(
                        chartIndexAt(
                            offset.x, size.width,
                            chartLeftPad.toPx(), chartRightPad.toPx(), lastIndex
                        )
                    )
                }
            }
            .pointerInput(lastIndex) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        onSelect(
                            chartIndexAt(
                                offset.x, size.width,
                                chartLeftPad.toPx(), chartRightPad.toPx(), lastIndex
                            )
                        )
                    },
                    onHorizontalDrag = { change, _ ->
                        onSelect(
                            chartIndexAt(
                                change.position.x, size.width,
                                chartLeftPad.toPx(), chartRightPad.toPx(), lastIndex
                            )
                        )
                    }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        val left = chartLeftPad.toPx()
        val right = w - chartRightPad.toPx()
        val top = 16.dp.toPx()
        val bottom = h - 28.dp.toPx()
        val chartWidth = right - left
        val chartHeight = bottom - top

        val numGridLines = 4
        val step = maxCents / numGridLines
        val gridDashes = floatArrayOf(8f, 8f)

        for (i in 0..numGridLines) {
            val y = bottom - (i.toFloat() / numGridLines) * chartHeight
            val value = i * step
            val label = formatShortMoney(value)
            val measured = textMeasurer.measure(label, labelStyle)
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(left - measured.size.width.toFloat() - 6.dp.toPx(), y - measured.size.height.toFloat() / 2f)
            )
            drawLine(
                color = gridColor,
                start = Offset(left, y),
                end = Offset(right, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(gridDashes, 0f)
            )
        }

        val stepX = if (lastIndex > 0) chartWidth / lastIndex else 0f
        for (i in 0..lastIndex) {
            val x = left + i * stepX
            val isSel = i == selected
            val style = if (isSel) selectedLabelStyle else labelStyle
            val measured = textMeasurer.measure(monthNames[i], style)
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(x - measured.size.width.toFloat() / 2f, bottom + 6.dp.toPx())
            )
        }

        val animProgress = progress.value
        if (maxCents > 0 && lastIndex > 0) {
            val incomePath = Path()
            val spentPath = Path()

            for (i in 0..lastIndex) {
                val x = left + i * stepX
                val incY = bottom - (income[i].toFloat() / maxCents) * chartHeight
                val spY = bottom - (spent[i].toFloat() / maxCents) * chartHeight

                if (i == 0) {
                    incomePath.moveTo(x, incY)
                    spentPath.moveTo(x, spY)
                } else {
                    val prevX = left + (i - 1) * stepX
                    val currX = prevX + (x - prevX) * animProgress
                    val prevIncY = bottom - (income[i - 1].toFloat() / maxCents) * chartHeight
                    val prevSpY = bottom - (spent[i - 1].toFloat() / maxCents) * chartHeight

                    val currIncY = prevIncY + (incY - prevIncY) * animProgress
                    val currSpY = prevSpY + (spY - prevSpY) * animProgress

                    incomePath.lineTo(currX, currIncY)
                    spentPath.lineTo(currX, currSpY)
                }
            }

            clipRect(left = left, top = 0f, right = left + chartWidth * animProgress, bottom = h) {
                drawPath(
                    incomePath,
                    IncomeLineColor,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    spentPath,
                    spentColor,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }

        val selX = left + selected * stepX
        drawLine(
            color = crosshairColor,
            start = Offset(selX, top),
            end = Offset(selX, bottom),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        )

        if (maxCents > 0) {
            val selSpentY = bottom - (spent[selected].toFloat() / maxCents) * chartHeight
            val selIncY = bottom - (income[selected].toFloat() / maxCents) * chartHeight

            drawCircle(surfaceColor, radius = 6.dp.toPx(), center = Offset(selX, selIncY))
            drawCircle(IncomeLineColor, radius = 4.dp.toPx(), center = Offset(selX, selIncY))

            drawCircle(surfaceColor, radius = 6.dp.toPx(), center = Offset(selX, selSpentY))
            drawCircle(spentColor, radius = 4.dp.toPx(), center = Offset(selX, selSpentY))
        }
    }
}

private fun chartIndexAt(
    xPx: Float,
    totalWidthPx: Int,
    leftPadPx: Float,
    rightPadPx: Float,
    lastIndex: Int
): Int {
    if (lastIndex <= 0) return 0
    val chartWidth = totalWidthPx - leftPadPx - rightPadPx
    val relativeX = (xPx - leftPadPx).coerceIn(0f, chartWidth)
    val stepX = chartWidth / lastIndex
    return (relativeX / stepX).toInt().coerceIn(0, lastIndex)
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        ) { }
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun niceMaxCents(rawMax: Long): Long {
    if (rawMax <= 0) return 100_00L
    val digits = floor(log10(rawMax.toDouble())).toInt()
    val power = 10.0.pow(digits.toDouble()).toLong()
    val leading = (rawMax / power).toInt()
    val niceLeading = when {
        leading < 2 -> 2
        leading < 5 -> 5
        else -> 10
    }
    return niceLeading * power
}

@Composable
private fun CategoryCards(
    expenses: List<Expense>,
    emptyText: String,
    periodWord: String,
    header: @Composable () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            header()

            if (expenses.isEmpty()) {
                Text(
                    emptyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                val totals = remember(expenses) {
                    expenses.groupBy { it.category }
                        .mapValues { (_, list) -> list.sumOf { it.amountCents } }
                        .toList()
                        .sortedByDescending { it.second }
                }
                val grandTotal = remember(totals) { totals.sumOf { it.second } }

                totals.forEachIndexed { index, (cat, sum) ->
                    val frac = if (grandTotal > 0) sum.toFloat() / grandTotal else 0f
                    val color = chartColors[index % chartColors.size]

                    Box(
                        modifier = Modifier.staggeredEntrance(index = index, key = cat)
                    ) {
                        CategoryRow(
                            category = cat,
                            amountCents = sum,
                            fraction = frac,
                            color = color
                        )
                    }
                    if (index < totals.lastIndex) {
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryRow(
    category: String,
    amountCents: Long,
    fraction: Float,
    color: Color
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(color)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    category,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                formatMoney(amountCents),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(4.dp))
        val animatedFraction by animateFloatAsState(
            targetValue = fraction.coerceIn(0f, 1f),
            animationSpec = easeOutTween(durationMillis = MOTION_DURATION_LONG),
            label = "categoryBar"
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animatedFraction)
                    .clip(RoundedCornerShape(3.dp))
                    .background(color)
            )
        }
    }
}

@Composable
private fun ExportReportButton(
    exportingFormat: InsightsExportFormat?,
    onDownloadPdf: () -> Unit,
    onDownloadExcel: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isExporting = exportingFormat != null

    Box {
        TactileFilledTonalButton(
            onClick = { menuExpanded = true },
            enabled = !isExporting,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        ) {
            if (isExporting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Exporting ${exportingFormat.shortName}…",
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                Icon(
                    painter = painterResource(id = R.drawable.ic_download),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Download", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(2.dp))
                Icon(
                    Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        AnchoredDropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            alignEnd = true,
        ) {
            ExportFormatMenuItem(
                badgeText = "PDF",
                badgeBg = MaterialTheme.colorScheme.errorContainer,
                badgeContent = MaterialTheme.colorScheme.onErrorContainer,
                title = "PDF Report",
                subtitle = "Charts, summary & breakdown",
                onClick = {
                    menuExpanded = false
                    onDownloadPdf()
                },
            )
            ExportFormatMenuItem(
                badgeText = "XLS",
                badgeBg = MaterialTheme.colorScheme.primaryContainer,
                badgeContent = MaterialTheme.colorScheme.onPrimaryContainer,
                title = "Excel Spreadsheet",
                subtitle = "Tables, formulas & transactions",
                onClick = {
                    menuExpanded = false
                    onDownloadExcel()
                },
            )
        }
    }
}

@Composable
private fun ExportFormatMenuItem(
    badgeText: String,
    badgeBg: Color,
    badgeContent: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Column(modifier = Modifier.padding(vertical = 2.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        leadingIcon = {
            Box(
                modifier = Modifier
                    .width(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeBg)
                    .padding(vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    badgeText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeContent,
                    letterSpacing = 0.5.sp,
                )
            }
        },
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        onClick = onClick,
    )
}

