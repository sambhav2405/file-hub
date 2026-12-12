package com.sambhavjain.filehub

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import java.io.File

fun Kind.icon(): ImageVector = when (this) {
    Kind.FOLDER -> Icons.Filled.Folder; Kind.IMAGE -> Icons.Filled.Image; Kind.VIDEO -> Icons.Filled.Movie
    Kind.AUDIO -> Icons.Filled.MusicNote; Kind.PDF -> Icons.Filled.PictureAsPdf; Kind.WORD -> Icons.Filled.Description
    Kind.EXCEL, Kind.SHEET_OLD -> Icons.Filled.TableChart; Kind.PPT -> Icons.Filled.Slideshow; Kind.TEXT -> Icons.Filled.TextSnippet
    Kind.ARCHIVE -> Icons.Filled.FolderZip; Kind.APK -> Icons.Filled.Android; Kind.OTHER -> Icons.AutoMirrored.Filled.InsertDriveFile
}

fun Kind.color(): Color = when (this) {
    Kind.FOLDER -> Color(0xFFC9A24B); Kind.IMAGE -> Color(0xFF5E8C61); Kind.VIDEO -> Color(0xFF8B5E83)
    Kind.AUDIO -> Color(0xFFB4713D); Kind.PDF -> Color(0xFFA8443A); Kind.WORD -> Color(0xFF3E6A8A)
    Kind.EXCEL, Kind.SHEET_OLD -> Color(0xFF5E8C61); Kind.PPT -> Color(0xFFB4713D); Kind.TEXT -> Color(0xFF7A7260)
    Kind.ARCHIVE -> Color(0xFF7A5C45); Kind.APK -> Color(0xFF5E8C61); Kind.OTHER -> Color(0xFF7A7260)
}

@Composable
fun Thumb(item: FileItem, size: Int = 44, modifier: Modifier = Modifier) {
    val k = item.kind
    val shape = RoundedCornerShape(10.dp)
    if (k == Kind.IMAGE || k == Kind.VIDEO) {
        val ctx = LocalContext.current
        val req = remember(item.path) {
            ImageRequest.Builder(ctx).data(File(item.path)).size(256).apply {
                if (k == Kind.VIDEO) { decoderFactory(VideoFrameDecoder.Factory()); videoFrameMillis(1000) }
            }.crossfade(true).build()
        }
        Box(modifier.size(size.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(req, contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (k == Kind.VIDEO) Icon(Icons.Filled.PlayCircle, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size((size / 2.5).dp))
        }
    } else {
        Box(modifier.size(size.dp).clip(shape).background(k.color().copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(k.icon(), null, tint = k.color(), modifier = Modifier.size((size * 0.55).dp))
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String = "", modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        if (action != null) { Spacer(Modifier.height(16.dp)); action() }
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) = Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) =
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )

@Composable
fun SectionTitle(t: String) = Text(t, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
