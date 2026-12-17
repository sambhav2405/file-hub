package com.sambhavjain.filehub

import android.widget.Toast
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.animation.togetherWith
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed class Route {
    object Main : Route()
    data class Folder(val path: String) : Route()
    data class Cat(val c: Category) : Route()
    data class Search(val q: String) : Route()
    data class View(val path: String) : Route()
    object Recycle : Route()
    object Downloads : Route()
    object FormBox : Route()
    object Large : Route()
    object Junk : Route()
    object Dups : Route()
    object Look : Route()
    object About : Route()
    data class Tool(val id: String) : Route()
}

class Nav(val stack: androidx.compose.runtime.snapshots.SnapshotStateList<Route>) {
    fun go(r: Route) { stack.add(r) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun open(i: FileItem) = if (i.isDir) go(Route.Folder(i.path)) else go(Route.View(i.path))
}

private data class Entry(val route: Route, val depth: Int)

@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun AppRoot(startFile: String?) {
    val nav = remember { Nav(mutableStateListOf<Route>(Route.Main)) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(startFile) { if (startFile != null) nav.go(Route.View(startFile)) }
    // locked again: leave any opened locked document
    val ctx = LocalContext.current
    LaunchedEffect(Vault.unlocked) {
        if (!Vault.unlocked) while ((nav.stack.last() as? Route.View)?.let { Vault.isViewPath(ctx, it.path) } == true) nav.back()
    }
    BackHandler(nav.stack.size > 1) { nav.back() }
    val entry = Entry(nav.stack.last(), nav.stack.size)
    androidx.compose.animation.AnimatedContent(entry, transitionSpec = {
        val push = targetState.depth > initialState.depth
        val spec = androidx.compose.animation.core.spring<androidx.compose.ui.unit.IntOffset>(0.85f, 420f)
        (androidx.compose.animation.slideInHorizontally(spec) { if (push) it / 3 else -it / 4 } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240))) togetherWith
            (androidx.compose.animation.slideOutHorizontally(spec) { if (push) -it / 5 else it / 3 } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)))
    }, label = "route") { e ->
        when (val r = e.route) {
            Route.Main -> MainScreen(nav, tab) { tab = it }
            is Route.Folder -> FolderScreen(r.path, nav, showBack = true)
            is Route.Cat -> CategoryScreen(r.c, nav)
            is Route.Search -> SearchScreen(r.q, nav)
            is Route.View -> ViewerScreen(r.path, nav)
            Route.Recycle -> RecycleScreen(nav)
            Route.Downloads -> DownloadsScreen(nav)
            Route.Large -> LargeScreen(nav)
            Route.Junk -> JunkScreen(nav)
            Route.Dups -> DupsScreen(nav)
            is Route.Tool -> ToolScreen(r.id, nav)
            Route.FormBox -> FormBoxScreen(nav)
            Route.Look -> LookScreen(nav)
            Route.About -> AboutScreen(nav)
        }
    }
}

