package com.receipttranscription

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import java.util.Locale

/** One receipt waiting for the person to approve what was read before it is saved. */
data class Draft(
    val period: String,          // the period it will be added to
    val editingId: Long? = null, // set when editing a saved receipt
    val date: String = "",
    val si: String = "",
    val amount: String = "",
    val establishment: String = "",
    val tin: String = "",
    val photo: String? = null,   // uri of the photo it was read from
    val note: String? = null,    // e.g. "Couldn't read the SI"
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = ReceiptStore(app)
    private val ocr = ReceiptOcr(app)

    var receipts by mutableStateOf(store.load())
        private set
    var period by mutableStateOf(Periods.current())
        private set
    var queue by mutableStateOf(listOf<Draft>())
        private set
    var progress by mutableStateOf<Pair<Int, Int>?>(null) // (done, total) while reading photos
        private set

    /** Receipts of the selected period. */
    val periodReceipts: List<Receipt> get() = receipts.filter { it.period == period }
    val periodTotal: Double get() = periodReceipts.sumOf { it.amount }
    val total: Double get() = receipts.sumOf { it.amount }

    /** Periods to choose from: those holding receipts, plus recent months, newest first. */
    fun periods(): List<String> =
        (receipts.map { it.period } + Periods.recent() + period).distinct().sortedDescending()

    fun selectPeriod(p: String) { period = p }

    /** SIs saved more than once, across all periods (a receipt must not be claimed twice). */
    fun duplicateSis(): Set<String> =
        receipts.groupingBy { it.si }.eachCount().filterValues { it > 1 }.keys

    /** Reads each photo in turn and queues a draft for the selected period. */
    fun readPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val target = period
        viewModelScope.launch {
            progress = 0 to uris.size
            uris.forEachIndexed { i, uri ->
                val parsed = runCatching { ocr.read(uri) }.getOrDefault(ParsedReceipt())
                queue = queue + parsed.toDraft(target, uri.toString())
                progress = (i + 1) to uris.size
            }
            progress = null
        }
    }

    /** Store names you have confirmed, by TIN: OCR garbles names, so a known TIN fills in the right one. */
    fun storeBook(): Map<String, String> =
        receipts.filter { it.tin.isNotBlank() && it.establishment.isNotBlank() }
            .sortedBy { it.id }.associate { it.tin to it.establishment }

    private fun lastStore(): Receipt? = receipts.filter { it.tin.isNotBlank() || it.establishment.isNotBlank() }.maxByOrNull { it.id }

    fun newManual() {
        val last = lastStore()
        queue = queue + Draft(period = period, establishment = last?.establishment.orEmpty(), tin = last?.tin.orEmpty())
    }

    fun edit(r: Receipt) {
        queue = listOf(Draft(r.period, r.id, r.date, r.si, formatAmount(r.amount), r.establishment, r.tin)) + queue
    }

    /** Saves the first draft in the queue. Returns an error to show, or null when saved. */
    fun saveDraft(d: Draft): String? {
        val date = d.date.trim()
        val si = d.si.trim()
        val amount = d.amount.replace(",", "").trim().toDoubleOrNull()
        val establishment = d.establishment.trim()
        val tin = d.tin.trim()
        if (Exporter.isoDate(date) == null) return "Enter the date as MM/DD/YYYY"
        if (si.isEmpty()) return "Enter the SI number"
        if (amount == null || amount <= 0) return "Enter the amount"
        receipts = if (d.editingId != null) {
            receipts.map {
                if (it.id == d.editingId) it.copy(date = date, si = si, amount = amount, period = d.period, establishment = establishment, tin = tin) else it
            }
        } else {
            receipts + Receipt(System.currentTimeMillis() + receipts.size, date, si, amount, d.period, establishment, tin)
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

    fun deletePeriod(p: String) {
        receipts = receipts.filterNot { it.period == p }
        store.save(receipts)
    }

    fun deleteAll() {
        receipts = emptyList()
        store.save(receipts)
    }

    /** Other saved receipts with this SI, in any period, so the approval screen can warn. */
    fun existingWithSi(si: String, exceptId: Long?): List<Receipt> =
        if (si.isBlank()) emptyList() else receipts.filter { it.si == si.trim() && it.id != exceptId }

    private fun ParsedReceipt.toDraft(target: String, photo: String): Draft {
        val missing = buildList {
            if (date == null) add("date")
            if (si == null) add("SI")
            if (amount == null) add("amount")
        }
        val book = storeBook()
        val last = lastStore()
        val tin = tins.firstOrNull { it in book } ?: tins.firstOrNull() ?: last?.tin.orEmpty()
        val store = book[tin] ?: establishment ?: last?.establishment.orEmpty()
        return Draft(
            period = target,
            establishment = store,
            tin = tin,
            date = date.orEmpty(),
            si = si.orEmpty(),
            amount = amount?.let { formatAmount(it) }.orEmpty(),
            photo = photo,
            note = if (missing.isEmpty()) null else "Couldn't read the ${missing.joinToString(", ")}. Please type it in.",
        )
    }

    companion object {
        fun formatAmount(a: Double): String = String.format(Locale.US, "%.2f", a)
    }
}
