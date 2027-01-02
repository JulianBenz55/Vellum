/*
 * Vellum - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.aryan.reader.mangapassion

import android.Manifest
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.aryan.reader.R
import com.aryan.reader.data.RecentFileItem
import com.aryan.reader.designsystem.*
import com.aryan.reader.ranobe.RanobeCalendarIcon
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// The Manga Passion area, built like the RanobeDB area: drawer entry, navigation and screens.

@Composable
internal fun MangaPassionDrawerEntry(selected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { if (linkedNames(mpPrefs(context)).isNotEmpty()) scheduleMangaPassion(context) }
    NavigationDrawerItem(
        icon = { Icon(MangaPassionLogo, null, tint = Color.Unspecified) },
        label = { Text("Manga Passion") },
        selected = selected,
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
    )
}

private fun parse(value: Int): LocalDate? = runCatching { LocalDate.parse(value.toString(), DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull()

@Composable
private fun dateText(value: Int): String {
    val date = parse(value) ?: return "Termin offen"
    val days = ChronoUnit.DAYS.between(LocalDate.now(), date)
    val text = date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
    return if (days > 0) stringResource(R.string.ranobe_in_days, text, days.toInt()) else if (days == 0L) stringResource(R.string.ranobe_today, text) else text
}

/** Under a cover there is only room for the date. */
private fun shortDate(value: Int, open: String) = parse(value)?.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")) ?: open

@Composable
private fun agoText(time: Long): String {
    if (time == 0L) return stringResource(R.string.ranobe_never_updated)
    val minutes = (System.currentTimeMillis() - time) / 60000
    return when {
        minutes < 1 -> stringResource(R.string.ranobe_updated_now)
        minutes < 60 -> stringResource(R.string.ranobe_updated_min, minutes.toInt())
        minutes < 48 * 60 -> stringResource(R.string.ranobe_updated_hours, (minutes / 60).toInt())
        else -> stringResource(R.string.ranobe_updated_days, (minutes / 1440).toInt())
    }
}

@Composable
private fun statusText(status: Status) = when (status) {
    Status.ONGOING -> stringResource(R.string.ranobe_status_ongoing)
    Status.COMPLETED -> stringResource(R.string.ranobe_status_completed)
    Status.UNKNOWN -> "Status unbekannt"
}

private fun priceText(cents: Int) = if (cents > 0) String.format(Locale.GERMANY, "%.2f €", cents / 100.0) else null

private class Release(val series: Series, val volume: Volume)

