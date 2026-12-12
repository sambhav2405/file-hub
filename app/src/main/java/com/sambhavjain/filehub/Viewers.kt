package com.sambhavjain.filehub

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.util.LruCache
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(path: String, nav: Nav) {
    val ctx = LocalContext.current
    val f = remember(path) { File(path) }
    var info by remember { mutableStateOf(false) }
    var shown by remember(path) { mutableStateOf(f) }
    val locked = Vault.isViewPath(ctx, path)
    if (locked) SecureScreen()
    val kind = kindOf(f.extension.lowercase())
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        BackTopBar(shown.name, { nav.back() }) {
            if (!locked) IconButton({ Repo.share(ctx, listOf(shown)) }) { Icon(Icons.Filled.Share, "Share") }
            if (!locked) IconButton({ Repo.openWith(ctx, shown) }) { Icon(Icons.Filled.OpenInNew, "Open with another app") }
            IconButton({ info = true }) { Icon(Icons.Filled.Info, "Details") }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (!f.exists()) EmptyState(Icons.Filled.ErrorOutline, "File not found")
            else when {
                kind == Kind.PDF -> PdfView(f)
                kind == Kind.EXCEL -> PinchZoom { SheetView(f) }
                kind == Kind.WORD && f.extension.equals("docx", true) -> PinchZoom { DocxView(f) }
                kind == Kind.WORD -> PinchZoom { OldDocView(f) }
                kind == Kind.TEXT -> PinchZoom { TextFileView(f) }
                kind == Kind.IMAGE -> ImageView(f) { shown = it }
                kind == Kind.VIDEO || kind == Kind.AUDIO -> MediaView(f, kind == Kind.AUDIO)
                else -> Fallback(f, kind)
            }
        }
    }
    if (info && shown.exists()) DetailsDialog(Repo.item(shown)) { info = false }
}

@Composable
fun Fallback(f: File, kind: Kind, message: String? = null) {
    val ctx = LocalContext.current
    val msg = message ?: when (kind) {
        Kind.SHEET_OLD -> "Can't show this file"
        Kind.PPT -> "Can't show this file"
        Kind.ARCHIVE -> "Can't show this file"
        Kind.APK -> "Can't show this file"
        else -> "Can't show this file"
    }
    EmptyState(kind.icon(), f.name, msg) {
        Button({ Repo.openWith(ctx, f) }) { Icon(Icons.Filled.OpenInNew, null); Spacer(Modifier.width(8.dp)); Text("Open with") }
    }
}

// ---------------- Spreadsheet ----------------
@Composable
fun SheetView(f: File) {
    val isCsv = f.extension.equals("csv", true)
    val names by produceState<Result<List<String>>?>(null, f) { value = withContext(Dispatchers.IO) { runCatching { if (isCsv) listOf(f.name) else Sheets.sheetNames(f) } } }
    var idx by rememberSaveable { mutableIntStateOf(0) }
    val nl = names
    if (nl == null) { Loading(); return }
    val list = nl.getOrNull()
    if (list == null || list.isEmpty()) { Fallback(f, Kind.EXCEL, "Can't open this file"); return }
    val sheet by produceState<Result<Sheet>?>(null, f, idx) {
        value = null
        value = withContext(Dispatchers.IO) { runCatching { if (isCsv) Sheets.readCsv(f) else Sheets.readSheet(f, idx) } }
    }
    Column(Modifier.fillMaxSize()) {
        if (list.size > 1) ScrollableTabRow(idx.coerceIn(0, list.size - 1), edgePadding = 8.dp, containerColor = MaterialTheme.colorScheme.background) {
            list.forEachIndexed { i, n -> Tab(idx == i, { idx = i }, text = { Text(n, maxLines = 1) }) }
        }
        val s = sheet
        when {
            s == null -> Loading()
            s.isFailure -> Fallback(f, Kind.EXCEL, "Can't open this file")
            else -> {
                val sh = s.getOrThrow()
                if (sh.rows.isEmpty()) EmptyState(Icons.Filled.TableChart, "Empty")
                else SheetTable(sh)
            }
        }
    }
}

