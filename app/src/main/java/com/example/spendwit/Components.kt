package com.example.spendwit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.spendwit.data.Budget
import com.example.spendwit.data.Expense
import com.example.spendwit.data.Income
import com.example.spendwit.ui.theme.HeaderEnd
import com.example.spendwit.ui.theme.HeaderStart
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Currency
import java.util.Date
import java.util.Locale

val amountPattern = Regex("^\\d{0,9}\\.?\\d{0,2}$")

fun formatDate(millis: Long): String =
    SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(millis))

fun todayMillis(): Long =
    LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

// Rupees with Indian digit grouping, e.g. ₹1,23,456.00
fun formatMoney(cents: Long): String {
    val format = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("en-IN"))
    format.currency = Currency.getInstance("INR")
    return format.format(cents / 100.0)
}

// Red for expense amounts, picked to stay readable in both themes
@Composable
fun expenseRed(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) com.example.spendwit.ui.theme.ExpenseRedDark else com.example.spendwit.ui.theme.ExpenseRedLight

@Composable
fun incomeGreen(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) com.example.spendwit.ui.theme.IncomeGreenDark else com.example.spendwit.ui.theme.IncomeGreenLight

@Composable
fun amberWarning(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) com.example.spendwit.ui.theme.AmberDark else com.example.spendwit.ui.theme.AmberLight

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors()

@Composable
fun appSwitchColors(): SwitchColors {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return SwitchDefaults.colors(
        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
        checkedTrackColor = MaterialTheme.colorScheme.primary,
        checkedBorderColor = MaterialTheme.colorScheme.primary,
        uncheckedThumbColor = if (isDark) Color(0xFFCBD5E1) else Color(0xFF475569),
        uncheckedTrackColor = if (isDark) Color(0xFF1E2925) else Color(0xFFE2E8F0),
        uncheckedBorderColor = if (isDark) Color(0xFF64748B) else Color(0xFF94A3B8),
        disabledUncheckedThumbColor = if (isDark) Color(0xFF64748B) else Color(0xFF94A3B8),
        disabledUncheckedTrackColor = if (isDark) Color(0xFF161E1B) else Color(0xFFF1F5F9),
        disabledUncheckedBorderColor = if (isDark) Color(0xFF334155) else Color(0xFFCBD5E1),
    )
}

data class DayBubble(val isoDay: Int, val letter: String, val shortName: String)

val recurringWeekDays = listOf(
    DayBubble(1, "M", "Mon"),
    DayBubble(2, "T", "Tue"),
    DayBubble(3, "W", "Wed"),
    DayBubble(4, "T", "Thu"),
    DayBubble(5, "F", "Fri"),
    DayBubble(6, "S", "Sat"),
    DayBubble(7, "S", "Sun"),
)

fun parseRecurringDays(csv: String): Set<Int> =
    csv.split(",")
        .mapNotNull { it.trim().toIntOrNull() }
        .filter { it in 1..7 }
        .toSet()

fun formatRecurringDaysCsv(days: Set<Int>): String =
    days.filter { it in 1..7 }.sorted().joinToString(",")

fun formatRecurringDaysLabel(csv: String): String {
    val selected = parseRecurringDays(csv)
    if (selected.isEmpty()) return ""
    return recurringWeekDays
        .filter { it.isoDay in selected }
        .joinToString(", ") { it.shortName }
}

fun Expense.occurrencesInMonth(
    monthStartMillis: Long,
    monthEndMillis: Long,
    zone: ZoneId = ZoneId.systemDefault()
): Int {
    if (!isRecurring) {
        return if (dateMillis in monthStartMillis until monthEndMillis) 1 else 0
    }
    val startMillis = recurringStartDateMillis ?: dateMillis
    val endMillis = recurringEndDateMillis ?: Long.MAX_VALUE
    if (startMillis >= monthEndMillis || endMillis < monthStartMillis) return 0

    val selectedDays = parseRecurringDays(recurringDays)
    if (selectedDays.isEmpty()) return 1

    val monthStartDate = Instant.ofEpochMilli(monthStartMillis).atZone(zone).toLocalDate()
    val monthEndInclusive = Instant.ofEpochMilli(monthEndMillis - 1).atZone(zone).toLocalDate()
    val recStartDate = Instant.ofEpochMilli(startMillis).atZone(zone).toLocalDate()
    val recEndDate = if (endMillis == Long.MAX_VALUE) {
        monthEndInclusive
    } else {
        Instant.ofEpochMilli(endMillis).atZone(zone).toLocalDate()
    }

    val effectiveStart = if (recStartDate.isAfter(monthStartDate)) recStartDate else monthStartDate
    val effectiveEnd = if (recEndDate.isBefore(monthEndInclusive)) recEndDate else monthEndInclusive
    if (effectiveStart.isAfter(effectiveEnd)) return 0

    var count = 0
    var cursor = effectiveStart
    while (!cursor.isAfter(effectiveEnd)) {
        if (cursor.dayOfWeek.value in selectedDays) count++
        cursor = cursor.plusDays(1)
    }
    return count
}

