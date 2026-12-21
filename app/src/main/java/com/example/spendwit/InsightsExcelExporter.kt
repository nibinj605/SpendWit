package com.example.spendwit

import android.content.Context
import android.net.Uri
import com.example.spendwit.data.Expense
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

const val EXCEL_MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

private const val STYLE_DEFAULT = 0
private const val STYLE_TITLE = 1
private const val STYLE_SUBTITLE = 2
private const val STYLE_SECTION = 3
private const val STYLE_TABLE_HEADER = 4
private const val STYLE_TABLE_HEADER_RIGHT = 5
private const val STYLE_TEXT_BOLD = 6
private const val STYLE_CURRENCY = 7
private const val STYLE_CURRENCY_POSITIVE = 8
private const val STYLE_CURRENCY_NEGATIVE = 9
private const val STYLE_CURRENCY_TEAL = 10
private const val STYLE_PERCENT = 11
private const val STYLE_PERCENT_NEGATIVE = 12
private const val STYLE_INTEGER = 13
private const val STYLE_TOTAL_LABEL = 14
private const val STYLE_TOTAL_CURRENCY = 15
private const val STYLE_TOTAL_PERCENT = 16
private const val STYLE_TOTAL_INT = 17
private const val STYLE_MUTED = 18

private sealed interface XlsxCell {
    val style: Int

    data class Text(val value: String, override val style: Int = STYLE_DEFAULT) : XlsxCell
    data class Number(val value: Double, override val style: Int = STYLE_DEFAULT) : XlsxCell
    data class Formula(
        val expression: String,
        val cachedValue: Double,
        override val style: Int = STYLE_DEFAULT,
    ) : XlsxCell
    data class Empty(override val style: Int = STYLE_DEFAULT) : XlsxCell
}

private data class XlsxRow(
    val cells: List<XlsxCell>,
    val heightPt: Double? = null,
)

private data class XlsxSheet(
    val name: String,
    val rows: List<XlsxRow>,
    val frozenHeaderRows: Int = 0,
    val autoFilterRange: String? = null,
    val mergedRanges: List<String> = emptyList(),
    val columnWidths: List<Double>? = null,
)

private data class ExcelMonthRow(
    val label: String,
    val incomeCents: Long,
    val spentCents: Long,
    val investedCents: Long,
)

private data class ExcelTransactionRow(
    val dateMillis: Long,
    val dateLabel: String,
    val type: String,
    val name: String,
    val category: String,
    val amountCents: Long,
    val recurring: String,
    val note: String,
)

suspend fun exportInsightsExcel(
    context: Context,
    uri: Uri,
    request: InsightsPdfRequest,
): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val stream = context.contentResolver.openOutputStream(uri)
            ?: error("Unable to open output stream for selected file")
        stream.use { writeInsightsExcel(it, request) }
    }
}

internal fun writeInsightsExcel(outputStream: OutputStream, request: InsightsPdfRequest) {
    val sheets = buildInsightsSheets(request)
    ZipOutputStream(outputStream).use { zip ->
        zip.putUtf8Entry("[Content_Types].xml", buildContentTypesXml(sheets.size))
        zip.putUtf8Entry("_rels/.rels", buildRootRelsXml())
        zip.putUtf8Entry("xl/workbook.xml", buildWorkbookXml(sheets))
        zip.putUtf8Entry("xl/_rels/workbook.xml.rels", buildWorkbookRelsXml(sheets.size))
        zip.putUtf8Entry("xl/styles.xml", buildStylesXml())
        sheets.forEachIndexed { index, sheet ->
            zip.putUtf8Entry("xl/worksheets/sheet${index + 1}.xml", buildWorksheetXml(sheet))
        }
    }
}

internal fun buildInsightsExcelBytes(request: InsightsPdfRequest): ByteArray {
    val out = ByteArrayOutputStream()
    writeInsightsExcel(out, request)
    return out.toByteArray()
}

