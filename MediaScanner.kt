package com.smartgallery.finder.index

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import kotlin.math.max

data class MediaItem(
    val id: Long, val uri: Uri, val name: String, val folder: String, val bucketId: String,
    val dateMillis: Long, val width: Int, val height: Int
)

data class Bucket(val id: String, val name: String, val count: Int)

object MediaScanner {
    private val COLLECTION: Uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    private const val ID = MediaStore.Images.Media._ID

    fun buckets(ctx: Context): List<Bucket> {
        val names = HashMap<String, String>()
        val counts = HashMap<String, Int>()
        val proj = arrayOf(MediaStore.Images.Media.BUCKET_ID, MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
        ctx.contentResolver.query(COLLECTION, proj, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                names[id] = c.getString(1) ?: "Unknown"
                counts[id] = (counts[id] ?: 0) + 1
            }
        }
        return names.map { Bucket(it.key, it.value, counts[it.key] ?: 0) }.sortedByDescending { it.count }
    }

    /** buckets == null -> every image; otherwise only the chosen folders. */
    fun images(ctx: Context, buckets: Set<String>?): List<MediaItem> {
        val out = ArrayList<MediaItem>()
        val m = MediaStore.Images.Media
        val proj = arrayOf(ID, m.DISPLAY_NAME, m.RELATIVE_PATH, m.BUCKET_ID, m.DATE_TAKEN, m.DATE_ADDED, m.WIDTH, m.HEIGHT)
        ctx.contentResolver.query(COLLECTION, proj, null, null, "${m.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) {
                val bucket = c.getString(3) ?: ""
                if (buckets != null && bucket !in buckets) continue
                val id = c.getLong(0)
                val taken = c.getLong(4)
                val date = if (taken > 0) taken else c.getLong(5) * 1000
                out += MediaItem(
                    id, ContentUris.withAppendedId(COLLECTION, id), c.getString(1) ?: "image",
                    c.getString(2) ?: "", bucket, date, c.getInt(6), c.getInt(7)
                )
            }
        }
        return out
    }
}

object ImageIO {
    /** Decodes a downsampled, software bitmap (EXIF rotation applied). Returns null for unreadable files. */
    fun decode(ctx: Context, uri: Uri, maxSide: Int): Bitmap? = try {
        val src = ImageDecoder.createSource(ctx.contentResolver, uri)
        ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val s = maxSide.toFloat() / max(w, h)
            if (s < 1f) dec.setTargetSize((w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1))
        }
    } catch (e: Throwable) {
        null
    }
}
