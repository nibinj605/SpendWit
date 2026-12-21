package com.example.spendwit

import com.example.spendwit.data.Expense
import com.example.spendwit.data.Income
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.time.YearMonth
import java.time.ZoneId
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class InsightsExcelExporterTest {

    private fun readZipEntries(bytes: ByteArray): Map<String, String> {
        val entries = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes().toString(StandardCharsets.UTF_8)
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return entries
    }

    private fun assertAllXmlValid(entries: Map<String, String>) {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        entries.forEach { (name, xml) ->
            val builder = factory.newDocumentBuilder()
            builder.parse(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8)))
            assertTrue("Expected non-empty XML for $name", xml.isNotBlank())
        }
    }

    private fun sampleDateMillis(ym: YearMonth, day: Int = 10): Long =
        ym.atDay(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun suggestedExcelFileName_usesXlsxExtension() {
        val req = InsightsPdfRequest(
            scope = InsightsScope.PERSONAL,
            mode = InsightsMode.RANGE,
            periodLabel = "Jan 2026 – Mar 2026",
            memberNames = emptyList(),
            expenses = emptyList(),
            incomes = emptyList(),
            monthOffset = 0,
            yearOffset = 0,
            startYM = YearMonth.of(2026, 1),
            endYM = YearMonth.of(2026, 3),
        )
        assertEquals("SpendWit_Personal_Insights_Jan_2026_to_Mar_2026.xlsx", req.suggestedExcelFileName())
        assertEquals("SpendWit_Personal_Insights_Jan_2026_to_Mar_2026.pdf", req.suggestedFileName())
    }

    @Test
    fun monthlyExport_producesValidOoxmlWithThreeSheetsAndEscapedText() {
        val currentYM = YearMonth.now()
        val req = InsightsPdfRequest(
            scope = InsightsScope.PERSONAL,
            mode = InsightsMode.MONTHLY,
            periodLabel = currentYM.toString(),
            memberNames = emptyList(),
            expenses = listOf(
                Expense(
                    name = "Coffee & Snacks <Cafe \"A\">",
                    category = "Food & Dining",
                    amountCents = 45050,
                    note = "Tom's treat & tip",
                    dateMillis = sampleDateMillis(currentYM, 5),
                ),
                Expense(
                    name = "Mutual Fund SIP",
                    category = "Savings & Investments",
                    amountCents = 500000,
                    dateMillis = sampleDateMillis(currentYM, 8),
                ),
                Expense(
                    name = "Deleted Item",
                    category = "Other",
                    amountCents = 99900,
                    dateMillis = sampleDateMillis(currentYM, 9),
                    deleted = true,
                ),
            ),
            incomes = listOf(
                Income(
                    name = "Salary",
                    category = "Salary",
                    amountCents = 5000000,
                    dateMillis = sampleDateMillis(currentYM, 1),
                ),
            ),
            monthOffset = 0,
            yearOffset = 0,
            startYM = currentYM,
            endYM = currentYM,
        )

        val entries = readZipEntries(buildInsightsExcelBytes(req))
        assertAllXmlValid(entries)

        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("_rels/.rels"))
        assertTrue(entries.containsKey("xl/workbook.xml"))
        assertTrue(entries.containsKey("xl/_rels/workbook.xml.rels"))
        assertTrue(entries.containsKey("xl/styles.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet1.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet2.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet3.xml"))
        assertFalse(entries.containsKey("xl/worksheets/sheet4.xml"))

        val transactionsXml = entries.getValue("xl/worksheets/sheet3.xml")
        assertTrue(transactionsXml.contains("Coffee &amp; Snacks &lt;Cafe &quot;A&quot;&gt;"))
        assertTrue(transactionsXml.contains("Tom&apos;s treat &amp; tip"))
        assertTrue(transactionsXml.contains("Investment"))
        assertFalse(transactionsXml.contains("Deleted Item"))
    }

    @Test
    fun rangeFamilyExport_includesMonthlyBreakdownAndMembers() {
        val currentYM = YearMonth.now()
        val prevYM = currentYM.minusMonths(1)
        val req = InsightsPdfRequest(
            scope = InsightsScope.FAMILY,
            mode = InsightsMode.RANGE,
            periodLabel = "$prevYM – $currentYM",
            memberNames = listOf("Alice", "Bob"),
            expenses = listOf(
                Expense(
                    name = "Groceries",
                    category = "Groceries",
                    amountCents = 250000,
                    dateMillis = sampleDateMillis(prevYM, 12),
                ),
                Expense(
                    name = "Electricity",
                    category = "Bills & Utilities",
                    amountCents = 180000,
                    dateMillis = sampleDateMillis(currentYM, 4),
                ),
            ),
            incomes = listOf(
                Income(
                    name = "Monthly Income",
                    category = "Salary",
                    amountCents = 8000000,
                    dateMillis = sampleDateMillis(prevYM, 1),
                ),
            ),
            monthOffset = 0,
            yearOffset = 0,
            startYM = prevYM,
            endYM = currentYM,
        )

        val entries = readZipEntries(buildInsightsExcelBytes(req))
        assertAllXmlValid(entries)

        val workbookXml = entries.getValue("xl/workbook.xml")
        assertTrue(workbookXml.contains("""name="Summary""""))
        assertTrue(workbookXml.contains("""name="Monthly Breakdown""""))
        assertTrue(workbookXml.contains("""name="Categories""""))
        assertTrue(workbookXml.contains("""name="Transactions""""))
        assertTrue(entries.containsKey("xl/worksheets/sheet4.xml"))

        val summaryXml = entries.getValue("xl/worksheets/sheet1.xml")
        assertTrue(summaryXml.contains("Alice, Bob"))
        assertTrue(summaryXml.contains("Family Insights Report"))
    }

    @Test
    fun emptyYearlyExport_producesValidWorkbookWithoutErrors() {
        val currentYM = YearMonth.now()
        val req = InsightsPdfRequest(
            scope = InsightsScope.PERSONAL,
            mode = InsightsMode.YEARLY,
            periodLabel = currentYM.year.toString(),
            memberNames = emptyList(),
            expenses = emptyList(),
            incomes = emptyList(),
            monthOffset = 0,
            yearOffset = 0,
            startYM = currentYM,
            endYM = currentYM,
        )

        val entries = readZipEntries(buildInsightsExcelBytes(req))
        assertAllXmlValid(entries)
        assertTrue(entries.containsKey("xl/worksheets/sheet4.xml"))
        assertTrue(entries.getValue("xl/worksheets/sheet3.xml").contains("No expenses recorded in this period."))
        assertTrue(entries.getValue("xl/worksheets/sheet4.xml").contains("No transactions recorded in this period."))
    }
}
