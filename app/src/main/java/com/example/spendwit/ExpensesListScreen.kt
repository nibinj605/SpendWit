package com.example.spendwit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.spendwit.data.Expense
import com.example.spendwit.data.Income
import com.example.spendwit.data.UserProfile
import com.example.spendwit.ui.theme.Amber
import com.example.spendwit.ui.theme.GreyButton
import com.example.spendwit.ui.theme.HeaderEnd
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

enum class SortOption(val label: String) {
    DATE("Date"),
    CATEGORY("Category")
}

enum class HomeTab(val label: String) {
    EXPENSES("Expenses"),
    INCOME("Income")
}

private fun parseCents(text: String): Long? =
    text.toDoubleOrNull()?.let { (it * 100).roundToLong() }

// Decides whether one entry passes the search box and every active filter
private fun matchesFilters(
    name: String,
    category: String,
    note: String,
    amountCents: Long,
    query: String,
    categoryFilter: String?,
    minCents: Long?,
    maxCents: Long?
): Boolean {
    if (categoryFilter != null && category != categoryFilter) return false
    if (minCents != null && amountCents < minCents) return false
    if (maxCents != null && amountCents > maxCents) return false

    val q = query.trim()
    if (q.isEmpty()) return true
    val amountText = String.format(Locale.US, "%.2f", amountCents / 100.0)
    return name.contains(q, ignoreCase = true) ||
            category.contains(q, ignoreCase = true) ||
            note.contains(q, ignoreCase = true) ||
            amountText.contains(q)
}