fun Expense.amountInMonth(
    monthStartMillis: Long,
    monthEndMillis: Long,
    zone: ZoneId = ZoneId.systemDefault()
): Long = amountCents * occurrencesInMonth(monthStartMillis, monthEndMillis, zone)

fun Income.isActiveInMonth(monthStartMillis: Long, monthEndMillis: Long): Boolean {
    if (!isRecurring) return dateMillis in monthStartMillis until monthEndMillis
    val start = recurringStartDateMillis ?: dateMillis
    val end = recurringEndDateMillis ?: Long.MAX_VALUE
    return start < monthEndMillis && end >= monthStartMillis
}

fun Budget.isActiveInMonth(monthStartMillis: Long, monthEndMillis: Long): Boolean {
    if (!isRecurring) return this.monthStartMillis == monthStartMillis
    val start = recurringStartDateMillis
    val end = recurringEndDateMillis
    if (start != null || end != null) {
        val effectiveStart = start ?: this.monthStartMillis
        val effectiveEnd = end ?: Long.MAX_VALUE
        return effectiveStart < monthEndMillis && effectiveEnd >= monthStartMillis
    }
    return this.monthStartMillis <= monthStartMillis
}

@Composable
fun RecurringDayBubblesRow(
    selectedDays: Set<Int>,
    onToggleDay: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            "Repeat on days (optional)",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            if (selectedDays.isEmpty()) "Leave unselected to repeat once per month"
            else "Repeats on: ${formatRecurringDaysLabel(formatRecurringDaysCsv(selectedDays))}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            recurringWeekDays.forEach { day ->
                val isSelected = day.isoDay in selectedDays
                val bgColor = if (isSelected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surface
                val borderColor = if (isSelected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant
                val textColor = if (isSelected) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface

                val dayInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .pressScale(dayInteraction, pressedScale = 0.92f)
                        .clip(CircleShape)
                        .background(bgColor)
                        .border(1.dp, borderColor, CircleShape)
                        .clickable(
                            interactionSource = dayInteraction,
                            indication = ripple()
                        ) { onToggleDay(day.isoDay) }
                        .semantics { contentDescription = day.shortName },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        day.letter,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = textColor
                    )
                }
            }
        }
    }
}

@Composable
fun RequiredLabel(text: String) {
    Text(
        buildAnnotatedString {
            append(text)
            withStyle(SpanStyle(color = MaterialTheme.colorScheme.error)) { append(" *") }
        }
    )
}

@Composable
fun ScreenHeader(
    title: String,
    subtitle: String,
    onBack: (() -> Unit)? = null,
    onMenu: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
            .background(Brush.horizontalGradient(listOf(HeaderStart, HeaderEnd)))
            .statusBarsPadding()
            .padding(
                start = if (onBack != null || onMenu != null) 8.dp else 20.dp,
                end = 12.dp,
                top = 20.dp,
                bottom = 20.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            TactileIconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White
                )
            }
        } else if (onMenu != null) {
            TactileIconButton(onClick = onMenu) {
                Icon(
                    Icons.Filled.Menu,
                    contentDescription = "Menu",
                    tint = Color.White
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f)
            )
        }
        trailing()
    }
}

