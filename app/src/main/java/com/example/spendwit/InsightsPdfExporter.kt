package com.example.spendwit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.example.spendwit.data.Expense
import com.example.spendwit.data.Income
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

data class InsightsPdfRequest(
    val scope: InsightsScope,
    val mode: InsightsMode,
    val periodLabel: String,
    val memberNames: List<String>,
    val expenses: List<Expense>,
    val incomes: List<Income>,
    val monthOffset: Int,
    val yearOffset: Int,
    val startYM: YearMonth,
    val endYM: YearMonth,
) {
    fun suggestedFileName(): String = suggestedFileName("pdf")

    fun suggestedExcelFileName(): String = suggestedFileName("xlsx")

    private fun suggestedFileName(extension: String): String {
        val scopePart = if (scope == InsightsScope.PERSONAL) "Personal_Insights" else "Family_Insights"
        val periodPart = periodLabel
            .replace("–", "to")
            .replace(Regex("[^A-Za-z0-9]+"), "_")
            .trim('_')
        return "SpendWit_${scopePart}_${periodPart}.$extension"
    }
}

private data class PdfStat(
    val label: String,
    val value: String,
    val valueColor: Int = PDF_TEXT_DARK,
)

private data class PdfMonthRow(
    val label: String,
    val incomeCents: Long,
    val spentCents: Long,
    val investedCents: Long,
)

private const val PAGE_WIDTH = 595
private const val PAGE_HEIGHT = 842
private const val PAGE_MARGIN = 36f
private const val CONTENT_WIDTH = PAGE_WIDTH - PAGE_MARGIN * 2f
private const val FOOTER_RESERVE = 40f
private const val MAX_Y = PAGE_HEIGHT - PAGE_MARGIN - FOOTER_RESERVE

private const val PDF_HEADER_START = 0xFF065F46.toInt()
private const val PDF_HEADER_END = 0xFF0F766E.toInt()
private const val PDF_PRIMARY = 0xFF065F46.toInt()
private const val PDF_SECONDARY = 0xFF0D9488.toInt()
private const val PDF_INCOME = 0xFF6366F1.toInt()
private const val PDF_ERROR = 0xFFB91C1C.toInt()
private const val PDF_SURFACE = 0xFFF8FAFC.toInt()
private const val PDF_BORDER = 0xFFE2E8F0.toInt()
private const val PDF_TRACK = 0xFFE2E8F0.toInt()
private const val PDF_TEXT_DARK = 0xFF0F172A.toInt()
private const val PDF_TEXT_MUTED = 0xFF64748B.toInt()

private val pdfChartColors = intArrayOf(
    0xFF115E59.toInt(), 0xFF2DD4BF.toInt(), 0xFFF59E0B.toInt(), 0xFF6366F1.toInt(),
    0xFFEC4899.toInt(), 0xFF84CC16.toInt(), 0xFF0EA5E9.toInt(), 0xFFF97316.toInt(),
    0xFF8B5CF6.toInt(), 0xFF64748B.toInt(),
)

suspend fun exportInsightsPdf(
    context: Context,
    uri: Uri,
    request: InsightsPdfRequest,
): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val document = buildInsightsPdf(request)
        try {
            val stream = context.contentResolver.openOutputStream(uri)
                ?: error("Unable to open output stream for selected file")
            stream.use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }
}