/** The Manga Passion area as a normal page of the app. Only linked series appear here. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MangaPassionPage(library: List<RecentFileItem>, onRead: (RecentFileItem) -> Unit, onMenuClick: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { mpPrefs(context) }
    var series by remember { mutableStateOf(emptyList<Series>()) }
    var page by rememberSaveable { mutableStateOf(0) }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var genre by rememberSaveable { mutableStateOf<String?>(null) }
    var round by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(0) }
    var tick by remember { mutableStateOf(0) }
    var sheet by remember { mutableStateOf<Release?>(null) }

    LaunchedEffect(library, tick) { series = buildSeries(context, library) }
    LaunchedEffect(round) {
        // Saved data is shown at once and stays on screen while the site is asked.
        series = buildSeries(context, library)
        loading = true
        failed = syncAll(context, if (round > 0) 0L else MP_MAX_AGE)
        series = buildSeries(context, library)
        loading = false
    }
    // A released volume stays in "Neu" for 24 hours after it first showed up, unless pinned.
    LaunchedEffect(series) {
        val edit = prefs.edit()
        val limit = LocalDate.now().minusDays(30).format(DateTimeFormatter.BASIC_ISO_DATE).toInt()
        series.forEach { s ->
            s.volumes.filter { it.date in limit..today() }.forEach {
                if (!prefs.contains("seen:${it.id}")) edit.putLong("seen:${it.id}", System.currentTimeMillis())
            }
        }
        edit.apply()
    }
    val pins = remember(tick) { prefs.getStringSet("pins", emptySet()).orEmpty().toSet() }
    val upcoming = remember(series) {
        series.flatMap { s -> s.volumes.filter { it.date > today() }.map { Release(s, it) } }.sortedBy { it.volume.date }
    }
    val fresh = remember(series, tick) {
        val now = System.currentTimeMillis()
        val limit = LocalDate.now().minusDays(30).format(DateTimeFormatter.BASIC_ISO_DATE).toInt()
        series.flatMap { s -> s.volumes.map { Release(s, it) } }
            .filter { "${it.volume.id}" in pins || (it.volume.date in limit..today() && now - prefs.getLong("seen:${it.volume.id}", now) < MP_MAX_AGE * 2) }
            .sortedWith(compareByDescending<Release> { "${it.volume.id}" in pins }.thenByDescending { it.volume.date })
    }

    sheet?.let { r -> VolumeSheet(r.series, r.volume, onRead) { sheet = null } }
    val inSubPage = detail != null || genre != null
    val back = { if (genre != null) genre = null else detail = null }
    BackHandler(enabled = inSubPage) { back() }
    val current = series.firstOrNull { it.name == detail }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Row(Modifier.statusBarsPadding().padding(horizontal = VellumSpacing.L, vertical = VellumSpacing.S), verticalAlignment = Alignment.CenterVertically) {
                if (inSubPage) FilledTonalIconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.ranobe_back)) }
                else FilledTonalIconButton(onMenuClick) { Icon(Icons.Default.Menu, stringResource(R.string.drawer_open_menu)) }
                Spacer(Modifier.width(VellumSpacing.M))
                if (!inSubPage) {
                    Icon(MangaPassionLogo, null, Modifier.size(32.dp), tint = Color.Unspecified)
                    Spacer(Modifier.width(VellumSpacing.M))
                }
                Column(Modifier.weight(1f)) {
                    Text(genre ?: current?.edition?.title ?: "Manga Passion", style = VellumTypography.SectionTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // The oldest state counts, so a failed series does not look current.
                    Text(
                        if (loading) stringResource(R.string.ranobe_updating) else agoText(current?.updated ?: series.minOfOrNull { it.updated } ?: 0L),
                        style = VellumTypography.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalIconButton({ round++ }, enabled = !loading) { Icon(Icons.Default.Refresh, stringResource(R.string.ranobe_refresh)) }
            }
        },
        bottomBar = {
            if (!inSubPage) NavigationBar {
                listOf(
                    stringResource(R.string.ranobe_nav_overview) to Icons.Default.Home,
                    stringResource(R.string.ranobe_nav_calendar) to RanobeCalendarIcon,
                    stringResource(R.string.ranobe_nav_new) to Icons.Default.Star,
                    "Optionen" to Icons.Default.Settings,
                ).forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(page == i, { page = i }, { Icon(icon, label) }, label = { Text(label) })
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!loading && failed > 0) Text(
                "$failed Reihe(n) nicht aktualisiert – gespeicherter Stand wird gezeigt.",
                Modifier.padding(horizontal = VellumSpacing.L), style = VellumTypography.Caption, color = MaterialTheme.colorScheme.error,
            )
            PullToRefreshBox(isRefreshing = loading && round > 0, onRefresh = { round++ }, modifier = Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = Triple(page, detail, genre),
                    transitionSpec = {
                        val deeper = (targetState.second != null || targetState.third != null) && initialState.second == null && initialState.third == null
                        if (deeper) (slideInHorizontally { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
                        else (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { it / 4 } + fadeOut())
                    },
                    label = "mangapassion",
                ) { (p, d, g) ->
                    when {
                        g != null -> SeriesList(series.filter { g in it.genres }, loading) { detail = it; genre = null }
                        d != null -> series.firstOrNull { it.name == d }?.let { s ->
                            SeriesDetail(s, onVolume = { sheet = Release(s, it) }, onStatus = { choice ->
                                if (choice == null) prefs.edit().remove("status:${s.name}").apply()
                                else prefs.edit().putString("status:${s.name}", choice.name).apply()
                                tick++
                            }, onGenre = { genre = it })
                        }
                        p == 0 -> SeriesList(series, loading) { detail = it }
                        p == 1 -> ReleaseList(upcoming, loading, byMonth = true, onOpen = { sheet = it })
                        p == 2 -> ReleaseList(fresh, loading, byMonth = false, pins = pins, hint = stringResource(R.string.ranobe_new_hint), onOpen = { sheet = it }) { r ->
                            val set = prefs.getStringSet("pins", emptySet()).orEmpty().toMutableSet()
                            if (!set.add("${r.volume.id}")) set.remove("${r.volume.id}")
                            prefs.edit().putStringSet("pins", set).apply()
                            tick++
                        }
                        else -> OptionsPage(prefs)
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesList(series: List<Series>, loading: Boolean, onOpen: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(VellumSpacing.L), verticalArrangement = Arrangement.spacedBy(VellumSpacing.M)) {
        items(series, key = { it.name }) { s ->
            VellumSeriesCard(
                name = s.edition.title,
                covers = s.localCovers.take(1).ifEmpty { listOf(s.edition.cover) },
                countText = stringResource(R.string.ranobe_volumes_count, s.owned, s.volumes.size),
                progress = s.owned / s.volumes.size.coerceAtLeast(1).toFloat(),
                onClick = { onOpen(s.name) },
                modifier = Modifier.animateItem(),
            ) {
                VellumChip(statusText(s.status))
                s.next?.let { VellumChip(stringResource(R.string.ranobe_next_volume, dateText(it))) }
            }
        }
        if (series.isEmpty() && !loading) item {
            VellumEmptyState(Icons.Default.Star, "Noch keine Reihe verbunden", "Öffne eine Reihe in der Bibliothek und verbinde sie in den Ansichts-Einstellungen mit Manga Passion.")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeriesDetail(series: Series, onVolume: (Volume) -> Unit, onStatus: (Status?) -> Unit, onGenre: (String) -> Unit) {
    val context = LocalContext.current
    val manual = manualStatus(context, series.name)
    LazyVerticalGrid(
        GridCells.Fixed(3),
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(VellumSpacing.L),
        horizontalArrangement = Arrangement.spacedBy(VellumSpacing.M),
        verticalArrangement = Arrangement.spacedBy(VellumSpacing.M),
    ) {
        item(span = { GridItemSpan(3) }) {
            Column(verticalArrangement = Arrangement.spacedBy(VellumSpacing.S)) {
                if (series.people.isNotEmpty()) Text("Mitwirkende: ${series.people.joinToString(", ")}", style = VellumTypography.CardTitle)
                if (series.edition.publisher.isNotEmpty()) Text(series.edition.publisher, style = VellumTypography.Caption)
                Text(stringResource(R.string.ranobe_volumes_count, series.owned, series.volumes.size), style = VellumTypography.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                VellumChip(statusText(series.status))
                VellumProgressIndicator(series.owned / series.volumes.size.coerceAtLeast(1).toFloat())
                if (series.genres.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(VellumSpacing.S)) {
                    series.genres.forEach { g -> AssistChip({ onGenre(g) }, { Text(g) }, shape = VellumShapes.Pill) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(VellumSpacing.S)) {
                    listOf(null to "Automatisch", Status.ONGOING to statusText(Status.ONGOING), Status.COMPLETED to statusText(Status.COMPLETED)).forEach { (value, label) ->
                        FilterChip(manual == value, { onStatus(value) }, { Text(label) })
                    }
                }
                if (series.description.isNotBlank()) {
                    var open by rememberSaveable { mutableStateOf(false) }
                    Text(
                        series.description, Modifier.animateContentSize().clickable { open = !open },
                        style = MaterialTheme.typography.bodySmall, maxLines = if (open) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        gridItems(series.volumes, key = { it.id }) { v ->
            val book = series.book(v)
            Column(Modifier.animateItem().clickable { onVolume(v) }, verticalArrangement = Arrangement.spacedBy(VellumSpacing.Xs), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(VellumShapes.Medium).background(MaterialTheme.colorScheme.secondaryContainer)) {
                    val own = book?.coverImagePath?.takeIf { it.isNotEmpty() }
                    AsyncImage(
                        own?.let { java.io.File(it) } ?: v.cover.ifEmpty { null }, null, Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop, alpha = if (book != null) 1f else 0.55f,
                    )
                    if (book != null) VellumCheckBadge(1f, Modifier.align(Alignment.BottomEnd).padding(6.dp).size(28.dp))
                }
                Text("Band ${v.label}", style = VellumTypography.Caption, maxLines = 1)
                if (book == null && v.date > today()) Text(shortDate(v.date, "Termin offen"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReleaseList(
    releases: List<Release>,
    loading: Boolean,
    byMonth: Boolean,
    pins: Set<String> = emptySet(),
    hint: String? = null,
    onOpen: (Release) -> Unit,
    onPin: ((Release) -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    val card: @Composable (Release, Modifier) -> Unit = { r, modifier ->
        VellumBookCard(
            r.volume.cover.ifEmpty { null }, "${r.series.edition.title} · Band ${r.volume.label}", modifier,
            onClick = { onOpen(r) },
            onLongClick = onPin?.let { pin -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); pin(r) } },
        ) {
            Text(r.series.edition.publisher, style = VellumTypography.Overline, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            VellumChip(dateText(r.volume.date))
            if ("${r.volume.id}" in pins) VellumChip(stringResource(R.string.ranobe_saved))
        }
    }
    // Two library series may point to the same edition.
    val unique = releases.distinctBy { it.volume.id }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(VellumSpacing.L), verticalArrangement = Arrangement.spacedBy(VellumSpacing.M)) {
        if (hint != null && unique.isNotEmpty()) item(key = "hint") { Text(hint, style = VellumTypography.Caption, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (byMonth) unique.groupBy { it.volume.date / 100 }.forEach { (month, list) ->
            stickyHeader(key = "m$month") {
                val label = parse(month * 100 + 1)?.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())) ?: "Termin offen"
                Surface(Modifier.fillMaxWidth()) { VellumSectionHeader(label, count = list.size) }
            }
            items(list, key = { it.volume.id }) { card(it, Modifier.animateItem()) }
        } else items(unique, key = { it.volume.id }) { card(it, Modifier.animateItem()) }
        if (unique.isEmpty() && !loading) item {
            VellumEmptyState(Icons.Default.Star, stringResource(R.string.ranobe_empty2_title), stringResource(R.string.ranobe_empty2_message))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VolumeSheet(series: Series, volume: Volume, onRead: (RecentFileItem) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("${series.edition.title} · Band ${volume.label}", style = MaterialTheme.typography.headlineSmall)
            Text(listOfNotNull(dateText(volume.date), priceText(volume.cents)).joinToString(" · "), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            series.book(volume)?.let { book -> Button({ onDismiss(); onRead(book) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.ranobe_read)) } }
        }
    }
}

@Composable
private fun OptionsPage(prefs: SharedPreferences) {
    val context = LocalContext.current
    var notify by remember { mutableStateOf(prefs.getBoolean("notify", false)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notify = granted
        prefs.edit().putBoolean("notify", granted).apply()
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        ElevatedCard(shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.ranobe_notify), Modifier.weight(1f))
                Switch(notify, { on ->
                    val missing = Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    if (on && missing) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else { notify = on; prefs.edit().putBoolean("notify", on).apply() }
                })
            }
        }
    }
}

// ---------------------------------------------------------------- card in the series view settings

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
                    items(results, key = { it.id }) { e ->
                        VellumBookCard(e.cover.ifEmpty { null }, e.title, onClick = {
                            link(context, series, e)
                            scheduleMangaPassion(context)
                            onDismiss()
                        }) { Text(e.publisher, style = VellumTypography.Caption) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    )
}

/** Card in the series view: connect or disconnect. */
@Composable
internal fun MangaPassionSection(seriesName: String) {
    val context = LocalContext.current
    var connecting by remember { mutableStateOf(false) }
    var removed by remember { mutableStateOf(0) }
    val edition = remember(connecting, removed, seriesName) { linked(context, seriesName) }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp).animateContentSize(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Manga Passion", style = MaterialTheme.typography.titleMedium)
            if (edition == null) {
                Text("Noch keine E-Book-Serie verbunden.", style = MaterialTheme.typography.bodyMedium)
                Button({ connecting = true }) { Text("Serie verbinden") }
            } else {
                Text(edition.title, style = MaterialTheme.typography.titleSmall)
                TextButton({ link(context, seriesName, null); removed++ }) { Text("Verbindung trennen") }
            }
        }
    }
    if (connecting) LinkDialog(seriesName) { connecting = false }
}
