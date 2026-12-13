package com.receipttranscription

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

/** One receipt waiting for the person to check what was read before it is saved. */
data class Draft(
    val editingId: Long? = null, // set when editing a saved receipt
    val date: String = "",
    val si: String = "",
    val amount: String = "",
    val note: String? = null,    // e.g. "Couldn't read the SI"
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = ReceiptStore(app)
    private val ocr = ReceiptOcr(app)

    var receipts by mutableStateOf(store.load())
        private set
    var queue by mutableStateOf(listOf<Draft>())
        private set
    var progress by mutableStateOf<Pair<Int, Int>?>(null) // (done, total) while reading photos
        private set

    val total: Double get() = receipts.sumOf { it.amount }

    fun duplicateSis(): Set<String> =
        receipts.groupingBy { it.si }.eachCount().filterValues { it > 1 }.keys

    /** Reads each photo in turn and queues a draft for each one to be checked. */
    fun readPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            progress = 0 to uris.size
            uris.forEachIndexed { i, uri ->
                val parsed = runCatching { ocr.read(uri) }.getOrDefault(ParsedReceipt())
                queue = queue + parsed.toDraft()
                progress = (i + 1) to uris.size
            }
            progress = null
        }
    }

    fun newManual() { queue = queue + Draft() }

    fun edit(r: Receipt) {
        queue = listOf(Draft(r.id, r.date, r.si, formatAmount(r.amount))) + queue
    }

    /** Saves the first draft in the queue. Returns an error to show, or null when saved. */
    fun saveDraft(d: Draft): String? {
        val date = d.date.trim()
        val si = d.si.trim()
        val amount = d.amount.replace(",", "").trim().toDoubleOrNull()
        if (Exporter.isoDate(date) == null) return "Enter the date as MM/DD/YYYY"
        if (si.isEmpty()) return "Enter the SI number"
        if (amount == null || amount <= 0) return "Enter the amount"
        receipts = if (d.editingId != null) {
            receipts.map { if (it.id == d.editingId) it.copy(date = date, si = si, amount = amount) else it }
        } else {
            receipts + Receipt(System.currentTimeMillis() + receipts.size, date, si, amount)
        }
        store.save(receipts)
        queue = queue.drop(1)
        return null
    }

    fun skipDraft() { queue = queue.drop(1) }

    fun delete(id: Long) {
        receipts = receipts.filterNot { it.id == id }
        store.save(receipts)
        queue = queue.drop(1)
    }

    fun deleteAll() {
        receipts = emptyList()
        store.save(receipts)
    }

    /** Other saved receipts with this SI, so the review dialog can warn about a duplicate. */
    fun existingWithSi(si: String, exceptId: Long?): List<Receipt> =
        if (si.isBlank()) emptyList() else receipts.filter { it.si == si.trim() && it.id != exceptId }

    private fun ParsedReceipt.toDraft(): Draft {
        val missing = buildList {
            if (date == null) add("date")
            if (si == null) add("SI")
            if (amount == null) add("amount")
        }
        return Draft(
            date = date.orEmpty(),
            si = si.orEmpty(),
            amount = amount?.let { formatAmount(it) }.orEmpty(),
            note = if (missing.isEmpty()) null else "Couldn't read the ${missing.joinToString(", ")}. Please type it in.",
        )
    }

    companion object {
        fun formatAmount(a: Double): String = String.format(java.util.Locale.US, "%.2f", a)
    }
}
