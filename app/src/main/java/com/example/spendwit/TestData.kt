package com.example.spendwit

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.room.withTransaction
import com.example.spendwit.data.AppDatabase
import com.example.spendwit.data.Expense
import com.example.spendwit.data.Income
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToLong

// Loads optional test data from a file on debug builds only. Test rows use negative ids,
// so removing the file removes exactly those rows and never touches real entries.
object TestData {
    private const val TAG = "SpendWitTestData"
    private const val FILE_NAME = "spendwit_testdata.json"

    suspend fun sync(context: Context) {
        withContext(Dispatchers.IO) { doSync(context) }
    }

    private suspend fun doSync(context: Context) {
        // Release builds never read the file
        if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) == 0) return

        val file = context.getExternalFilesDir(null)?.let { File(it, FILE_NAME) }
        val db = AppDatabase.getInstance(context)

        try {
            val root = if (file != null && file.exists()) JSONObject(file.readText()) else null
            val expenses = root?.let { parseExpenses(it.optJSONArray("expenses")) }.orEmpty()
            val incomes = root?.let { parseIncomes(it.optJSONArray("income")) }.orEmpty()

            // One transaction: old test rows out, current file's rows in
            db.withTransaction {
                db.expenseDao().deleteTestData()
                db.incomeDao().deleteTestData()
                if (expenses.isNotEmpty()) db.expenseDao().insertAll(expenses)
                if (incomes.isNotEmpty()) db.incomeDao().insertAll(incomes)
            }
        } catch (e: Exception) {
            // A broken file changes nothing; the reason shows in Logcat
            Log.w(TAG, "Could not load $FILE_NAME", e)
        }
    }

    private fun parseExpenses(array: JSONArray?): List<Expense> {
        if (array == null) return emptyList()
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            Expense(
                id = "test_${i + 1}",
                name = o.getString("name"),
                category = o.getString("category"),
                amountCents = (o.getDouble("amount") * 100).roundToLong(),
                note = o.optString("note", ""),
                dateMillis = dateToMillis(o.getString("date"))
            )
        }
    }

    private fun parseIncomes(array: JSONArray?): List<Income> {
        if (array == null) return emptyList()
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            Income(
                id = "test_${i + 1}",
                name = o.getString("name"),
                category = o.getString("category"),
                amountCents = (o.getDouble("amount") * 100).roundToLong(),
                note = o.optString("note", ""),
                dateMillis = dateToMillis(o.getString("date"))
            )
        }
    }

    private fun dateToMillis(text: String): Long =
        LocalDate.parse(text).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}