private fun buildInsightsSheets(request: InsightsPdfRequest): List<XlsxSheet> {
    val zone = ZoneId.systemDefault()
    val activeExpenses = request.expenses.filter { !it.deleted }
    val activeIncomes = request.incomes.filter { !it.deleted }
    val incomePairs = activeIncomes.map { it.dateMillis to it.amountCents }
    val monthFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())
    val dateFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.getDefault())
    val generatedAt = LocalDateTime.now().format(
        DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", Locale.getDefault())
    )

    val periodExpenses: List<Expense>
    val periodIncomePairs: List<Pair<Long, Long>>
    val periodIncomes = when (request.mode) {
        InsightsMode.MONTHLY -> {
            val selectedYM = YearMonth.now().plusMonths(request.monthOffset.toLong())
            val startMillis = selectedYM.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val endMillis = selectedYM.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            periodExpenses = activeExpenses.filter { it.dateMillis in startMillis until endMillis }
            activeIncomes.filter { it.dateMillis in startMillis until endMillis }
        }

        InsightsMode.YEARLY -> {
            val year = LocalDate.now().year + request.yearOffset
            periodExpenses = activeExpenses.filter {
                Instant.ofEpochMilli(it.dateMillis).atZone(zone).toLocalDate().year == year
            }
            activeIncomes.filter {
                Instant.ofEpochMilli(it.dateMillis).atZone(zone).toLocalDate().year == year
            }
        }

        InsightsMode.RANGE -> {
            val startMillis = request.startYM.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val endMillis = request.endYM.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            periodExpenses = activeExpenses.filter { it.dateMillis in startMillis until endMillis }
            activeIncomes.filter { it.dateMillis in startMillis until endMillis }
        }
    }
    periodIncomePairs = periodIncomes.map { it.dateMillis to it.amountCents }

    val (periodSpent, periodInvested) = splitSpentAndInvested(periodExpenses)
    val periodIncome = periodIncomePairs.sumOf { it.second }
    val periodNet = periodIncome - periodSpent
    val periodRate = if (periodIncome > 0) periodNet.toDouble() / periodIncome.toDouble() else null

    val earliestAllMillis = listOfNotNull(
        activeExpenses.minOfOrNull { it.dateMillis },
        incomePairs.minOfOrNull { it.first },
    ).minOrNull()

    val summaryRows = mutableListOf<XlsxRow>()
    val reportTitle = if (request.scope == InsightsScope.PERSONAL) {
        "SpendWit — Personal Insights Report"
    } else {
        "SpendWit — Family Insights Report"
    }
    summaryRows += XlsxRow(
        cells = listOf(XlsxCell.Text(reportTitle, STYLE_TITLE), XlsxCell.Empty(STYLE_TITLE)),
        heightPt = 28.0,
    )
    summaryRows += XlsxRow(
        cells = listOf(
            XlsxCell.Text("${request.mode.label} · ${request.periodLabel}", STYLE_SUBTITLE),
            XlsxCell.Empty(STYLE_SUBTITLE),
        ),
        heightPt = 20.0,
    )
    summaryRows += XlsxRow(
        cells = listOf(XlsxCell.Text("Generated", STYLE_MUTED), XlsxCell.Text(generatedAt, STYLE_MUTED)),
    )
    if (request.scope == InsightsScope.FAMILY && request.memberNames.isNotEmpty()) {
        summaryRows += XlsxRow(
            cells = listOf(
                XlsxCell.Text("Family Members", STYLE_MUTED),
                XlsxCell.Text(request.memberNames.joinToString(", "), STYLE_MUTED),
            ),
        )
    }
    summaryRows += XlsxRow(emptyList(), heightPt = 8.0)

    // Period Summary
    summaryRows += XlsxRow(
        cells = listOf(
            XlsxCell.Text("Period Summary · ${request.periodLabel}", STYLE_SECTION),
            XlsxCell.Empty(STYLE_SECTION),
        ),
        heightPt = 22.0,
    )
    summaryRows += XlsxRow(
        cells = listOf(
            XlsxCell.Text("Metric", STYLE_TABLE_HEADER),
            XlsxCell.Text("Value", STYLE_TABLE_HEADER_RIGHT),
        ),
        heightPt = 20.0,
    )
    summaryRows += metricCurrencyRow("Total Income", periodIncome)
    summaryRows += metricCurrencyRow("Total Spent", periodSpent)
    summaryRows += metricCurrencyRow(
        label = if (periodNet < 0) "Overspent" else "Net Saved",
        cents = abs(periodNet),
        style = if (periodNet < 0) STYLE_CURRENCY_NEGATIVE else STYLE_CURRENCY_POSITIVE,
    )
    summaryRows += metricCurrencyRow(
        label = "Invested / Saved",
        cents = periodInvested,
        style = if (periodInvested > 0) STYLE_CURRENCY_TEAL else STYLE_CURRENCY,
    )

    val monthlyRows = mutableListOf<ExcelMonthRow>()
    when (request.mode) {
        InsightsMode.MONTHLY -> Unit

        InsightsMode.YEARLY -> {
            val today = LocalDate.now()
            val year = today.year + request.yearOffset
            val lastIndex = if (year == today.year) today.monthValue - 1 else 11
            val spentByMonth = monthlyTotalsForPdf(
                activeExpenses.filter { it.category !in Categories.savingsCategories }
                    .map { it.dateMillis to it.amountCents },
                year,
                zone,
            )
            val investedByMonth = monthlyTotalsForPdf(
                activeExpenses.filter { it.category in Categories.savingsCategories }
                    .map { it.dateMillis to it.amountCents },
                year,
                zone,
            )
            val incomeByMonth = monthlyTotalsForPdf(incomePairs, year, zone)
            val activeMonths = countActiveMonthsInRange(
                earliestMillis = earliestAllMillis,
                startYM = YearMonth.of(year, 1),
                endYM = YearMonth.of(year, lastIndex + 1),
                zone = zone,
            )
            val avgSpent = periodSpent / maxOf(1, activeMonths)
            val monthNames = (1..12).map { Month.of(it).getDisplayName(JTextStyle.SHORT, Locale.getDefault()) }
            val peakIndex = (0..lastIndex).filter { spentByMonth[it] > 0 }.maxByOrNull { spentByMonth[it] }

            summaryRows += metricCurrencyRow("Average Spent / Month", avgSpent)
            if (peakIndex != null) {
                summaryRows += metricCurrencyRow("Peak Month (${monthNames[peakIndex]})", spentByMonth[peakIndex])
            }
            for (i in 0..lastIndex) {
                monthlyRows += ExcelMonthRow(
                    label = "${monthNames[i]} $year",
                    incomeCents = incomeByMonth[i],
                    spentCents = spentByMonth[i],
                    investedCents = investedByMonth[i],
                )
            }
        }

        InsightsMode.RANGE -> {
            val activeMonths = countActiveMonthsInRange(
                earliestMillis = earliestAllMillis,
                startYM = request.startYM,
                endYM = request.endYM,
                zone = zone,
            )
            val avgSpent = periodSpent / maxOf(1, activeMonths)
            summaryRows += metricCurrencyRow("Average Spent / Month", avgSpent)

            var cursor = request.startYM
            while (!cursor.isAfter(request.endYM)) {
                val mStart = cursor.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val mEnd = cursor.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val mIncome = incomePairs.filter { it.first in mStart until mEnd }.sumOf { it.second }
                val (mSpent, mInvested) = splitSpentAndInvested(
                    periodExpenses.filter { it.dateMillis in mStart until mEnd }
                )
                monthlyRows += ExcelMonthRow(
                    label = cursor.format(monthFormatter),
                    incomeCents = mIncome,
                    spentCents = mSpent,
                    investedCents = mInvested,
                )
                cursor = cursor.plusMonths(1)
            }
        }
    }

    summaryRows += XlsxRow(
        cells = listOf(
            XlsxCell.Text("Savings Rate"),
            if (periodRate != null) {
                XlsxCell.Number(periodRate, if (periodRate < 0) STYLE_PERCENT_NEGATIVE else STYLE_PERCENT)
            } else {
                XlsxCell.Text("—", STYLE_MUTED)
            },
        ),
    )

    // All-time summary
    val allIncome = incomePairs.sumOf { it.second }
    val (allSpent, allInvested) = splitSpentAndInvested(activeExpenses)
    val allNet = allIncome - allSpent
    val allRate = if (allIncome > 0) allNet.toDouble() / allIncome.toDouble() else null
    val joinedSubtitle = if (earliestAllMillis == null) {
        "No transactions yet"
    } else {
        val date = Instant.ofEpochMilli(earliestAllMillis).atZone(zone).toLocalDate()
        val startYM = YearMonth.of(date.year, date.month)
        val nowYM = YearMonth.now()
        val activeMonths = maxOf(
            1,
            (nowYM.year - startYM.year) * 12 + (nowYM.monthValue - startYM.monthValue) + 1,
        )
        "Since ${date.format(monthFormatter)} · $activeMonths active month${if (activeMonths > 1) "s" else ""}"
    }
    val allTimeTitle = if (request.scope == InsightsScope.PERSONAL) {
        "All-Time Summary (Since You Joined)"
    } else {
        "All-Time Summary (Across Family)"
    }

    summaryRows += XlsxRow(emptyList(), heightPt = 10.0)
    summaryRows += XlsxRow(
        cells = listOf(
            XlsxCell.Text(allTimeTitle, STYLE_SECTION),
            XlsxCell.Empty(STYLE_SECTION),
        ),
        heightPt = 22.0,
    )
    summaryRows += XlsxRow(
        cells = listOf(
            XlsxCell.Text(joinedSubtitle, STYLE_MUTED),
            XlsxCell.Empty(STYLE_MUTED),
        ),
    )
    summaryRows += XlsxRow(
        cells = listOf(
            XlsxCell.Text("Metric", STYLE_TABLE_HEADER),
            XlsxCell.Text("Value", STYLE_TABLE_HEADER_RIGHT),
        ),
        heightPt = 20.0,
    )
    summaryRows += metricCurrencyRow("All-Time Income", allIncome)
    summaryRows += metricCurrencyRow("All-Time Spent", allSpent)
    summaryRows += metricCurrencyRow(
        label = if (allNet < 0) "All-Time Overspent" else "All-Time Net Saved",
        cents = abs(allNet),
        style = if (allNet < 0) STYLE_CURRENCY_NEGATIVE else STYLE_CURRENCY_POSITIVE,
    )
    summaryRows += metricCurrencyRow(
        label = "All-Time Invested / Saved",
        cents = allInvested,
        style = if (allInvested > 0) STYLE_CURRENCY_TEAL else STYLE_CURRENCY,
    )
    summaryRows += XlsxRow(
        cells = listOf(
            XlsxCell.Text("All-Time Savings Rate"),
            if (allRate != null) {
                XlsxCell.Number(allRate, if (allRate < 0) STYLE_PERCENT_NEGATIVE else STYLE_PERCENT)
            } else {
                XlsxCell.Text("—", STYLE_MUTED)
            },
        ),
    )

    val mergedSummary = mutableListOf("A1:B1", "A2:B2")
    val periodSectionTitle = "Period Summary · ${request.periodLabel}"
    val periodSectionRowIndex = summaryRows.indexOfFirst {
        (it.cells.firstOrNull() as? XlsxCell.Text)?.value == periodSectionTitle
    }
    if (periodSectionRowIndex >= 0) {
        val r = periodSectionRowIndex + 1
        mergedSummary += "A$r:B$r"
    }
    val allTimeSectionRowIndex = summaryRows.indexOfFirst {
        (it.cells.firstOrNull() as? XlsxCell.Text)?.value == allTimeTitle
    }
    if (allTimeSectionRowIndex >= 0) {
        val r = allTimeSectionRowIndex + 1
        mergedSummary += "A$r:B$r"
        mergedSummary += "A${r + 1}:B${r + 1}"
    }

    val sheets = mutableListOf<XlsxSheet>()
    sheets += XlsxSheet(
        name = "Summary",
        rows = summaryRows,
        mergedRanges = mergedSummary,
        columnWidths = listOf(34.0, 26.0),
    )

    if (monthlyRows.isNotEmpty()) {
        sheets += buildMonthlySheet(monthlyRows)
    }

    sheets += buildCategoriesSheet(periodExpenses)

    val transactions = buildList {
        periodExpenses.forEach { e ->
            val date = Instant.ofEpochMilli(e.dateMillis).atZone(zone).toLocalDate()
            add(
                ExcelTransactionRow(
                    dateMillis = e.dateMillis,
                    dateLabel = date.format(dateFormatter),
                    type = if (e.category in Categories.savingsCategories) "Investment" else "Expense",
                    name = e.name,
                    category = e.category,
                    amountCents = e.amountCents,
                    recurring = if (e.isRecurring) "Yes" else "No",
                    note = e.note,
                )
            )
        }
        periodIncomes.forEach { i ->
            val date = Instant.ofEpochMilli(i.dateMillis).atZone(zone).toLocalDate()
            add(
                ExcelTransactionRow(
                    dateMillis = i.dateMillis,
                    dateLabel = date.format(dateFormatter),
                    type = "Income",
                    name = i.name,
                    category = i.category,
                    amountCents = i.amountCents,
                    recurring = if (i.isRecurring) "Yes" else "No",
                    note = i.note,
                )
            )
        }
    }.sortedByDescending { it.dateMillis }

    sheets += buildTransactionsSheet(transactions)
    return sheets
}

