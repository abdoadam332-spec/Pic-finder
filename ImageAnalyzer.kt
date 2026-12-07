package com.smartgallery.finder.index

import android.graphics.Bitmap
import android.graphics.Color
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await
import java.util.Locale

/** Fully on-device analysis: object/scene labels, OCR text, dominant colours. */
class ImageAnalyzer {
    data class Result(val labels: String, val ocr: String, val colors: String)

    private val labeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder().setConfidenceThreshold(0.45f).build()
    )
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun analyze(bmp: Bitmap): Result {
        val img = InputImage.fromBitmap(bmp, 0)
        val labels = runCatching {
            labeler.process(img).await().joinToString("|") {
                it.text.lowercase(Locale.ROOT) + ":" + String.format(Locale.US, "%.2f", it.confidence)
            }
        }.getOrDefault("")
        val text = runCatching {
            recognizer.process(img).await().text.replace(Regex("\\s+"), " ").take(4000)
        }.getOrDefault("")
        return Result(labels, text, ColorNamer.summarize(bmp))
    }

    fun close() {
        labeler.close(); recognizer.close()
    }
}

object ColorNamer {
    fun summarize(bmp: Bitmap): String {
        val n = 48
        val s = Bitmap.createScaledBitmap(bmp, n, n, true)
        val px = IntArray(n * n)
        s.getPixels(px, 0, n, 0, 0, n, n)
        if (s !== bmp) s.recycle()
        val counts = HashMap<String, Int>()
        val hsv = FloatArray(3)
        for (p in px) {
            Color.colorToHSV(p, hsv)
            val name = name(hsv[0], hsv[1], hsv[2])
            counts[name] = (counts[name] ?: 0) + 1
        }
        return counts.filter { it.value >= px.size * 0.08 }.entries
            .sortedByDescending { it.value }
            .joinToString("|") { it.key + ":" + String.format(Locale.US, "%.2f", it.value / px.size.toFloat()) }
    }

    fun name(h: Float, s: Float, v: Float): String = when {
        v < 0.2f -> "black"
        s < 0.12f -> if (v > 0.85f) "white" else "gray"
        s < 0.2f && v > 0.9f -> "white"
        h < 15 || h >= 345 -> if (s < 0.45f && v > 0.75f) "pink" else if (v < 0.45f) "brown" else "red"
        h < 40 -> if (v < 0.65f) "brown" else "orange"
        h < 70 -> "yellow"
        h < 165 -> "green"
        h < 200 -> "cyan"
        h < 260 -> "blue"
        h < 290 -> "purple"
        else -> "pink"
    }
}
