package com.example.spendwit

import com.example.spendwit.data.LocalRegistrationCooldown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRegistrationGuardTest {

    @Test
    fun nameValidator_acceptsValidInternationalNames() {
        assertTrue(NameValidator.isValid("Alex"))
        assertTrue(NameValidator.isValid("  Alex   Smith  "))
        assertTrue(NameValidator.isValid("O'Brien"))
        assertTrue(NameValidator.isValid("Jean-Luc"))
        assertTrue(NameValidator.isValid("Dr. Rao"))
        assertTrue(NameValidator.isValid("José García"))
        assertTrue(NameValidator.isValid("प्रिया शर्मा"))
    }

    @Test
    fun nameValidator_rejectsShortLongInvalidAndSpamNames() {
        assertNull(NameValidator.validate("   "))
        assertFalse(NameValidator.isValid(""))
        assertNotNull(NameValidator.validate("Al"))
        assertNotNull(NameValidator.validate("A".repeat(NameValidator.MAX_LENGTH + 1)))
        assertNotNull(NameValidator.validate("1234"))
        assertNotNull(NameValidator.validate("Alex123"))
        assertNotNull(NameValidator.validate("😀😀😀"))
        assertNotNull(NameValidator.validate("A.."))
        assertNotNull(NameValidator.validate("aaaa"))
        assertNotNull(NameValidator.validate("a.a"))
    }

    @Test
    fun cooldown_allowsFirstTwoThenEscalatesAndResetsAfterWindow() {
        val t0 = 1_000_000L

        assertEquals(0L, LocalRegistrationCooldown.computeRemainingMs(t0, 0L, 0))
        assertEquals(1, LocalRegistrationCooldown.nextAttemptCount(t0, 0L, 0))
        assertEquals(0L, LocalRegistrationCooldown.computeRemainingMs(t0 + 1_000L, t0, 1))

        assertEquals(2, LocalRegistrationCooldown.nextAttemptCount(t0 + 1_000L, t0, 1))
        assertEquals(25_000L, LocalRegistrationCooldown.computeRemainingMs(t0 + 5_000L, t0, 2))
        assertEquals(0L, LocalRegistrationCooldown.computeRemainingMs(t0 + 30_000L, t0, 2))

        assertEquals(55_000L, LocalRegistrationCooldown.computeRemainingMs(t0 + 5_000L, t0, 3))
        assertEquals(115_000L, LocalRegistrationCooldown.computeRemainingMs(t0 + 5_000L, t0, 4))
        assertEquals(295_000L, LocalRegistrationCooldown.computeRemainingMs(t0 + 5_000L, t0, 5))
        assertEquals(295_000L, LocalRegistrationCooldown.computeRemainingMs(t0 + 5_000L, t0, 10))

        // After 10-minute window, resets cleanly
        assertEquals(0L, LocalRegistrationCooldown.computeRemainingMs(t0 + LocalRegistrationCooldown.WINDOW_MS, t0, 10))
        assertEquals(1, LocalRegistrationCooldown.nextAttemptCount(t0 + LocalRegistrationCooldown.WINDOW_MS, t0, 10))
    }

    @Test
    fun cooldown_formatsWaitTimeCleanly() {
        assertEquals("1s", LocalRegistrationCooldown.formatWaitTime(100L))
        assertEquals("28s", LocalRegistrationCooldown.formatWaitTime(27_200L))
        assertEquals("1m", LocalRegistrationCooldown.formatWaitTime(60_000L))
        assertEquals("1m 15s", LocalRegistrationCooldown.formatWaitTime(75_000L))
    }
}
