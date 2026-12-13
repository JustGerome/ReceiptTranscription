package com.receipttranscription

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Receipt(
    val id: Long,
    val date: String,   // MM/DD/YYYY
    val si: String,
    val amount: Double,
)

/** Keeps the saved receipts in a small JSON file in the app's private storage. */
class ReceiptStore(context: Context) {

    private val file = File(context.filesDir, "receipts.json")

    fun load(): List<Receipt> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Receipt(o.getLong("id"), o.getString("date"), o.getString("si"), o.getDouble("amount"))
            }
        }.getOrDefault(emptyList())
    }

    fun save(receipts: List<Receipt>) {
        val arr = JSONArray()
        receipts.forEach {
            arr.put(JSONObject().put("id", it.id).put("date", it.date).put("si", it.si).put("amount", it.amount))
        }
        val tmp = File(file.parentFile, "receipts.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }
}
