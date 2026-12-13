package com.receipttranscription

/** What the parser could read from one receipt. A null field was not found. */
data class ParsedReceipt(
    val date: String? = null,   // MM/DD/YYYY, as printed on the receipt
    val si: String? = null,     // sales invoice number, digits only
    val amount: Double? = null, // total including VAT
    val establishment: String? = null, // best guess at the store name; OCR often garbles it
    val tins: List<String> = emptyList(), // TINs printed on the receipt, in reading order
) {
    val foundCount: Int get() = listOf(date, si, amount).count { it != null }
    val isComplete: Boolean get() = foundCount == 3
}

/**
 * Reads Date, S.I. number and total from the OCR text of a sales invoice.
 * Written for Philippine POS receipts (e.g. Petron "SALES INVOICE" slips),
 * tolerant of common OCR mistakes (O for 0, I/l for 1, S for 5, stray spaces).
 */
object ReceiptParser {

    // "12/11/2026", OCR may split digits: "12/1 1/2026"
    private val dateRegex = Regex("""(?<!\d)(\d\s?\d?)\s*/\s*(\d\s?\d?)\s*/\s*(\d{4})(?!\d)""")
    // footer lines: "Date Issued", read as "Date Isaued", "Data Iusued", "Date 1 Issuad", "P.T.U. No."
    private val issuedRegex = Regex("""(?i)(dat[ae]\s*\d?\s*[i1l][a-z]{3,})|issued|p\.?\s*t\.?\s*u\.""")

    // "S.I.# 0000955037", "s.L# ...", "S.I.* ...", "8.I.# G000955602", "S.I# 00009555 62", OCR noise between
    private val siLabelRegex = Regex(
        """(?:S|[58](?=\s*[.,]))\s*[.,]?\s*[I1lL|]\s*[.,]?\s*(?:#|\*|No\.?|N[o0]\.?)?\s*[:.]?\s*([0-9OoIl|G][0-9OoIlS|B ]{4,16})""",
        RegexOption.IGNORE_CASE,
    )
    // a badly read label ("57# 000955564"): a "#" then a number of zeros and digits, 9-10 long
    private val siHashRegex = Regex("""#\s*(0{2,}[0-9]{5,8})(?!\d)""")
    // fallback: a 10-digit number that starts with 0 (typical SI format)
    private val siBareRegex = Regex("""(?<![\d*])(0[0-9]{9})(?!\d)""")

    // "Php1,500.00", "Php 120.00", "Phpl,500.00", "Php1, 000. 00", "Php200, 00", "Php100 .00", "₱120.00"
    // OCR may read Php as Pho/Fhp/Ehp/Rhp
    private val pesoRegex = Regex(
        """(?:[PpFfEeRr]\s*h\s*[pPo]|₱)\s*-?\s*((?:[0-9lI][0-9lIOo]{0,2}(?:\s*,\s*[0-9lIOo]{3})+|[0-9lI][0-9lIOo]*)\s*[.,]\s*[0-9Oo]{2})(?![0-9])"""
    )
    private val plainAmountRegex = Regex("""(?<![\d.,])([0-9]{1,3}(?:,[0-9]{3})*\.\d{2}|[0-9]+\.\d{2})(?![\d])""")

    fun parse(text: String): ParsedReceipt {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return ParsedReceipt(
            date = findDate(lines),
            si = findSi(lines),
            amount = findAmount(lines),
            establishment = findEstablishment(lines),
            tins = findTins(lines),
        )
    }

    // "VAT REG TIN: 211-142-520-000", "TIN: 211142-520-000", "TIW: 007-645-312-00000"
    private val tinRegex = Regex("""(?i)\bT\s*[I1l]\s*[NW]\s*[:;.]?\s*([0-9OoS][0-9OoS\- ]{8,22})""")

    /** TINs as 000-000-000-000(00); the store's and others (e.g. the POS supplier's in the footer). */
    internal fun findTins(lines: List<String>): List<String> =
        lines.flatMap { line -> tinRegex.findAll(line).mapNotNull { normalizeTin(it.groupValues[1]) }.toList() }.distinct()

    internal fun normalizeTin(raw: String): String? {
        val firstGroup = raw.trim().split('-', ' ').firstOrNull().orEmpty()
        var d = normalizeDigits(raw).filter { it.isDigit() }
        // "2211-142-520-000" / "2 211-142-520-000": a doubled first digit
        if (d.length == 13 && (firstGroup.length == 4 || (firstGroup.length == 1 && d[0] == d[1]))) d = d.drop(1)
        if (d.length !in 12..14) return null
        return "${d.substring(0, 3)}-${d.substring(3, 6)}-${d.substring(6, 9)}-${d.substring(9)}"
    }

    private val storeWords = Regex("""(?i)servi|station|center|centre|gas|fuel|petron|shell|caltex|seaoil|phoenix|unioil|cleanfuel|jetti|flying\s*v|total""")
    private val notStore = Regex("""(?i)invoice|tin\b|vat|total|dealer|building|street|\bst\b|city|brgy|inc\.|cashier|payment|amount|accred|issued""")

