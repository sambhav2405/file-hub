package com.sambhavjain.filehub

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.DocumentsContract
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Preset(val label: String, val kb: Int, val w: Int, val h: Int, val fill: Boolean)

private val PRESETS = listOf(
    Preset("Photo 50 KB", 50, 200, 230, true), Preset("Signature 20 KB", 20, 140, 60, false),
    Preset("Photo 100 KB", 100, 0, 0, true), Preset("Signature 50 KB", 50, 0, 0, false),
    Preset("Custom", 0, 0, 0, false),
)

private var secureCount = 0
/** Blocks screenshots and the recent-apps preview while locked content is visible. */
@Composable
fun SecureScreen() {
    val activity = LocalContext.current as? Activity
    DisposableEffect(Unit) {
        secureCount++
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (--secureCount == 0) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private fun unlock(ctx: Context, onOk: () -> Unit, onError: (String) -> Unit) {
    if ((ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure.not()) {
        onError("Set a screen lock on your phone first"); return
    }
    val b = BiometricPrompt.Builder(ctx).setTitle("Unlock documents")
    if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
    else @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
    b.build().authenticate(CancellationSignal(), ctx.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { onOk() }
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { onError(errString.toString()) }
    })
}

@Composable
fun FormBoxScreen(nav: Nav) {
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { BackTopBar("Form Box", { nav.back() }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("Resize", "Documents").forEachIndexed { i, t ->
                    CandyRow(t, null, if (i == 0) Icons.Filled.PhotoSizeSelectLarge else Icons.Filled.Lock, CANDY[if (tab == i) 4 else 3], i, Modifier.weight(1f), 62.dp) { tab = i }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (tab == 0) ResizePane(nav) else DocsPane(nav)
        }
    }
}

@Composable
private fun ResizePane(nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var preset by remember { mutableIntStateOf(0) }
    var kb by remember { mutableStateOf("50") }
    var w by remember { mutableStateOf("200") }
    var h by remember { mutableStateOf("230") }
    var fill by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Saved?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun choose(i: Int) {
        preset = i
        val p = PRESETS[i]
        if (p.kb > 0) { kb = "${p.kb}"; w = if (p.w > 0) "${p.w}" else ""; h = if (p.h > 0) "${p.h}" else ""; fill = p.fill }
    }
    // one tap: choose a preset, pick the picture, it is converted straight away
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true; error = null; result = null
        scope.launch {
            try { result = withContext(Dispatchers.Default) { FormResize.run(ctx, uri, kb.toIntOrNull() ?: 0, w.toIntOrNull() ?: 0, h.toIntOrNull() ?: 0, fill) } }
            catch (e: Throwable) { error = e.message ?: "Could not resize this picture" }
            busy = false
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            PRESETS.forEachIndexed { i, p -> FilterChip(preset == i, { choose(i) }, { Text(p.label, fontWeight = FontWeight.Bold) }, Modifier.padding(end = 8.dp), shape = RoundedCornerShape(18.dp)) }
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val number = KeyboardOptions(keyboardType = KeyboardType.Number)
            OutlinedTextField(kb, { kb = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f), label = { Text("Max KB") }, singleLine = true, keyboardOptions = number)
            OutlinedTextField(w, { w = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f), label = { Text("Width px") }, singleLine = true, keyboardOptions = number)
            OutlinedTextField(h, { h = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f), label = { Text("Height px") }, singleLine = true, keyboardOptions = number)
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Switch(fill, { fill = it }); Spacer(Modifier.width(10.dp)); Text(if (fill) "Crop to size" else "Keep whole picture")
        }
        Text("Check the form's own limits.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(16.dp))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        else Button({ pick.launch(arrayOf("image/*")) }, Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(28.dp)) { Text("Choose picture", fontWeight = FontWeight.ExtraBold) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
        result?.let { s ->
            Row(Modifier.fillMaxWidth().padding(top = 14.dp).glass().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(formatSize(s.size), fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge)
                    Text("Pictures/File Hub/${s.name}", maxLines = 2, style = MaterialTheme.typography.bodySmall)
                }
                IconButton({ Conv.pathOf(ctx, s.uri)?.let { nav.go(Route.View(it)) } }) { Icon(Icons.Filled.OpenInNew, "Open") }
                IconButton({ Conv.pathOf(ctx, s.uri)?.let { Repo.share(ctx, listOf(java.io.File(it))) } }) { Icon(Icons.Filled.Share, "Share") }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun DocsPane(nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<Vault.Item>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var askOriginal by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var removing by remember { mutableStateOf<Vault.Item?>(null) }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    fun reload() = scope.launch {
        runCatching { withContext(Dispatchers.IO) { Vault.list(ctx) } }.onSuccess { items = it }.onFailure { error = "Cannot read the locked documents" }
    }
    fun work(block: () -> Unit) {
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { block() } }.onFailure { toast(it.message ?: "Something went wrong") }
            busy = false; reload()
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        Vault.pickerOpen = false
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val added = ArrayList<Uri>()
            for (u in uris) runCatching { withContext(Dispatchers.IO) { Vault.add(ctx, u) } }.onSuccess { added += u }.onFailure { toast(it.message ?: "Could not add a file") }
            busy = false; reload()
            askOriginal = added
        }
    }

    if (!Vault.unlocked) {
        EmptyState(Icons.Filled.Lock, "Locked documents", error ?: "Marksheets, ID and more") {
            Button({ error = null; unlock(ctx, { Vault.unlocked = true }) { error = it } }) { Icon(Icons.Filled.Fingerprint, null); Spacer(Modifier.width(8.dp)); Text("Unlock") }
        }
        return
    }
    SecureScreen()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Vault.wipeViews(ctx) }; reload() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.errorContainer) {
            Text("Uninstalling File Hub or clearing its data deletes these copies forever. Take out what you need first.",
                Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ Vault.pickerOpen = true; pick.launch(arrayOf("*/*")) }, enabled = !busy) { Icon(Icons.Filled.Add, null); Text("Add") }
            OutlinedButton({ val all = items.orEmpty(); work { all.forEach { Vault.takeOut(ctx, it) } }; toast("Saving to Documents/File Hub") }, enabled = !busy && !items.isNullOrEmpty()) { Text("Take out all") }
            TextButton({ Vault.unlocked = false }) { Text("Lock") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (items?.isEmpty() == true) Text("Nothing here yet", Modifier.padding(top = 24.dp))
        items.orEmpty().forEach { item ->
            var menu by remember(item.id) { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).bounceClick {
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { Vault.view(ctx, item) } }.onSuccess { nav.go(Route.View(it.absolutePath)) }.onFailure { toast("Cannot open this file") }
                }
            }.glass().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(kindOf(item.name.substringAfterLast('.', "").lowercase()).icon(), null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                    Text("${formatSize(item.size)}  •  ${formatDate(item.time)}", style = MaterialTheme.typography.bodySmall)
                }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Take out a copy") }, { menu = false; work { Vault.takeOut(ctx, item) }; toast("Saving to Documents/File Hub") })
                        DropdownMenuItem({ Text("Remove") }, { menu = false; removing = item })
                    }
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
    if (askOriginal.isNotEmpty()) AlertDialog(
        onDismissRequest = { askOriginal = emptyList() },
        title = { Text("Locked copy saved") },
        text = { Text("Delete the ${askOriginal.size} original file(s) too? This cannot be undone. If you keep them, they stay visible on the phone.") },
        confirmButton = { TextButton({ askOriginal = emptyList() }) { Text("Keep originals") } },
        dismissButton = {
            TextButton({
                val l = askOriginal; askOriginal = emptyList()
                scope.launch {
                    val n = withContext(Dispatchers.IO) { l.count { u -> runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, u) }.getOrDefault(false) } }
                    toast(if (n == l.size) "Originals deleted" else "Deleted $n of ${l.size}. Delete the rest yourself.")
                }
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        })
    removing?.let { item ->
        AlertDialog({ removing = null }, title = { Text("Remove ${item.name}?") },
            text = { Text("The locked copy is deleted forever. Take out a copy first if you need it.") },
            confirmButton = { TextButton({ removing = null }) { Text("Cancel") } },
            dismissButton = { TextButton({ removing = null; work { Vault.remove(ctx, item) } }) { Text("Remove", color = MaterialTheme.colorScheme.error) } })
    }
}