private fun buildInsightsPdf(request: InsightsPdfRequest): PdfDocument {
    val zone = ZoneId.systemDefault()
    val activeExpenses = request.expenses.filter { !it.deleted }
    val activeIncomes = request.incomes.filter { !it.deleted }
    val incomePairs = activeIncomes.map { it.dateMillis to it.amountCents }

    val document = PdfDocument()
    var pageNumber = 0
    var page: PdfDocument.Page? = null
    var canvas: Canvas? = null
    var y = 0f

    fun startNewPage(isFirst: Boolean) {
        page?.let { document.finishPage(it) }
        pageNumber++
        val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
        val newPage = document.startPage(info)
        page = newPage
        val c = newPage.canvas
        canvas = c
        c.drawColor(Color.WHITE)

        y = if (isFirst) {
            drawHeaderBanner(c, request)
        } else {
            drawMiniHeader(c, request)
        }
    }

    fun ensureSpace(neededHeight: Float) {
        if (y + neededHeight > MAX_Y) {
            startNewPage(isFirst = false)
        }
    }

    startNewPage(isFirst = true)

    val monthFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())

    when (request.mode) {
        InsightsMode.MONTHLY -> {
            val selectedYM = YearMonth.now().plusMonths(request.monthOffset.toLong())
            val startMillis = selectedYM.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val endMillis = selectedYM.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val periodExpenses = activeExpenses.filter { it.dateMillis in startMillis until endMillis }
            val periodIncome = incomePairs.filter { it.first in startMillis until endMillis }.sumOf { it.second }

            val (effectiveSpent, invested) = splitSpentAndInvested(periodExpenses)
            val net = periodIncome - effectiveSpent
            val rate = if (periodIncome > 0) net * 100.0 / periodIncome else null

            val stats = listOf(
                PdfStat("Total Income", formatMoney(periodIncome)),
                PdfStat("Total Spent", formatMoney(effectiveSpent)),
                PdfStat(
                    if (net < 0) "Overspent" else "Net Saved",
                    formatMoney(abs(net)),
                    if (net < 0) PDF_ERROR else PDF_PRIMARY,
                ),
                PdfStat("Invested / Saved", if (invested > 0) formatMoney(invested) else "—", PDF_SECONDARY),
                PdfStat(
                    "Savings Rate",
                    rate?.let { String.format(Locale.getDefault(), "%.0f%%", it) } ?: "—",
                    if (rate != null && rate < 0) PDF_ERROR else PDF_PRIMARY,
                ),
            )
            ensureSpace(140f)
            y = drawSectionTitle(canvas!!, y, "Monthly Summary · ${request.periodLabel}")
            y = drawStatsGrid(canvas, y, stats)

            y = drawCategorySection(
                canvasProvider = { canvas!! },
                yProvider = { y },
                setY = { y = it },
                ensureSpace = ::ensureSpace,
                title = "Spending by Category · ${request.periodLabel}",
                expenses = periodExpenses,
                emptyText = "No expenses recorded in ${request.periodLabel}.",
            )
        }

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

            val totalSpent = spentByMonth.take(lastIndex + 1).sum()
            val totalIncome = incomeByMonth.take(lastIndex + 1).sum()
            val net = totalIncome - totalSpent
            val earliestMillis = listOfNotNull(
                activeExpenses.minOfOrNull { it.dateMillis },
                incomePairs.minOfOrNull { it.first },
            ).minOrNull()
            val activeMonths = countActiveMonthsInRange(
                earliestMillis = earliestMillis,
                startYM = YearMonth.of(year, 1),
                endYM = YearMonth.of(year, lastIndex + 1),
                zone = zone,
            )
            val avgSpent = totalSpent / maxOf(1, activeMonths)
            val monthNames = (1..12).map { Month.of(it).getDisplayName(JTextStyle.SHORT, Locale.getDefault()) }
            val peakIndex = (0..lastIndex).filter { spentByMonth[it] > 0 }.maxByOrNull { spentByMonth[it] }
            val rate = if (totalIncome > 0) net * 100.0 / totalIncome else null

            val stats = listOf(
                PdfStat("Total Income", formatMoney(totalIncome)),
                PdfStat("Total Spent", formatMoney(totalSpent)),
                PdfStat(
                    if (net < 0) "Overspent" else "Net Saved",
                    formatMoney(abs(net)),
                    if (net < 0) PDF_ERROR else PDF_PRIMARY,
                ),
                PdfStat("Avg / Month", formatMoney(avgSpent)),
                PdfStat(
                    if (peakIndex != null) "Peak (${monthNames[peakIndex]})" else "Peak Month",
                    if (peakIndex != null) formatMoney(spentByMonth[peakIndex]) else "—",
                ),
                PdfStat(
                    "Savings Rate",
                    rate?.let { String.format(Locale.getDefault(), "%.0f%%", it) } ?: "—",
                    if (rate != null && rate < 0) PDF_ERROR else PDF_PRIMARY,
                ),
            )

            ensureSpace(140f)
            y = drawSectionTitle(canvas!!, y, "$year at a Glance")
            y = drawStatsGrid(canvas!!, y, stats)

            ensureSpace(220f)
            y = drawSectionTitle(canvas!!, y, "Income vs Spending Trend · $year")
            y = drawYearlyChart(canvas!!, y, spentByMonth, incomeByMonth, lastIndex, monthNames)

            val yearExpenses = activeExpenses.filter {
                Instant.ofEpochMilli(it.dateMillis).atZone(zone).toLocalDate().year == year
            }
            y = drawCategorySection(
                canvasProvider = { canvas!! },
                yProvider = { y },
                setY = { y = it },
                ensureSpace = ::ensureSpace,
                title = "Spending by Category · $year",
                expenses = yearExpenses,
                emptyText = "No expenses recorded in $year.",
            )

            val rows = (0..lastIndex).map { i ->
                PdfMonthRow(
                    label = "${monthNames[i]} $year",
                    incomeCents = incomeByMonth[i],
                    spentCents = spentByMonth[i],
                    investedCents = investedByMonth[i],
                )
            }
            drawMonthlyBreakdownSection(
                canvasProvider = { canvas!! },
                yProvider = { y },
                setY = { y = it },
                ensureSpace = ::ensureSpace,
                title = "Monthly Breakdown · $year",
                rows = rows,
            )
        }

        InsightsMode.RANGE -> {
            val rangeStart = request.startYM.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val rangeEnd = request.endYM.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val rangeExpenses = activeExpenses.filter { it.dateMillis in rangeStart until rangeEnd }
            val rangeIncome = incomePairs.filter { it.first in rangeStart until rangeEnd }.sumOf { it.second }
            val (effectiveSpent, invested) = splitSpentAndInvested(rangeExpenses)
            val net = rangeIncome - effectiveSpent
            val rate = if (rangeIncome > 0) net * 100.0 / rangeIncome else null

            val earliestMillis = listOfNotNull(
                activeExpenses.minOfOrNull { it.dateMillis },
                incomePairs.minOfOrNull { it.first },
            ).minOrNull()
            val activeMonths = countActiveMonthsInRange(
                earliestMillis = earliestMillis,
                startYM = request.startYM,
                endYM = request.endYM,
                zone = zone,
            )
            val avgSpent = effectiveSpent / maxOf(1, activeMonths)

            val stats = listOf(
                PdfStat("Total Income", formatMoney(rangeIncome)),
                PdfStat("Total Spent", formatMoney(effectiveSpent)),
                PdfStat(
                    if (net < 0) "Overspent" else "Net Saved",
                    formatMoney(abs(net)),
                    if (net < 0) PDF_ERROR else PDF_PRIMARY,
                ),
                PdfStat("Avg / Month", formatMoney(avgSpent)),
                PdfStat("Invested / Saved", if (invested > 0) formatMoney(invested) else "—", PDF_SECONDARY),
                PdfStat(
                    "Savings Rate",
                    rate?.let { String.format(Locale.getDefault(), "%.0f%%", it) } ?: "—",
                    if (rate != null && rate < 0) PDF_ERROR else PDF_PRIMARY,
                ),
            )
            ensureSpace(140f)
            y = drawSectionTitle(canvas!!, y, "Range Summary · ${request.periodLabel}")
            y = drawStatsGrid(canvas!!, y, stats)

            val months = mutableListOf<YearMonth>()
            var cursor = request.startYM
            while (!cursor.isAfter(request.endYM)) {
                months.add(cursor)
                cursor = cursor.plusMonths(1)
            }
            val rows = months.map { ym ->
                val mStart = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val mEnd = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val mIncome = incomePairs.filter { it.first in mStart until mEnd }.sumOf { it.second }
                val (mSpent, mInvested) = splitSpentAndInvested(
                    rangeExpenses.filter { it.dateMillis in mStart until mEnd }
                )
                PdfMonthRow(
                    label = ym.format(monthFormatter),
                    incomeCents = mIncome,
                    spentCents = mSpent,
                    investedCents = mInvested,
                )
            }
            drawMonthlyBreakdownSection(
                canvasProvider = { canvas!! },
                yProvider = { y },
                setY = { y = it },
                ensureSpace = ::ensureSpace,
                title = "Monthly Breakdown",
                rows = rows,
            )

            drawCategorySection(
                canvasProvider = { canvas!! },
                yProvider = { y },
                setY = { y = it },
                ensureSpace = ::ensureSpace,
                title = "Spending by Category · ${request.periodLabel}",
                expenses = rangeExpenses,
                emptyText = "No expenses recorded in this range.",
            )
        }
    }

    // All-time summary section (included in every exported report)
    val allIncome = incomePairs.sumOf { it.second }
    val (allSpent, allInvested) = splitSpentAndInvested(activeExpenses)
    val allNet = allIncome - allSpent
    val allRate = if (allIncome > 0) allNet * 100.0 / allIncome else null
    val earliestMillis = listOfNotNull(
        activeExpenses.minOfOrNull { it.dateMillis },
        incomePairs.minOfOrNull { it.first },
    ).minOrNull()
    val joinedSubtitle = if (earliestMillis == null) {
        "No transactions yet"
    } else {
        val date = Instant.ofEpochMilli(earliestMillis).atZone(zone).toLocalDate()
        val startYM = YearMonth.of(date.year, date.month)
        val nowYM = YearMonth.now()
        val activeMonths = maxOf(
            1,
            (nowYM.year - startYM.year) * 12 + (nowYM.monthValue - startYM.monthValue) + 1,
        )
        "Since ${date.format(monthFormatter)} · $activeMonths active month${if (activeMonths > 1) "s" else ""}"
    }

    ensureSpace(135f)
    val allTimeTitle = if (request.scope == InsightsScope.PERSONAL) {
        "Total Saved Since You Joined"
    } else {
        "Total Saved Across Family"
    }
    drawAllTimeCard(
        canvas = canvas!!,
        startY = y,
        title = allTimeTitle,
        subtitle = joinedSubtitle,
        netSavedCents = allNet,
        investedCents = allInvested,
        allIncomeCents = allIncome,
        allSpentCents = allSpent,
        savingsRate = allRate,
    )

    page?.let { document.finishPage(it) }

    // Draw page footers after knowing final page count
    // PdfDocument pages cannot be edited after finishPage, so draw footer directly with known count:
    return document
}

