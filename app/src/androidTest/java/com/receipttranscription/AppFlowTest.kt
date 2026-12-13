package com.receipttranscription

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Walks through the app like a person would, taking a screenshot at each step:
 * scan a (generated, sideways) receipt, check and save it, add one by hand,
 * get warned about a duplicate SI, edit and delete, and export to Excel.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AppFlowTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ctx = instrumentation.targetContext
    private val shotsDir = File(ctx.getExternalFilesDir(null), "screens").apply { deleteRecursively(); mkdirs() }

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(400)
        instrumentation.uiAutomation.takeScreenshot()?.let { bmp ->
            File(shotsDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun vm(): MainViewModel = ViewModelProvider(rule.activity)[MainViewModel::class.java]

    private fun type(tag: String, text: String) {
        rule.onNodeWithTag(tag).performTextClearance()
        rule.onNodeWithTag(tag).performTextInput(text)
    }

    private fun addManually(date: String, si: String, amount: String) {
        rule.onNodeWithTag("menu").performClick()
        rule.onNodeWithText("Add manually").performClick()
        type("date", date); type("si", si); type("amount", amount)
    }

    /** Taps a period in the open period menu (the title bar also shows the period's name). */
    private fun pickPeriod(label: String) {
        rule.onNode(hasText(label, substring = true) and hasAnyAncestor(isPopup())).performClick()
    }

    @Test
    fun fullFlow() {
        rule.runOnUiThread { vm().deleteAll(); vm().selectPeriod("2026-12") }
        shot("01_period_empty")

        // 1. Pick the period
        rule.onNodeWithTag("period").performClick()
        shot("02_period_picker")
        pickPeriod("December 2026")

        // 2. Snap/upload: a receipt photographed sideways goes to the approval screen
        val photo = File(ctx.cacheDir, "test_receipt.jpg")
        receiptImage(rotate = 90f).let { b -> photo.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
        rule.runOnUiThread { vm().readPhotos(listOf(Uri.fromFile(photo))) }
        rule.waitUntil(timeoutMillis = 90_000) {
            rule.onAllNodes(hasTestTag("si")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("photo")).fetchSemanticsNodes().isNotEmpty() }
        shot("03_approval_screen")
        rule.onNodeWithTag("photo").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("photoZoom")).fetchSemanticsNodes().isNotEmpty() }
        shot("03b_photo_enlarged")
        rule.onNodeWithTag("photoZoom").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("photoZoom")).fetchSemanticsNodes().isEmpty() }
        val d = vm().queue.first()
        assertEquals("12/11/2026", d.date)
        assertEquals("0000955037", d.si)
        assertEquals("120.00", d.amount)
        assertEquals("2026-12", d.period)
        rule.onNodeWithTag("save").performClick()
        shot("04_period_with_receipt")
        rule.onNodeWithText("1 receipt").assertExists()

        // 3. Manual entry appends to the same period
        addManually("12/12/2026", "0000955602", "250")
        shot("05_manual_entry")
        rule.onNodeWithTag("save").performClick()
        assertEquals(370.0, vm().periodTotal, 0.001)

        // 4. A receipt from last month is filed in the selected period, whatever its date
        addManually("11/28/2026", "0000954000", "500")
        shot("06_last_month_receipt")
        rule.onNodeWithTag("save").performClick()
        assertEquals(870.0, vm().periodTotal, 0.001)
        assertEquals("2026-12", vm().receipts.single { it.si == "0000954000" }.period)

        // 5. The same SI in any period is warned about, and shown in red if saved anyway
        addManually("12/12/2026", "0000955602", "250")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("already saved", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        shot("07_duplicate_warning")
        rule.onNodeWithTag("save").performClick()
        shot("08_duplicate_in_list")
        assertEquals(setOf("0000955602"), vm().duplicateSis())
        rule.onNodeWithText("1 SI saved twice").assertExists()

        // 6. Bad input is refused with a message
        addManually("13/45/2026", "123", "abc")
        rule.onNodeWithTag("save").performClick()
        shot("09_invalid_input")
        rule.onNodeWithTag("skip").performClick()

        // 7. Edit, then delete the duplicate
        rule.onAllNodes(hasText("0000955602")).onFirst().performClick()
        shot("10_edit")
        rule.onNodeWithText("Delete this receipt").performScrollTo().performClick()
        assertEquals(870.0, vm().periodTotal, 0.001)

        // 8. Switch period
        rule.onNodeWithTag("period").performClick()
        pickPeriod("November 2026")
        shot("11_other_period_empty")
        assertEquals(0.0, vm().periodTotal, 0.001)
        rule.onNodeWithTag("period").performClick()
        pickPeriod("December 2026")

        // 9. Export the whole period to Excel
        rule.onNodeWithTag("menu").performClick()
        shot("12_menu")
        rule.onNodeWithText("Export period to Excel (.xlsx)").performClick()
        Thread.sleep(2_500)
        shot("13_export_share")
        val xlsx = File(ctx.cacheDir, "exports/Receipts_2026-12.xlsx")
        assertTrue("Excel file written", xlsx.exists() && xlsx.length() > 1000)
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)

        // 10. Saved data survives restarting the app
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        assertEquals(3, ReceiptStore(ctx).load().size)
    }

    private fun receiptImage(rotate: Float): Bitmap {
        val lines = listOf(
            "PETRON",
            "SALES INVOICE",
            "Date: 12/11/2026     Time: 17:47:52",
            "S.I.# 0000955037",
            "Description   Qty.  Price   Amount",
            "*Xtra Advance",
            "(P : 03)    1.80  Php66.70  Php120.00",
            "Total (incl. VAT)         Php120.00",
            "VATable Sales             Php107.14",
            "VAT Amount                Php12.86",
            "Payment: Cash Tendered    Php120.00",
            "Date Issued: 08/10/2017",
        )
        val bmp = Bitmap.createBitmap(1000, 100 + lines.size * 60, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp).apply { drawColor(Color.WHITE) }
        val p = Paint().apply { color = Color.BLACK; textSize = 36f; typeface = Typeface.MONOSPACE; isAntiAlias = true }
        lines.forEachIndexed { i, s -> c.drawText(s, 40f, 80f + i * 60, p) }
        val m = Matrix().apply { postRotate(rotate) }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }
}