    /** The line that looks most like the store's name, e.g. "TRIKEN PETRON SERVICENTER". */
    internal fun findEstablishment(lines: List<String>): String? =
        lines.filter { storeWords.containsMatchIn(it) && !notStore.containsMatchIn(it) }
            .filter { l -> l.count { it.isLetter() } >= 8 && l.count { it.isLetter() } * 10 >= l.length * 7 }
            .maxByOrNull { l -> (if (Regex("(?i)servi|station").containsMatchIn(l)) 100 else 0) + l.length }
            ?.replace(Regex("""\s*[|:]\s*"""), " ")?.replace(Regex("""\s+"""), " ")?.trim()

    /** The receipt's own date: the newest valid date, skipping "Date Issued" footer lines. */
    internal fun findDate(lines: List<String>): String? {
        val dates = lines.filterNot { issuedRegex.containsMatchIn(it) }.flatMap { line ->
            dateRegex.findAll(line).mapNotNull { m ->
                val (mm, dd, yyyy) = m.destructured
                val month = mm.replace(" ", "").toInt()
                val day = dd.replace(" ", "").toInt()
                if (month in 1..12 && day in 1..31) Triple(yyyy.toInt(), month, day) else null
            }.toList()
        }
        val (y, m, d) = dates.maxWithOrNull(compareBy({ it.first }, { it.second }, { it.third })) ?: return null
        return "%02d/%02d/%d".format(m, d, y)
    }

    internal fun findSi(lines: List<String>): String? {
        for (line in lines) {
            if (line.contains("MIN", ignoreCase = false) || line.contains("TIN", ignoreCase = true)) continue
            val m = siLabelRegex.find(line) ?: continue
            // a leading G is a misread 0 ("G000955602")
            var digits = normalizeDigits(m.groupValues[1].trim().replaceFirst(Regex("^[Gg]"), "0")).replace(" ", "")
            if (!digits.all { it.isDigit() }) continue
            if (digits.length > 10 && digits.startsWith("0")) digits = digits.take(10)
            if (digits.length >= 5) return digits
        }
        for (line in lines) {
            if (line.contains("MIN") || line.contains("TIN", ignoreCase = true) || line.contains("*")) continue
            siBareRegex.find(line)?.let { return it.groupValues[1] }
        }
        // SIs are 10 digits; a 9-digit one read after "#" lost a leading zero
        for (line in lines) {
            if (line.contains("TIN", ignoreCase = true)) continue
            siHashRegex.find(line)?.let { return it.groupValues[1].padStart(10, '0') }
        }
        return null
    }

    /**
     * The total (incl. VAT). Philippine receipts also print "VATable Sales" = total / 1.12
     * and "VAT Amount" = total - total / 1.12, so the total is the largest amount whose
     * VATable or VAT part is printed too. Falls back to an amount on the "Total" line,
     * then to the most frequent amount (the total is printed several times).
     */
    internal fun findAmount(lines: List<String>): Double? {
        val amounts = mutableListOf<Double>()
        for (line in lines) {
            if (issuedRegex.containsMatchIn(line)) continue
            val pesos = pesoRegex.findAll(line).map { it.groupValues[1] }.toList()
            val found = pesos.ifEmpty { plainAmountRegex.findAll(line).map { it.groupValues[1] }.toList() }
            found.mapNotNullTo(amounts) { toAmount(it) }
        }
        val nonZero = amounts.filter { it > 0.0 }
        if (nonZero.isEmpty()) return null

        fun has(v: Double) = nonZero.any { kotlin.math.abs(it - v) <= 0.02 }
        nonZero.distinct().filter { x -> has(x / 1.12) || has(x - x / 1.12) }.maxOrNull()?.let { return it }

        lines.firstOrNull { it.contains("total", ignoreCase = true) && !it.contains("sub", ignoreCase = true) }
            ?.let { line -> pesoRegex.find(line)?.let { m -> toAmount(m.groupValues[1])?.let { return it } } }

        val counts = nonZero.groupingBy { it }.eachCount()
        return counts.entries.maxWith(compareBy<Map.Entry<Double, Int>> { it.value }.thenBy { it.key }).key
    }

    /** "1, 000. 00" -> 1000.0, "l,500.00" -> 1500.0, "200, 00" -> 200.0 */
    private fun toAmount(s: String): Double? {
        val t = normalizeDigits(s).replace(" ", "")
        val intPart = t.dropLast(3).replace(",", "").replace(".", "")
        return "$intPart.${t.takeLast(2)}".toDoubleOrNull()
    }

    private fun normalizeDigits(s: String): String =
        s.map {
            when (it) {
                'O', 'o' -> '0'
                'I', 'l', '|' -> '1'
                'S' -> '5'
                'B' -> '8'
                else -> it
            }
        }.joinToString("")
}