internal fun splitSpentAndInvested(expenses: List<Expense>): Pair<Long, Long> {
    var spent = 0L
    var invested = 0L
    expenses.forEach { e ->
        if (e.category in Categories.savingsCategories) invested += e.amountCents
        else spent += e.amountCents
    }
    return spent to invested
}

internal fun countActiveMonthsInRange(
    earliestMillis: Long?,
    startYM: YearMonth,
    endYM: YearMonth,
    zone: ZoneId,
): Int {
    if (earliestMillis == null) {
        return maxOf(1, (endYM.year - startYM.year) * 12 + (endYM.monthValue - startYM.monthValue) + 1)
    }
    val date = Instant.ofEpochMilli(earliestMillis).atZone(zone).toLocalDate()
    val earliestYM = YearMonth.of(date.year, date.month)
    val effectiveStart = if (earliestYM.isAfter(startYM)) earliestYM else startYM
    return if (effectiveStart.isAfter(endYM)) 1
    else (endYM.year - effectiveStart.year) * 12 + (endYM.monthValue - effectiveStart.monthValue) + 1
}

internal fun monthlyTotalsForPdf(
    entries: List<Pair<Long, Long>>,
    year: Int,
    zone: ZoneId,
): List<Long> {
    val totals = LongArray(12)
    entries.forEach { (millis, cents) ->
        val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        if (date.year == year) totals[date.monthValue - 1] += cents
    }
    return totals.toList()
}