@Composable
fun MainScreen(nav: Nav, tab: Int, onTab: (Int) -> Unit) {
    val ctx = LocalContext.current
    var lastBack by remember { mutableLongStateOf(0L) }
    // Back: a non-home tab returns to Home; on Home a second press within 2 s exits
    BackHandler(true) {
        if (tab != 0) onTab(0)
        else {
            val now = System.currentTimeMillis()
            if (now - lastBack < 2000) (ctx as? android.app.Activity)?.finish()
            else { lastBack = now; Toast.makeText(ctx, "Press back again to exit", Toast.LENGTH_SHORT).show() }
        }
    }
    var dx by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize().pointerInput(tab) {
        detectHorizontalDragGestures(onDragEnd = {
            val o = if (Look.style == Look.DIAL) listOf(0, 1, 2, 3) else Look.order; val k = o.indexOf(tab)
            if (dx < -140f && k in 0 until o.lastIndex) onTab(o[k + 1]) else if (dx > 140f && k > 0) onTab(o[k - 1])
            dx = 0f
        }, onDragCancel = { dx = 0f }) { _, d -> dx += d }
    }) {
        androidx.compose.animation.AnimatedContent(tab, transitionSpec = {
            val d = if (targetState > initialState) 1 else -1
            val spec = androidx.compose.animation.core.spring<androidx.compose.ui.unit.IntOffset>(0.8f, 380f)
            (androidx.compose.animation.slideInHorizontally(spec) { it * d / 3 } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(260))) togetherWith
                (androidx.compose.animation.slideOutHorizontally(spec) { -it * d / 3 } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140)))
        }, label = "tab") { t ->
            when (t) {
                0 -> HomeScreen(nav)
                1 -> FolderScreen(Repo.root.absolutePath, nav, showBack = false)
                2 -> CleanScreen(nav)
                else -> ConvertHome(nav)
            }
        }
        when (Look.style) {
            Look.DIAL -> DialMenu(tab, onTab, { nav.go(it) }, Modifier.fillMaxSize())
            Look.FLOATING -> FloatingBar(tab, onTab, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp))
            else -> ClassicBar(tab, onTab, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
fun FloatingBar(tab: Int, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    val ids = Look.order.ifEmpty { listOf(0) }
    val candyOf = listOf(4, 2, 3, 1)
    val selW = if (Look.labels) 122.dp else 56.dp; val oth = 56.dp
    val pos = ids.indexOf(tab).coerceAtLeast(0)
    val widths = ids.indices.map { androidx.compose.animation.core.animateDpAsState(if (pos == it) selW else oth, androidx.compose.animation.core.spring(0.7f, 400f), label = "w$it").value }
    val x by androidx.compose.animation.core.animateDpAsState(oth * pos, androidx.compose.animation.core.spring(0.5f, 240f), label = "x")
    val c = CANDY[candyOf[ids[pos]]]
    val top by androidx.compose.animation.animateColorAsState(c.top, androidx.compose.animation.core.tween(380), label = "t")
    val bot by androidx.compose.animation.animateColorAsState(c.bottom, androidx.compose.animation.core.tween(380), label = "b")
    val deep by androidx.compose.animation.animateColorAsState(c.deep, androidx.compose.animation.core.tween(380), label = "d")
    Box(modifier.glass(RoundedCornerShape(36.dp), 0.85f).padding(8.dp)) {
        Box(Modifier.offset(x = x).width(selW).height(52.dp).clay(Candy(top, bot, deep), RoundedCornerShape(26.dp)))
        Row {
            ids.forEachIndexed { i, id ->
                val t = Look.TABS[id]
                val frac = ((widths[i] - oth) / (selW - oth).coerceAtLeast(1.dp)).coerceIn(0f, 1f)
                val tint = if (pos == i) deep else MaterialTheme.colorScheme.onSurfaceVariant
                Box(Modifier.width(widths[i]).height(52.dp).clip(RoundedCornerShape(26.dp)).bounceClick { onTab(id) }, contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(t.icon, t.name, tint = tint, modifier = Modifier.size(24.dp))
                        if (Look.labels && frac > 0.05f) Text(t.name, color = deep, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false,
                            modifier = Modifier.padding(start = 6.dp).graphicsLayer { alpha = frac })
                    }
                }
            }
        }
    }
}

