package com.example.spendwit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class BillParserTest {

    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 12, 14)

    private fun millis(year: Int, month: Int, day: Int): Long =
        LocalDate.of(year, month, day).atStartOfDay(zone).toInstant().toEpochMilli()

    @Test
    fun parsesRestaurantThermalReceipt_prefersGrandTotalAndExtractsFields() {
        val raw = """
            TAX INVOICE
            SPICE GARDEN RESTAURANT
            MG Road, Bengaluru 560001
            GSTIN: 29ABCDE1234F1Z5
            Bill No: SG-4821
            Date: 12/12/2026
            Masala Dosa   2   240.00
            Filter Coffee 2   120.00
            Sub Total         1,186.19
            CGST 2.5%            29.65
            SGST 2.5%            29.66
            Grand Total     ₹1,245.50
            Thank You!
        """.trimIndent()

        val parsed = BillParser.parse(raw, today = today, zone = zone)

        assertTrue(parsed.hasAnyField)
        assertEquals("Spice Garden Restaurant", parsed.name)
        assertEquals("1245.50", parsed.amountText)
        assertEquals("Food", parsed.category)
        assertEquals(millis(2026, 12, 12), parsed.dateMillis)
        assertEquals("Bill #SG-4821", parsed.note)
    }

    @Test
    fun parsesSplitLineTotalAndMonthNameDate() {
        val raw = """
            Apollo Pharmacy
            Invoice No: AP9920
            05 Dec 2026
            Paracetamol 500mg
            Total
            Rs. 450.00
        """.trimIndent()

        val parsed = BillParser.parse(raw, today = today, zone = zone)

        assertEquals("Apollo Pharmacy", parsed.name)
        assertEquals("450.00", parsed.amountText)
        assertEquals("Health", parsed.category)
        assertEquals(millis(2026, 12, 5), parsed.dateMillis)
        assertEquals("Bill #AP9920", parsed.note)
    }

    @Test
    fun parsesFuelReceipt_ignoresQtyAndPhoneNumbers() {
        val raw = """
            INDIAN OIL PETROL PUMP
            Ph: 9876543210
            2026-11-28
            Petrol  Qty: 5
            Amount Payable  INR 520.75
        """.trimIndent()

        val parsed = BillParser.parse(raw, today = today, zone = zone)

        assertEquals("Indian Oil Petrol Pump", parsed.name)
        assertEquals("520.75", parsed.amountText)
        assertEquals("Transport", parsed.category)
        assertEquals(millis(2026, 11, 28), parsed.dateMillis)
    }

    @Test
    fun ignoresFutureDates_andHandlesEmptyTextGracefully() {
        val futureReceipt = """
            Starbucks Coffee
            Date: 25/12/2026
            Total: 320.00
        """.trimIndent()

        val parsedFuture = BillParser.parse(futureReceipt, today = today, zone = zone)
        assertNull(parsedFuture.dateMillis)
        assertEquals("320.00", parsedFuture.amountText)
        assertEquals("Food", parsedFuture.category)

        val emptyParsed = BillParser.parse("   \n  ", today = today, zone = zone)
        assertFalse(emptyParsed.hasAnyField)
    }
}
