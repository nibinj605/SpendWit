package com.example.spendwit.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "spendwit_prefs")

data class UserProfile(
    val name: String,
    val email: String
)

sealed interface ProfileState {
    data object Loading : ProfileState
    data object Missing : ProfileState
    data class Ready(val profile: UserProfile) : ProfileState
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

class UserPreferences(private val context: Context) {

    private object Keys {
        val NAME = stringPreferencesKey("name")
        val EMAIL = stringPreferencesKey("email")
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val FINGERPRINT_LOCK = booleanPreferencesKey("fingerprint_lock")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LAST_SYNC = longPreferencesKey("last_sync")
        val REMINDERS_ENABLED = booleanPreferencesKey("reminders_enabled")
        val REMINDER_INTERVAL_HOURS = intPreferencesKey("reminder_interval_hours")
        val REMINDER_START_HOUR = intPreferencesKey("reminder_start_hour")
        val REMINDER_END_HOUR = intPreferencesKey("reminder_end_hour")
        val WHATS_NEW_VIEWED_VERSION = stringPreferencesKey("whats_new_viewed_version")
        val NOTIFIED_FAMILY_REQUESTS = stringSetPreferencesKey("notified_family_requests")
        // Kept across clearAccountData so sign-out/re-register loops still hit the cooldown
        val LOCAL_REGISTER_LAST_MS = longPreferencesKey("local_register_last_ms")
        val LOCAL_REGISTER_COUNT = intPreferencesKey("local_register_count")
    }

    val profile: Flow<UserProfile?> = context.dataStore.data.map { prefs ->
        val name = prefs[Keys.NAME]
        val email = prefs[Keys.EMAIL]
        if (name != null && email != null) UserProfile(name, email) else null
    }

    suspend fun save(profile: UserProfile) {
        context.dataStore.edit { prefs ->
            prefs[Keys.NAME] = profile.name
            prefs[Keys.EMAIL] = profile.email
        }
    }

    val fingerprintLock: Flow<Boolean> =
        context.dataStore.data.map { it[Keys.FINGERPRINT_LOCK] ?: false }

    suspend fun setFingerprintLock(enabled: Boolean) {
        context.dataStore.edit { it[Keys.FINGERPRINT_LOCK] = enabled }
    }

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        prefs[Keys.THEME_MODE]
            ?.let { saved -> runCatching { ThemeMode.valueOf(saved) }.getOrNull() }
            ?: prefs[Keys.DARK_MODE]?.let { dark -> if (dark) ThemeMode.DARK else ThemeMode.LIGHT }
            ?: ThemeMode.SYSTEM
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    val lastSync: Flow<Long> = context.dataStore.data.map { it[Keys.LAST_SYNC] ?: 0L }

    suspend fun setLastSync(millis: Long) {
        context.dataStore.edit { it[Keys.LAST_SYNC] = millis }
    }

    val remindersEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[Keys.REMINDERS_ENABLED] ?: true }