@Composable
fun TransactionFields(
    nameLabel: String,
    name: String,
    onNameChange: (String) -> Unit,
    categoryOptions: List<String>,
    category: String,
    onCategoryChange: (String) -> Unit,
    amount: String,
    onAmountChange: (String) -> Unit,
    dateMillis: Long,
    onDateChange: (Long) -> Unit,
    note: String,
    onNoteChange: (String) -> Unit,
    showRecurring: Boolean = false,
    recurringTitle: String = "Recurring Expense",
    recurringSubtitle: String = "Auto-apply between selected dates",
    showDayPicker: Boolean = false,
    isRecurring: Boolean = false,
    onRecurringChange: (Boolean) -> Unit = {},
    recurringDays: String = "",
    onRecurringDaysChange: (String) -> Unit = {},
    recurringStartDateMillis: Long = System.currentTimeMillis(),
    onRecurringStartDateChange: (Long) -> Unit = {},
    recurringEndDateMillis: Long = System.currentTimeMillis(),
    onRecurringEndDateChange: (Long) -> Unit = {},
    customCategory: String = "",
    onCustomCategoryChange: (String) -> Unit = {},
    showCustomCategoryField: Boolean = false
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            label = { RequiredLabel(nameLabel) },
            singleLine = true,
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))

        DropdownField(
            label = "Category",
            options = categoryOptions,
            selected = category,
            onSelected = onCategoryChange,
            modifier = Modifier.fillMaxWidth()
        )

        SpendWitAnimatedVisibility(visible = showCustomCategoryField && Categories.isOther(category)) {
            Column {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = customCategory,
                    onValueChange = {
                        if (it.length <= Categories.MAX_CUSTOM_CATEGORY_LENGTH) {
                            onCustomCategoryChange(it)
                        }
                    },
                    label = { Text("Custom Category (optional)") },
                    placeholder = { Text("Enter custom category") },
                    singleLine = true,
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = amount,
            onValueChange = { if (it.matches(amountPattern)) onAmountChange(it) },
            label = { RequiredLabel("Amount") },
            prefix = { Text("₹") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))

        DateField(
            dateMillis = dateMillis,
            onDateSelected = onDateChange,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))

        if (showRecurring) {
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
                                recurringTitle,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                recurringSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isRecurring,
                            onCheckedChange = onRecurringChange,
                            colors = appSwitchColors()
                        )
                    }

                    SpendWitAnimatedVisibility(visible = isRecurring) {
                        Column {
                            if (showDayPicker) {
                                Spacer(Modifier.height(10.dp))
                                val selectedDays = remember(recurringDays) {
                                    parseRecurringDays(recurringDays)
                                }
                                RecurringDayBubblesRow(
                                    selectedDays = selectedDays,
                                    onToggleDay = { day ->
                                        val updated = if (day in selectedDays) selectedDays - day else selectedDays + day
                                        onRecurringDaysChange(formatRecurringDaysCsv(updated))
                                    }
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DateField(
                                    dateMillis = recurringStartDateMillis,
                                    onDateSelected = onRecurringStartDateChange,
                                    label = "Start Date",
                                    modifier = Modifier.weight(1f)
                                )
                                DateField(
                                    dateMillis = recurringEndDateMillis,
                                    onDateSelected = onRecurringEndDateChange,
                                    label = "End Date",
                                    allowFutureDates = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        OutlinedTextField(
            value = note,
            onValueChange = onNoteChange,
            label = { Text("Notes (optional)") },
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun DateField(
    dateMillis: Long,
    onDateSelected: (Long) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Date",
    allowFutureDates: Boolean = false
) {
    val context = LocalContext.current

    val initialDate = remember(dateMillis) {
        Instant.ofEpochMilli(dateMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
    }

    val showDatePicker = {
        val dialog = android.app.DatePickerDialog(
            context,
            R.style.SpendWitDatePickerTheme,
            { _, year, month, dayOfMonth ->
                val selectedLocalDate = LocalDate.of(year, month + 1, dayOfMonth)
                val selectedMillis = selectedLocalDate
                    .atStartOfDay(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
                onDateSelected(selectedMillis)
            },
            initialDate.year,
            initialDate.monthValue - 1,
            initialDate.dayOfMonth
        )

        val minCalendar = java.util.Calendar.getInstance().apply {
            set(1946, java.util.Calendar.JANUARY, 1, 0, 0, 0)
        }
        dialog.datePicker.minDate = minCalendar.timeInMillis

        if (!allowFutureDates) {
            val maxCalendar = java.util.Calendar.getInstance().apply {
                timeInMillis = System.currentTimeMillis()
            }
            dialog.datePicker.maxDate = maxCalendar.timeInMillis
        }

        dialog.show()
    }

    Box(modifier = modifier) {
        OutlinedTextField(
            value = formatDate(dateMillis),
            onValueChange = {},
            readOnly = true,
            label = { RequiredLabel(label) },
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable { showDatePicker() }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DropdownField(
    label: String,
    options: List<String>,
    selected: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = it },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { RequiredLabel(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = fieldColors(),
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
        )
        AnchoredDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.exposedDropdownSize(matchAnchorWidth = true)
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onSelected(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

// One card for an expense OR an income entry
@Composable
fun TransactionRow(
    title: String,
    category: String,
    note: String,
    dateMillis: Long,
    amountCents: Long,
    isIncome: Boolean,
    isRecurring: Boolean = false,
    recurringInfo: String? = null,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    category.take(1),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (isRecurring) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                "Recurring",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Text(
                    category,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!recurringInfo.isNullOrBlank()) {
                    Text(
                        recurringInfo,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
                if (note.isNotBlank()) {
                    Text(note, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    formatDate(dateMillis),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    (if (isIncome) "+" else "-") + formatMoney(amountCents),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isIncome) incomeGreen() else expenseRed()
                )
                TactileTextButton(
                    onClick = onEdit,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.height(32.dp)
                ) { Text("Edit") }
                TactileTextButton(
                    onClick = onDelete,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.height(32.dp)
                ) { Text("Delete") }
            }
        }
    }
}

@Composable
fun ConfirmDeleteDialog(
    title: String,
    name: String,
    amountCents: Long,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Text(
                "\"$name\" (${formatMoney(amountCents)}) will be permanently deleted. " +
                        "This can't be undone."
            )
        },
        confirmButton = {
            TactileTextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) { Text("Delete") }
        },
        dismissButton = {
            TactileTextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}