package com.receipttranscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class ExporterTest {
    private val receipts = listOf(
        Receipt(1, "12/12/2026", "0000955602", 250.0, "2026-12", "TRIKEN PETRON SERVICENTER", "211-142-520-000"),
        Receipt(2, "12/11/2026", "0000955037", 120.0, "2026-12"),
    )

    @Test fun csvSortedWithTotal() {
        val lines = Exporter.csv(receipts).trim().lines()
        assertEquals("Date,SI,Amount,Establishment,TIN", lines[0])
        assertEquals("12/11/2026,=\"0000955037\",120.00,,", lines[1])
        assertEquals("12/12/2026,=\"0000955602\",250.00,TRIKEN PETRON SERVICENTER,211-142-520-000", lines[2])
        assertEquals(",TOTAL,370.00,,", lines.last())
    }

    /** Sample exports for the Chrome extension's importer test (extension/test). */
    @Test fun writeSamples() {
        val dir = java.io.File("build/export-samples").apply { mkdirs() }
        java.io.File(dir, "Receipts_2026-12.csv").writeText(Exporter.csv(receipts))
        java.io.File(dir, "Receipts_2026-12.xlsx").outputStream().use { Exporter.xlsx(receipts, it, "December 2026") }
    }

    @Test fun xlsxHasAllParts() {
        val bytes = ByteArrayOutputStream().also { Exporter.xlsx(receipts, it, "December 2026") }.toByteArray()
        val names = mutableMapOf<String, String>()
        ZipInputStream(bytes.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                names[e.name] = z.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertTrue(names.keys.containsAll(listOf("[Content_Types].xml", "xl/workbook.xml", "xl/worksheets/sheet1.xml", "xl/styles.xml")))
        val sheet = names.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("0000955037"))
        assertTrue(sheet.contains("<f>SUM(C2:C3)</f>"))
        assertTrue(sheet.contains("<v>46367</v>"))
        assertTrue(names.getValue("xl/workbook.xml").contains("name=\"December 2026\"")) // 12/11/2026 as an Excel date
    }
}