private fun metricCurrencyRow(
    label: String,
    cents: Long,
    style: Int = STYLE_CURRENCY,
): XlsxRow = XlsxRow(
    cells = listOf(
        XlsxCell.Text(label, STYLE_TEXT_BOLD),
        XlsxCell.Number(cents / 100.0, style),
    ),
)

private fun buildMonthlySheet(monthlyRows: List<ExcelMonthRow>): XlsxSheet {
    val rows = mutableListOf<XlsxRow>()
    rows += XlsxRow(
        cells = listOf(
            XlsxCell.Text("Month", STYLE_TABLE_HEADER),
            XlsxCell.Text("Income (₹)", STYLE_TABLE_HEADER_RIGHT),
            XlsxCell.Text("Spent (₹)", STYLE_TABLE_HEADER_RIGHT),
            XlsxCell.Text("Invested (₹)", STYLE_TABLE_HEADER_RIGHT),
            XlsxCell.Text("Net (₹)", STYLE_TABLE_HEADER_RIGHT),
            XlsxCell.Text("Savings Rate", STYLE_TABLE_HEADER_RIGHT),
        ),
        heightPt = 22.0,
    )

    monthlyRows.forEachIndexed { idx, row ->
        val excelRow = idx + 2
        val income = row.incomeCents / 100.0
        val spent = row.spentCents / 100.0
        val invested = row.investedCents / 100.0
        val net = income - spent
        val rate = if (income > 0.0) net / income else 0.0

        rows += XlsxRow(
            cells = listOf(
                XlsxCell.Text(row.label, STYLE_TEXT_BOLD),
                XlsxCell.Number(income, STYLE_CURRENCY),
                XlsxCell.Number(spent, STYLE_CURRENCY),
                XlsxCell.Number(invested, if (row.investedCents > 0) STYLE_CURRENCY_TEAL else STYLE_CURRENCY),
                XlsxCell.Formula(
                    expression = "B$excelRow-C$excelRow",
                    cachedValue = net,
                    style = if (net < 0.0) STYLE_CURRENCY_NEGATIVE else STYLE_CURRENCY_POSITIVE,
                ),
                if (row.incomeCents > 0) {
                    XlsxCell.Formula(
                        expression = "IF(B$excelRow>0,E$excelRow/B$excelRow,0)",
                        cachedValue = rate,
                        style = if (rate < 0.0) STYLE_PERCENT_NEGATIVE else STYLE_PERCENT,
                    )
                } else {
                    XlsxCell.Text("—", STYLE_MUTED)
                },
            ),
        )
    }

    val lastDataRow = monthlyRows.size + 1
    val totalIncome = monthlyRows.sumOf { it.incomeCents } / 100.0
    val totalSpent = monthlyRows.sumOf { it.spentCents } / 100.0
    val totalInvested = monthlyRows.sumOf { it.investedCents } / 100.0
    val totalNet = totalIncome - totalSpent
    val totalRow = lastDataRow + 1

    rows += XlsxRow(
        cells = listOf(
            XlsxCell.Text("Total", STYLE_TOTAL_LABEL),
            XlsxCell.Formula("SUM(B2:B$lastDataRow)", totalIncome, STYLE_TOTAL_CURRENCY),
            XlsxCell.Formula("SUM(C2:C$lastDataRow)", totalSpent, STYLE_TOTAL_CURRENCY),
            XlsxCell.Formula("SUM(D2:D$lastDataRow)", totalInvested, STYLE_TOTAL_CURRENCY),
            XlsxCell.Formula("B$totalRow-C$totalRow", totalNet, STYLE_TOTAL_CURRENCY),
            if (totalIncome > 0.0) {
                XlsxCell.Formula("IF(B$totalRow>0,E$totalRow/B$totalRow,0)", totalNet / totalIncome, STYLE_TOTAL_PERCENT)
            } else {
                XlsxCell.Text("—", STYLE_TOTAL_LABEL)
            },
        ),
        heightPt = 21.0,
    )

    return XlsxSheet(
        name = "Monthly Breakdown",
        rows = rows,
        frozenHeaderRows = 1,
        autoFilterRange = "A1:F$lastDataRow",
        columnWidths = listOf(16.0, 16.0, 16.0, 16.0, 16.0, 14.0),
    )
}