private fun drawHeaderBanner(canvas: Canvas, request: InsightsPdfRequest): Float {
    val bannerHeight = if (request.scope == InsightsScope.FAMILY && request.memberNames.isNotEmpty()) 112f else 98f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, PAGE_WIDTH.toFloat(), bannerHeight,
            PDF_HEADER_START, PDF_HEADER_END,
            Shader.TileMode.CLAMP,
        )
    }
    val rect = RectF(0f, 0f, PAGE_WIDTH.toFloat(), bannerHeight)
    canvas.drawRect(rect, paint)

    val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 255, 255, 255)
        textSize = 11f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    canvas.drawText("SPENDWIT", PAGE_MARGIN, 28f, brandPaint)

    val generatedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 255, 255)
        textSize = 9.5f
        textAlign = Paint.Align.RIGHT
    }
    val timestamp = LocalDateTime.now().format(
        DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", Locale.getDefault())
    )
    canvas.drawText("Generated $timestamp", PAGE_WIDTH - PAGE_MARGIN, 28f, generatedPaint)

    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 22f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val reportTitle = if (request.scope == InsightsScope.PERSONAL) {
        "Personal Insights Report"
    } else {
        "Family Insights Report"
    }
    canvas.drawText(reportTitle, PAGE_MARGIN, 56f, titlePaint)

    val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(225, 255, 255, 255)
        textSize = 11.5f
    }
    canvas.drawText("${request.mode.label} · ${request.periodLabel}", PAGE_MARGIN, 76f, subtitlePaint)

    if (request.scope == InsightsScope.FAMILY && request.memberNames.isNotEmpty()) {
        val membersText = "Members: ${request.memberNames.joinToString(", ")}"
        canvas.drawText(truncateText(membersText, subtitlePaint, CONTENT_WIDTH), PAGE_MARGIN, 94f, subtitlePaint)
    }

    drawFooter(canvas)
    return bannerHeight + 22f
}

