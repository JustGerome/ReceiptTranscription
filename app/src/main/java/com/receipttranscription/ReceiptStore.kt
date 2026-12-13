package com.receipttranscription

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

data class Receipt(
    val id: Long,
    val date: String,   // MM/DD/YYYY
    val si: String,
    val amount: Double,
    val period: String, // reimbursement month, "YYYY-MM"
    val establishment: String = "",
    val tin: String = "",  // TIN of the establishment, e.g. 211-142-520-000
)

/** Reimbursement periods are calendar months, stored as "YYYY-MM". */
object Periods {
    fun current(): String = YearMonth.now().toString()

    /** "2026-12" -> "December 2026" */
    fun label(period: String): String = runCatching {
        val ym = YearMonth.parse(period)
        ym.month.getDisplayName(TextStyle.FULL, Locale.US) + " " + ym.year
    }.getOrDefault(period)

    /** The month a receipt date (MM/DD/YYYY) falls in, or null if it is not a valid date. */
    fun ofDate(date: String): String? = Exporter.isoDate(date)?.substring(0, 7)

    /** The last [count] months up to and including next month, newest first. */
    fun recent(count: Int = 13): List<String> {
        val next = YearMonth.now().plusMonths(1)
        return (0 until count).map { next.minusMonths(it.toLong()).toString() }
    }
}

/** Keeps the saved receipts in a small JSON file in the app's private storage. */
class ReceiptStore(context: Context) {

    private val file = File(context.filesDir, "receipts.json")

    fun load(): List<Receipt> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val date = o.getString("date")
                Receipt(
                    id = o.getLong("id"),
                    date = date,
                    si = o.getString("si"),
                    amount = o.getDouble("amount"),
                    // receipts saved before periods existed go to the month of their date
                    period = o.optString("period").ifEmpty { Periods.ofDate(date) ?: Periods.current() },
                    establishment = o.optString("establishment"),
                    tin = o.optString("tin"),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun save(receipts: List<Receipt>) {
        val arr = JSONArray()
        receipts.forEach {
            arr.put(
                JSONObject().put("id", it.id).put("date", it.date).put("si", it.si)
                    .put("amount", it.amount).put("period", it.period)
                    .put("establishment", it.establishment).put("tin", it.tin)
            )
        }
        val tmp = File(file.parentFile, "receipts.json.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
}
