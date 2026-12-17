package com.sambhavjain.filehub

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.*
import java.io.File

class ToolInfo(val id: String, val title: String, val icon: ImageVector)

val TOOLS = listOf(
    ToolInfo("formbox", "Form Box", Icons.Filled.Badge),
    ToolInfo("imgcomp", "Compress image", Icons.Filled.Compress),
    ToolInfo("pdfcomp", "Compress PDF", Icons.Filled.Compress),
    ToolInfo("img2pdf", "Image to PDF", Icons.Filled.PictureAsPdf),
    ToolInfo("pdf2img", "PDF to image", Icons.Filled.Image),
    ToolInfo("imgconv", "Image format", Icons.Filled.Transform),
    ToolInfo("doc2pdf", "Doc to PDF", Icons.Filled.Description),
    ToolInfo("pdfmerge", "Merge PDF", Icons.Filled.CallMerge),
    ToolInfo("pdfsplit", "Split PDF", Icons.Filled.CallSplit),
    ToolInfo("video", "Video to MP4", Icons.Filled.Movie),
    ToolInfo("audio", "Get audio", Icons.Filled.MusicNote),
    ToolInfo("zip", "Zip files", Icons.Filled.FolderZip),
    ToolInfo("unzip", "Unzip", Icons.Filled.Unarchive),
    ToolInfo("ocr", "Image to text", Icons.Filled.TextFields),
)

/** A "compress" that made the file bigger is no use: remove it and say so. */
private fun shrinkOnly(ctx: android.content.Context, out: List<Saved>, before: Long): List<Saved> {
    if (before > 0 && out.isNotEmpty() && out.sumOf { it.size } >= before) {
        out.forEach { runCatching { ctx.contentResolver.delete(it.uri, null, null) } }
        throw IllegalStateException("This file is already as small as it gets. Compressing would make it bigger. Try a lower quality or smaller size.")
    }
    return out
}

@Composable
fun ConvertHome(nav: Nav) {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp, 8.dp)) {
        GradTitle("Tools", Modifier.padding(start = 4.dp, top = 8.dp, bottom = 12.dp))
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 120.dp, top = 6.dp)) {
            items(TOOLS.size) { n ->
                val t = TOOLS[n]
                CandyTile(t.title, null, t.icon, CANDY[n % CANDY.size], n, Modifier.fillMaxWidth()) { nav.go(if (t.id == "formbox") Route.FormBox else Route.Tool(t.id)) }
            }
        }
    }
}

class Runner(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
    var progress by mutableFloatStateOf(-1f)
    var error by mutableStateOf<String?>(null)
    val results = mutableStateListOf<Saved>()
    var job: Job? = null
    var before by mutableLongStateOf(0L)
    var onCancel: (() -> Unit)? = null
    fun run(block: suspend () -> List<Saved>) {
        if (busy) return
        busy = true; error = null; results.clear(); progress = 0f
        job = scope.launch {
            try { val r = withContext(Dispatchers.Default) { block() }; results.addAll(r) }
            catch (e: CancellationException) { error = "Cancelled" }
            catch (e: OutOfMemoryError) { error = "Not enough memory" }
            catch (e: Throwable) { error = e.message?.takeIf { it.isNotBlank() } ?: "Could not convert this file" }
            finally { busy = false; progress = -1f }
        }
    }
    fun cancel() { onCancel?.invoke(); job?.cancel() }
}

@Composable
private fun Options(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
    Row(Modifier.horizontalScroll2()) {
        options.forEachIndexed { i, o -> FilterChip(selected == i, { onSelect(i) }, { Text(o, fontWeight = FontWeight.Bold) }, Modifier.padding(end = 8.dp), shape = RoundedCornerShape(18.dp), colors = FilterChipDefaults.filterChipColors(containerColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f), selectedContainerColor = CANDY[5].top, selectedLabelColor = Ink, labelColor = Ink), border = FilterChipDefaults.filterChipBorder(true, selected == i, borderColor = androidx.compose.ui.graphics.Color.White, selectedBorderColor = CANDY[5].bottom)) }
    }
}
@Composable private fun Modifier.horizontalScroll2(): Modifier = this.horizontalScroll(rememberScrollState())

