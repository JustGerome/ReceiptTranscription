package com.receipttranscription

/** What the parser could read from one receipt. A null field was not found. */
data class ParsedReceipt(
    val date: String? = null,   // MM/DD/YYYY, as printed on the receipt
    val si: String? = null,     // sales invoice number, digits only
    val amount: Double? = null, // total including VAT
) {
    val foundCount: Int get() = listOf(date, si, amount).count { it != null }
    val isComplete: Boolean get() = foundCount == 3
}

/**
 * Reads Date, S.I. number and total from the OCR text of a sales invoice.
 * Written for Philippine POS receipts (e.g. Petron "SALES INVOICE" slips),
 * tolerant of common OCR mistakes (O for 0, I/l for 1, missing dots).
 */
object ReceiptParser {

    private val dateRegex = Regex("""(\d{1,2})\s*/\s*(\d{1,2})\s*/\s*(\d{4})""")

    // "S.I.# 0000955037", "SI # 0000955037", "S.I. No. 123", OCR noise between
    private val siLabelRegex = Regex(
        """S\s*[.,]?\s*[I1l|]\s*[.,]?\s*(?:#|No\.?|N[o0]\.?)?\s*[:.]?\s*([0-9OoIl|]{5,14})""",
        RegexOption.IGNORE_CASE,
    )
    // fallback: a 10-digit number that starts with 0 (typical SI format)
    private val siBareRegex = Regex("""(?<![\d*])(0[0-9]{9})(?!\d)""")

    // "Php1,500.00", "Php 120.00", "P120.00", OCR may read Php as Pho/Fhp/Ehp/Rhp
    private val pesoRegex = Regex("""(?:[PpFfEeRr]\s*h\s*[pPo]|₱|P)\s*-?\s*([0-9][0-9,]*\.\d{2})""")
    private val plainAmountRegex = Regex("""(?<![\d.,])([0-9]{1,3}(?:,[0-9]{3})*\.\d{2}|[0-9]+\.\d{2})(?![\d])""")

    fun parse(text: String): ParsedReceipt {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return ParsedReceipt(
            date = findDate(lines),
            si = findSi(lines),
            amount = findAmount(lines),
        )
    }

    internal fun findDate(lines: List<String>): String? {
        // Prefer the line labelled "Date", skip footer lines like "Date Issued: 08/10/2017"
        val candidates = lines.filterNot { it.contains("issued", ignoreCase = true) }
        val labelled = candidates.firstOrNull { it.contains("date", ignoreCase = true) && dateRegex.containsMatchIn(it) }
        val line = labelled ?: candidates.firstOrNull { dateRegex.containsMatchIn(it) } ?: return null
        val m = dateRegex.find(line) ?: return null
        val (mm, dd, yyyy) = m.destructured
        val month = mm.toInt()
        val day = dd.toInt()
        if (month !in 1..12 || day !in 1..31) return null
        return "%02d/%02d/%s".format(month, day, yyyy)
    }

    internal fun findSi(lines: List<String>): String? {
        for (line in lines) {
            if (line.contains("MIN", ignoreCase = false) || line.contains("TIN", ignoreCase = true)) continue
            val m = siLabelRegex.find(line) ?: continue
            val digits = normalizeDigits(m.groupValues[1])
            if (digits.length >= 5 && digits.all { it.isDigit() }) return digits
        }
        for (line in lines) {
            if (line.contains("MIN") || line.contains("TIN", ignoreCase = true) || line.contains("*")) continue
            siBareRegex.find(line)?.let { return it.groupValues[1] }
        }
        return null
    }

    /**
     * The receipt total appears several times (item amount, Total incl. VAT, payment),
     * while VATable sales and VAT amount appear once. So the most frequent non-zero
     * amount is the total; ties go to the larger one. The "Total" line wins if it
     * carries its own amount.
     */
    internal fun findAmount(lines: List<String>): Double? {
        lines.firstOrNull { it.contains("total", ignoreCase = true) && !it.contains("sub", ignoreCase = true) }
            ?.let { line -> pesoRegex.find(line)?.let { return toAmount(it.groupValues[1]) } }

        val amounts = mutableListOf<Double>()
        for (line in lines) {
            if (line.contains("issued", ignoreCase = true)) continue
            val pesos = pesoRegex.findAll(line).map { it.groupValues[1] }.toList()
            val found = pesos.ifEmpty { plainAmountRegex.findAll(line).map { it.groupValues[1] }.toList() }
            found.mapNotNullTo(amounts) { toAmount(it) }
        }
        val nonZero = amounts.filter { it > 0.0 }
        if (nonZero.isEmpty()) return null
        val counts = nonZero.groupingBy { it }.eachCount()
        val best = counts.entries.maxWith(compareBy<Map.Entry<Double, Int>> { it.value }.thenBy { it.key })
        return best.key
    }

    private fun toAmount(s: String): Double? = s.replace(",", "").toDoubleOrNull()

    private fun normalizeDigits(s: String): String =
        s.map {
            when (it) {
                'O', 'o' -> '0'
                'I', 'l', '|' -> '1'
                else -> it
            }
        }.joinToString("")
}
