package com.receipttranscription

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrResult(val parsed: ParsedReceipt, val text: String, val rotation: Int)

/** Runs on-device OCR on a receipt photo and parses Date, SI and Amount from it. */
class ReceiptOcr(private val context: Context) {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun read(uri: Uri): ParsedReceipt {
        val bitmap = loadUpright(uri) ?: return ParsedReceipt()
        return read(bitmap)
    }

    /**
     * Receipts are often photographed sideways, so the text may run in any direction.
     * Try each rotation until all three fields are found, keeping the best result.
     */
    suspend fun read(bitmap: Bitmap): ParsedReceipt = readDetailed(bitmap).parsed

    /** Like [read], also giving the OCR text and rotation the result came from. */
    suspend fun readDetailed(bitmap: Bitmap): OcrResult {
        var best = OcrResult(ParsedReceipt(), "", 0)
        for (rotation in intArrayOf(0, 90, 270, 180)) {
            val text = recognize(InputImage.fromBitmap(bitmap, rotation))
            val parsed = ReceiptParser.parse(text)
            if (parsed.foundCount > best.parsed.foundCount || best.text.isEmpty()) best = OcrResult(parsed, text, rotation)
            if (best.parsed.isComplete) break
        }
        return best
    }

    private suspend fun recognize(image: InputImage): String =
        suspendCancellableCoroutine { cont ->
            recognizer.process(image)
                .addOnSuccessListener { cont.resume(it.text) }
                .addOnFailureListener { cont.resumeWithException(it) }
        }

    /** Decodes the photo at most ~2000 px on its long side, turned upright per its EXIF tag. */
    private fun loadUpright(uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longSide = maxOf(bounds.outWidth, bounds.outHeight)
        if (longSide <= 0) return null
        var sample = 1
        while (longSide / (sample * 2) >= 2000) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null

        val degrees = resolver.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
        if (degrees == 0) return bitmap
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }
}
