/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.aryan.reader.webimport

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.res.pluralStringResource
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.aryan.reader.designsystem.VellumEntrance
import com.aryan.reader.designsystem.VellumFloatingOrb
import com.aryan.reader.designsystem.VellumFullscreenPage
import com.aryan.reader.designsystem.VellumShapes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aryan.reader.R

/** Startseite im Stil von "Aus Webbrowser": Adresse einfügen, abrufen oder als Serie speichern. */
@Composable
internal fun NovelAddressPage(
    input: String,
    onInputChange: (String) -> Unit,
    busy: Boolean,
    error: String?,
    onFetch: () -> Unit,
    onBrowser: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val series = remember {
        mutableStateListOf<WebSource>().apply { addAll(WebSourcesStore.load(context, WebSourcesStore.NOVELS)) }
    }
    // Ein Tipp auf eine Serie setzt die Adresse; abgerufen wird, sobald sie angekommen ist.
    var pending by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(input, pending) {
        if (pending != null && pending == input) {
            pending = null
            onFetch()
        }
    }
    // Prüft nacheinander die gespeicherten Serien; ein eigener Abruf bricht die Prüfung ab.
    var checked by remember { mutableIntStateOf(0) }
    LaunchedEffect(busy) {
        if (busy) return@LaunchedEffect
        val renderer: PageRenderer = { target, readySelector -> WebViewRenderer.render(context, target, readySelector) }
        for (source in series.sortedByDescending { it.pinned }) {
            if (NovelUpdates.check(context, source.url, renderer)) {
                checked++
                delay(1500)
            }
        }
    }
    fun persist() = WebSourcesStore.save(context, series.toList(), WebSourcesStore.NOVELS)
    fun paste() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
        if (!text.isNullOrBlank()) onInputChange(text.trim())
    }
    fun open(source: WebSource) {
        val index = series.indexOfFirst { it.url == source.url }
        if (index >= 0) series[index] = source.copy(lastOpened = System.currentTimeMillis())
        persist()
        onInputChange(source.url)
        pending = source.url
    }
    var renaming by remember { mutableStateOf<WebSource?>(null) }
    renaming?.let { source ->
        RenameSourceDialog(source, onDismiss = { renaming = null }) { name ->
            val index = series.indexOfFirst { it.url == source.url }
            if (index >= 0) series[index] = source.copy(name = name)
            persist()
            renaming = null
        }
    }

    var hintExpanded by rememberSaveable { mutableStateOf(false) }

    VellumFullscreenPage(
        title = stringResource(R.string.add_from_novel),
        onDismiss = onClose,
        inDialog = false,
        actions = {
            IconButton(onClick = { hintExpanded = !hintExpanded }) {
                Icon(Icons.Default.Info, contentDescription = stringResource(R.string.web_sources_toggle_hint))
            }
        },
    ) {
        item(key = "address") {
            VellumEntrance(0) {
                Surface(
                    shape = VellumShapes.ExtraLarge,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.animateContentSize(spring()).padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        VellumFloatingOrb(Icons.Default.Download)
                        AnimatedVisibility(visible = hintExpanded) {
                            Text(
                                stringResource(R.string.web_import_hint_novel),
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                            )
                        }
                        OutlinedTextField(
                            value = input,
                            onValueChange = onInputChange,
                            enabled = !busy,
                            label = { Text(stringResource(R.string.web_import_url_label)) },
                            singleLine = true,
                            shape = VellumShapes.Large,
                            trailingIcon = {
                                if (input.isEmpty()) {
                                    IconButton(onClick = { paste() }) {
                                        Icon(Icons.Default.ContentCopy, stringResource(R.string.web_sources_paste))
                                    }
                                } else {
                                    IconButton(onClick = { onInputChange("") }) {
                                        Icon(Icons.Default.Close, stringResource(R.string.web_import_close))
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { onFetch() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        AnimatedVisibility(input.isNotBlank() && !busy, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = onFetch, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.novel_fetch)) }
                                FilledTonalButton(
                                    onClick = {
                                        runCatching { WebImporters.withCatalog(WebImporters.normalizeUrl(input)) }.onSuccess { url ->
                                            if (series.none { it.url == url }) {
                                                series.add(0, WebSource(defaultSourceName(url), url))
                                                persist()
                                            }
                                            onInputChange("")
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(stringResource(R.string.novel_save_series)) }
                                FilledTonalButton(onClick = onBrowser, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.novel_open_browser))
                                }
                            }
                        }
                        AnimatedVisibility(error != null) {
                            Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
        if (series.isNotEmpty()) {
            item(key = "title") {
                Text(
                    stringResource(R.string.novel_saved_series, series.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp, top = 8.dp),
                )
            }
        }
        items(series.sortedByDescending { it.pinned }, key = { "novel:" + it.url }) { source ->
            // Liest "checked", damit die Karte nach einer Prüfung neu gezeichnet wird.
            val status = remember(source.url, checked) { NovelUpdates.status(context, source.url) }
            val badge = status?.let {
                val open = pluralStringResource(R.plurals.novel_open_chapters, it.open, it.open)
                when {
                    it.added > 0 -> pluralStringResource(R.plurals.novel_new_chapters, it.added, it.added) + " · " + open
                    it.open > 0 -> open
                    else -> stringResource(R.string.novel_all_loaded)
                }
            }
            Box(Modifier.animateItem()) {
                SourceCard(
                    badge = badge,
                    source = source,
                    nextNumber = null,
                    onOpen = { if (!busy) open(source) },
                    onTogglePin = {
                        val index = series.indexOfFirst { it.url == source.url }
                        if (index >= 0) series[index] = source.copy(pinned = !source.pinned)
                        persist()
                    },
                    onEdit = { renaming = source },
                    onNumber = {},
                    onDelete = {
                        series.removeAll { it.url == source.url }
                        persist()
                    },
                )
            }
        }
    }
}

@Composable
internal fun NovelDownloadPage(title: String, done: Int, total: Int, onCancel: () -> Unit) {
    val progress by animateFloatAsState(
        if (total > 0) done.toFloat() / total else 0f,
        spring(stiffness = Spring.StiffnessLow),
        label = "novelProgress",
    )
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(180.dp), strokeWidth = 12.dp)
            Text("${(progress * 100).toInt()} %", style = MaterialTheme.typography.displaySmall)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 3)
        Text("$done / $total", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FilledTonalButton(onClick = onCancel) { Text(stringResource(R.string.web_import_cancel)) }
    }
}
