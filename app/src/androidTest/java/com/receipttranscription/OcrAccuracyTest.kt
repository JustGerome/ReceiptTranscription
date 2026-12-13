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

    @Test
    fun realReceiptPhotos(): Unit = runBlocking {
        val files = testAssets.list("receipts")?.toList().orEmpty()
        assumeTrue("no local receipt photos", "expected.csv" in files)
        val expected = testAssets.open("receipts/expected.csv").bufferedReader().readLines().drop(1)
            .map { it.split(",") }
        val ocr = ReceiptOcr(ctx)
        var dateOk = 0; var siOk = 0; var amountOk = 0; var allOk = 0
        expected.forEach { (_, date, si, amount, file) ->
            val bmp = testAssets.open("receipts/$file").use { BitmapFactory.decodeStream(it) }
            val r = ocr.read(bmp)
            val d = r.date == date
            val s = r.si == si
            val a = r.amount != null && kotlin.math.abs(r.amount!! - amount.toDouble()) < 0.005
            if (d) dateOk++; if (s) siOk++; if (a) amountOk++; if (d && s && a) allOk++
            Log.i("OcrAccuracy", "$file expected=$date|$si|$amount got=${r.date}|${r.si}|${r.amount} ${if (d && s && a) "OK" else "MISS"}")
        }
        val n = expected.size
        Log.i("OcrAccuracy", "SUMMARY n=$n date=$dateOk si=$siOk amount=$amountOk all=$allOk")
    }
}