private fun buildCategoriesSheet(expenses: List<Expense>): XlsxSheet {
    val rows = mutableListOf<XlsxRow>()
    rows += XlsxRow(
        cells = listOf(
            XlsxCell.Text("Category", STYLE_TABLE_HEADER),
            XlsxCell.Text("Type", STYLE_TABLE_HEADER),
            XlsxCell.Text("Transactions", STYLE_TABLE_HEADER_RIGHT),
            XlsxCell.Text("Amount (₹)", STYLE_TABLE_HEADER_RIGHT),
            XlsxCell.Text("Share", STYLE_TABLE_HEADER_RIGHT),
        ),
        heightPt = 22.0,
    )

    if (expenses.isEmpty()) {
        rows += XlsxRow(
            cells = listOf(XlsxCell.Text("No expenses recorded in this period.", STYLE_MUTED)),
        )
        return XlsxSheet(
            name = "Categories",
            rows = rows,
            frozenHeaderRows = 1,
            columnWidths = listOf(28.0, 16.0, 14.0, 18.0, 12.0),
        )
    }

    val grouped = expenses
        .groupBy { it.category }
        .map { (cat, list) -> Triple(cat, list.size, list.sumOf { it.amountCents }) }
        .sortedByDescending { it.third }
    val grandTotal = grouped.sumOf { it.third } / 100.0
    val lastDataRow = grouped.size + 1
    val totalRow = lastDataRow + 1

    grouped.forEachIndexed { idx, (cat, count, sumCents) ->
        val excelRow = idx + 2
        val amount = sumCents / 100.0
        val share = if (grandTotal > 0.0) amount / grandTotal else 0.0
        val type = if (cat in Categories.savingsCategories) "Investment" else "Expense"
        rows += XlsxRow(
            cells = listOf(
                XlsxCell.Text(cat, STYLE_TEXT_BOLD),
                XlsxCell.Text(type, STYLE_DEFAULT),
                XlsxCell.Number(count.toDouble(), STYLE_INTEGER),
                XlsxCell.Number(amount, STYLE_CURRENCY),
                XlsxCell.Formula(
                    expression = "IF(D\$$totalRow>0,D$excelRow/D\$$totalRow,0)",
                    cachedValue = share,
                    style = STYLE_PERCENT,
                ),
            ),
        )
    }

    rows += XlsxRow(
        cells = listOf(
            XlsxCell.Text("Total", STYLE_TOTAL_LABEL),
            XlsxCell.Empty(STYLE_TOTAL_LABEL),
            XlsxCell.Formula("SUM(C2:C$lastDataRow)", expenses.size.toDouble(), STYLE_TOTAL_INT),
            XlsxCell.Formula("SUM(D2:D$lastDataRow)", grandTotal, STYLE_TOTAL_CURRENCY),
            XlsxCell.Formula("SUM(E2:E$lastDataRow)", if (grandTotal > 0.0) 1.0 else 0.0, STYLE_TOTAL_PERCENT),
        ),
        heightPt = 21.0,
    )

    return XlsxSheet(
        name = "Categories",
        rows = rows,
        frozenHeaderRows = 1,
        autoFilterRange = "A1:E$lastDataRow",
        columnWidths = listOf(28.0, 14.0, 14.0, 18.0, 12.0),
    )
}