private fun drawMiniHeader(canvas: Canvas, request: InsightsPdfRequest): Float {
    val label = if (request.scope == InsightsScope.PERSONAL) {
        "SpendWit · Personal Insights (${request.periodLabel})"
    } else {
        "SpendWit · Family Insights (${request.periodLabel})"
    }
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_TEXT_MUTED
        textSize = 9.5f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    canvas.drawText(label, PAGE_MARGIN, 28f, textPaint)

    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_BORDER
        strokeWidth = 1f
    }
    canvas.drawLine(PAGE_MARGIN, 36f, PAGE_WIDTH - PAGE_MARGIN, 36f, linePaint)
    drawFooter(canvas)
    return 54f
}

private fun drawFooter(canvas: Canvas) {
    val lineY = PAGE_HEIGHT - 36f
    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_BORDER
        strokeWidth = 0.8f
    }
    canvas.drawLine(PAGE_MARGIN, lineY, PAGE_WIDTH - PAGE_MARGIN, lineY, linePaint)

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_TEXT_MUTED
        textSize = 8.5f
    }
    canvas.drawText("SpendWit · Track smart. Spend wiser.", PAGE_MARGIN, PAGE_HEIGHT - 20f, textPaint)
}

private fun drawSectionTitle(canvas: Canvas, startY: Float, title: String): Float {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_PRIMARY
        textSize = 13f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    canvas.drawText(title, PAGE_MARGIN, startY + 13f, paint)
    return startY + 24f
}

private fun drawStatsGrid(canvas: Canvas, startY: Float, stats: List<PdfStat>): Float {
    val columns = 3
    val gap = 10f
    val cardWidth = (CONTENT_WIDTH - gap * (columns - 1)) / columns
    val cardHeight = 48f
    var y = startY

    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PDF_SURFACE }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_BORDER
        style = Paint.Style.STROKE
        strokeWidth = 0.8f
    }
    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_TEXT_MUTED
        textSize = 8.5f
    }
    val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    stats.chunked(columns).forEach { row ->
        row.forEachIndexed { colIndex, stat ->
            val left = PAGE_MARGIN + colIndex * (cardWidth + gap)
            val rect = RectF(left, y, left + cardWidth, y + cardHeight)
            canvas.drawRoundRect(rect, 8f, 8f, bgPaint)
            canvas.drawRoundRect(rect, 8f, 8f, borderPaint)

            canvas.drawText(stat.label, left + 10f, y + 17f, labelPaint)
            valuePaint.color = stat.valueColor
            canvas.drawText(truncateText(stat.value, valuePaint, cardWidth - 20f), left + 10f, y + 36f, valuePaint)
        }
        y += cardHeight + gap
    }
    return y + 10f
}