private fun colName(i: Int): String { var n = i + 1; val sb = StringBuilder(); while (n > 0) { n--; sb.insert(0, 'A' + n % 26); n /= 26 }; return sb.toString() }

@Composable
private fun SheetTable(sh: Sheet) {
    val cols = sh.rows.maxOf { it.size }.coerceAtLeast(1)
    val widths = remember(sh) { (0 until cols).map { c -> (sh.rows.take(300).maxOf { (it.getOrNull(c)?.length ?: 0) }.coerceIn(4, 32) * 8 + 20).dp } }
    val hs = rememberScrollState()
    val line = MaterialTheme.colorScheme.outlineVariant
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            Box(Modifier.width(44.dp).height(30.dp))
            Row(Modifier.horizontalScroll(hs)) {
                for (c in 0 until cols) Box(Modifier.width(widths[c]).height(30.dp).border(0.5.dp, line), contentAlignment = Alignment.Center) { Text(colName(c), style = MaterialTheme.typography.labelMedium) }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(sh.rows) { r, row ->
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(Modifier.width(44.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerHigh).border(0.5.dp, line), contentAlignment = Alignment.Center) { Text("${r + 1}", style = MaterialTheme.typography.labelSmall) }
                    Row(Modifier.horizontalScroll(hs)) {
                        for (c in 0 until cols) Box(Modifier.width(widths[c]).heightIn(min = 30.dp).border(0.5.dp, line).padding(horizontal = 6.dp, vertical = 4.dp), contentAlignment = Alignment.CenterStart) {
                            Text(row.getOrNull(c) ?: "", maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (sh.truncated) item { Text("First $MAX_ROWS rows", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

// ---------------- Word ----------------
@Composable
fun DocxView(f: File) {
    val doc by produceState<Result<DocxDoc>?>(null, f) { value = withContext(Dispatchers.IO) { runCatching { Docx.parse(f) } } }
    val d = doc
    if (d == null) { Loading(); return }
    val dd = d.getOrNull()
    if (dd == null) { Fallback(f, Kind.WORD, "Can't open this file"); return }
    if (dd.blocks.isEmpty()) { EmptyState(Icons.Filled.Description, "Empty"); return }
    val ink = Color(0xFF202124)
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentPadding = PaddingValues(12.dp)) {
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Color.White).padding(18.dp)) {
                for (b in dd.blocks) when (b) {
                    is Para -> ParaView(b, f, ink)
                    is Table -> TableView(b, ink)
                }
            }
        }
    }
}

@Composable
private fun ParaView(p: Para, f: File, ink: Color) {
    val text = buildAnnotatedString {
        for (r in p.runs) {
            val sz = if (p.heading > 0) null else r.halfPt?.let { (it / 2f).coerceIn(9f, 30f).sp }
            withStyle(SpanStyle(
                fontWeight = if (r.bold || p.heading > 0) FontWeight.Bold else null,
                fontStyle = if (r.italic) FontStyle.Italic else null,
                textDecoration = when { r.underline && r.strike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough)); r.underline -> TextDecoration.Underline; r.strike -> TextDecoration.LineThrough; else -> null },
                color = r.color?.let { Color(it) }?.takeIf { it != Color.White } ?: Color.Unspecified,
                fontSize = sz ?: androidx.compose.ui.unit.TextUnit.Unspecified)) { append(r.text) }
        }
    }
    val size = when (p.heading) { 1 -> 26.sp; 2 -> 22.sp; 3 -> 19.sp; 4 -> 17.sp; 5, 6 -> 16.sp; else -> 15.sp }
    val align = when (p.align) { "center" -> TextAlign.Center; "right", "end" -> TextAlign.End; "both", "distribute" -> TextAlign.Justify; else -> TextAlign.Start }
    Row(Modifier.fillMaxWidth().padding(start = (p.level * 18).dp, top = if (p.heading > 0) 10.dp else 0.dp, bottom = if (p.listPrefix != null) 2.dp else 6.dp)) {
        if (p.listPrefix != null) Text(p.listPrefix + " ", color = ink, fontSize = size, modifier = Modifier.width(26.dp))
        Text(text, color = ink, fontSize = size, lineHeight = size * 1.35f, textAlign = align, modifier = Modifier.weight(1f))
    }
    for (t in p.images) {
        val bmp by produceState<Bitmap?>(null, t) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = Docx.imageBytes(f, t) ?: return@runCatching null
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                    var s = 1; while (o.outWidth / s > 1600) s *= 2
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
                }.getOrNull()
            }
        }
        bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), "Image in document", Modifier.fillMaxWidth().padding(vertical = 6.dp), contentScale = ContentScale.FillWidth) }
    }
}

