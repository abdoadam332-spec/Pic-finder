package com.smartgallery.finder.online

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import com.smartgallery.finder.data.ImageEntity
import com.smartgallery.finder.index.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * OPTIONAL online step. Only called after the user explicitly approves sending the shortlisted
 * thumbnails (max ~12, downscaled to 512 px) to Google's Gemini API with their own API key.
 */
object GeminiReranker {
    suspend fun rerank(ctx: Context, key: String, model: String, query: String, items: List<ImageEntity>): Map<Long, Float> =
        withContext(Dispatchers.IO) {
            val parts = JSONArray()
            parts.put(JSONObject().put("text",
                "I am looking for a photo described as: \"$query\". Rate each of the following ${items.size} images " +
                "from 0 to 100 for how well it matches that description. Return ONLY a JSON array like " +
                "[{\"i\":0,\"score\":73}] with one entry per image."))
            val sent = ArrayList<Int>()
            items.forEachIndexed { i, e ->
                val bmp = ImageIO.decode(ctx, Uri.parse(e.uri), 512) ?: return@forEachIndexed
                val bos = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 75, bos); bmp.recycle()
                parts.put(JSONObject().put("text", "Image $i:"))
                parts.put(JSONObject().put("inline_data", JSONObject()
                    .put("mime_type", "image/jpeg")
                    .put("data", Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP))))
                sent += i
            }
            val body = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0))

            val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 20_000; readTimeout = 90_000; doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", key)
            }
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            val txt = (if (code in 200..299) conn.inputStream else conn.errorStream).bufferedReader().use { it.readText() }
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(txt).getJSONObject("error").getString("message") }.getOrDefault(txt.take(200))
                error("HTTP $code: $msg")
            }
            val out = JSONObject(txt).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            val arr = JSONArray(out.trim().removePrefix("```json").removeSuffix("```").trim())
            val res = HashMap<Long, Float>()
            for (n in 0 until arr.length()) {
                val o = arr.getJSONObject(n)
                val i = o.getInt("i")
                if (i in items.indices) res[items[i].id] = (o.getDouble("score").toFloat() / 100f).coerceIn(0f, 1f)
            }
            res
        }
}