private fun drawYearlyChart(
    canvas: Canvas,
    startY: Float,
    spent: List<Long>,
    income: List<Long>,
    lastIndex: Int,
    monthNames: List<String>,
): Float {
    val cardHeight = 190f
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PDF_SURFACE }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_BORDER
        style = Paint.Style.STROKE
        strokeWidth = 0.8f
    }
    val cardRect = RectF(PAGE_MARGIN, startY, PAGE_WIDTH - PAGE_MARGIN, startY + cardHeight)
    canvas.drawRoundRect(cardRect, 10f, 10f, bgPaint)
    canvas.drawRoundRect(cardRect, 10f, 10f, borderPaint)

    val chartLeft = PAGE_MARGIN + 52f
    val chartRight = PAGE_WIDTH - PAGE_MARGIN - 16f
    val chartTop = startY + 20f
    val chartBottom = startY + cardHeight - 38f
    val chartWidth = chartRight - chartLeft
    val chartHeight = chartBottom - chartTop

    val rawMax = maxOf(
        spent.take(lastIndex + 1).maxOrNull() ?: 0L,
        income.take(lastIndex + 1).maxOrNull() ?: 0L,
    )
    val maxCents = pdfNiceMaxCents(rawMax)

    val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_BORDER
        strokeWidth = 0.8f
        pathEffect = DashPathEffect(floatArrayOf(4f, 4f), 0f)
    }
    val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_TEXT_MUTED
        textSize = 8f
    }

    val gridSteps = 4
    for (i in 0..gridSteps) {
        val gy = chartBottom - (i.toFloat() / gridSteps) * chartHeight
        canvas.drawLine(chartLeft, gy, chartRight, gy, gridPaint)
        val label = formatPdfShortMoney((maxCents / gridSteps) * i)
        axisLabelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(label, chartLeft - 6f, gy + 3f, axisLabelPaint)
    }

    axisLabelPaint.textAlign = Paint.Align.CENTER
    val stepX = if (lastIndex > 0) chartWidth / lastIndex else 0f
    for (i in 0..lastIndex) {
        val gx = if (lastIndex > 0) chartLeft + i * stepX else chartLeft + chartWidth / 2f
        canvas.drawText(monthNames[i], gx, chartBottom + 13f, axisLabelPaint)
    }

    if (maxCents > 0) {
        val incomePath = Path()
        val spentPath = Path()
        for (i in 0..lastIndex) {
            val gx = if (lastIndex > 0) chartLeft + i * stepX else chartLeft + chartWidth / 2f
            val incY = chartBottom - (income[i].toFloat() / maxCents) * chartHeight
            val spY = chartBottom - (spent[i].toFloat() / maxCents) * chartHeight
            if (i == 0) {
                incomePath.moveTo(gx, incY)
                spentPath.moveTo(gx, spY)
            } else {
                incomePath.lineTo(gx, incY)
                spentPath.lineTo(gx, spY)
            }
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        if (lastIndex > 0) {
            linePaint.color = PDF_INCOME
            canvas.drawPath(incomePath, linePaint)
            linePaint.color = PDF_PRIMARY
            canvas.drawPath(spentPath, linePaint)
        }

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0..lastIndex) {
            val gx = if (lastIndex > 0) chartLeft + i * stepX else chartLeft + chartWidth / 2f
            val incY = chartBottom - (income[i].toFloat() / maxCents) * chartHeight
            val spY = chartBottom - (spent[i].toFloat() / maxCents) * chartHeight
            dotPaint.color = PDF_INCOME
            canvas.drawCircle(gx, incY, 2.5f, dotPaint)
            dotPaint.color = PDF_PRIMARY
            canvas.drawCircle(gx, spY, 2.5f, dotPaint)
        }
    }

    // Legend
    val legendY = startY + cardHeight - 13f
    val legendDot = Paint(Paint.ANTI_ALIAS_FLAG)
    val legendText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_TEXT_MUTED
        textSize = 9f
    }
    val centerX = PAGE_WIDTH / 2f
    legendDot.color = PDF_PRIMARY
    canvas.drawCircle(centerX - 52f, legendY - 3f, 3.5f, legendDot)
    canvas.drawText("Spent", centerX - 44f, legendY, legendText)

    legendDot.color = PDF_INCOME
    canvas.drawCircle(centerX + 12f, legendY - 3f, 3.5f, legendDot)
    canvas.drawText("Income", centerX + 20f, legendY, legendText)

    return startY + cardHeight + 18f
}

