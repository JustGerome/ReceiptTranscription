package com.receipttranscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptParserTest {

    // OCR output often splits the receipt into a label column and an amount column
    private val petron = """
        PETRON
        TRIKEN PETRON SERVICENTER
        VAT REG TIN: 211-142-520-000
        POS S/N:PC1X39TF/MIN:21072314290862735
        SALES INVOICE
        Date: 12/11/2026
        Time: 17:47:52
        S.I.# 0000955037
        Name:
        Description Qty. Price Amount
        *Xtra Advance
        (P : 03)
        1.80
        Php66.70
        Php120.00
        Total (incl. VAT)
        Zero Rated Sale
        VAT Exempt Sale
        VATable Sales
        VAT Amount
        Php120.00
        Php0.00
        Php0.00
        Php107.14
        Php12.86
        Payment: Cash Tendered
        Php120.00
        Accred. No.: 048007845312201707076
        Date Issued: 08/10/2017
        Date Issued: 01/20/2022
    """.trimIndent()

    @Test fun readsPetronReceipt() {
        val r = ReceiptParser.parse(petron)
        assertEquals("12/11/2026", r.date)
        assertEquals("0000955037", r.si)
        assertEquals(120.00, r.amount!!, 0.001)
        assertTrue(r.isComplete)
    }

    @Test fun totalOnSameLine() {
        val r = ReceiptParser.parse("Date: 12/12/2026\nS.I.# 0000955752\nTotal (incl. VAT) Php3,433.89\nVATable Sales Php3,065.97")
        assertEquals(3433.89, r.amount!!, 0.001)
    }

    @Test fun subsidyReceiptUsesInvoiceTotal() {
        // total 1,201.50 paid as 180.00 subsidy + 1,021.50 cash
        val text = "Date: 12/12/2026\nS.I.# 0000955640\nPhp80.10 Php1,201.50\nPhp1,201.50\nPhp0.00\nPhp1,072.77\nPhp128.73\nPhp180.00\nPhp1,021.50"
        assertEquals(1201.50, ReceiptParser.parse(text).amount!!, 0.001)
    }

    @Test fun ocrNoiseInSiAndPeso() {
        val r = ReceiptParser.parse("Date: 3/5/2026\nS I # OOOO955O16\nPho200.00\nEhp200.00\nPhp178.57")
        assertEquals("03/05/2026", r.date)
        assertEquals("0000955016", r.si)
        assertEquals(200.00, r.amount!!, 0.001)
    }

    @Test fun ignoresFooterDates() {
        assertNull(ReceiptParser.parse("Date Issued: 08/10/2017").date)
    }

    @Test fun bareSiFallback() {
        assertEquals("0000954813", ReceiptParser.parse("12/11/2026\n0000954813\nPhp200.00").si)
    }

    @Test
    fun ocrMisreadsFromRealPhotos() {
        // values in their own column, away from the labels; spaced and garbled numbers
        val text = """
            Date: 12/1 1/2026
            8.I.# G000955602
            Total (incl. VAT)
            VATable Sales
            VAT Amount
            Php66.90 Php1, 000. 00
            Php-0, 00
            Phpl,000.00
            Php892. 86
            Php107. 14
            Date Isaued : 01/20/2027
        """.trimIndent()
        val r = ReceiptParser.parse(text)
        assertEquals("12/11/2026", r.date)
        assertEquals("0000955602", r.si)
        assertEquals(1000.0, r.amount!!, 0.001)
    }

    @Test
    fun totalIsTheAmountWithItsVatPartPrinted() {
        val r = ReceiptParser.parse("Total (incl. VAT)\nPhp1,339.29\nPhp1,500.00\nPhp160.71\nPhp66.70\nS.I.* 0000955019")
        assertEquals(1500.0, r.amount!!, 0.001)
        assertEquals("0000955019", r.si)
        assertEquals("0000955564", ReceiptParser.parse("57# 000955564").si)
    }

    @Test
    fun establishmentAndTin() {
        val r = ReceiptParser.parse("""
            2PETRON
            TRIKEN PETRON | SERVICENTER
            Dealer: Kendrick O. Chua
            VAT REG TIN: 211142-520-00O
            SALES INVOICE
            SMARTPETRO INC.
            VAT REG TIN: 007-845-312-00000
        """.trimIndent())
        assertEquals("TRIKEN PETRON SERVICENTER", r.establishment)
        assertEquals(listOf("211-142-520-000", "007-845-312-00000"), r.tins)
        assertEquals("211-142-520-000", ReceiptParser.normalizeTin("2211-142-520-000"))
    }
}