@Composable
private fun TableView(t: Table, ink: Color) {
    val line = Color(0xFFBDC1C6)
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).border(0.8.dp, line)) {
        t.rows.forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min)) {
                row.forEach { c -> Text(c, color = ink, fontSize = 13.sp, modifier = Modifier.weight(1f).fillMaxHeight().border(0.5.dp, line).padding(6.dp)) }
            }
        }
    }
}

@Composable
fun OldDocView(f: File) {
    val text by produceState<String?>(null, f) { value = withContext(Dispatchers.IO) { runCatching { OldDoc.text(f) }.getOrDefault("") } }
    val t = text
    if (t == null) { Loading(); return }
    if (t.isBlank()) { Fallback(f, Kind.WORD, "Can't open this file"); return }
    Column(Modifier.fillMaxSize()) {
        SelectionContainer { Text(t, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) }
    }
}

// ---------------- Text ----------------
@Composable
fun TextFileView(f: File) {
    val lines by produceState<Pair<List<String>, Boolean>?>(null, f) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val n = minOf(f.length(), 2_000_000L).toInt()
                val s = f.inputStream().use { it.readUpTo(n) }.toString(Charsets.UTF_8)
                s.lines() to (f.length() > n)
            }.getOrDefault(listOf("Can't read this file") to false)
        }
    }
    val l = lines
    if (l == null) { Loading(); return }
    if (l.first.all { it.isBlank() }) { EmptyState(Icons.Filled.TextSnippet, "Empty"); return }
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
            items(l.first) { Text(it.ifEmpty { " " }, fontFamily = FontFamily.Monospace, fontSize = 13.sp) }
            if (l.second) item { Text("First 2 MB", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp)) }
        }
    }
}

// ---------------- Audio / video ----------------
@Composable
fun MediaView(f: File, audio: Boolean) {
    val ctx = LocalContext.current
    val player = remember(f) { ExoPlayer.Builder(ctx).build().apply { setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(f))); prepare(); playWhenReady = !audio } }
    var err by remember { mutableStateOf<String?>(null) }
    DisposableEffect(player) {
        val l = object : androidx.media3.common.Player.Listener { override fun onPlayerError(e: androidx.media3.common.PlaybackException) { err = "Can't play this file" } }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    if (err != null) { Fallback(f, if (audio) Kind.AUDIO else Kind.VIDEO, err); return }
    Box(Modifier.fillMaxSize().background(if (audio) MaterialTheme.colorScheme.background else Color.Black)) {
        if (audio) Icon(Icons.Filled.MusicNote, null, Modifier.align(Alignment.Center).size(120.dp), tint = MaterialTheme.colorScheme.primary)
        AndroidView({ c -> PlayerView(c).apply { this.player = player; useController = true; controllerShowTimeoutMs = if (audio) 0 else 3000; controllerHideOnTouch = !audio } }, Modifier.fillMaxSize())
    }
}
