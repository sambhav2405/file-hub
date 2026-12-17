package com.sambhavjain.filehub

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.vector.ImageVector

/** The user's "Look": bottom bar style, which tabs and in what order, labels, density. Saved in its own small preferences file. */
object Look {
    const val DIAL = 0; const val FLOATING = 1; const val CLASSIC = 2
    val STYLES = listOf("Dial", "Floating bar", "Classic bar")
    class Tab(val name: String, val icon: ImageVector)
    val TABS = listOf(Tab("Home", Icons.Filled.Home), Tab("Browse", Icons.Filled.Folder), Tab("Clean", Icons.Filled.AutoAwesome), Tab("Tools", Icons.Filled.Apps))

    var style by mutableIntStateOf(DIAL)
    var labels by mutableStateOf(true)
    var compact by mutableStateOf(false)
    var order by mutableStateOf(listOf(0, 1, 2, 3))   // tab ids in bar order; a missing id is hidden
    private var prefs: android.content.SharedPreferences? = null

    fun init(ctx: Context) {
        if (prefs != null) return
        val p = ctx.getSharedPreferences("look", Context.MODE_PRIVATE); prefs = p
        style = p.getInt("style", DIAL).coerceIn(0, 2)
        labels = p.getBoolean("labels", true); compact = p.getBoolean("compact", false)
        order = parseOrder(p.getString("order", "0,1,2,3"))
    }
    fun parseOrder(s: String?): List<Int> {
        val l = s.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 0..3 }.distinct()
        return if (l.isEmpty()) listOf(0, 1, 2, 3) else l
    }
    private fun save() { prefs?.edit()?.putInt("style", style)?.putBoolean("labels", labels)?.putBoolean("compact", compact)?.putString("order", order.joinToString(","))?.apply() }
    fun set(style: Int = this.style, labels: Boolean = this.labels, compact: Boolean = this.compact, order: List<Int> = this.order) {
        this.style = style; this.labels = labels; this.compact = compact; this.order = order.ifEmpty { listOf(0) }; save()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LookScreen(nav: Nav) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { BackTopBar("Look", { nav.back() }) }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text("Bottom bar", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
            Row { Look.STYLES.forEachIndexed { i, n -> FilterChip(Look.style == i, { Look.set(style = i) }, { Text(n) }, Modifier.padding(end = 8.dp), shape = RoundedCornerShape(18.dp)) } }
            if (Look.style == Look.DIAL) Text("The dial always shows all tabs.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Tabs", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp))
            val all = Look.order + (0..3).filter { it !in Look.order }
            all.forEachIndexed { pos, id ->
                val shown = id in Look.order
                ListItem({ Text(Look.TABS[id].name) }, leadingContent = { Icon(Look.TABS[id].icon, null) },
                    trailingContent = {
                        Row {
                            IconButton({ val o = all.toMutableList().also { it.add(pos - 1, it.removeAt(pos)) }; Look.set(order = o.filter { it in Look.order }) }, enabled = pos > 0 && shown) { Icon(Icons.Filled.ArrowUpward, "Move up") }
                            IconButton({ val o = all.toMutableList().also { it.add(pos + 1, it.removeAt(pos)) }; Look.set(order = o.filter { it in Look.order }) }, enabled = pos < all.size - 1 && shown) { Icon(Icons.Filled.ArrowDownward, "Move down") }
                            Switch(shown, { on -> Look.set(order = if (on) Look.order + id else if (Look.order.size > 1) Look.order - id else Look.order) })
                        }
                    }, colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background))
            }
            ListItem({ Text("Show tab names") }, trailingContent = { Switch(Look.labels, { Look.set(labels = it) }) }, colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background))
            ListItem({ Text("About / Developer") }, leadingContent = { Icon(Icons.Filled.Info, null) }, colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background), modifier = Modifier.clickable { nav.go(Route.About) })
            ListItem({ Text("Compact lists") }, trailingContent = { Switch(Look.compact, { Look.set(compact = it) }) }, colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background))
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Classic Material bottom bar for the tabs the user kept. */
@Composable
fun ClassicBar(tab: Int, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    NavigationBar(modifier, containerColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.92f)) {
        Look.order.forEach { id ->
            NavigationBarItem(tab == id, { onTab(id) }, { Icon(Look.TABS[id].icon, Look.TABS[id].name) },
                label = if (Look.labels) ({ Text(Look.TABS[id].name) }) else null, alwaysShowLabel = false)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(nav: Nav) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val ver = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
    fun open(u: String, mail: Boolean = false) = runCatching {
        ctx.startActivity(android.content.Intent(if (mail) android.content.Intent.ACTION_SENDTO else android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { BackTopBar("About", { nav.back() }) }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text("File Hub", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 16.dp))
            Text("Version $ver", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Made by Sambhav Jain", Modifier.padding(top = 8.dp, bottom = 12.dp))
            val c = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background)
            ListItem({ Text("jainsambhav877@gmail.com") }, leadingContent = { Icon(Icons.Filled.Email, null) }, colors = c,
                modifier = Modifier.clickable { open("mailto:jainsambhav877@gmail.com", true) })
            ListItem({ Text("My apps") }, leadingContent = { Icon(Icons.Filled.Language, null) }, colors = c,
                modifier = Modifier.clickable { open("https://sambhav2405.github.io/apps/") })
            ListItem({ Text("Source code") }, leadingContent = { Icon(Icons.Filled.Code, null) }, colors = c,
                modifier = Modifier.clickable { open("https://github.com/sambhav2405/file-hub") })
            ListItem({ Text("Check for update") }, leadingContent = { Icon(Icons.Filled.SystemUpdate, null) }, colors = c,
                modifier = Modifier.clickable { (ctx as? android.app.Activity)?.let { Updater.check(it, "file-hub", "FileHub.apk", byHand = true) } })
            Text("Built with Jetpack Compose, Media3 and ML Kit. Everything runs on your phone.", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