private fun buildTransactionsSheet(transactions: List<ExcelTransactionRow>): XlsxSheet {
    val rows = mutableListOf<XlsxRow>()
    rows += XlsxRow(
        cells = listOf(
            XlsxCell.Text("Date", STYLE_TABLE_HEADER),
            XlsxCell.Text("Type", STYLE_TABLE_HEADER),
            XlsxCell.Text("Name", STYLE_TABLE_HEADER),
            XlsxCell.Text("Category", STYLE_TABLE_HEADER),
            XlsxCell.Text("Amount (₹)", STYLE_TABLE_HEADER_RIGHT),
            XlsxCell.Text("Recurring", STYLE_TABLE_HEADER),
            XlsxCell.Text("Note", STYLE_TABLE_HEADER),
        ),
        heightPt = 22.0,
    )

    if (transactions.isEmpty()) {
        rows += XlsxRow(
            cells = listOf(XlsxCell.Text("No transactions recorded in this period.", STYLE_MUTED)),
        )
        return XlsxSheet(
            name = "Transactions",
            rows = rows,
            frozenHeaderRows = 1,
            columnWidths = listOf(14.0, 13.0, 26.0, 22.0, 16.0, 12.0, 32.0),
        )
    }

    transactions.forEach { tx ->
        val amountStyle = when (tx.type) {
            "Income" -> STYLE_CURRENCY_POSITIVE
            "Investment" -> STYLE_CURRENCY_TEAL
            else -> STYLE_CURRENCY
        }
        rows += XlsxRow(
            cells = listOf(
                XlsxCell.Text(tx.dateLabel),
                XlsxCell.Text(tx.type),
                XlsxCell.Text(tx.name, STYLE_TEXT_BOLD),
                XlsxCell.Text(tx.category),
                XlsxCell.Number(tx.amountCents / 100.0, amountStyle),
                XlsxCell.Text(tx.recurring),
                XlsxCell.Text(tx.note),
            ),
        )
    }

    return XlsxSheet(
        name = "Transactions",
        rows = rows,
        frozenHeaderRows = 1,
        autoFilterRange = "A1:G${transactions.size + 1}",
        columnWidths = computeColumnWidths(rows, minWidth = 12.0, maxWidth = 42.0),
    )
}

