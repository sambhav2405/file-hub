package com.sambhavjain.filehub

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil.Coil
import coil.ImageLoader
import coil.decode.VideoFrameDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        /*SELFTEST*/ if (intent?.getBooleanExtra("selftest", false) == true) Thread {
            fun log(s: String) { android.util.Log.i("FHTEST", s) }
            val dir = java.io.File("/sdcard/FileHubTest")
            val pic = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", java.io.File(dir, "red.png"))
            for ((kb, w, h) in listOf(Triple(50, 200, 230), Triple(20, 140, 60), Triple(100, 0, 0))) runCatching {
                val s = FormResize.run(this, pic, kb, w, h, true)
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(s.uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
                log("resize limit=$kb ${w}x$h -> ${s.size} bytes ${o.outWidth}x${o.outHeight} ${s.name}")
                contentResolver.delete(s.uri, null, null)
            }.onFailure { log("resize FAIL $kb $it") }
            runCatching {
                val before = Vault.list(this).size
                val src = java.io.File(dir, "notes.txt")
                val item = Vault.add(this, androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", src))
                log("vault add ok, plain text visible in stored file=" + java.io.File(filesDir, "vault/" + item.id).readBytes().toString(Charsets.ISO_8859_1).contains("Hello File Hub"))
                log("vault view matches=" + Vault.view(this, item).readBytes().contentEquals(src.readBytes()))
                val out = Vault.takeOut(this, item)
                log("vault take out ok ${out.name}, matches=" + contentResolver.openInputStream(out.uri)!!.use { it.readBytes() }.contentEquals(src.readBytes()))
                contentResolver.delete(out.uri, null, null)
                Vault.remove(this, item)
                log("vault remove ok=" + (Vault.list(this).size == before) + " original still there=" + src.exists())
                Vault.wipeViews(this)
            }.onFailure { log("vault FAIL $it") }
            log("done")
        }.start()
        Vault.wipeViews(this)
        enableEdgeToEdge(statusBarStyle = androidx.activity.SystemBarStyle.light(0, 0), navigationBarStyle = androidx.activity.SystemBarStyle.light(0, 0))
        if (intent?.action == Intent.ACTION_VIEW) incoming = intent.data
        setContent {
            FileHubTheme {
                var granted by remember { mutableStateOf(Environment.isExternalStorageManager()) }
                LifecycleResumeEffect(Unit) { granted = Environment.isExternalStorageManager(); onPauseOrDispose { } }
                AppBackground { Surface(Modifier.fillMaxSize(), color = Color.Transparent) {
                    if (!granted) PermissionGate() else {
                        val start by produceState<String?>(null, incoming) {
                            val u = incoming
                            value = if (u == null) null else withContext(Dispatchers.IO) {
                                runCatching { if (u.scheme == "file") u.path else Conv.copyToCache(this@MainActivity, u).absolutePath }.getOrNull()
                            }
                        }
                        AppRoot(start)
                    }
                } }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!Vault.pickerOpen && !isChangingConfigurations) { Vault.unlocked = false; Vault.wipeViews(this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) incoming = intent.data
    }
}

@Composable
fun PermissionGate() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    EmptyState(Icons.Filled.FolderOpen, "Allow file access",
        "Needed to show your files") {
        Button({
            val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
            runCatching { ctx.startActivity(i) }.onFailure { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        }) { Text("Allow") }
    }
}