@Composable
fun ExpensesListScreen(
    profile: UserProfile?,
    onAddExpense: () -> Unit,
    onAddIncome: () -> Unit,
    onMenu: () -> Unit,
    viewModel: ExpenseViewModel = viewModel()
) {
    val expenses by viewModel.expenses.collectAsState()
    val incomes by viewModel.incomes.collectAsState()
    val expenseCategories by viewModel.expenseCategories.collectAsState()
    val incomeCategories by viewModel.incomeCategories.collectAsState()

    var tab by rememberSaveable { mutableStateOf(HomeTab.EXPENSES) }
    var sort by rememberSaveable { mutableStateOf(SortOption.DATE) }
    var ascending by rememberSaveable { mutableStateOf(false) }

    // Search and filters
    var query by rememberSaveable { mutableStateOf("") }
    var debouncedQuery by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            debouncedQuery = ""
        } else {
            delay(180.milliseconds)
            debouncedQuery = query
        }
    }
    var categoryFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var minAmountText by rememberSaveable { mutableStateOf("") }
    var maxAmountText by rememberSaveable { mutableStateOf("") }
    var allMonths by rememberSaveable { mutableStateOf(false) }
    var showAmountDialog by remember { mutableStateOf(false) }

    // 0 = this month, -1 = last month, -2 = two months ago, and so on
    var monthOffset by rememberSaveable { mutableStateOf(0) }

    var editingExpense by remember { mutableStateOf<Expense?>(null) }
    var deletingExpense by remember { mutableStateOf<Expense?>(null) }
    var editingIncome by remember { mutableStateOf<Income?>(null) }
    var deletingIncome by remember { mutableStateOf<Income?>(null) }

    // True while the search box is focused: the meter shrinks to give the list more room
    var searchFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    // Back leaves the search box first
    BackHandler(enabled = searchFocused) { focusManager.clearFocus() }
    // Brings the search box to the top so the results are visible above the keyboard
    val listState = rememberLazyListState()
    LaunchedEffect(searchFocused) {
        if (searchFocused) {
            delay(250) // lets the meter finish shrinking first
            listState.animateScrollToItem(2)
        }
    }

    // Typing a search looks through every month, not just the one being viewed
    val searchAll = allMonths || debouncedQuery.isNotBlank()

    val selectedMonth = remember(monthOffset) {
        YearMonth.now().plusMonths(monthOffset.toLong())
    }
    val monthLabel = remember(selectedMonth) {
        selectedMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()))
    }

    val zone = ZoneId.systemDefault()
    val monthRange = remember(selectedMonth) {
        val start = selectedMonth.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = selectedMonth.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        start to end
    }
    val (monthStart, monthEnd) = monthRange

    val monthExpenses = remember(expenses, monthStart, monthEnd) {
        expenses.filter { it.occurrencesInMonth(monthStart, monthEnd, zone) > 0 }
    }
    val monthIncomes = remember(incomes, monthStart, monthEnd) {
        incomes.filter { it.isActiveInMonth(monthStart, monthEnd) }
    }

    // The meter always shows the selected month, whatever is searched below
    val spentCents = remember(monthExpenses, monthStart, monthEnd) {
        monthExpenses.sumOf { it.amountInMonth(monthStart, monthEnd, zone) }
    }
    val incomeCents = remember(monthIncomes) { monthIncomes.sumOf { it.amountCents } }

    // ---- Search and filters ----
    val categoryOptions = if (tab == HomeTab.EXPENSES) expenseCategories else incomeCategories
    // The expense and income tabs have different categories, so ignore a filter that doesn't fit
    val activeCategory = categoryFilter?.takeIf { it in categoryOptions }
    val minCents = parseCents(minAmountText)
    val maxCents = parseCents(maxAmountText)
    val filtersActive = debouncedQuery.isNotBlank() || activeCategory != null ||
            minCents != null || maxCents != null

    val shownExpenses = remember(
        expenses, monthExpenses, searchAll, debouncedQuery, activeCategory, minCents, maxCents
    ) {
        (if (searchAll) expenses else monthExpenses).filter {
            matchesFilters(it.name, it.category, it.note, it.amountCents,
                debouncedQuery, activeCategory, minCents, maxCents)
        }
    }
    val shownIncomes = remember(
        incomes, monthIncomes, searchAll, debouncedQuery, activeCategory, minCents, maxCents
    ) {
        (if (searchAll) incomes else monthIncomes).filter {
            matchesFilters(it.name, it.category, it.note, it.amountCents,
                debouncedQuery, activeCategory, minCents, maxCents)
        }
    }
    // Group titles show only when sorting by category
    val expenseGroups: List<Pair<String?, List<Expense>>> =
        remember(shownExpenses, sort, ascending) {
            when (sort) {
                SortOption.DATE -> listOf(
                    null to (if (ascending) shownExpenses.sortedBy { it.dateMillis }
                    else shownExpenses.sortedByDescending { it.dateMillis })
                )
                SortOption.CATEGORY -> shownExpenses
                    .sortedWith(
                        (if (ascending) compareBy<Expense> { it.category }
                        else compareByDescending<Expense> { it.category })
                            .thenByDescending { it.dateMillis }
                    )
                    .groupBy { it.category }
                    .map { (k, v) -> k to v }
            }
        }
    val incomeGroups: List<Pair<String?, List<Income>>> =
        remember(shownIncomes, sort, ascending) {
            when (sort) {
                SortOption.DATE -> listOf(
                    null to (if (ascending) shownIncomes.sortedBy { it.dateMillis }
                    else shownIncomes.sortedByDescending { it.dateMillis })
                )
                SortOption.CATEGORY -> shownIncomes
                    .sortedWith(
                        (if (ascending) compareBy<Income> { it.category }
                        else compareByDescending<Income> { it.category })
                            .thenByDescending { it.dateMillis }
                    )
                    .groupBy { it.category }
                    .map { (k, v) -> k to v }
            }
        }

    val shownCount = if (tab == HomeTab.EXPENSES) shownExpenses.size else shownIncomes.size
    val amountLabel = when {
        minCents != null && maxCents != null -> "${formatMoney(minCents)} – ${formatMoney(maxCents)}"
        minCents != null -> "From ${formatMoney(minCents)}"
        maxCents != null -> "Up to ${formatMoney(maxCents)}"
        else -> "Amount"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header", contentType = "header") {
                ScreenHeader(
                    title = if (profile != null) {
                        "Hi, ${profile.name.trim().substringBefore(' ')}"
                    } else "SpendWit",
                    subtitle = "Your money at a glance",
                    onMenu = onMenu,
                    trailing = {
                        AddMenuButton(
                            onAddExpense = onAddExpense,
                            onAddIncome = onAddIncome
                        )
                    }
                )
            }

            item(key = "meter", contentType = "meter") {
                // Slides away while the search box is focused, and comes back when it isn't
                SpendWitAnimatedVisibility(visible = !searchFocused) {
                    BalanceMeter(
                        monthLabel = monthLabel,
                        incomeCents = incomeCents,
                        spentCents = spentCents,
                        canGoNext = monthOffset < 0,
                        onPrevious = { monthOffset -= 1 },
                        onNext = { if (monthOffset < 0) monthOffset += 1 },
                        onJumpToCurrent = { monthOffset = 0 }
                    )
                }
            }

            item(key = "controls", contentType = "controls") {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    // Slides away while the search box is focused, together with the meter
                    SpendWitAnimatedVisibility(visible = !searchFocused) {
                        Column {
                            TabToggle(selected = tab, onSelect = { tab = it })
                            Spacer(Modifier.height(12.dp))
                        }
                    }

                    // Search box

                    // Search box
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = {
                            Text(if (tab == HomeTab.EXPENSES) "Search expenses" else "Search income")
                        },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                TactileIconButton(onClick = { query = "" }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { searchFocused = it.isFocused }
                    )
                    Spacer(Modifier.height(8.dp))

                    // Filter chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        var categoryMenuOpen by remember { mutableStateOf(false) }
                        Box {
                            FilterChip(
                                selected = activeCategory != null,
                                onClick = { categoryMenuOpen = true },
                                label = { Text(activeCategory ?: "Category") },
                                trailingIcon = {
                                    Icon(
                                        Icons.Filled.ArrowDropDown,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            )
                            AnchoredDropdownMenu(
                                expanded = categoryMenuOpen,
                                onDismissRequest = { categoryMenuOpen = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("All categories") },
                                    onClick = {
                                        categoryFilter = null
                                        categoryMenuOpen = false
                                    }
                                )
                                categoryOptions.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option) },
                                        onClick = {
                                            categoryFilter = option
                                            categoryMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }

                        FilterChip(
                            selected = minCents != null || maxCents != null,
                            onClick = { showAmountDialog = true },
                            label = { Text(amountLabel) }
                        )

                        FilterChip(
                            selected = searchAll,
                            onClick = { allMonths = !allMonths },
                            enabled = query.isBlank(), // searching already covers all months
                            label = { Text("All months") }
                        )

                        if (filtersActive || allMonths) {
                            AssistChip(
                                onClick = {
                                    query = ""
                                    categoryFilter = null
                                    minAmountText = ""
                                    maxAmountText = ""
                                    allMonths = false
                                },
                                label = { Text("Clear") },
                                leadingIcon = {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }

                    if (filtersActive || allMonths) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "$shownCount ${if (shownCount == 1) "result" else "results"}" +
                                    if (searchAll) " across all months" else " in $monthLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Sort by",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SortOption.entries.forEach { option ->
                                FilterChip(
                                    selected = sort == option,
                                    onClick = {
                                        if (sort != option) {
                                            sort = option
                                            // Sensible default: newest first for dates, A to Z for categories
                                            ascending = option == SortOption.CATEGORY
                                        }
                                    },
                                    label = { Text(option.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                )
                            }
                        }
                        AssistChip(
                            onClick = { ascending = !ascending },
                            label = { Text(if (ascending) "↑ Ascending" else "↓ Descending") }
                        )
                    }
                }
            }

            if (tab == HomeTab.EXPENSES) {
                if (shownExpenses.isEmpty()) {
                    item(key = "empty_expenses", contentType = "empty") {
                        Box(
                            Modifier.animateItem(
                                fadeInSpec = easeOutTween(MOTION_DURATION_SHORT),
                                placementSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                fadeOutSpec = easeOutTween(MOTION_EXIT_DURATION)
                            )
                        ) {
                            EmptyHint(
                                when {
                                    filtersActive -> "No expenses match your search or filters."
                                    allMonths -> "No expenses yet. Tap Add to log one."
                                    monthOffset == 0 -> "No expenses yet this month. Tap Add to log one."
                                    else -> "No expenses in $monthLabel."
                                }
                            )
                        }
                    }
                }
                expenseGroups.forEach { (title, list) ->
                    if (title != null) {
                        item(key = "eh_$title", contentType = "group_header") {
                            Box(
                                Modifier.animateItem(
                                    fadeInSpec = easeOutTween(MOTION_DURATION_SHORT),
                                    placementSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    fadeOutSpec = easeOutTween(MOTION_EXIT_DURATION)
                                )
                            ) {
                                val groupTotal = if (searchAll) {
                                    list.sumOf { it.amountCents }
                                } else {
                                    list.sumOf { it.amountInMonth(monthStart, monthEnd, zone) }
                                }
                                GroupHeader(title, groupTotal)
                            }
                        }
                    }
                    itemsIndexed(
                        items = list,
                        key = { _, it -> "e_${it.id}" },
                        contentType = { _, _ -> "transaction" }
                    ) { index, expense ->
                        val occurrences = if (searchAll) 1 else expense.occurrencesInMonth(monthStart, monthEnd, zone)
                        val displayAmount = if (searchAll) expense.amountCents else expense.amountCents * occurrences
                        val daysLabel = if (expense.isRecurring) formatRecurringDaysLabel(expense.recurringDays) else ""
                        val recurringInfo = when {
                            !expense.isRecurring -> null
                            !searchAll && occurrences > 1 && daysLabel.isNotBlank() ->
                                "$daysLabel · $occurrences× (${formatMoney(expense.amountCents)} each)"
                            daysLabel.isNotBlank() -> "Repeats: $daysLabel"
                            else -> null
                        }
                        Box(
                            Modifier
                                .animateItem(
                                    fadeInSpec = easeOutTween(MOTION_DURATION_SHORT),
                                    placementSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    fadeOutSpec = easeOutTween(MOTION_EXIT_DURATION)
                                )
                                .staggeredEntrance(
                                    index = index,
                                    key = "${tab}_${monthOffset}_e_${expense.id}"
                                )
                        ) {
                            TransactionRow(
                                title = expense.name,
                                category = expense.category,
                                note = expense.note,
                                dateMillis = expense.dateMillis,
                                amountCents = displayAmount,
                                isIncome = false,
                                isRecurring = expense.isRecurring,
                                recurringInfo = recurringInfo,
                                onEdit = { editingExpense = expense },
                                onDelete = { deletingExpense = expense }
                            )
                        }
                    }
                }
            } else {
                if (shownIncomes.isEmpty()) {
                    item(key = "empty_income", contentType = "empty") {
                        Box(
                            Modifier.animateItem(
                                fadeInSpec = easeOutTween(MOTION_DURATION_SHORT),
                                placementSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                fadeOutSpec = easeOutTween(MOTION_EXIT_DURATION)
                            )
                        ) {
                            EmptyHint(
                                when {
                                    filtersActive -> "No income matches your search or filters."
                                    allMonths -> "No income yet. Tap Add, then Income."
                                    monthOffset == 0 -> "No income yet this month. Tap Add, then Income."
                                    else -> "No income in $monthLabel."
                                }
                            )
                        }
                    }
                }
                incomeGroups.forEach { (title, list) ->
                    if (title != null) {
                        item(key = "ih_$title", contentType = "group_header") {
                            Box(
                                Modifier.animateItem(
                                    fadeInSpec = easeOutTween(MOTION_DURATION_SHORT),
                                    placementSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    fadeOutSpec = easeOutTween(MOTION_EXIT_DURATION)
                                )
                            ) {
                                GroupHeader(title, list.sumOf { it.amountCents })
                            }
                        }
                    }
                    itemsIndexed(
                        items = list,
                        key = { _, it -> "i_${it.id}" },
                        contentType = { _, _ -> "transaction" }
                    ) { index, income ->
                        Box(
                            Modifier
                                .animateItem(
                                    fadeInSpec = easeOutTween(MOTION_DURATION_SHORT),
                                    placementSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    fadeOutSpec = easeOutTween(MOTION_EXIT_DURATION)
                                )
                                .staggeredEntrance(
                                    index = index,
                                    key = "${tab}_${monthOffset}_i_${income.id}"
                                )
                        ) {
                            TransactionRow(
                                title = income.name,
                                category = income.category,
                                note = income.note,
                                dateMillis = income.dateMillis,
                                amountCents = income.amountCents,
                                isIncome = true,
                                isRecurring = income.isRecurring,
                                onEdit = { editingIncome = income },
                                onDelete = { deletingIncome = income }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAmountDialog) {
        AmountRangeDialog(
            initialMin = minAmountText,
            initialMax = maxAmountText,
            onDismiss = { showAmountDialog = false },
            onApply = { min, max ->
                minAmountText = min
                maxAmountText = max
                showAmountDialog = false
            }
        )
    }

    editingExpense?.let { e ->
        EditTransactionDialog(
            title = "Edit Expense",
            nameLabel = "Expense Name",
            categoryOptions = expenseCategories,
            initialName = e.name,
            initialCategory = e.category,
            initialAmountCents = e.amountCents,
            initialDateMillis = e.dateMillis,
            initialNote = e.note,
            showRecurring = true,
            recurringTitle = "Recurring Expense",
            recurringSubtitle = "Auto-apply between selected dates",
            showDayPicker = true,
            initialIsRecurring = e.isRecurring,
            initialRecurringDays = e.recurringDays,
            initialRecurringStartDateMillis = e.recurringStartDateMillis,
            initialRecurringEndDateMillis = e.recurringEndDateMillis,
            onDismiss = { editingExpense = null },
            onSave = { name, category, cents, date, note, isRecurring, recStart, recEnd, recDays ->
                viewModel.updateExpense(
                    e.copy(
                        name = name,
                        category = category,
                        amountCents = cents,
                        dateMillis = date,
                        note = note,
                        isRecurring = isRecurring,
                        recurringStartDateMillis = recStart,
                        recurringEndDateMillis = recEnd,
                        recurringDays = recDays
                    )
                )
                editingExpense = null
            }
        )
    }

    editingIncome?.let { i ->
        EditTransactionDialog(
            title = "Edit Income",
            nameLabel = "Income Name",
            categoryOptions = incomeCategories,
            initialName = i.name,
            initialCategory = i.category,
            initialAmountCents = i.amountCents,
            initialDateMillis = i.dateMillis,
            initialNote = i.note,
            showRecurring = true,
            recurringTitle = "Recurring Income",
            recurringSubtitle = "Auto-apply between selected dates",
            showDayPicker = false,
            initialIsRecurring = i.isRecurring,
            initialRecurringStartDateMillis = i.recurringStartDateMillis,
            initialRecurringEndDateMillis = i.recurringEndDateMillis,
            onDismiss = { editingIncome = null },
            onSave = { name, category, cents, date, note, isRecurring, recStart, recEnd, _ ->
                viewModel.updateIncome(
                    i.copy(
                        name = name,
                        category = category,
                        amountCents = cents,
                        dateMillis = date,
                        note = note,
                        isRecurring = isRecurring,
                        recurringStartDateMillis = recStart,
                        recurringEndDateMillis = recEnd
                    )
                )
                editingIncome = null
            }
        )
    }

    deletingExpense?.let { e ->
        ConfirmDeleteDialog(
            title = "Delete expense?",
            name = e.name,
            amountCents = e.amountCents,
            onConfirm = {
                viewModel.deleteExpense(e)
                deletingExpense = null
            },
            onDismiss = { deletingExpense = null }
        )
    }

    deletingIncome?.let { i ->
        ConfirmDeleteDialog(
            title = "Delete income?",
            name = i.name,
            amountCents = i.amountCents,
            onConfirm = {
                viewModel.deleteIncome(i)
                deletingIncome = null
            },
            onDismiss = { deletingIncome = null }
        )
    }
}

@Composable
private fun AmountRangeDialog(
    initialMin: String,
    initialMax: String,
    onDismiss: () -> Unit,
    onApply: (min: String, max: String) -> Unit
) {
    var min by remember { mutableStateOf(initialMin) }
    var max by remember { mutableStateOf(initialMax) }

    val minValue = min.toDoubleOrNull()
    val maxValue = max.toDoubleOrNull()
    val invalid = minValue != null && maxValue != null && minValue > maxValue

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Amount range") },
        text = {
            Column {
                OutlinedTextField(
                    value = min,
                    onValueChange = { if (it.matches(amountPattern)) min = it },
                    label = { Text("Minimum") },
                    prefix = { Text("₹") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = max,
                    onValueChange = { if (it.matches(amountPattern)) max = it },
                    label = { Text("Maximum") },
                    prefix = { Text("₹") },
                    singleLine = true,
                    isError = invalid,
                    supportingText = if (invalid) ({ Text("Minimum can't be above maximum") }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TactileTextButton(onClick = { onApply(min, max) }, enabled = !invalid) { Text("Apply") }
        },
        dismissButton = {
            Row {
                TactileTextButton(onClick = { onApply("", "") }) { Text("Clear") }
                TactileTextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

// Compact Add button for the header, with a dropdown for Expense or Income
@Composable
fun AddMenuButton(
    onAddExpense: () -> Unit,
    onAddIncome: () -> Unit
) {
    var open by remember { mutableStateOf(false) }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Box {
        TactileButton(
            onClick = { open = true },
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isDark) GreyButton else Color.White,
                contentColor = if (isDark) Color.White else HeaderEnd
            ),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp),
            modifier = Modifier.height(42.dp)
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Add", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }

        AnchoredDropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            alignEnd = true
        ) {
            DropdownMenuItem(
                text = { Text("Expense") },
                onClick = {
                    open = false
                    onAddExpense()
                }
            )
            DropdownMenuItem(
                text = { Text("Income") },
                onClick = {
                    open = false
                    onAddIncome()
                }
            )
        }
    }
}

@Composable
fun TabToggle(selected: HomeTab, onSelect: (HomeTab) -> Unit) {
    val tabs = HomeTab.entries

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp)
    ) {
        val tabWidth = maxWidth / tabs.size
        val indicatorOffset by animateDpAsState(
            targetValue = tabWidth * tabs.indexOf(selected),
            animationSpec = easeOutTween(durationMillis = MOTION_DURATION_MEDIUM),
            label = "tabIndicator"
        )

        // The highlight slides from one tab to the other
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(tabWidth)
                .height(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primary)
        )

        Row(modifier = Modifier.fillMaxWidth()) {
            tabs.forEach { tab ->
                val textColor by animateColorAsState(
                    targetValue = if (tab == selected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = easeOutTween(durationMillis = MOTION_DURATION_MEDIUM),
                    label = "tabText"
                )
                val tabInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .pressScale(tabInteraction, pressedScale = 0.96f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(
                            interactionSource = tabInteraction,
                            indication = ripple()
                        ) { onSelect(tab) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(tab.label, fontWeight = FontWeight.Bold, color = textColor)
                }
            }
        }
    }
}

@Composable
fun BalanceMeter(
    monthLabel: String,
    incomeCents: Long,
    spentCents: Long,
    canGoNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onJumpToCurrent: () -> Unit
) {
    val remainingCents = incomeCents - spentCents
    val overBudget = spentCents > incomeCents              // also true when income is 0 but money was spent
    val noIncomeButSpent = incomeCents <= 0 && spentCents > 0

    // Safe percentage: never divides by zero
    val rawPercent = when {
        incomeCents > 0 -> spentCents * 100.0 / incomeCents
        spentCents > 0 -> 100.0
        else -> 0.0
    }
    val roundedPercent = rawPercent.roundToInt()

    // The arc stops at 100%, even when spending is 120% of income
    val fraction = (rawPercent / 100.0).toFloat().coerceIn(0f, 1f)
    val animated by animateFloatAsState(
        targetValue = fraction,
        animationSpec = easeOutTween(durationMillis = MOTION_DURATION_LONG),
        label = "balanceMeter"
    )

    // Same red as the expense amounts in the list
    val usedColor = when {
        overBudget || rawPercent >= 90 -> expenseRed()
        rawPercent >= 75 -> Amber
        else -> MaterialTheme.colorScheme.primary
    }
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    val centerPercentText = when {
        noIncomeButSpent -> "—"
        // Under 1%: up to 2 decimals, always rounded up
        rawPercent > 0 && rawPercent < 1 -> {
            // Whole-number math (hundredths of a percent), so there are no floating-point surprises
            val hundredths = (spentCents * 10_000 + incomeCents - 1) / incomeCents
            String.format(Locale.US, "%.2f", hundredths / 100.0)
                .trimEnd('0').trimEnd('.') + "%"
        }
        // 1% and above: whole numbers
        else -> "$roundedPercent%"
    }
    val centerLabel = if (noIncomeButSpent) "spent with ₹0 income" else "of income spent"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Month switcher: previous arrow, month name, next arrow
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TactileIconButton(
                    onClick = onPrevious,
                    colors = IconButtonDefaults.iconButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Previous month"
                    )
                }

                // Tapping the month name jumps back to the current month
                Text(
                    monthLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = canGoNext) { onJumpToCurrent() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )

                TactileIconButton(
                    onClick = onNext,
                    enabled = canGoNext,
                    colors = IconButtonDefaults.iconButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Next month"
                    )
                }
            }
            Spacer(Modifier.height(4.dp))

            // The meter arc, with the percentage in the middle
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 22.dp.toPx()
                    val diameter = min(size.width - strokePx, (size.height - strokePx) * 2f)
                    val topLeft = Offset((size.width - diameter) / 2f, strokePx / 2f)
                    val arcSize = Size(diameter, diameter)

                    drawArc(
                        color = trackColor,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                    if (animated > 0f) {
                        drawArc(
                            color = usedColor,
                            startAngle = 180f,
                            sweepAngle = 180f * animated,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(bottom = 12.dp)
                ) {
                    Text(
                        centerPercentText,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        centerLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                MeterStat(
                    label = "Total Income",
                    value = formatMoney(incomeCents),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                MeterStat(
                    label = "Spent",
                    value = formatMoney(spentCents),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                MeterStat(
                    label = if (overBudget) "Overspent" else "Remaining",
                    value = if (overBudget) "-" + formatMoney(abs(remainingCents))
                    else formatMoney(remainingCents),
                    valueColor = usedColor,
                    modifier = Modifier.weight(1f)
                )
            }

            if (incomeCents == 0L) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "No income recorded for this month.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun MeterStat(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

@Composable
fun GroupHeader(title: String, totalCents: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        Text(
            formatMoney(totalCents),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp)
    )
}