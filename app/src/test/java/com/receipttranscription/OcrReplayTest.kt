package com.receipttranscription

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Re-parses OCR text captured on a device by OcrAccuracyTest (ocr/report.csv + ocr/ocr_text.txt),
 * so parser changes can be measured on real receipts without a phone.
 * Run with: OCR_REPLAY_DIR=<dir with those files> ./gradlew testDebugUnitTest --tests '*OcrReplayTest*'
 */
class OcrReplayTest {
    @Test
    fun replay() {
        val dir = System.getenv("OCR_REPLAY_DIR")?.let(::File)
        assumeTrue("set OCR_REPLAY_DIR to replay captured OCR text", dir?.resolve("report.csv")?.exists() == true)
        val texts = Regex("""===== (\S+) \(rotation \d+\)\n(.*?)(?=\n===== |\z)""", RegexOption.DOT_MATCHES_ALL)
            .findAll(dir!!.resolve("ocr_text.txt").readText()).associate { it.groupValues[1] to it.groupValues[2] }
        var d = 0; var s = 0; var a = 0; var all = 0; var n = 0
        val out = StringBuilder()
        dir.resolve("report.csv").readLines().drop(1).forEach { row ->
            val c = row.split(",")
            val r = ReceiptParser.parse(texts[c[0]].orEmpty())
            val okD = r.date == c[1]; val okS = r.si == c[2]
            val okA = r.amount != null && kotlin.math.abs(r.amount!! - c[3].toDouble()) < 0.005
            n++; if (okD) d++; if (okS) s++; if (okA) a++; if (okD && okS && okA) all++
            if (!(okD && okS && okA)) out.append("MISS ${c[0]} exp ${c[1]} ${c[2]} ${c[3]} got ${r.date} ${r.si} ${r.amount}\n")
        }
        val stores = texts.values.map { ReceiptParser.parse(it) }
        out.append("TIN first: " + stores.groupingBy { it.tins.firstOrNull() }.eachCount().entries.sortedByDescending { it.value }.take(6) + "\n")
        out.append("TIN any 211-142-520-000: " + stores.count { "211-142-520-000" in it.tins } + "\n")
        out.append("Store: " + stores.groupingBy { it.establishment }.eachCount().entries.sortedByDescending { it.value }.take(8) + "\n")
        out.append("REPLAY n=$n all=$all date=$d si=$s amount=$a\n")
        File(System.getProperty("java.io.tmpdir"), "ocr_replay.txt").writeText(out.toString())
        println(out)
    }
}