private fun drawCategorySection(
    canvasProvider: () -> Canvas,
    yProvider: () -> Float,
    setY: (Float) -> Unit,
    ensureSpace: (Float) -> Unit,
    title: String,
    expenses: List<Expense>,
    emptyText: String,
): Float {
    ensureSpace(58f)
    setY(drawSectionTitle(canvasProvider(), yProvider(), title))

    if (expenses.isEmpty()) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PDF_TEXT_MUTED
            textSize = 10f
        }
        canvasProvider().drawText(emptyText, PAGE_MARGIN, yProvider() + 14f, paint)
        val next = yProvider() + 30f
        setY(next)
        return next
    }

    val totals = expenses
        .groupBy { it.category }
        .mapValues { (_, list) -> list.sumOf { it.amountCents } }
        .toList()
        .sortedByDescending { it.second }
    val grandTotal = totals.sumOf { it.second }

    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_TEXT_DARK
        textSize = 10f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_TEXT_DARK
        textSize = 10f
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val pctPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_TEXT_MUTED
        textSize = 9f
        textAlign = Paint.Align.RIGHT
    }
    val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PDF_TRACK }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    totals.forEachIndexed { index, (cat, sum) ->
        ensureSpace(34f)
        val c = canvasProvider()
        val rowY = yProvider()
        val frac = if (grandTotal > 0) (sum.toFloat() / grandTotal).coerceIn(0f, 1f) else 0f
        val barColor = pdfChartColors[index % pdfChartColors.size]

        dotPaint.color = barColor
        c.drawCircle(PAGE_MARGIN + 5f, rowY + 8f, 4f, dotPaint)
        c.drawText(truncateText(cat, labelPaint, CONTENT_WIDTH - 150f), PAGE_MARGIN + 15f, rowY + 11f, labelPaint)

        val pctText = String.format(Locale.getDefault(), "%.1f%%", frac * 100f)
        c.drawText(pctText, PAGE_WIDTH - PAGE_MARGIN - 88f, rowY + 11f, pctPaint)
        c.drawText(formatMoney(sum), PAGE_WIDTH - PAGE_MARGIN, rowY + 11f, amountPaint)

        val barTop = rowY + 17f
        val barRect = RectF(PAGE_MARGIN, barTop, PAGE_WIDTH - PAGE_MARGIN, barTop + 6f)
        c.drawRoundRect(barRect, 3f, 3f, trackPaint)
        if (frac > 0f) {
            fillPaint.color = barColor
            val fillWidth = (CONTENT_WIDTH * frac).coerceAtLeast(4f)
            c.drawRoundRect(RectF(PAGE_MARGIN, barTop, PAGE_MARGIN + fillWidth, barTop + 6f), 3f, 3f, fillPaint)
        }
        setY(rowY + 32f)
    }

    val endY = yProvider() + 10f
    setY(endY)
    return endY
}

private fun drawMonthlyBreakdownSection(
    canvasProvider: () -> Canvas,
    yProvider: () -> Float,
    setY: (Float) -> Unit,
    ensureSpace: (Float) -> Unit,
    title: String,
    rows: List<PdfMonthRow>,
) {
    ensureSpace(64f)
    setY(drawSectionTitle(canvasProvider(), yProvider(), title))

    val colMonth = PAGE_MARGIN + 8f
    val colIncome = PAGE_MARGIN + 185f
    val colSpent = PAGE_MARGIN + 295f
    val colSaved = PAGE_MARGIN + 405f
    val colNet = PAGE_WIDTH - PAGE_MARGIN - 8f

    fun drawTableHeader(c: Canvas, topY: Float): Float {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PDF_SURFACE }
        c.drawRoundRect(RectF(PAGE_MARGIN, topY, PAGE_WIDTH - PAGE_MARGIN, topY + 22f), 5f, 5f, bg)

        val hp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PDF_TEXT_MUTED
            textSize = 9f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        c.drawText("Month", colMonth, topY + 14.5f, hp)
        hp.textAlign = Paint.Align.RIGHT
        c.drawText("Income", colIncome, topY + 14.5f, hp)
        c.drawText("Spent", colSpent, topY + 14.5f, hp)
        c.drawText("Invested", colSaved, topY + 14.5f, hp)
        c.drawText("Net", colNet, topY + 14.5f, hp)
        return topY + 24f
    }

    setY(drawTableHeader(canvasProvider(), yProvider()))

    val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9.2f }
    val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_BORDER
        strokeWidth = 0.6f
    }

    rows.forEach { row ->
        if (yProvider() + 22f > MAX_Y) {
            ensureSpace(22f)
            setY(drawTableHeader(canvasProvider(), yProvider()))
        }
        val c = canvasProvider()
        val ry = yProvider()
        val net = row.incomeCents - row.spentCents

        cellPaint.color = PDF_TEXT_DARK
        cellPaint.textAlign = Paint.Align.LEFT
        cellPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        c.drawText(row.label, colMonth, ry + 14f, cellPaint)

        cellPaint.textAlign = Paint.Align.RIGHT
        cellPaint.typeface = Typeface.DEFAULT
        c.drawText(formatMoney(row.incomeCents), colIncome, ry + 14f, cellPaint)
        c.drawText(formatMoney(row.spentCents), colSpent, ry + 14f, cellPaint)
        cellPaint.color = if (row.investedCents > 0) PDF_SECONDARY else PDF_TEXT_MUTED
        c.drawText(if (row.investedCents > 0) formatMoney(row.investedCents) else "—", colSaved, ry + 14f, cellPaint)

        cellPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        cellPaint.color = if (net >= 0) PDF_PRIMARY else PDF_ERROR
        val netText = if (net >= 0) "+${formatMoney(net)}" else "-${formatMoney(abs(net))}"
        c.drawText(netText, colNet, ry + 14f, cellPaint)

        c.drawLine(PAGE_MARGIN, ry + 20f, PAGE_WIDTH - PAGE_MARGIN, ry + 20f, dividerPaint)
        setY(ry + 22f)
    }

    setY(yProvider() + 14f)
}