// ---------------- Home ----------------
@Composable
fun HomeScreen(nav: Nav) {
    val ctx = LocalContext.current
    var stats by remember { mutableStateOf<Map<Category, Repo.Stat>>(emptyMap()) }
    LaunchedEffect(Unit) {
        Category.entries.forEach { c -> launch { val st = withContext(Dispatchers.IO) { Repo.stats(ctx, c) }; stats = stats + (c to st) } }
    }
    val trash by produceState(0) { value = withContext(Dispatchers.IO) { Repo.trashList(ctx).size } }
    val (total, free) = remember { Repo.storage() }
    var q by rememberSaveable { mutableStateOf("") }
    fun sub(c: Category) = stats[c]?.let { "${it.count}  \u2022  ${formatSize(it.size)}" } ?: "..."
    fun sub2(c: Category) = stats[c]?.let { "${it.count} files\n${formatSize(it.size)}" } ?: "..."
    fun go(c: Category) = nav.go(if (c == Category.DOWNLOADS) Route.Downloads else Route.Cat(c))
    val used = total - free
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp, top = 8.dp)) {
        item {
            Row(Modifier.padding(top = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Mascot()
                Spacer(Modifier.width(18.dp))
                SpeechBubble(Modifier.weight(1f)) {
                    Column {
                        Text("Hi there!", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = Ink)
                        Text("${formatSize(free)} free", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = Color(0xFFFF5C8A))
                    }
                }
                IconButton({ nav.go(Route.Look) }) { Icon(Icons.Filled.Tune, "Look settings") }
            }
            OutlinedTextField(q, { q = it }, singleLine = true, shape = RoundedCornerShape(28.dp),
                placeholder = { Text("Search") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (q.isNotBlank()) IconButton({ nav.go(Route.Search(q.trim())) }) { Icon(Icons.Filled.ArrowForward, "Search") } },
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Color.White.copy(alpha = 0.7f), focusedContainerColor = Color.White.copy(alpha = 0.9f),
                    unfocusedBorderColor = Color(0xFFFFC2D6), focusedBorderColor = Color(0xFFFF5C8A)),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (q.isNotBlank()) nav.go(Route.Search(q.trim())) }),
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().bounceClick { nav.go(Route.Folder(Repo.root.absolutePath)) }.clay(CANDY[0], RoundedCornerShape(32.dp))) {
                Column(Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(formatSize(free), fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = CANDY[0].deep)
                            Text("free of ${formatSize(total)}", color = CANDY[0].deep.copy(alpha = 0.8f), fontWeight = FontWeight.SemiBold)
                        }
                        Box(Modifier.size(100.dp), contentAlignment = Alignment.Center) {
                            Ring(used.toFloat() / total, Modifier.fillMaxSize())
                            Text("${(used * 100 / total)}%", fontWeight = FontWeight.ExtraBold, color = CANDY[0].deep)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    val parts = listOf(Category.IMAGES to CANDY[5], Category.VIDEOS to CANDY[4], Category.AUDIO to CANDY[2], Category.DOCUMENTS to CANDY[3])
                    Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.6f))) {
                        parts.forEach { (cat, col) ->
                            val w = ((stats[cat]?.size ?: 0L).toFloat() / total).coerceIn(0f, 1f)
                            if (w > 0.002f) Box(Modifier.weight(w).fillMaxHeight().background(col.bottom))
                        }
                        Spacer(Modifier.weight((1f - parts.sumOf { ((stats[it.first]?.size ?: 0L).toFloat() / total).toDouble() }.toFloat()).coerceAtLeast(0.01f)))
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        parts.forEach { (cat, col) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(9.dp).clip(CircleShape).background(col.bottom)); Spacer(Modifier.width(4.dp))
                                Text(when (cat) { Category.DOCUMENTS -> "Docs"; else -> cat.title }, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CANDY[0].deep)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CandyTile("Images", sub(Category.IMAGES), Icons.Filled.Image, CANDY[0], 0, Modifier.weight(1f), 172.dp) { go(Category.IMAGES) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CandyRow("Videos", sub2(Category.VIDEOS), Icons.Filled.Movie, CANDY[5], 1, Modifier.fillMaxWidth(), 80.dp) { go(Category.VIDEOS) }
                    CandyRow("Audio", sub2(Category.AUDIO), Icons.Filled.MusicNote, CANDY[1], 2, Modifier.fillMaxWidth(), 80.dp) { go(Category.AUDIO) }
                }
            }
            CandyRow("Documents", sub(Category.DOCUMENTS), Icons.Filled.Description, CANDY[4], 3, Modifier.fillMaxWidth().padding(bottom = 12.dp), 88.dp) { go(Category.DOCUMENTS) }
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CandyTile("Downloads", sub(Category.DOWNLOADS), Icons.Filled.Download, CANDY[3], 4, Modifier.weight(1f), 126.dp) { go(Category.DOWNLOADS) }
                CandyTile("Apps", sub(Category.APPS), Icons.Filled.Android, CANDY[2], 5, Modifier.weight(1f), 126.dp) { go(Category.APPS) }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CandyRow("Archives", sub2(Category.ARCHIVES), Icons.Filled.FolderZip, CANDY[1], 6, Modifier.weight(1f), 80.dp) { go(Category.ARCHIVES) }
                CandyRow("Recycle", "$trash", Icons.Filled.DeleteOutline, CANDY[0], 7, Modifier.weight(1f), 80.dp) { nav.go(Route.Recycle) }
            }
            CandyRow("Check for update", "In-app GitHub updates", Icons.Filled.SystemUpdate, CANDY[5], 9, Modifier.fillMaxWidth(), 70.dp) {
                (ctx as? android.app.Activity)?.let { Updater.check(it, "file-hub", "FileHub.apk", byHand = true) }
            }
            Spacer(Modifier.height(8.dp))
            Text("Recent", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Ink, modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp))
        }
        item { RecentList(nav) }
    }
}