    suspend fun setRemindersEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.REMINDERS_ENABLED] = enabled }
    }

    val reminderIntervalHours: Flow<Int> =
        context.dataStore.data.map { it[Keys.REMINDER_INTERVAL_HOURS] ?: 1 }

    suspend fun setReminderIntervalHours(hours: Int) {
        context.dataStore.edit { it[Keys.REMINDER_INTERVAL_HOURS] = hours.coerceIn(1, 8) }
    }

    val reminderStartHour: Flow<Int> =
        context.dataStore.data.map { it[Keys.REMINDER_START_HOUR] ?: 9 }

    suspend fun setReminderStartHour(hour: Int) {
        context.dataStore.edit { it[Keys.REMINDER_START_HOUR] = hour.coerceIn(0, 23) }
    }

    val reminderEndHour: Flow<Int> =
        context.dataStore.data.map { it[Keys.REMINDER_END_HOUR] ?: 21 }

    suspend fun setReminderEndHour(hour: Int) {
        context.dataStore.edit { it[Keys.REMINDER_END_HOUR] = hour.coerceIn(0, 23) }
    }

    val whatsNewViewedVersion: Flow<String> =
        context.dataStore.data.map { it[Keys.WHATS_NEW_VIEWED_VERSION] ?: "" }

    suspend fun setWhatsNewViewedVersion(version: String) {
        context.dataStore.edit { it[Keys.WHATS_NEW_VIEWED_VERSION] = version }
    }

    suspend fun lastPull(uid: String): Long =
        context.dataStore.data.first()[longPreferencesKey("last_pull_$uid")] ?: 0L

    suspend fun setLastPull(uid: String, millis: Long) {
        context.dataStore.edit { it[longPreferencesKey("last_pull_$uid")] = millis }
    }

    suspend fun hasNotifiedFamilyRequest(key: String): Boolean {
        val set = context.dataStore.data.first()[Keys.NOTIFIED_FAMILY_REQUESTS] ?: emptySet()
        return key in set
    }

    suspend fun markFamilyRequestNotified(key: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.NOTIFIED_FAMILY_REQUESTS] ?: emptySet()
            prefs[Keys.NOTIFIED_FAMILY_REQUESTS] = current + key
        }
    }

    val localRegisterState: Flow<Pair<Long, Int>> = context.dataStore.data.map { prefs ->
        val lastMs = prefs[Keys.LOCAL_REGISTER_LAST_MS] ?: 0L
        val count = prefs[Keys.LOCAL_REGISTER_COUNT] ?: 0
        lastMs to count
    }

    suspend fun recordLocalRegistration(nowMs: Long = System.currentTimeMillis()) {
        context.dataStore.edit { prefs ->
            val lastMs = prefs[Keys.LOCAL_REGISTER_LAST_MS] ?: 0L
            val count = prefs[Keys.LOCAL_REGISTER_COUNT] ?: 0
            val nextCount = LocalRegistrationCooldown.nextAttemptCount(nowMs, lastMs, count)
            prefs[Keys.LOCAL_REGISTER_LAST_MS] = nowMs
            prefs[Keys.LOCAL_REGISTER_COUNT] = nextCount
        }
    }

    suspend fun clearAccountData(uid: String?) {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.NAME)
            prefs.remove(Keys.EMAIL)
            prefs.remove(Keys.LAST_SYNC)
            prefs.remove(Keys.NOTIFIED_FAMILY_REQUESTS)
            if (uid != null) prefs.remove(longPreferencesKey("last_pull_$uid"))
        }
    }
}

object LocalRegistrationCooldown {
    const val WINDOW_MS = 10 * 60_000L // 10-minute rolling window

    fun cooldownForAttempt(attemptsInWindow: Int): Long = when {
        attemptsInWindow < 2 -> 0L
        attemptsInWindow == 2 -> 30_000L
        attemptsInWindow == 3 -> 60_000L
        attemptsInWindow == 4 -> 2 * 60_000L
        else -> 5 * 60_000L
    }

    fun computeRemainingMs(
        nowMs: Long,
        lastRegisterMs: Long,
        attemptsInWindow: Int
    ): Long {
        if (lastRegisterMs <= 0L) return 0L
        if (nowMs - lastRegisterMs >= WINDOW_MS) return 0L
        val cooldown = cooldownForAttempt(attemptsInWindow)
        if (cooldown <= 0L) return 0L
        return maxOf(0L, (lastRegisterMs + cooldown) - nowMs)
    }

    fun nextAttemptCount(
        nowMs: Long,
        lastRegisterMs: Long,
        attemptsInWindow: Int
    ): Int = if (lastRegisterMs <= 0L || nowMs - lastRegisterMs >= WINDOW_MS) 1 else attemptsInWindow + 1

    fun formatWaitTime(remainingMs: Long): String {
        val totalSeconds = ((remainingMs + 999L) / 1000L).coerceAtLeast(1L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return when {
            minutes == 0L -> "${seconds}s"
            seconds == 0L -> "${minutes}m"
            else -> "${minutes}m ${seconds}s"
        }
    }
}