private fun drawAllTimeCard(
    canvas: Canvas,
    startY: Float,
    title: String,
    subtitle: String,
    netSavedCents: Long,
    investedCents: Long,
    allIncomeCents: Long,
    allSpentCents: Long,
    savingsRate: Double?,
) {
    val cardHeight = if (investedCents > 0) 118f else 104f
    val rect = RectF(PAGE_MARGIN, startY, PAGE_WIDTH - PAGE_MARGIN, startY + cardHeight)
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PDF_SURFACE }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_PRIMARY
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }
    canvas.drawRoundRect(rect, 10f, 10f, bgPaint)
    canvas.drawRoundRect(rect, 10f, 10f, borderPaint)

    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_PRIMARY
        textSize = 11.5f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    canvas.drawText(title, PAGE_MARGIN + 14f, startY + 20f, titlePaint)

    val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_TEXT_MUTED
        textSize = 9f
    }
    canvas.drawText(subtitle, PAGE_MARGIN + 14f, startY + 33f, subPaint)

    val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (netSavedCents < 0) PDF_ERROR else PDF_PRIMARY
        textSize = 20f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    canvas.drawText(formatMoney(netSavedCents), PAGE_MARGIN + 14f, startY + 56f, heroPaint)

    var dividerY = startY + 67f
    if (investedCents > 0) {
        val invPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PDF_SECONDARY
            textSize = 9f
        }
        canvas.drawText("Includes ${formatMoney(investedCents)} in Savings & Investments", PAGE_MARGIN + 14f, startY + 70f, invPaint)
        dividerY = startY + 81f
    }

    val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_BORDER
        strokeWidth = 0.8f
    }
    canvas.drawLine(PAGE_MARGIN + 14f, dividerY, PAGE_WIDTH - PAGE_MARGIN - 14f, dividerY, dividerPaint)

    val colWidth = (CONTENT_WIDTH - 28f) / 3f
    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PDF_TEXT_MUTED
        textSize = 8.5f
    }
    val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.5f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val stats = listOf(
        Triple("All-Time Income", formatMoney(allIncomeCents), PDF_TEXT_DARK),
        Triple("All-Time Spent", formatMoney(allSpentCents), PDF_TEXT_DARK),
        Triple(
            "All-Time Rate",
            savingsRate?.let { String.format(Locale.getDefault(), "%.0f%%", it) } ?: "—",
            if (savingsRate != null && savingsRate < 0) PDF_ERROR else PDF_PRIMARY,
        ),
    )
    stats.forEachIndexed { idx, (label, value, color) ->
        val x = PAGE_MARGIN + 14f + idx * colWidth
        canvas.drawText(label, x, dividerY + 14f, labelPaint)
        valuePaint.color = color
        canvas.drawText(value, x, dividerY + 28f, valuePaint)
    }
}

private fun pdfNiceMaxCents(rawMax: Long): Long {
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

private fun formatPdfShortMoney(cents: Long): String {
    val rupees = cents / 100.0
    return when {
        rupees >= 1_00_000 -> String.format(Locale.getDefault(), "₹%.1fL", rupees / 1_00_000)
        rupees >= 1_000 -> String.format(Locale.getDefault(), "₹%.1fk", rupees / 1_000)
        else -> String.format(Locale.getDefault(), "₹%.0f", rupees)
    }
}

private fun truncateText(text: String, paint: Paint, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    val ellipsis = "…"
    var len = text.length
    while (len > 0 && paint.measureText(text.substring(0, len) + ellipsis) > maxWidth) {
        len--
    }
    return if (len <= 0) ellipsis else text.substring(0, len) + ellipsis
}
