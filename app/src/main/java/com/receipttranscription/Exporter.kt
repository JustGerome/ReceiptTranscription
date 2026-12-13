package com.receipttranscription

import java.io.OutputStream
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Writes receipts as CSV or as a small Excel (.xlsx) workbook: Date, SI, Amount, Establishment, TIN and a total row. */
object Exporter {

    fun sorted(receipts: List<Receipt>): List<Receipt> =
        receipts.sortedWith(compareBy<Receipt> { isoDate(it.date) ?: it.date }.thenBy { it.si })

    fun csv(receipts: List<Receipt>): String = buildString {
        append("Date,SI,Amount,Establishment,TIN\r\n")
        sorted(receipts).forEach {
            append(it.date).append(',')
            // ="0000955037" keeps the leading zeros when the CSV is opened in Excel
            append("=\"").append(it.si).append("\",")
            append(String.format(Locale.US, "%.2f", it.amount)).append(',')
            append(csvText(it.establishment)).append(',')
            append(it.tin).append("\r\n")
        }
        append(",TOTAL,").append(String.format(Locale.US, "%.2f", receipts.sumOf { it.amount })).append(",,\r\n")
    }

    private fun csvText(s: String) = if (s.any { it == ',' || it == '"' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    fun xlsx(receipts: List<Receipt>, out: OutputStream, sheetName: String = "Receipts") {
        val rows = sorted(receipts)
        ZipOutputStream(out).use { zip ->
            fun put(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("[Content_Types].xml", CONTENT_TYPES)
            put("_rels/.rels", ROOT_RELS)
            put("xl/workbook.xml", workbook(sheetName))
            put("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            put("xl/styles.xml", STYLES)
            put("xl/worksheets/sheet1.xml", sheet(rows))
        }
    }

    private fun sheet(rows: List<Receipt>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        append("""<cols><col min="1" max="1" width="14" customWidth="1"/><col min="2" max="2" width="16" customWidth="1"/><col min="3" max="3" width="14" customWidth="1"/><col min="4" max="4" width="32" customWidth="1"/><col min="5" max="5" width="20" customWidth="1"/></cols>""")
        append("<sheetData>")
        append("""<row r="1">${str("A1", "Date", 1)}${str("B1", "SI", 1)}${str("C1", "Amount", 1)}${str("D1", "Establishment", 1)}${str("E1", "TIN", 1)}</row>""")
        rows.forEachIndexed { i, r ->
            val n = i + 2
            append("""<row r="$n">""")
            val serial = excelSerial(r.date)
            if (serial != null) append("""<c r="A$n" s="2"><v>$serial</v></c>""") else append(str("A$n", r.date, 0))
            append(str("B$n", r.si, 4))
            append("""<c r="C$n" s="3"><v>${String.format(Locale.US, "%.2f", r.amount)}</v></c>""")
            append(str("D$n", r.establishment, 0))
            append(str("E$n", r.tin, 0))
            append("</row>")
        }
        val t = rows.size + 2
        val total = String.format(Locale.US, "%.2f", rows.sumOf { it.amount })
        append("""<row r="$t">${str("B$t", "TOTAL", 1)}<c r="C$t" s="5"><f>SUM(C2:C${t - 1})</f><v>$total</v></c></row>""")
        append("</sheetData></worksheet>")
    }

    private fun str(ref: String, text: String, style: Int) =
        """<c r="$ref" t="inlineStr" s="$style"><is><t>${escape(text)}</t></is></c>"""

    private fun escape(s: String) =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** MM/DD/YYYY to yyyy-MM-dd, or null if it is not a valid date. */
    fun isoDate(date: String): String? = toLocalDate(date)?.toString()

    private fun toLocalDate(date: String): LocalDate? {
        val p = date.split("/")
        if (p.size != 3) return null
        return runCatching { LocalDate.of(p[2].toInt(), p[0].toInt(), p[1].toInt()) }.getOrNull()
    }

    /** Excel stores dates as days since 1899-12-30. */
    private fun excelSerial(date: String): Long? =
        toLocalDate(date)?.let { ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), it) }

    private const val CONTENT_TYPES =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>"""
    private const val ROOT_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""
    /** Excel sheet names: max 31 characters, none of : \\ / ? * [ ] */
    private fun workbook(sheetName: String): String {
        val name = escape(sheetName.replace(Regex("""[:\\/?*\[\]]"""), " ").take(31).ifBlank { "Receipts" })
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="$name" sheetId="1" r:id="rId1"/></sheets></workbook>"""
    }
    private const val WORKBOOK_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>"""

    // Styles: 0 default, 1 bold header, 2 date, 3 #,##0.00, 4 centered text, 5 bold #,##0.00
    private const val STYLES =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><numFmts count="1"><numFmt numFmtId="164" formatCode="mm/dd/yyyy"/></numFmts><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="6"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/><xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="4" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment horizontal="center"/></xf><xf numFmtId="4" fontId="1" fillId="0" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1"/></cellXfs></styleSheet>"""
}
