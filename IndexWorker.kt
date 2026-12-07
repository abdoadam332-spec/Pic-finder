package com.smartgallery.finder.index

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.smartgallery.finder.app
import com.smartgallery.finder.clip.ClipEngine
import com.smartgallery.finder.data.ImageEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

object IndexScheduler {
    const val UNIQUE = "index"
    fun run(ctx: Context, rebuild: Boolean = false) {
        val req = OneTimeWorkRequestBuilder<IndexWorker>()
            .setInputData(workDataOf("rebuild" to rebuild)).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            UNIQUE, if (rebuild) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, req
        )
    }

    /** Picks up newly added photos in the background (every ~6 h, only when the battery is not low). */
    fun schedulePeriodic(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<IndexWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("index-periodic", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancelAll(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork(UNIQUE)
        WorkManager.getInstance(ctx).cancelUniqueWork("index-periodic")
    }
}

private val lock = Mutex()

class IndexWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    private var total = 0
    private var done = 0

    override suspend fun doWork(): Result = lock.withLock {
        val app = applicationContext.app
        val dao = app.db.dao()
        val selected = app.prefs.selectedBuckets
        if (inputData.getBoolean("rebuild", false)) dao.clear()

        val media = if (selected.isEmpty()) emptyList() else MediaScanner.images(applicationContext, selected)
        val mediaIds = media.map { it.id }.toHashSet()
        val have = dao.ids().toHashSet()
        (have - mediaIds).toList().chunked(500).forEach { dao.delete(it) }   // removed or de-selected

        val clip = app.clip
        val clipReady = clip.isInstalled && clip.load()
        val fresh = media.filter { it.id !in have }
        val byId = media.associateBy { it.id }
        val needClip = if (clipReady) dao.idsWithoutClip().filter { it in mediaIds && it in have }.mapNotNull { byId[it] } else emptyList()

        total = fresh.size + needClip.size
        if (total == 0) return Result.success()
        showProgress("Starting…")

        val analyzer = ImageAnalyzer()
        try {
            for (m in fresh) {
                if (isStopped) break
                val bmp = ImageIO.decode(applicationContext, m.uri, 1024)
                val entity = if (bmp == null) {
                    ImageEntity(m.id, m.uri.toString(), m.name, m.folder, m.bucketId, m.dateMillis, m.width, m.height, "", "", "", null)
                } else {
                    val r = analyzer.analyze(bmp)
                    val emb = if (clipReady) clip.encodeImage(bmp)?.let { ClipEngine.toBytes(it) } else null
                    bmp.recycle()
                    ImageEntity(m.id, m.uri.toString(), m.name, m.folder, m.bucketId, m.dateMillis, m.width, m.height, r.labels, r.ocr, r.colors, emb)
                }
                dao.upsert(entity)
                step()
            }
            for (m in needClip) {
                if (isStopped) break
                val bmp = ImageIO.decode(applicationContext, m.uri, 512)
                if (bmp != null) {
                    clip.encodeImage(bmp)?.let { dao.setClip(m.id, ClipEngine.toBytes(it)) }
                    bmp.recycle()
                }
                step()
            }
        } finally {
            analyzer.close()
        }
        Result.success()
    }

    private suspend fun step() {
        done++
        if (done % 5 == 0 || done == total) {
            setProgress(workDataOf("done" to done, "total" to total))
            if (done % 20 == 0) showProgress("$done / $total")
        }
    }

    private suspend fun showProgress(text: String) {
        try {
            val nm = applicationContext.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("index", "Photo indexing", NotificationManager.IMPORTANCE_LOW))
            val n = NotificationCompat.Builder(applicationContext, "index")
                .setSmallIcon(android.R.drawable.ic_menu_search)
                .setContentTitle("Indexing your photos").setContentText(text)
                .setOngoing(true).setProgress(total, done, false).build()
            setForeground(ForegroundInfo(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
        } catch (e: Exception) {
            // Not allowed to start a foreground service from the background: keep indexing silently.
        }
    }
}
