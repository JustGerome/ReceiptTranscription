package com.receipttranscription

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Runs the real on-device OCR on receipt images.
 *
 * - [syntheticReceipt] draws a receipt-like image and checks it is read correctly (runs everywhere, incl. CI).
 * - [realReceiptPhotos] runs only when photos are placed in app/src/androidTest/assets/receipts/
 *   with an expected.csv (n,date,si,amount,file). That folder is git-ignored so real receipts never get pushed.
 */
@RunWith(AndroidJUnit4::class)
class OcrAccuracyTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val testAssets = InstrumentationRegistry.getInstrumentation().context.assets

    @Test
    fun syntheticReceipt(): Unit = runBlocking {
        val lines = listOf(
            "SALES INVOICE",
            "Date: 12/11/2026       Time: 17:47:52",
            "S.I.# 0000955037",
            "*Xtra Advance",
            "(P : 03)   1.80  Php66.70  Php120.00",
            "Total (incl. VAT)          Php120.00",
            "VATable Sales              Php107.14",
            "VAT Amount                 Php12.86",
            "Payment: Cash Tendered     Php120.00",
        )
        val bmp = Bitmap.createBitmap(1000, 80 + lines.size * 60, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp).apply { drawColor(Color.WHITE) }
        val paint = Paint().apply { color = Color.BLACK; textSize = 38f; typeface = Typeface.MONOSPACE; isAntiAlias = true }
        lines.forEachIndexed { i, s -> canvas.drawText(s, 40f, 80f + i * 60, paint) }

        val r = ReceiptOcr(ctx).read(bmp)
        assertEquals("12/11/2026", r.date)
        assertEquals("0000955037", r.si)
        assertEquals(120.00, r.amount!!, 0.001)
    }

    /**
     * Runs every local/decrypted receipt photo through the app's OCR and writes a report
     * (expected vs read, plus the raw OCR text) to the app's external files dir, "ocr/".
     * CI encrypts that report before publishing it; only the summary line is public.
     */
    @Test
    fun realReceiptPhotos(): Unit = runBlocking {
        val files = testAssets.list("receipts")?.toList().orEmpty()
        assumeTrue("no local receipt photos", "expected.csv" in files)
        val expected = testAssets.open("receipts/expected.csv").bufferedReader().readLines().drop(1)
            .map { it.split(",") }
        val outDir = File(ctx.getExternalFilesDir(null), "ocr").apply { deleteRecursively(); mkdirs() }
        val ocr = ReceiptOcr(ctx)
        var dateOk = 0; var siOk = 0; var amountOk = 0; var allOk = 0
        val report = StringBuilder("file,expected_date,expected_si,expected_amount,got_date,got_si,got_amount,rotation,ms,result\n")
        val texts = StringBuilder()
        expected.forEach { (_, date, si, amount, file) ->
            val bmp = testAssets.open("receipts/$file").use { BitmapFactory.decodeStream(it) }
            val t0 = System.currentTimeMillis()
            val res = ocr.readDetailed(bmp)
            val ms = System.currentTimeMillis() - t0
            val r = res.parsed
            val d = r.date == date
            val s = r.si == si
            val a = r.amount != null && kotlin.math.abs(r.amount!! - amount.toDouble()) < 0.005
            if (d) dateOk++; if (s) siOk++; if (a) amountOk++; if (d && s && a) allOk++
            report.append("$file,$date,$si,$amount,${r.date},${r.si},${r.amount},${res.rotation},$ms,${if (d && s && a) "OK" else "MISS"}\n")
            texts.append("===== $file (rotation ${res.rotation})\n").append(res.text).append("\n")
        }
        val n = expected.size
        val summary = "n=$n all=$allOk date=$dateOk si=$siOk amount=$amountOk"
        File(outDir, "report.csv").writeText(report.toString())
        File(outDir, "ocr_text.txt").writeText(texts.toString())
        File(outDir, "summary.txt").writeText(summary)
        Log.i("OcrAccuracy", "SUMMARY $summary")
    }
}