@Composable
private fun UriList(uris: List<Uri>, onChange: (List<Uri>) -> Unit) {
    val ctx = LocalContext.current
    uris.forEachIndexed { i, u ->
        ListItem({ Text(Conv.nameOf(ctx, u), maxLines = 1, overflow = TextOverflow.Ellipsis) }, leadingContent = { Text("${i + 1}") },
            trailingContent = {
                Row {
                    IconButton({ if (i > 0) onChange(uris.toMutableList().also { it.add(i - 1, it.removeAt(i)) }) }, enabled = i > 0) { Icon(Icons.Filled.ArrowUpward, "Move up") }
                    IconButton({ if (i < uris.size - 1) onChange(uris.toMutableList().also { it.add(i + 1, it.removeAt(i)) }) }, enabled = i < uris.size - 1) { Icon(Icons.Filled.ArrowDownward, "Move down") }
                    IconButton({ onChange(uris.filterIndexed { k, _ -> k != i }) }) { Icon(Icons.Filled.Close, "Remove") }
                }
            }, colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background))
    }
}

@Composable
private fun ResultList(r: Runner, nav: Nav) {
    val ctx = LocalContext.current
    r.error?.let { Card(Modifier.fillMaxWidth().padding(top = 12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) { Text(it, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onErrorContainer) } }
    if (r.results.isNotEmpty()) {
        Text(if (r.before > 0) "${formatSize(r.before)}  \u2192  ${formatSize(r.results.sumOf { it.size })}" else "Saved", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp))
        r.results.forEach { s ->
            ListItem({ Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, supportingContent = { Text(formatSize(s.size)) }, leadingContent = { Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary) },
                trailingContent = {
                    Row {
                        IconButton({
                            val p = Conv.pathOf(ctx, s.uri)
                            if (p != null && File(p).exists()) nav.go(Route.View(p))
                            else ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(s.uri, s.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                        }) { Icon(Icons.Filled.OpenInNew, "Open") }
                        IconButton({
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(s.mime).putExtra(Intent.EXTRA_STREAM, s.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }) { Icon(Icons.Filled.Share, "Share") }
                    }
                }, colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolScreen(id: String, nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val info = TOOLS.first { it.id == id }
    val r = remember { Runner(scope) }
    var uris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var o1 by remember { mutableIntStateOf(0) }
    var o2 by remember { mutableIntStateOf(0) }
    var o3 by remember { mutableIntStateOf(0) }
    var quality by remember { mutableFloatStateOf(85f) }
    var pages by remember { mutableStateOf("") }
    var pageCount by remember { mutableIntStateOf(0) }
    val multi = id in setOf("img2pdf", "imgconv", "imgcomp", "pdfmerge", "zip", "ocr")
    val mimes = when (id) {
        "img2pdf", "imgconv", "imgcomp", "ocr" -> arrayOf("image/*")
        "pdf2img", "pdfmerge", "pdfsplit", "pdfcomp" -> arrayOf("application/pdf")
        "video" -> arrayOf("video/*")
        "audio" -> arrayOf("video/*", "audio/*")
        else -> arrayOf("*/*")
    }
    fun accept(l: List<Uri>) {
        uris = if (multi) uris + l else l.take(1)
        if (id == "pdf2img" || id == "pdfsplit") scope.launch {
            pageCount = withContext(Dispatchers.IO) { runCatching { val (rr, p) = Conv.openPdf(ctx, uris[0]); val c = rr.pageCount; rr.close(); p.close(); c }.getOrDefault(0) }
        }
    }
    val pickMulti = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { accept(it) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) accept(listOf(it)) }
    val pick = { if (multi) pickMulti.launch(mimes) else pickOne.launch(mimes) }

    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { BackTopBar(info.title, { nav.back() }) }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).fillMaxSize().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(pick, enabled = !r.busy, shape = RoundedCornerShape(24.dp), colors = ButtonDefaults.outlinedButtonColors(containerColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f))) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp)); Text(if (multi) "Add" else "Choose") }
            if (multi) UriList(uris) { uris = it } else uris.firstOrNull()?.let { ListItem({ Text(Conv.nameOf(ctx, it), maxLines = 1, overflow = TextOverflow.Ellipsis) }, leadingContent = { Icon(Icons.Filled.AttachFile, null) }, colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background)) }

            when (id) {
                "img2pdf" -> {
                    Options("Page", listOf("A4", "Letter", "Fit"), o1) { o1 = it }
                    Options("Margin", listOf("None", "Small", "Large"), o2) { o2 = it }
                    Options("Size", listOf("Large", "Medium", "Small"), o3) { o3 = it }
                }
                "pdf2img" -> {
                    if (pageCount > 0) Text("$pageCount pages", Modifier.padding(top = 8.dp))
                    OutlinedTextField(pages, { pages = it }, label = { Text("Pages (all)  1-3,5") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    Options("Format", listOf("JPG", "PNG"), o1) { o1 = it }
                    Options("Quality", listOf("Low", "Medium", "High"), o2) { o2 = it }
                }
                "imgconv" -> {
                    Options("To", listOf("JPG", "PNG", "WebP"), o1) { o1 = it }
                    if (o1 != 1) { Text("Quality ${quality.toInt()}", Modifier.padding(top = 14.dp)); Slider(quality, { quality = it }, valueRange = 10f..100f) }
                    Options("Resize", listOf("Original", "3000", "2000", "1080", "720"), o2) { o2 = it }
                }
                "imgcomp" -> {
                    Options("To", listOf("JPG", "WebP"), o1) { o1 = it }
                    Text("Quality ${quality.toInt()}", Modifier.padding(top = 14.dp)); Slider(quality, { quality = it }, valueRange = 10f..100f)
                    Options("Resize", listOf("Original", "3000", "2000", "1080", "720"), o2) { o2 = it }
                }
                "pdfcomp" -> Options("Size", listOf("Smallest", "Medium", "Best quality"), o1) { o1 = it }
                "pdfmerge" -> Options("Size", listOf("Smallest", "Medium", "Best quality"), o1) { o1 = it }
                "pdfsplit" -> {
                    if (pageCount > 0) Text("$pageCount pages", Modifier.padding(top = 8.dp))
                    Options("Mode", listOf("Pages", "Every page"), o1) { o1 = it }
                    if (o1 == 0) OutlinedTextField(pages, { pages = it }, label = { Text("1-3,5") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    Options("Size", listOf("Smallest", "Medium", "Best quality"), o2) { o2 = it }
                }
                "video" -> Options("Size", listOf("Original", "1080p", "720p", "480p"), o1) { o1 = it }
                "audio" -> Text("M4A", Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                "zip" -> Text("Pick any files. They are packed into one ZIP in Documents/File Hub.", Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                "unzip" -> Text("Pick a ZIP. Files are extracted into a folder in File Hub.", Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                "ocr" -> Text("Reads English text from photos, screenshots and scans, on this phone. Result is a .txt file.", Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                "doc2pdf" -> Text("DOCX, XLSX, CSV, PPTX (text), ODT, RTF and text files. Old .doc / .xls / .ppt: save them as the new format first.", Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Spacer(Modifier.height(20.dp))
            if (r.busy) {
                if (r.progress > 0f) LinearProgressIndicator({ r.progress }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedButton({ r.cancel() }) { Text("Cancel") }
            } else Button({
                if (uris.isEmpty()) { r.error = "Choose a file"; return@Button }
                val ul = uris
                r.before = ul.sumOf { Conv.sizeOf(ctx, it) }
                val prog: (Float) -> Unit = { r.progress = it }
                when (id) {
                    "img2pdf" -> r.run { listOf(Conv.imagesToPdf(ctx, ul, Conv.PageSize.entries[o1], intArrayOf(0, 18, 36)[o2], intArrayOf(2400, 1600, 1000)[o3], prog)) }
                    "pdf2img" -> r.run { Conv.pdfToImages(ctx, ul[0], pages, o1 == 1, intArrayOf(100, 150, 220)[o2], prog) }
                    "imgcomp" -> r.run { shrinkOnly(ctx, ul.mapIndexed { i, u -> Conv.convertImage(ctx, u, listOf("JPG", "WebP")[o1], quality.toInt(), intArrayOf(0, 3000, 2000, 1080, 720)[o2], "_small").also { prog((i + 1f) / ul.size) } }, r.before) }
                    "pdfcomp" -> r.run { shrinkOnly(ctx, listOf(Conv.pdfPagesToPdf(ctx, listOf(ul[0] to ""), o1, Conv.baseName(Conv.nameOf(ctx, ul[0])) + "_small.pdf", prog)), r.before) }
                    "zip" -> r.run { listOf(Conv.zipFiles(ctx, ul, prog)) }
                    "unzip" -> r.run { Conv.unzip(ctx, ul[0], prog) }
                    "ocr" -> r.run { listOf(Conv.imagesToText(ctx, ul, prog)) }
                    "imgconv" -> r.run { ul.mapIndexed { i, u -> Conv.convertImage(ctx, u, listOf("JPG", "PNG", "WebP")[o1], quality.toInt(), intArrayOf(0, 3000, 2000, 1080, 720)[o2]).also { prog((i + 1f) / ul.size) } } }
                    "doc2pdf" -> r.run {
                        val name = Conv.nameOf(ctx, ul[0]); val ext = name.substringAfterLast('.', "").lowercase()
                        when (ext) {
                            "docx" -> listOf(Conv.textToPdf(ctx, Conv.docxToSpannable(Docx.parse(Conv.copyToCache(ctx, ul[0]))), name))
                            "xlsx", "csv" -> listOf(Conv.sheetsToPdf(ctx, Conv.copyToCache(ctx, ul[0]), name, prog))
                            "txt", "md", "log", "json", "xml", "html", "htm", "ini", "yml", "yaml", "srt" ->
                                listOf(Conv.textToPdf(ctx, ctx.contentResolver.openInputStream(ul[0])!!.use { it.readBytes() }.toString(Charsets.UTF_8), name))
                            "pptx", "odt", "odp", "ods", "rtf" ->
                                listOf(Conv.textToPdf(ctx, Conv.otherDocText(Conv.copyToCache(ctx, ul[0])), name))
                            "doc", "xls", "ppt" -> throw IllegalArgumentException("Old .$ext files can't be read. Open it in its app, save as ${if (ext == "doc") "DOCX" else if (ext == "xls") "XLSX" else "PPTX"}, then try again.")
                            else -> throw IllegalArgumentException("This file type is not supported")
                        }.also { File(ctx.cacheDir, "in").deleteRecursively() }
                    }
                    "pdfmerge" -> r.run {
                        if (ul.size < 2) throw IllegalArgumentException("Add 2 or more PDFs")
                        listOf(Conv.pdfPagesToPdf(ctx, ul.map { it to "" }, o1, "Merged.pdf", prog))
                    }
                    "pdfsplit" -> r.run {
                        if (o1 == 1) Conv.splitEveryPage(ctx, ul[0], o2, prog)
                        else listOf(Conv.pdfPagesToPdf(ctx, listOf(ul[0] to pages), o2, Conv.baseName(Conv.nameOf(ctx, ul[0])) + "_extract.pdf", prog))
                    }
                    "video", "audio" -> r.run {
                        listOf(MediaConv.run(ctx, ul[0], id == "audio", intArrayOf(0, 1080, 720, 480)[o1], prog) { t -> r.onCancel = { scope.launch(Dispatchers.Main) { t.cancel() } } })
                    }
                }
            }, enabled = uris.isNotEmpty(), shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth().height(56.dp), elevation = ButtonDefaults.buttonElevation(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF8E6BFF), contentColor = androidx.compose.ui.graphics.Color.White)) { Text("Go", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp) }
            ResultList(r, nav)
            Spacer(Modifier.height(32.dp))
        }
    }
}
