package com.smartgallery.finder.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage

@Composable
fun Root(vm: AppViewModel, onGrant: () -> Unit, onVoice: () -> Unit, onPickModel: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(vm.message) {
        vm.message?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show(); vm.message = null }
    }
    BackHandler(enabled = vm.screen != Screen.Home) { vm.back() }
    when (vm.screen) {
        Screen.Home -> HomeScreen(vm, onGrant, onVoice)
        Screen.Results -> ResultsScreen(vm)
        Screen.Viewer -> ViewerScreen(vm)
        Screen.Browse -> BrowseScreen(vm)
        Screen.Settings -> SettingsScreen(vm, onGrant, onPickModel)
    }
    if (vm.showConsent) ConsentDialog(vm)
}

@Composable
fun StatusChip(online: Boolean) {
    AssistChip(
        onClick = {},
        label = { Text(if (online) "Online" else "Offline") },
        leadingIcon = { Icon(if (online) Icons.Default.Wifi else Icons.Default.WifiOff, null, Modifier.size(16.dp)) }
    )
}

// ------------------------------------------------------------------ HOME
@Composable
fun HomeScreen(vm: AppViewModel, onGrant: () -> Unit, onVoice: () -> Unit) {
    val status by vm.indexStatus.collectAsStateWithLifecycle()
    val indexed by vm.indexedCount.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.PhotoLibrary, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("Smart Gallery Finder", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            StatusChip(vm.online)
            IconButton(onClick = { vm.openSettings() }) { Icon(Icons.Default.Settings, "Settings") }
        }
        Spacer(Modifier.height(40.dp))
        Text("Find any photo by describing it", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("Search runs on your phone. Nothing is uploaded unless you approve it.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))

        when {
            !vm.hasPermission -> InfoCard(
                "Allow access to your photos",
                "The app needs permission to read photos (Android: “Photos and videos”). It is used only to build a search index " +
                    "stored on this phone, and only for the folders you choose next. Photos are never uploaded without your approval.",
                "Grant access", onGrant)
            vm.selected.isEmpty() -> InfoCard(
                "Choose folders to search",
                "Pick which folders (Camera, Screenshots, WhatsApp…) the app may index.",
                "Choose folders") { vm.openSettings() }
            else -> {
                OutlinedTextField(
                    value = vm.query, onValueChange = { vm.query = it }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Describe the image you're looking for...") },
                    minLines = 2, maxLines = 4,
                    trailingIcon = { IconButton(onClick = onVoice) { Icon(Icons.Default.Mic, "Voice search") } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.search() })
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { focus.clearFocus(); vm.search() }, enabled = !vm.searching, modifier = Modifier.weight(1f)) {
                        if (vm.searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else { Icon(Icons.Default.Search, null); Spacer(Modifier.width(8.dp)); Text("Search") }
                    }
                    OutlinedButton(onClick = { vm.openBrowse() }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(8.dp)); Text("Browse")
                    }
                }
                Spacer(Modifier.height(24.dp))
                if (status.running) {
                    Text("Indexing photos… ${status.done} / ${status.total}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { if (status.total > 0) status.done / status.total.toFloat() else 0f }, modifier = Modifier.fillMaxWidth())
                    Text("You can search what is already indexed.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (indexed == 0) {
                    Text("No photos indexed yet. Open Settings → Refresh index.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text("$indexed photos indexed · search works offline", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, body: String, button: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onClick) { Text(button) }
        }
    }
}

// ------------------------------------------------------------------ RESULTS
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultsScreen(vm: AppViewModel) {
    val o = vm.outcome
    val pics = remember(o) { if (o == null) emptyList() else vm.picsFor(o) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Results for “${vm.query}”", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { StatusChip(vm.online) }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            o?.note?.let {
                Surface(color = if (o?.confident == true) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()) {
                    Text(it, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (o != null && !o.usedClip && o.results.isNotEmpty()) {
                Text("Using labels, text (OCR) and colours. Install the smart model in Settings for better matching.",
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (vm.canRefineOnline) {
                OutlinedButton(onClick = { vm.showConsent = true }, Modifier.padding(horizontal = 12.dp)) {
                    Icon(Icons.Default.Cloud, null); Spacer(Modifier.width(8.dp)); Text("Improve with online AI (asks first)")
                }
            }
            if (vm.refining) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(12.dp)) }
            if (pics.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No results") }
            } else {
                LazyVerticalGrid(GridCells.Adaptive(120.dp), contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(pics, key = { _, p -> p.uri }) { i, p ->
                        Column(Modifier.clickable { vm.openViewer(pics, i) }) {
                            Box {
                                AsyncImage(p.uri, p.name, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)),
                                    contentScale = ContentScale.Crop)
                                if (p.note.isNotEmpty()) {
                                    Text(p.note.substringBefore(" ·"), Modifier.align(Alignment.TopStart).padding(4.dp)
                                        .background(Color(0xAA000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                                        color = Color.White, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                            Text(p.folder, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ConsentDialog(vm: AppViewModel) {
    AlertDialog(
        onDismissRequest = { vm.showConsent = false },
        title = { Text("Send photos to online AI?") },
        text = {
            Text("To re-rank, the top 12 results will be shrunk to small thumbnails and sent over the internet to Google's Gemini API " +
                "using your own API key, together with your search text. Nothing else is sent, and only now. Cancel to keep everything on this phone.")
        },
        confirmButton = { TextButton(onClick = { vm.confirmOnlineRefine() }) { Text("Send once") } },
        dismissButton = { TextButton(onClick = { vm.showConsent = false }) { Text("Cancel") } }
    )
}

// ------------------------------------------------------------------ BROWSE
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(vm: AppViewModel) {
    Scaffold(topBar = {
        TopAppBar(title = { Text("Browse (${vm.browseList.size})") },
            navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { pad ->
        LazyVerticalGrid(GridCells.Adaptive(100.dp), Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(vm.browseList, key = { _, p -> p.uri }) { i, p ->
                AsyncImage(p.uri, p.name, Modifier.aspectRatio(1f).clickable { vm.openViewer(vm.browseList, i) }, contentScale = ContentScale.Crop)
            }
        }
    }
}

// ------------------------------------------------------------------ VIEWER
@Composable
fun ViewerScreen(vm: AppViewModel) {
    val list = vm.viewerList
    if (list.isEmpty()) { vm.back(); return }
    val ctx = LocalContext.current
    val pager = rememberPagerState(initialPage = vm.viewerIndex.coerceIn(0, list.lastIndex)) { list.size }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            AsyncImage(list[page].uri, list[page].name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        IconButton(onClick = { vm.back() }, Modifier.align(Alignment.TopStart).systemBarsPadding()) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
        }
        val cur = list[pager.currentPage.coerceIn(0, list.lastIndex)]
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC000000)).navigationBarsPadding().padding(16.dp)) {
            Text(cur.name, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Folder: ${cur.folder.ifEmpty { "unknown" }}", color = Color(0xFFCCCCCC), style = MaterialTheme.typography.bodySmall)
            if (cur.note.isNotEmpty()) Text("Match: ${cur.note}", color = Color(0xFFCCCCCC), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { Actions.share(ctx, cur) }) { Icon(Icons.Default.Share, null); Spacer(Modifier.width(4.dp)); Text("Share") }
                TextButton(onClick = { Actions.openFolder(ctx, cur) }) { Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(4.dp)); Text("Folder") }
                TextButton(onClick = { Actions.openInGallery(ctx, cur) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Spacer(Modifier.width(4.dp)); Text("Open") }
            }
        }
    }
}

// ------------------------------------------------------------------ SETTINGS
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel, onGrant: () -> Unit, onPickModel: () -> Unit) {
    val status by vm.indexStatus.collectAsStateWithLifecycle()
    val indexed by vm.indexedCount.collectAsStateWithLifecycle()
    val withClip by vm.clipCount.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    var model by remember(vm.geminiModel) { mutableStateOf(vm.geminiModel) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Settings") },
            navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Header("1 · Folders the app may use") }
            if (!vm.hasPermission) {
                item {
                    Text("Photo access has not been granted yet.")
                    Button(onClick = onGrant) { Text("Grant photo access") }
                }
            } else {
                item {
                    Text("Only checked folders are read and indexed. Everything else is ignored.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.selectAll() }) { Text("Select all") }
                        OutlinedButton(onClick = { vm.selectNone() }) { Text("None") }
                    }
                }
                items(vm.buckets, key = { it.id }) { b ->
                    Row(Modifier.fillMaxWidth().clickable { vm.toggleBucket(b.id) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = b.id in vm.selected, onCheckedChange = { vm.toggleBucket(b.id) })
                        Text("${b.name}  (${b.count})")
                    }
                }
                item { Button(onClick = { vm.saveFoldersAndIndex() }) { Text("Save folders & index") } }
            }

            item { Header("2 · Search index (stored only on this phone)") }
            item {
                if (status.running) {
                    Text("Indexing… ${status.done} / ${status.total}")
                    LinearProgressIndicator(progress = { if (status.total > 0) status.done / status.total.toFloat() else 0f }, modifier = Modifier.fillMaxWidth())
                } else Text("$indexed images indexed · $withClip with visual embeddings")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.refreshIndex() }) { Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(4.dp)); Text("Refresh") }
                    OutlinedButton(onClick = { vm.rebuildIndex() }) { Text("Rebuild") }
                    OutlinedButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, null); Spacer(Modifier.width(4.dp)); Text("Delete") }
                }
                Text("New photos are picked up when you open the app and about every 6 hours. Deleting the index never deletes your photos.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            item { Header("3 · Smart model (CLIP) – optional, offline") }
            item {
                Text(if (vm.clipInstalled) "Installed. Searches understand scenes, objects and relationships."
                else "Not installed. Search uses labels, text (OCR) and colours only. See README for the 4 files to download once.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onPickModel) { Text(if (vm.clipInstalled) "Replace model folder" else "Import model folder") }
                    if (vm.clipInstalled) OutlinedButton(onClick = { vm.removeClip() }) { Text("Remove") }
                }
            }

            item { Header("4 · Online AI – optional, off by default") }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = vm.onlineEnabled, onCheckedChange = { vm.setOnlineEnabled(it) })
                    Spacer(Modifier.width(8.dp)); Text("Allow “Improve with online AI”")
                }
                Text("When you tap it, you are asked each time. Only the top 12 thumbnails + your search text go to Google Gemini, using YOUR API key " +
                    "(free keys from Google AI Studio). The key is stored encrypted on this phone, never in the app's code.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = key, onValueChange = { key = it }, label = { Text(if (vm.apiKeySaved) "API key (saved – type to replace)" else "Gemini API key") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { if (key.isNotBlank()) vm.saveApiKey(key); vm.saveModel(model); key = "" }) { Text("Save") }
                    if (vm.apiKeySaved) OutlinedButton(onClick = { vm.clearApiKey() }) { Text("Remove key") }
                }
            }

            item { Header("Privacy") }
            item {
                Text("• Photos are read only from the folders you checked.\n• Indexing and search run on this phone.\n" +
                    "• No account, no ads, no analytics.\n• The internet permission is used only for the online option above, after you approve it.\n" +
                    "• Voice search uses Android's speech recognizer, which may use Google's servers depending on your phone's settings.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete the search index?") },
        text = { Text("Only the app's own search data is removed. Your photos stay untouched. You can rebuild the index any time.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteIndex() }) { Text("Delete index") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
    )
}

@Composable
private fun Header(t: String) {
    Spacer(Modifier.height(8.dp))
    Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
}
