package com.example.spendwit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.spendwit.data.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val prefs = UserPreferences(context)

        CoroutineScope(Dispatchers.IO).launch {
            val enabled = prefs.remindersEnabled.first()
            if (!enabled) return@launch

            if (action == Intent.ACTION_BOOT_COMPLETED) {
                val interval = prefs.reminderIntervalHours.first()
                ReminderManager.scheduleReminder(context, interval)
                return@launch
            }

            val startHour = prefs.reminderStartHour.first()
            val endHour = prefs.reminderEndHour.first()
            val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

            if (currentHour in startHour..endHour) {
                ReminderManager.sendNotification(context)
            }
        }
    }
}