@Composable
private fun RecentList(nav: Nav) {
    val ctx = LocalContext.current
    val recent by produceState<List<FileItem>?>(null) { value = withContext(Dispatchers.IO) { Repo.recent(ctx) } }
    if (recent == null) Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    else Column {
        recent!!.forEach { i ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).bounceClick { nav.open(i) }.glass().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Thumb(i); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(i.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, color = Ink)
                    Text(subtitle(i), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ---------------- Folder / Category / Search ----------------
@Composable
fun FolderScreen(start: String, nav: Nav, showBack: Boolean, header: (@Composable () -> Unit)? = null) {
    val ctx = LocalContext.current
    var path by rememberSaveable { mutableStateOf(start) }
    var refresh by remember { mutableIntStateOf(0) }
    var newFolder by remember { mutableStateOf(false) }
    val items by produceState<List<FileItem>?>(null, path, refresh) { value = null; value = withContext(Dispatchers.IO) { Repo.list(File(path)) } }
    val atStart = path == start
    BackHandler(!atStart) { path = File(path).parent ?: start }
    val name = if (path == Repo.root.absolutePath) "Internal storage" else File(path).name
    FileListScreen(
        title = name, items = items,
        subTitleLine = path.removePrefix(Repo.root.absolutePath).ifEmpty { "/" },
        onBack = if (!atStart) ({ path = File(path).parent ?: start }) else if (showBack) ({ nav.back() }) else null,
        onOpen = { if (it.isDir) path = it.path else nav.go(Route.View(it.path)) },
        onRefresh = { refresh++ }, emptyTitle = "Empty", header = header, bottomPad = if (showBack) 24.dp else 120.dp,
        extraActions = { IconButton({ newFolder = true }) { Icon(Icons.Filled.CreateNewFolder, "New folder") } },
    )
    if (newFolder) {
        var n by remember { mutableStateOf("") }
        AlertDialog({ newFolder = false }, title = { Text("New folder") },
            text = { OutlinedTextField(n, { n = it }, singleLine = true, label = { Text("Folder name") }) },
            confirmButton = {
                TextButton({
                    val t = File(path, n.trim())
                    val ok = n.isNotBlank() && !n.contains('/') && !t.exists() && t.mkdirs()
                    Toast.makeText(ctx, if (ok) "Folder created" else "Could not create the folder", Toast.LENGTH_SHORT).show()
                    newFolder = false; refresh++
                }) { Text("Create") }
            }, dismissButton = { TextButton({ newFolder = false }) { Text("Cancel") } })
    }
}

@Composable
fun CategoryScreen(c: Category, nav: Nav) {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val items by produceState<List<FileItem>?>(null, refresh) { value = withContext(Dispatchers.IO) { Repo.category(ctx, c) } }
    FileListScreen(c.title, items, { nav.back() }, { nav.open(it) }, { refresh++ },
        grid = c == Category.IMAGES || c == Category.VIDEOS, emptyTitle = "Nothing here")
}

@Composable
fun SearchScreen(q: String, nav: Nav) {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val items by produceState<List<FileItem>?>(null, refresh) { value = withContext(Dispatchers.IO) { Repo.search(ctx, q) } }
    FileListScreen("Results for \"$q\"", items, { nav.back() }, { nav.open(it) }, { refresh++ }, emptyTitle = "Nothing found")
}

// ---------------- Downloads + downloader ----------------
@Composable
fun DownloadsScreen(nav: Nav) {
    val ctx = LocalContext.current
    var dlg by remember { mutableStateOf(false) }
    var rev by remember { mutableIntStateOf(0) }
    val tasks = Downloader.tasks
    LaunchedEffect(tasks.count { it.state == DlState.DONE }) { rev++ }
    Box {
        key(rev) {
            FolderScreen(Repo.downloads.absolutePath, nav, true, header = {
                Column {
                    Button({ dlg = true }, Modifier.fillMaxWidth().padding(16.dp, 8.dp)) { Icon(Icons.Filled.CloudDownload, null); Spacer(Modifier.width(8.dp)); Text("Download link") }
                    tasks.forEach { DownloadRow(it) }
                    if (tasks.any { it.state == DlState.DONE || it.state == DlState.CANCELLED })
                        TextButton({ Downloader.clearFinished() }, Modifier.padding(horizontal = 8.dp)) { Text("Clear finished") }
                }
            })
        }
    }
    if (dlg) {
        var url by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog({ dlg = false }, title = { Text("Download link") },
            text = {
                Column {
                    OutlinedTextField(url, { url = it; err = null }, label = { Text("https://") }, isError = err != null, supportingText = { err?.let { Text(it) } })
                }
            },
            confirmButton = { TextButton({ val e = Downloader.start(ctx, url); if (e == null) dlg = false else err = e }) { Text("Download") } },
            dismissButton = { TextButton({ dlg = false }) { Text("Cancel") } })
    }
}

@Composable
fun DownloadRow(t: DlTask) {
    val ctx = LocalContext.current
    val frac = if (t.total > 0) (t.done.toFloat() / t.total).coerceIn(0f, 1f) else null
    ListItem(
        headlineContent = { Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                when (t.state) {
                    DlState.RUNNING, DlState.PAUSED -> {
                        if (frac != null) LinearProgressIndicator({ frac }, Modifier.fillMaxWidth().padding(vertical = 4.dp)) else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
                        Text((if (t.state == DlState.PAUSED) "Paused  •  " else "") + formatSize(t.done) + (if (t.total > 0) " / " + formatSize(t.total) else ""))
                    }
                    DlState.DONE -> Text("Finished  •  ${formatSize(t.done)}")
                    DlState.FAILED -> Text("Failed: ${t.error ?: ""}", color = MaterialTheme.colorScheme.error)
                    DlState.CANCELLED -> Text("Cancelled")
                }
            }
        },
        leadingContent = { Icon(Icons.Filled.CloudDownload, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = {
            Row {
                when (t.state) {
                    DlState.RUNNING -> IconButton({ Downloader.pause(t) }) { Icon(Icons.Filled.Pause, "Pause download") }
                    DlState.PAUSED, DlState.FAILED -> IconButton({ Downloader.resume(ctx, t) }) { Icon(Icons.Filled.PlayArrow, "Resume download") }
                    else -> {}
                }
                if (t.state == DlState.RUNNING || t.state == DlState.PAUSED || t.state == DlState.FAILED)
                    IconButton({ Downloader.cancel(t) }) { Icon(Icons.Filled.Close, "Cancel download") }
            }
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow))
}

// ---------------- Clean ----------------
object CleanData {
    var large by mutableStateOf<List<FileItem>?>(null)
    var dups by mutableStateOf<List<List<FileItem>>?>(null)
    var junk by mutableStateOf<List<FileItem>?>(null)
}

@Composable
fun CleanScreen(nav: Nav) {
    val ctx = LocalContext.current
    var trashCount by remember { mutableIntStateOf(0) }
    var trashSize by remember { mutableLongStateOf(0L) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        withContext(Dispatchers.IO) {
            CleanData.large = Repo.largeFiles(ctx).filter { it.file.exists() }
            val t = Repo.trashList(ctx); trashCount = t.size; trashSize = t.sumOf { it.size }
            CleanData.junk = Repo.junk()
            CleanData.dups = Repo.duplicates(ctx)
        }
    }
    val l = CleanData.large; val j = CleanData.junk; val d = CleanData.dups
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp, 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GradTitle("Clean", Modifier.weight(1f))
            IconButton({ CleanData.large = null; CleanData.junk = null; CleanData.dups = null; tick++ }) { Icon(Icons.Filled.Refresh, "Rescan", tint = Ink) }
        }
        Spacer(Modifier.height(12.dp))
        val items = listOf(
            Triple("Large", l?.let { "${it.size}  \u2022  ${formatSize(it.sumOf { f -> f.size })}" } ?: "...", Icons.Filled.Storage to 4),
            Triple("Duplicates", d?.let { g -> "${g.size}  \u2022  ${formatSize(g.sumOf { it[0].size * (it.size - 1) })}" } ?: "...", Icons.Filled.ContentCopy to 0),
            Triple("Junk", j?.let { "${it.size}  \u2022  ${formatSize(it.sumOf { f -> f.size })}" } ?: "...", Icons.Filled.AutoAwesome to 2),
            Triple("Recycle bin", "$trashCount  \u2022  ${formatSize(trashSize)}", Icons.Filled.DeleteOutline to 5),
        )
        val routes = listOf(Route.Large, Route.Dups, Route.Junk, Route.Recycle)
        items.forEachIndexed { i, (title, sub, ic) ->
            val c = CANDY[ic.second]
            Box(Modifier.fillMaxWidth().padding(vertical = 7.dp).height(96.dp).bounceClick { nav.go(routes[i]) }.clay(c, RoundedCornerShape(30.dp))) {
                Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(ic.first, c, 52.dp)
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(title, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = c.deep)
                        Text(sub, color = c.deep.copy(alpha = 0.8f), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
fun LargeScreen(nav: Nav) {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val items by produceState<List<FileItem>?>(null, refresh) { value = withContext(Dispatchers.IO) { Repo.largeFiles(ctx).filter { it.file.exists() } } }
    FileListScreen("Large", items, { nav.back() }, { nav.open(it) }, { refresh++ }, emptyTitle = "Nothing here")
}

@Composable
fun JunkScreen(nav: Nav) {
    var refresh by remember { mutableIntStateOf(0) }
    val items by produceState<List<FileItem>?>(null, refresh) { value = withContext(Dispatchers.IO) { Repo.junk() } }
    FileListScreen("Junk", items, { nav.back() }, { nav.open(it) }, { refresh++ }, emptyTitle = "Nothing here")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DupsScreen(nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var groups by remember { mutableStateOf(CleanData.dups) }
    val picked = remember { mutableStateListOf<String>() }
    LaunchedEffect(Unit) { if (groups == null) groups = withContext(Dispatchers.IO) { Repo.duplicates(ctx) } }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { BackTopBar("Duplicates", { nav.back() }) },
        bottomBar = {
            if (picked.isNotEmpty()) Surface(tonalElevation = 3.dp) {
                Button({
                    val fs = picked.map { File(it) }
                    scope.launch {
                        val n = withContext(Dispatchers.IO) { Repo.moveToTrash(ctx, fs) }
                        Toast.makeText(ctx, "$n moved to Recycle bin", Toast.LENGTH_SHORT).show()
                        picked.clear()
                        groups = withContext(Dispatchers.IO) { Repo.duplicates(ctx) }; CleanData.dups = groups
                    }
                }, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) { Text("Move ${picked.size} to Recycle bin") }
            }
        }) { pad ->
        val g = groups
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (g == null) Loading()
            else if (g.isEmpty()) EmptyState(Icons.Filled.CheckCircle, "No duplicates")
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    TextButton({ picked.clear(); g.forEach { grp -> grp.drop(1).forEach { picked += it.path } } }, Modifier.padding(horizontal = 8.dp)) { Text("Select extra copies") }
                }
                g.forEachIndexed { gi, grp ->
                    item(key = "h$gi") { SectionTitle("${grp.size} × ${formatSize(grp[0].size)}") }
                    items(grp, key = { it.path }) { i ->
                        ListItem({ Text(i.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, Modifier.clickable { nav.go(Route.View(i.path)) },
                            supportingContent = { Text(i.file.parent?.removePrefix(Repo.root.absolutePath) ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingContent = { Thumb(i) },
                            trailingContent = { Checkbox(i.path in picked, { c -> if (c) picked += i.path else picked.remove(i.path) }) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecycleScreen(nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Repo.TrashEntry>?>(null) }
    val sel = remember { mutableStateListOf<String>() }
    var confirmEmpty by remember { mutableStateOf(false) }
    fun load() { scope.launch { list = withContext(Dispatchers.IO) { Repo.trashList(ctx) } } }
    LaunchedEffect(Unit) { load() }
    BackHandler(sel.isNotEmpty()) { sel.clear() }
    fun chosen() = (list ?: emptyList()).filter { it.id in sel }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        BackTopBar(if (sel.isEmpty()) "Recycle bin" else "${sel.size} selected", { if (sel.isEmpty()) nav.back() else sel.clear() }) {
            if (sel.isNotEmpty()) {
                IconButton({ scope.launch { withContext(Dispatchers.IO) { Repo.restore(ctx, chosen()) }; sel.clear(); load() } }) { Icon(Icons.Filled.Restore, "Restore") }
                IconButton({ scope.launch { withContext(Dispatchers.IO) { Repo.purge(ctx, chosen()) }; sel.clear(); load() } }) { Icon(Icons.Filled.DeleteForever, "Delete permanently") }
            } else if (!list.isNullOrEmpty()) IconButton({ confirmEmpty = true }) { Icon(Icons.Filled.DeleteSweep, "Empty recycle bin") }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val l = list
            if (l == null) Loading()
            else if (l.isEmpty()) EmptyState(Icons.Filled.DeleteOutline, "Empty")
            else LazyColumn(Modifier.fillMaxSize()) {
                items(l, key = { it.id }) { e ->
                    val kind = if (e.dir) Kind.FOLDER else kindOf(e.name.substringAfterLast('.', "").lowercase())
                    ListItem({ Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        Modifier.clickable { if (e.id in sel) sel.remove(e.id) else sel.add(e.id) },
                        supportingContent = { Text("${formatSize(e.size)}  •  ${formatDate(e.time)}") },
                        leadingContent = { Icon(kind.icon(), null, tint = kind.color()) },
                        trailingContent = { Checkbox(e.id in sel, { c -> if (c) sel.add(e.id) else sel.remove(e.id) }) },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background))
                }
            }
        }
    }
    if (confirmEmpty) AlertDialog({ confirmEmpty = false }, title = { Text("Empty recycle bin?") },
        text = { Text("This cannot be undone.") },
        confirmButton = { TextButton({ confirmEmpty = false; scope.launch { withContext(Dispatchers.IO) { Repo.purge(ctx, list ?: emptyList()) }; load() } }) { Text("Delete all", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ confirmEmpty = false }) { Text("Cancel") } })
}
