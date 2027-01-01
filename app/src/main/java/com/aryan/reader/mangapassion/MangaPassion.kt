package com.aryan.reader.mangapassion

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.aryan.reader.data.RecentFileItem
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private data class Edition(val id: Int, val title: String, val cover: String, val publisher: String)
private data class Volume(val id: Int, val number: Int, val label: String, val date: String, val cents: Int, val cover: String)

private suspend fun get(path: String): String = withContext(Dispatchers.IO) {
    val c = URL("https://api.manga-passion.de$path").openConnection() as HttpsURLConnection
    c.setRequestProperty("Accept", "application/json")
    c.setRequestProperty("User-Agent", "Vellum")
    c.connectTimeout = 20000
    c.readTimeout = 20000
    try {
        if (c.responseCode != 200) error("Manga Passion: Fehler ${c.responseCode}")
        c.inputStream.bufferedReader().readText()
    } finally {
        c.disconnect()
    }
}

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
private fun JSONObject.cover() = optJSONObject("coverImage")?.optString("url").orEmpty()

/** Only digital editions, never print. */
private suspend fun searchEbooks(query: String): List<Edition> =
    JSONArray(get("/editions?itemsPerPage=50&search=${enc(query)}")).objects()
        .filter { it.optBoolean("digital") }
        .map {
            Edition(it.getInt("id"), it.getString("title"), it.cover(), it.optJSONArray("publishers")?.optJSONObject(0)?.optString("name").orEmpty())
        }

private suspend fun volumes(edition: Edition): List<Volume> {
    val all = mutableListOf<Volume>()
    for (page in 1..10) {
        val rows = JSONArray(get("/volumes?itemsPerPage=100&page=$page&edition.title=${enc(edition.title)}")).objects()
        all += rows.filter { it.optJSONObject("edition")?.optInt("id") == edition.id }.map {
            Volume(it.getInt("id"), it.optInt("number"), it.optString("numberDisplay"), it.optString("date").take(10), it.optInt("price"), it.cover())
        }
        if (rows.size < 100) break
    }
    return all.sortedBy { it.number }
}

private fun dateText(iso: String): String =
    if (iso.length < 10 || iso.startsWith("2999")) "Termin offen" else iso.split("-").reversed().joinToString(".")

private fun prefs(context: Context) = context.getSharedPreferences("mangapassion", Context.MODE_PRIVATE)

private fun linked(context: Context, series: String): Edition? = prefs(context).getString("series:$series", null)?.let {
    val o = JSONObject(it)
    Edition(o.getInt("id"), o.getString("title"), o.optString("cover"), o.optString("publisher"))
}

private fun link(context: Context, series: String, e: Edition?) {
    val edit = prefs(context).edit()
    if (e == null) edit.remove("series:$series")
    else edit.putString("series:$series", JSONObject().put("id", e.id).put("title", e.title).put("cover", e.cover).put("publisher", e.publisher).toString())
    edit.apply()
}

@Composable
private fun Row3(cover: String, title: String, sub: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(cover.ifEmpty { null }, null, Modifier.size(56.dp, 80.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.padding(start = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(sub, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun LinkDialog(series: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(series) }
    var results by remember { mutableStateOf(emptyList<Edition>()) }
    var status by remember { mutableStateOf("") }
    fun search() {
        scope.launch {
            status = "Suche …"
            try {
                results = searchEbooks(query)
                status = if (results.isEmpty()) "Keine E-Book-Serie gefunden." else ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Suche fehlgeschlagen."
            }
        }
    }
    LaunchedEffect(Unit) { search() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("E-Book-Serie verbinden") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, singleLine = true, trailingIcon = { TextButton(::search) { Text("Suchen") } })
                if (status.isNotEmpty()) Text(status)
                LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(results, key = { it.id }) { e -> Row3(e.cover, e.title, e.publisher) { link(context, series, e); onDismiss() } }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    )
}

/** Card in the series view: connect, open or disconnect. */
@Composable
internal fun MangaPassionSection(seriesName: String) {
    val context = LocalContext.current
    var connecting by remember { mutableStateOf(false) }
    val edition = remember(connecting, seriesName) { linked(context, seriesName) }
    var removed by remember(edition) { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp).animateContentSize(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Manga Passion", style = MaterialTheme.typography.titleMedium)
            if (edition == null || removed) {
                Text("Noch keine E-Book-Serie verbunden.")
                Button({ connecting = true }) { Text("Serie verbinden") }
            } else {
                Text(edition.title)
                TextButton({ link(context, seriesName, null); removed = true }) { Text("Verbindung trennen") }
            }
        }
    }
    if (connecting) LinkDialog(seriesName) { connecting = false }
}

/** The Manga Passion area: linked series, then their volumes. */
@Composable
internal fun MangaPassionPage(library: List<RecentFileItem>, onRead: (RecentFileItem) -> Unit, onMenuClick: () -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf<String?>(null) }
    var connect by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    val names = remember(library) { library.mapNotNull { it.seriesName }.distinct().sorted() }
    val series = open
    val edition = series?.let { linked(context, it) }
    var books by remember(series) { mutableStateOf(emptyList<Volume>()) }
    var status by remember(series) { mutableStateOf("") }
    androidx.activity.compose.BackHandler(series != null) { open = null }
    LaunchedEffect(series) {
        if (edition != null) {
            status = "Lade Bände …"
            try {
                books = volumes(edition)
                status = if (books.isEmpty()) "Keine Bände gefunden." else ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Laden fehlgeschlagen."
            }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (series == null) IconButton(onMenuClick) { Icon(Icons.Default.Menu, "Menü") }
            else TextButton({ open = null }) { Text("Zurück") }
            Text(edition?.title ?: "Manga Passion", style = MaterialTheme.typography.titleLarge)
        }
        if (status.isNotEmpty()) Text(status)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
            if (series == null) {
                items(names, key = { it }) { name ->
                    val e = remember(name, version) { linked(context, name) }
                    Box(Modifier.animateItem()) {
                        Row3(e?.cover.orEmpty(), name, e?.title ?: "Tippen zum Verbinden") { if (e == null) connect = name else open = name }
                    }
                }
            } else {
                items(books, key = { it.id }) { v ->
                    val own = library.firstOrNull { it.seriesName == series && it.seriesIndex == v.number.toDouble() }
                    val price = if (v.cents > 0) " · " + String.format(Locale.GERMANY, "%.2f €", v.cents / 100.0) else ""
                    Box(Modifier.animateItem()) {
                        Row3(v.cover, "Band ${v.label}", dateText(v.date) + price + if (own != null) " · Lesen" else "") { own?.let(onRead) }
                    }
                }
            }
        }
    }
    connect?.let { name -> LinkDialog(name) { connect = null; version++ } }
}
