package com.smartgallery.finder.clip

import ai.onnxruntime.*
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Optional CLIP engine (ONNX Runtime, runs fully on the phone).
 * Needs four files in filesDir/clip: vision.onnx, text.onnx, vocab.json, merges.txt
 */
class ClipEngine(private val ctx: Context) {
    private val dir get() = File(ctx.filesDir, "clip")
    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private var vision: OrtSession? = null
    private var text: OrtSession? = null
    private var tok: ClipTokenizer? = null

    val isInstalled: Boolean
        get() = listOf("vision.onnx", "text.onnx", "vocab.json", "merges.txt").all { File(dir, it).exists() }

    @Synchronized
    fun load(): Boolean {
        if (vision != null && text != null && tok != null) return true
        if (!isInstalled) return false
        return try {
            val so = OrtSession.SessionOptions().apply { setIntraOpNumThreads(3) }
            vision = env.createSession(File(dir, "vision.onnx").absolutePath, so)
            text = env.createSession(File(dir, "text.onnx").absolutePath, so)
            tok = ClipTokenizer(File(dir, "vocab.json").readText(), File(dir, "merges.txt").readText())
            true
        } catch (e: Throwable) {
            Log.e("ClipEngine", "load failed", e)
            unload(); false
        }
    }

    @Synchronized
    fun unload() {
        runCatching { vision?.close() }; runCatching { text?.close() }
        vision = null; text = null; tok = null
    }

    fun remove() { unload(); dir.deleteRecursively() }

    /** Copies the model files out of a folder the user picked (SAF) into app-private storage. */
    fun importFrom(tree: Uri): String {
        val folder = DocumentFile.fromTreeUri(ctx, tree) ?: return "Could not open that folder."
        val files = folder.listFiles().filter { it.isFile && it.name != null }
        fun pick(match: (String) -> Boolean, ext: String): DocumentFile? {
            val c = files.filter { val n = it.name!!.lowercase(); n.endsWith(ext) && match(n) }
            return c.firstOrNull { !it.name!!.lowercase().contains("quant") } ?: c.firstOrNull()
        }
        val v = pick({ it.contains("vision") || it.contains("visual") }, ".onnx")
        val t = pick({ it.contains("text") }, ".onnx")
        val vocab = pick({ it.contains("vocab") }, ".json")
        val merges = pick({ it.contains("merges") }, ".txt")
        val missing = listOfNotNull(
            if (v == null) "vision .onnx" else null, if (t == null) "text .onnx" else null,
            if (vocab == null) "vocab.json" else null, if (merges == null) "merges.txt" else null
        )
        if (missing.isNotEmpty()) return "Missing in that folder: ${missing.joinToString(", ")}"
        unload(); dir.deleteRecursively(); dir.mkdirs()
        try {
            fun copy(src: DocumentFile, name: String) {
                ctx.contentResolver.openInputStream(src.uri)!!.use { i -> File(dir, name).outputStream().use { o -> i.copyTo(o) } }
            }
            copy(v!!, "vision.onnx"); copy(t!!, "text.onnx"); copy(vocab!!, "vocab.json"); copy(merges!!, "merges.txt")
        } catch (e: Throwable) {
            dir.deleteRecursively(); return "Copy failed: ${e.message}"
        }
        if (!load()) { dir.deleteRecursively(); return "The model files could not be loaded (wrong format?)." }
        // sanity check: image and text embeddings must have the same size
        val blank = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val ie = encodeImage(blank); val te = encodeText("a photo")
        blank.recycle()
        if (ie == null || te == null || ie.size != te.size) {
            dir.deleteRecursively(); unload()
            return "These files don't produce matching image/text embeddings. Use the *WithProjection* CLIP exports (see README)."
        }
        return "Smart model installed (${ie.size}-dim). Re-indexing to add visual embeddings…"
    }

    fun encodeImage(src: Bitmap): FloatArray? {
        if (!load()) return null
        return try {
            val size = 224
            val scale = max(size.toFloat() / src.width, size.toFloat() / src.height)
            val w = max(size, (src.width * scale).roundToInt())
            val h = max(size, (src.height * scale).roundToInt())
            val scaled = Bitmap.createScaledBitmap(src, w, h, true)
            val crop = Bitmap.createBitmap(scaled, (w - size) / 2, (h - size) / 2, size, size)
            val px = IntArray(size * size)
            crop.getPixels(px, 0, size, 0, 0, size, size)
            if (crop !== scaled) crop.recycle()
            if (scaled !== src) scaled.recycle()
            val mean = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
            val std = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)
            val plane = size * size
            val f = FloatArray(3 * plane)
            for (i in 0 until plane) {
                val p = px[i]
                f[i] = (((p shr 16) and 255) / 255f - mean[0]) / std[0]
                f[plane + i] = (((p shr 8) and 255) / 255f - mean[1]) / std[1]
                f[2 * plane + i] = ((p and 255) / 255f - mean[2]) / std[2]
            }
            val s = vision!!
            OnnxTensor.createTensor(env, FloatBuffer.wrap(f), longArrayOf(1, 3, size.toLong(), size.toLong())).use { t ->
                s.run(mapOf(s.inputNames.first() to t)).use { it.embedding() }
            }
        } catch (e: Throwable) {
            Log.e("ClipEngine", "encodeImage", e); null
        }
    }

    fun encodeText(query: String): FloatArray? {
        if (!load()) return null
        return try {
            val enc = tok!!.encode(query)
            val s = text!!
            val tensors = ArrayList<OnnxTensor>()
            val inputs = HashMap<String, OnnxTensor>()
            for (name in s.inputNames) {
                val isMask = name.contains("mask")
                val data = LongArray(77) { if (isMask) (if (it < enc.length) 1L else 0L) else enc.ids[it] }
                val type = (s.inputInfo[name]!!.info as TensorInfo).type
                val t = if (type == OnnxJavaType.INT32)
                    OnnxTensor.createTensor(env, IntBuffer.wrap(IntArray(77) { data[it].toInt() }), longArrayOf(1, 77))
                else OnnxTensor.createTensor(env, LongBuffer.wrap(data), longArrayOf(1, 77))
                tensors += t; inputs[name] = t
            }
            try { s.run(inputs).use { it.embedding() } } finally { tensors.forEach { it.close() } }
        } catch (e: Throwable) {
            Log.e("ClipEngine", "encodeText", e); null
        }
    }

    private fun OrtSession.Result.embedding(): FloatArray? {
        val e = this.firstOrNull { it.key.contains("embed") } ?: this.firstOrNull() ?: return null
        val arr = ((e.value.value as? Array<*>)?.firstOrNull()) as? FloatArray ?: return null
        var n = 0f
        for (x in arr) n += x * x
        n = sqrt(n).coerceAtLeast(1e-9f)
        return FloatArray(arr.size) { arr[it] / n }
    }

    companion object {
        fun toBytes(f: FloatArray): ByteArray {
            val b = ByteBuffer.allocate(f.size * 4); b.asFloatBuffer().put(f); return b.array()
        }
        fun toFloats(b: ByteArray): FloatArray {
            val f = FloatArray(b.size / 4); ByteBuffer.wrap(b).asFloatBuffer().get(f); return f
        }
        fun dot(a: FloatArray, b: FloatArray): Float {
            if (a.size != b.size) return 0f
            var s = 0f
            for (i in a.indices) s += a[i] * b[i]
            return s
        }
    }
}
