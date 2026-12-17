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
        Vault.wipeViews(this)
        Look.init(this)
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

    override fun onResume() {
        super.onResume()
        Updater.check(this, "file-hub", "FileHub.apk")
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