private fun computeColumnWidths(
    rows: List<XlsxRow>,
    minWidth: Double,
    maxWidth: Double,
): List<Double> {
    val maxCols = rows.maxOfOrNull { it.cells.size } ?: return emptyList()
    val widths = DoubleArray(maxCols) { minWidth }
    rows.forEach { row ->
        row.cells.forEachIndexed { col, cell ->
            val len = when (cell) {
                is XlsxCell.Text -> cell.value.length + 3
                is XlsxCell.Number -> 15
                is XlsxCell.Formula -> 15
                is XlsxCell.Empty -> 0
            }
            if (len > widths[col]) {
                widths[col] = len.toDouble().coerceAtMost(maxWidth)
            }
        }
    }
    return widths.toList()
}

private fun ZipOutputStream.putUtf8Entry(name: String, content: String) {
    putNextEntry(ZipEntry(name))
    write(content.toByteArray(StandardCharsets.UTF_8))
    closeEntry()
}

private fun buildContentTypesXml(sheetCount: Int): String = buildString {
    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
    append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
    append("""<Default Extension="xml" ContentType="application/xml"/>""")
    append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
    append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
    for (i in 1..sheetCount) {
        append("""<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
    }
    append("""</Types>""")
}

private fun buildRootRelsXml(): String =
    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
        """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
        """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
        """</Relationships>"""

private fun buildWorkbookXml(sheets: List<XlsxSheet>): String = buildString {
    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """)
    append("""xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
    append("""<sheets>""")
    sheets.forEachIndexed { idx, sheet ->
        val safeName = escapeXml(sanitizeSheetName(sheet.name))
        append("""<sheet name="$safeName" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>""")
    }
    append("""</sheets>""")
    append("""</workbook>""")
}

private fun buildWorkbookRelsXml(sheetCount: Int): String = buildString {
    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
    for (i in 1..sheetCount) {
        append("""<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>""")
    }
    append("""<Relationship Id="rId${sheetCount + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
    append("""</Relationships>""")
}

private fun buildStylesXml(): String =
    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
        """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
        """<numFmts count="2">""" +
        """<numFmt numFmtId="164" formatCode="&quot;₹&quot;#,##0.00;-&quot;₹&quot;#,##0.00;&quot;₹&quot;0.00"/>""" +
        """<numFmt numFmtId="165" formatCode="0.0%"/>""" +
        """</numFmts>""" +
        """<fonts count="9">""" +
        """<font><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font>""" + // 0 default
        """<font><b/><sz val="15"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>""" + // 1 title
        """<font><sz val="11"/><color rgb="FFE2F5EE"/><name val="Calibri"/></font>""" + // 2 subtitle
        """<font><b/><sz val="11"/><color rgb="FF065F46"/><name val="Calibri"/></font>""" + // 3 section / green bold
        """<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>""" + // 4 header white
        """<font><b/><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font>""" + // 5 bold dark
        """<font><b/><sz val="11"/><color rgb="FFB91C1C"/><name val="Calibri"/></font>""" + // 6 negative red
        """<font><sz val="10"/><color rgb="FF64748B"/><name val="Calibri"/></font>""" + // 7 muted
        """<font><b/><sz val="11"/><color rgb="FF0D9488"/><name val="Calibri"/></font>""" + // 8 teal bold
        """</fonts>""" +
        """<fills count="5">""" +
        """<fill><patternFill patternType="none"/></fill>""" + // 0 required
        """<fill><patternFill patternType="gray125"/></fill>""" + // 1 required
        """<fill><patternFill patternType="solid"><fgColor rgb="FF065F46"/></patternFill></fill>""" + // 2 emerald header
        """<fill><patternFill patternType="solid"><fgColor rgb="FFF1F5F9"/></patternFill></fill>""" + // 3 total fill
        """<fill><patternFill patternType="solid"><fgColor rgb="FFECFDF5"/></patternFill></fill>""" + // 4 section tint
        """</fills>""" +
        """<borders count="3">""" +
        """<border><left/><right/><top/><bottom/><diagonal/></border>""" + // 0 none
        """<border><left/><right/><top/><bottom style="thin"><color rgb="FFE2E8F0"/></bottom><diagonal/></border>""" + // 1 row bottom
        """<border><left/><right/><top style="thin"><color rgb="FF065F46"/></top><bottom style="double"><color rgb="FF065F46"/></bottom><diagonal/></border>""" + // 2 total
        """</borders>""" +
        """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
        """<cellXfs count="19">""" +
        """<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment vertical="center"/></xf>""" + // 0 STYLE_DEFAULT
        """<xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="left" vertical="center" indent="1"/></xf>""" + // 1 STYLE_TITLE
        """<xf numFmtId="0" fontId="2" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="left" vertical="center" indent="1"/></xf>""" + // 2 STYLE_SUBTITLE
        """<xf numFmtId="0" fontId="3" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>""" + // 3 STYLE_SECTION
        """<xf numFmtId="0" fontId="4" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>""" + // 4 STYLE_TABLE_HEADER
        """<xf numFmtId="0" fontId="4" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" + // 5 STYLE_TABLE_HEADER_RIGHT
        """<xf numFmtId="0" fontId="5" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment vertical="center"/></xf>""" + // 6 STYLE_TEXT_BOLD
        """<xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" + // 7 STYLE_CURRENCY
        """<xf numFmtId="164" fontId="3" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" + // 8 STYLE_CURRENCY_POSITIVE
        """<xf numFmtId="164" fontId="6" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" + // 9 STYLE_CURRENCY_NEGATIVE
        """<xf numFmtId="164" fontId="8" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" + // 10 STYLE_CURRENCY_TEAL
        """<xf numFmtId="165" fontId="3" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" + // 11 STYLE_PERCENT
        """<xf numFmtId="165" fontId="6" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" + // 12 STYLE_PERCENT_NEGATIVE
        """<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" + // 13 STYLE_INTEGER
        """<xf numFmtId="0" fontId="5" fillId="3" borderId="2" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>""" + // 14 STYLE_TOTAL_LABEL
        """<xf numFmtId="164" fontId="5" fillId="3" borderId="2" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" + // 15 STYLE_TOTAL_CURRENCY
        """<xf numFmtId="165" fontId="5" fillId="3" borderId="2" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" + // 16 STYLE_TOTAL_PERCENT
        """<xf numFmtId="0" fontId="5" fillId="3" borderId="2" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>""" + // 17 STYLE_TOTAL_INT
        """<xf numFmtId="0" fontId="7" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment vertical="center"/></xf>""" + // 18 STYLE_MUTED
        """</cellXfs>""" +
        """<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>""" +
        """</styleSheet>"""

private fun buildWorksheetXml(sheet: XlsxSheet): String = buildString {
    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")

    append("""<sheetViews><sheetView workbookViewId="0">""")
    if (sheet.frozenHeaderRows > 0) {
        val topLeftCell = "A${sheet.frozenHeaderRows + 1}"
        append("""<pane ySplit="${sheet.frozenHeaderRows}" topLeftCell="$topLeftCell" activePane="bottomLeft" state="frozen"/>""")
    }
    append("""</sheetView></sheetViews>""")

    val widths = sheet.columnWidths
    if (!widths.isNullOrEmpty()) {
        append("""<cols>""")
        widths.forEachIndexed { idx, width ->
            val col = idx + 1
            append("""<col min="$col" max="$col" width="${formatNum(width)}" customWidth="1"/>""")
        }
        append("""</cols>""")
    }

    append("""<sheetData>""")
    sheet.rows.forEachIndexed { rowIdx, row ->
        val r = rowIdx + 1
        val htAttr = row.heightPt?.let { """ ht="${formatNum(it)}" customHeight="1"""" } ?: ""
        append("""<row r="$r"$htAttr>""")
        row.cells.forEachIndexed { colIdx, cell ->
            val ref = "${columnRef(colIdx)}$r"
            when (cell) {
                is XlsxCell.Text -> {
                    val escaped = escapeXml(cell.value)
                    append("""<c r="$ref" s="${cell.style}" t="inlineStr"><is><t xml:space="preserve">$escaped</t></is></c>""")
                }
                is XlsxCell.Number -> {
                    append("""<c r="$ref" s="${cell.style}"><v>${formatNum(cell.value)}</v></c>""")
                }
                is XlsxCell.Formula -> {
                    val expr = escapeXml(cell.expression)
                    append("""<c r="$ref" s="${cell.style}"><f>$expr</f><v>${formatNum(cell.cachedValue)}</v></c>""")
                }
                is XlsxCell.Empty -> {
                    append("""<c r="$ref" s="${cell.style}"/>""")
                }
            }
        }
        append("""</row>""")
    }
    append("""</sheetData>""")

    sheet.autoFilterRange?.let {
        append("""<autoFilter ref="$it"/>""")
    }

    if (sheet.mergedRanges.isNotEmpty()) {
        append("""<mergeCells count="${sheet.mergedRanges.size}">""")
        sheet.mergedRanges.forEach { range ->
            append("""<mergeCell ref="$range"/>""")
        }
        append("""</mergeCells>""")
    }

    append("""<pageMargins left="0.5" right="0.5" top="0.6" bottom="0.6" header="0.3" footer="0.3"/>""")
    append("""</worksheet>""")
}

private fun columnRef(index: Int): String {
    var n = index
    val sb = StringBuilder()
    while (n >= 0) {
        sb.append(('A' + (n % 26)))
        n = (n / 26) - 1
    }
    return sb.reverse().toString()
}

private fun sanitizeSheetName(name: String): String =
    name.replace(Regex("""[:\\/?*\[\]]"""), " ").trim().take(31).ifEmpty { "Sheet" }

private fun formatNum(value: Double): String {
    if (!value.isFinite()) return "0"
    val formatted = String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
    return if (formatted.isEmpty() || formatted == "-0") "0" else formatted
}

private fun escapeXml(input: String): String {
    val sb = StringBuilder(input.length)
    for (ch in input) {
        when (ch) {
            '&' -> sb.append("&amp;")
            '<' -> sb.append("&lt;")
            '>' -> sb.append("&gt;")
            '"' -> sb.append("&quot;")
            '\'' -> sb.append("&apos;")
            '\t', '\n', '\r' -> sb.append(ch)
            else -> if (ch.code >= 0x20) sb.append(ch)
        }
    }
    return sb.toString()
}
