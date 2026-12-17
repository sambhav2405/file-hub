package com.sambhavjain.filehub

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.RoundedCornerShape

fun subtitle(i: FileItem) =
    if (i.isDir) "${i.childCount} items  •  ${formatDate(i.modified)}" else "${formatSize(i.size)}  •  ${formatDate(i.modified)}"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FileListScreen(
    title: String,
    items: List<FileItem>?,
    onBack: (() -> Unit)?,
    onOpen: (FileItem) -> Unit,
    onRefresh: () -> Unit,
    grid: Boolean = false,
    emptyTitle: String = "No files here",
    emptyText: String = "",
    subTitleLine: String? = null,
    bottomPad: androidx.compose.ui.unit.Dp = 24.dp,
    header: (@Composable () -> Unit)? = null,
    extraActions: @Composable RowScope.() -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val selected = remember(title) { mutableStateListOf<String>() }
    var sort by rememberSaveable { mutableIntStateOf(1) }       // 0 name 1 date 2 size 3 type
    var asc by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var sortMenu by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var dDelete by remember { mutableStateOf(false) }
    var dRename by remember { mutableStateOf<FileItem?>(null) }
    var dInfo by remember { mutableStateOf<FileItem?>(null) }

    val shown = remember(items, sort, asc, query) {
        val l = (items ?: emptyList()).filter { query.isBlank() || it.name.contains(query, true) }
        val cmp: Comparator<FileItem> = when (sort) {
            0 -> compareBy { it.name.lowercase() }
            1 -> compareBy { it.modified }
            2 -> compareBy { it.size }
            else -> compareBy { it.ext }
        }
        val s = l.sortedWith(if (asc) cmp else cmp.reversed())
        s.sortedByDescending { it.isDir }
    }
    // Selection belongs to the folder it was made in. The same screen is reused when you open another folder,
    // search, or the list reloads, so drop anything that is no longer part of this list (it used to stay "selected" invisibly).
    LaunchedEffect(items) {
        val alive = items?.mapTo(HashSet()) { it.path }
        if (alive == null) selected.clear() else selected.retainAll(alive)
    }
    val sel = shown.filter { it.path in selected }
    val selecting = sel.isNotEmpty()
    BackHandlerCompat(selecting) { selected.clear() }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()
    fun toggle(i: FileItem) { if (i.path in selected) selected.remove(i.path) else selected.add(i.path) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            when {
                selecting -> TopAppBar(
                    title = { Text("${selected.size} selected") },
                    navigationIcon = { IconButton({ selected.clear() }) { Icon(Icons.Filled.Close, "Clear selection") } },
                    actions = {
                        IconButton({ selected.clear(); selected.addAll(shown.map { it.path }) }) { Icon(Icons.Filled.SelectAll, "Select all") }
                        if (sel.all { !it.isDir }) IconButton({ Repo.share(ctx, sel.map { it.file }) }) { Icon(Icons.Filled.Share, "Share") }
                        IconButton({ dDelete = true }) { Icon(Icons.Filled.Delete, "Delete") }
                        Box {
                            IconButton({ more = true }) { Icon(Icons.Filled.MoreVert, "More") }
                            DropdownMenu(more, { more = false }) {
                                if (sel.size == 1) {
                                    DropdownMenuItem({ Text("Rename") }, { more = false; dRename = sel[0] })
                                    DropdownMenuItem({ Text("Details") }, { more = false; dInfo = sel[0] })
                                }
                            }
                        }
                    })
                searching -> TopAppBar(
                    title = {
                        OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Search") },
                            modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions())
                    },
                    navigationIcon = { IconButton({ searching = false; query = "" }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close search") } })
                else -> TopAppBar(
                    title = {
                        Column {
                            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (subTitleLine != null) Text(subTitleLine, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    navigationIcon = { if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    actions = {
                        extraActions()
                        IconButton({ searching = true }) { Icon(Icons.Filled.Search, "Search") }
                        Box {
                            IconButton({ sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Sort") }
                            DropdownMenu(sortMenu, { sortMenu = false }) {
                                listOf("Name", "Date modified", "Size", "Type").forEachIndexed { i, n ->
                                    DropdownMenuItem({ Text(n) }, { sort = i; sortMenu = false },
                                        trailingIcon = { if (sort == i) Icon(Icons.Filled.Check, null) })
                                }
                                HorizontalDivider()
                                DropdownMenuItem({ Text(if (asc) "Ascending" else "Descending") }, { asc = !asc; sortMenu = false },
                                    trailingIcon = { Icon(if (asc) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward, null) })
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                items == null -> Loading()
                grid && shown.isNotEmpty() -> LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(4.dp, 4.dp, 4.dp, 24.dp)) {
                    gridItems(shown, key = { it.path }) { it ->
                        val on = it.path in selected
                        Box(Modifier.padding(2.dp).aspectRatioSq().combinedClickable(
                            onClick = { if (selecting) toggle(it) else onOpen(it) },
                            onLongClick = { toggle(it) }).then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)) else Modifier)) {
                            Thumb(it, 120, Modifier.fillMaxSize())
                            if (on) Icon(Icons.Filled.CheckCircle, "Selected", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
                        }
                    }
                }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = bottomPad)) {
                    if (header != null) item { header() }
                    if (shown.isEmpty()) item {
                        Box(Modifier.fillParentMaxHeight(0.7f)) {
                            EmptyState(if (query.isNotBlank()) Icons.Filled.SearchOff else Icons.Filled.FolderOpen,
                                if (query.isNotBlank()) "Nothing found" else emptyTitle)
                        }
                    }
                    items(shown, key = { it.path }) { it ->
                        val on = it.path in selected
                        Row(Modifier.fillMaxWidth().padding(vertical = if (Look.compact) 1.dp else 4.dp)
                            .combinedClickable(onClick = { if (selecting) toggle(it) else onOpen(it) }, onLongClick = { toggle(it) })
                            .glass(RoundedCornerShape(22.dp), if (on) 0.95f else 0.62f).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Thumb(it); Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(it.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, color = Ink)
                                Text(subtitle(it), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (selecting) Checkbox(on, { _ -> toggle(it) })
                        }
                    }
                }
            }
        }
    }

    if (dDelete) AlertDialog(
        onDismissRequest = { dDelete = false },
        title = { Text("Delete ${sel.size}?") },
        text = {},
        confirmButton = {
            TextButton({
                dDelete = false; val fs = sel.map { it.file }
                scope.launch { val n = withContext(Dispatchers.IO) { Repo.moveToTrash(ctx, fs) }; selected.clear(); toast("Moved to Recycle bin"); onRefresh() }
            }) { Text("Recycle bin") }
        },
        dismissButton = {
            Row {
                TextButton({
                    dDelete = false; val fs = sel.map { it.file }
                    scope.launch { val n = withContext(Dispatchers.IO) { Repo.deleteForever(ctx, fs) }; selected.clear(); toast("Deleted"); onRefresh() }
                }) { Text("Delete forever", color = MaterialTheme.colorScheme.error) }
                TextButton({ dDelete = false }) { Text("Cancel") }
            }
        })
    dRename?.let { it0 ->
        var n by remember { mutableStateOf(it0.name) }
        AlertDialog(onDismissRequest = { dRename = null }, title = { Text("Rename") },
            text = { OutlinedTextField(n, { n = it }, singleLine = true) },
            confirmButton = {
                TextButton({
                    val ok = Repo.rename(ctx, it0.file, n)
                    toast(if (ok) "Renamed" else "Could not rename")
                    dRename = null; if (ok) { selected.clear(); onRefresh() }
                }) { Text("Rename") }
            }, dismissButton = { TextButton({ dRename = null }) { Text("Cancel") } })
    }
    dInfo?.let { i -> DetailsDialog(i) { dInfo = null } }
}

@Composable
fun BackHandlerCompat(enabled: Boolean, onBack: () -> Unit) = androidx.activity.compose.BackHandler(enabled, onBack)

private fun Modifier.aspectRatioSq() = this.then(Modifier.fillMaxWidth().aspectRatio(1f))

@Composable
fun DetailsDialog(i: FileItem, onClose: () -> Unit) {
    val size by produceState(i.size, i.path) { value = withContext(Dispatchers.IO) { if (i.isDir) Repo.dirSize(i.file) else i.size } }
    AlertDialog(onDismissRequest = onClose, title = { Text("Details") }, confirmButton = { TextButton(onClose) { Text("Close") } },
        text = {
            Column {
                @Composable fun row(k: String, v: String) { Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(v, Modifier.padding(bottom = 8.dp)) }
                row("Name", i.name); row("Location", i.file.parent ?: ""); row("Size", formatSize(size))
                row("Modified", java.text.DateFormat.getDateTimeInstance().format(java.util.Date(i.modified * 1000)))
                row("Type", if (i.isDir) "Folder" else mimeOf(i.name))
            }
        })
}
