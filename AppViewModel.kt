package com.smartgallery.finder.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.smartgallery.finder.App
import com.smartgallery.finder.index.Bucket
import com.smartgallery.finder.index.IndexScheduler
import com.smartgallery.finder.index.MediaScanner
import com.smartgallery.finder.online.GeminiReranker
import com.smartgallery.finder.search.SearchEngine
import com.smartgallery.finder.search.SearchOutcome
import com.smartgallery.finder.search.SearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class Screen { Home, Results, Viewer, Browse, Settings }
data class Pic(val uri: String, val name: String, val folder: String, val note: String)
data class IndexStatus(val running: Boolean, val done: Int, val total: Int)

fun hasMediaPermission(ctx: Context): Boolean {
    fun g(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= 34 -> g(Manifest.permission.READ_MEDIA_IMAGES) || g(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> g(Manifest.permission.READ_MEDIA_IMAGES)
        else -> g(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as App
    private val engine = SearchEngine(app)

    var screen by mutableStateOf(Screen.Home)
    var hasPermission by mutableStateOf(false)
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var outcome by mutableStateOf<SearchOutcome?>(null)
    var message by mutableStateOf<String?>(null)
    var online by mutableStateOf(false)

    var buckets by mutableStateOf<List<Bucket>>(emptyList())
    var selected by mutableStateOf(app.prefs.selectedBuckets)

    var viewerList by mutableStateOf<List<Pic>>(emptyList())
    var viewerIndex by mutableStateOf(0)
    private var viewerFrom = Screen.Home
    var browseList by mutableStateOf<List<Pic>>(emptyList())

    var clipInstalled by mutableStateOf(app.clip.isInstalled)
    var onlineEnabled by mutableStateOf(app.prefs.onlineEnabled)
    var apiKeySaved by mutableStateOf(app.prefs.apiKey.isNotBlank())
    var geminiModel by mutableStateOf(app.prefs.geminiModel)
    var showConsent by mutableStateOf(false)
    var refining by mutableStateOf(false)

    val indexedCount: StateFlow<Int> = app.db.dao().count().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val clipCount: StateFlow<Int> = app.db.dao().clipCount().stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val indexStatus: StateFlow<IndexStatus> = WorkManager.getInstance(app)
        .getWorkInfosForUniqueWorkFlow(IndexScheduler.UNIQUE)
        .map { list ->
            val w = list.firstOrNull { it.state == WorkInfo.State.RUNNING }
            if (w == null) IndexStatus(false, 0, 0)
            else IndexStatus(true, w.progress.getInt("done", 0), w.progress.getInt("total", 0))
        }.stateIn(viewModelScope, SharingStarted.Eagerly, IndexStatus(false, 0, 0))

    val canRefineOnline: Boolean
        get() = online && onlineEnabled && apiKeySaved && (outcome?.results?.isNotEmpty() == true) && !refining

    init {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        online = cm.activeNetwork != null
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { online = true }
            override fun onLost(network: Network) { online = false }
        })
        refreshPermission()
        if (app.prefs.selectedBuckets.isNotEmpty() && hasPermission) {
            IndexScheduler.run(app)           // pick up photos added since last time
            IndexScheduler.schedulePeriodic(app)
        }
    }

    fun refreshPermission() {
        hasPermission = hasMediaPermission(app)
        if (hasPermission) loadBuckets()
    }

    fun onPermissionResult() {
        refreshPermission()
        if (hasPermission && selected.isEmpty()) screen = Screen.Settings
    }

    private fun loadBuckets() {
        viewModelScope.launch(Dispatchers.IO) { buckets = MediaScanner.buckets(app) }
    }

    // ---- navigation
    fun openSettings() { loadBuckets(); screen = Screen.Settings }
    fun back() {
        screen = when (screen) {
            Screen.Viewer -> viewerFrom
            else -> Screen.Home
        }
    }
    fun openViewer(list: List<Pic>, index: Int) {
        viewerFrom = screen; viewerList = list; viewerIndex = index; screen = Screen.Viewer
    }
    fun openBrowse() {
        if (selected.isEmpty()) { message = "Choose which folders the app may use first (Settings)."; return }
        viewModelScope.launch(Dispatchers.IO) {
            browseList = MediaScanner.images(app, selected).map { Pic(it.uri.toString(), it.name, it.folder, "") }
            screen = Screen.Browse
        }
    }

    // ---- search
    fun search() {
        val q = query.trim()
        if (q.isEmpty() || searching) return
        searching = true
        viewModelScope.launch {
            try {
                outcome = engine.search(q)
                screen = Screen.Results
            } catch (e: Throwable) {
                message = "Search failed: ${e.message}"
            } finally { searching = false }
        }
    }

    fun picsFor(o: SearchOutcome): List<Pic> = o.results.map {
        val pct = (it.score * 100).roundToInt()
        val why = when {
            it.filterOnly -> "Filter match"
            it.matched.isNotEmpty() -> "$pct% · " + it.matched.joinToString(", ")
            it.visual -> "$pct% · visual similarity"
            else -> "$pct%"
        }
        Pic(it.item.uri, it.item.name, it.item.folder, why)
    }

    // ---- folders & index
    fun toggleBucket(id: String) { selected = if (id in selected) selected - id else selected + id }
    fun selectAll() { selected = buckets.map { it.id }.toSet() }
    fun selectNone() { selected = emptySet() }
    fun saveFoldersAndIndex() {
        app.prefs.selectedBuckets = selected
        if (selected.isEmpty()) { message = "No folders selected: nothing will be indexed."; }
        IndexScheduler.run(app)
        IndexScheduler.schedulePeriodic(app)
        message = "Indexing started. You can keep using your phone."
    }
    fun refreshIndex() { IndexScheduler.run(app) }
    fun rebuildIndex() { IndexScheduler.run(app, rebuild = true) }
    fun deleteIndex() {
        viewModelScope.launch(Dispatchers.IO) {
            IndexScheduler.cancelAll(app)
            app.db.dao().clear()
            message = "Search index deleted. Your photos were not touched."
        }
    }

    // ---- CLIP model
    fun importClip(tree: Uri) {
        message = "Importing model… this can take a minute."
        viewModelScope.launch(Dispatchers.IO) {
            app.db.dao().clearClips()
            val r = app.clip.importFrom(tree)
            clipInstalled = app.clip.isInstalled
            message = r
            if (clipInstalled) IndexScheduler.run(app)
        }
    }
    fun removeClip() {
        viewModelScope.launch(Dispatchers.IO) {
            app.clip.remove(); clipInstalled = false
            app.db.dao().clearClips()
            message = "Smart model removed. Search falls back to labels, text and colours."
        }
    }

    // ---- online AI (opt-in)
    fun setOnlineEnabled(v: Boolean) { onlineEnabled = v; app.prefs.onlineEnabled = v }
    fun saveApiKey(k: String) { app.prefs.apiKey = k.trim(); apiKeySaved = k.isNotBlank(); message = "API key saved (encrypted on this phone)." }
    fun clearApiKey() { app.prefs.apiKey = ""; apiKeySaved = false }
    fun saveModel(m: String) { geminiModel = m.trim(); app.prefs.geminiModel = geminiModel }

    fun confirmOnlineRefine() {
        showConsent = false
        val o = outcome ?: return
        val top = o.results.take(12)
        refining = true
        viewModelScope.launch {
            try {
                val scores = GeminiReranker.rerank(app, app.prefs.apiKey, app.prefs.geminiModel, query.trim(), top.map { it.item })
                val merged = top.map {
                    val g = scores[it.item.id]
                    SearchResult(it.item, if (g != null) 0.7f * g + 0.3f * it.score else it.score, it.matched, it.visual, false)
                }.sortedByDescending { it.score } + o.results.drop(12)
                val best = merged.firstOrNull()?.score ?: 0f
                outcome = SearchOutcome(merged, best >= 0.7f, o.usedClip,
                    if (best >= 0.7f) "Re-ranked with online AI." else "Re-ranked with online AI, but still no confident match.")
            } catch (e: Throwable) {
                message = "Online AI failed: ${e.message}"
            } finally { refining = false }
        }
    }
}
