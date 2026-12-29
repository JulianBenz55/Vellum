/*
 * JustReadMe - modifications to Episteme Reader.
 * Copyright (C) 2026 Mulka
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.aryan.reader.ranobe

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aryan.reader.R
import com.aryan.reader.animationsDisabled
import com.aryan.reader.data.RecentFileItem
import com.aryan.reader.designsystem.VellumFloatingOrb
import com.aryan.reader.designsystem.VellumFullscreenPage
import java.text.DateFormat
import java.util.Date
import java.util.Locale

// The send overview: what is waiting, what arrived and what failed.

/** The outbox as state; follows every change the worker writes. */
@Composable
private fun rememberOutbox(): List<OutboxEntry> {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(RanobeOutbox.all(context)) }
    DisposableEffect(Unit) {
        val prefs = RanobeOutbox.prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> entries = RanobeOutbox.all(context) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        entries = RanobeOutbox.all(context)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return entries
}

@Composable
private fun stateColors(state: SendState): Pair<Color, Color> = with(MaterialTheme.colorScheme) {
    when (state) {
        SendState.WAITING -> secondaryContainer to onSecondaryContainer
        SendState.SENT -> primaryContainer to onPrimaryContainer
        SendState.FAILED -> errorContainer to onErrorContainer
    }
}

@Composable
private fun stateLabel(state: SendState) = stringResource(
    when (state) {
        SendState.WAITING -> R.string.ranobe_send_waiting
        SendState.SENT -> R.string.ranobe_send_sent
        SendState.FAILED -> R.string.ranobe_send_failed
    },
)

/** Round state symbol: spinning arrows, a check that draws itself, or a shaking warning. */
@Composable
private fun StateOrb(state: SendState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val calm = remember { animationsDisabled(context) }
    val (container, content) = stateColors(state)
    val color by animateColorAsState(container, tween(400), label = "orbColor")
    Surface(shape = CircleShape, color = color, contentColor = content, modifier = modifier.size(44.dp)) {
        AnimatedContent(
            targetState = state,
            transitionSpec = {
                (scaleIn(spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), initialScale = 0.3f) + fadeIn()) togetherWith
                    (scaleOut(targetScale = 0.3f) + fadeOut())
            },
            contentAlignment = Alignment.Center,
            label = "orbState",
        ) { current ->
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                when (current) {
                    SendState.WAITING -> {
                        val angle = if (calm) 0f else {
                            val spin by rememberInfiniteTransition(label = "spin").animateFloat(
                                0f, 360f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "angle",
                            )
                            spin
                        }
                        Icon(Icons.Default.Refresh, null, Modifier.graphicsLayer { rotationZ = angle })
                    }
                    SendState.SENT -> DrawnCheck(content, calm)
                    SendState.FAILED -> {
                        val shake = remember { Animatable(0f) }
                        LaunchedEffect(Unit) {
                            if (!calm) shake.animateTo(
                                0f,
                                keyframes {
                                    durationMillis = 500
                                    -6f at 80
                                    6f at 180
                                    -4f at 280
                                    3f at 380
                                },
                            )
                        }
                        Icon(Icons.Default.Warning, null, Modifier.graphicsLayer { translationX = shake.value.dp.toPx() })
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawnCheck(color: Color, calm: Boolean) {
    val progress = remember { Animatable(if (calm) 1f else 0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(550, delayMillis = 120)) }
    Canvas(Modifier.size(24.dp)) {
        val path = Path().apply {
            moveTo(size.width * 0.16f, size.height * 0.54f)
            lineTo(size.width * 0.40f, size.height * 0.77f)
            lineTo(size.width * 0.86f, size.height * 0.28f)
        }
        val measure = PathMeasure().apply { setPath(path, false) }
        val part = Path()
        measure.getSegment(0f, measure.length * progress.value, part, true)
        drawPath(part, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** One bar for all lines; the three parts grow and shrink as entries move on. */
@Composable
private fun ShareBar(waiting: Int, sent: Int, failed: Int) {
    val total = (waiting + sent + failed).coerceAtLeast(1).toFloat()
    val motion = spring<Float>(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow)
    val sentShare by animateFloatAsState(sent / total, motion, label = "sentShare")
    val waitingShare by animateFloatAsState(waiting / total, motion, label = "waitingShare")
    val failedShare by animateFloatAsState(failed / total, motion, label = "failedShare")
    val scheme = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val radius = CornerRadius(size.height / 2)
        val gap = 3.dp.toPx()
        drawRoundRect(scheme.surfaceContainerHighest, cornerRadius = radius)
        var x = 0f
        listOf(sentShare to scheme.primary, waitingShare to scheme.tertiary, failedShare to scheme.error).forEach { (share, color) ->
            val width = size.width * share.coerceIn(0f, 1f)
            if (width > gap) drawRoundRect(color, Offset(x, 0f), Size(width - gap, size.height), radius)
            x += width
        }
    }
}

/** Big number that also filters the list; the chosen one turns from rounded to nearly square. */
@Composable
private fun CountTile(state: SendState, count: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val (container, content) = stateColors(state)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bouncy = spring<Float>(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)
    val scale by animateFloatAsState(if (pressed) 0.93f else 1f, bouncy, label = "tilePress")
    val corner by animateDpAsState(if (selected) 14.dp else 32.dp, spring(0.6f, Spring.StiffnessMediumLow), label = "tileCorner")
    val color by animateColorAsState(if (selected) container else MaterialTheme.colorScheme.surfaceContainerHigh, label = "tileColor")
    Surface(
        selected = selected,
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
        color = color,
        contentColor = if (selected) content else MaterialTheme.colorScheme.onSurface,
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Column(Modifier.padding(vertical = 16.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedContent(
                targetState = count,
                transitionSpec = {
                    val up = targetState > initialState
                    (slideInVertically { if (up) it else -it } + fadeIn()) togetherWith (slideOutVertically { if (up) -it else it } + fadeOut())
                },
                label = "count",
            ) { Text("$it", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold) }
            Text(stateLabel(state), style = MaterialTheme.typography.labelMedium, maxLines = 2, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun entrySubtitle(entry: OutboxEntry): String = when {
    entry.isSeries -> stringResource(R.string.ranobe_send_series_entry)
    entry.number != null -> "${entry.series} · " + stringResource(R.string.ranobe_send_volume, entry.number)
    else -> entry.series
}

/** What the site accepted: status, rating, note. */
@Composable
private fun SentDetails(entry: OutboxEntry) {
    val status = entry.sentStatus ?: return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            stringResource(if (status == "Finished") R.string.ranobe_status_finished_site else R.string.ranobe_status_reading_site),
            style = MaterialTheme.typography.labelLarge,
        )
        entry.sentVolumesRead?.let { Text(stringResource(R.string.ranobe_send_read_count, it), style = MaterialTheme.typography.bodySmall) }
        entry.sentScore?.let {
            val score = if (it % 1.0 == 0.0) "${it.toInt()}" else String.format(Locale.getDefault(), "%.1f", it)
            Text(stringResource(R.string.ranobe_send_score, score), style = MaterialTheme.typography.bodySmall)
        }
        Text(
            entry.sentNote?.let { stringResource(R.string.ranobe_send_note, it) } ?: stringResource(R.string.ranobe_send_no_note),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EntryCard(entry: OutboxEntry, modifier: Modifier) {
    val context = LocalContext.current
    var open by rememberSaveable(entry.key) { mutableStateOf(false) }
    Surface(
        onClick = { open = !open },
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.animateContentSize(spring(0.75f, Spring.StiffnessMediumLow)).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateOrb(entry.state)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(entry.title.ifBlank { entry.series }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(entrySubtitle(entry), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        stateLabel(entry.state) + " · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.at)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            entry.error?.let {
                Text(
                    it,
                    Modifier.padding(top = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (entry.state == SendState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AnimatedVisibility(open && entry.sentStatus != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                Box(Modifier.padding(top = 10.dp, start = 58.dp)) { SentDetails(entry) }
            }
            if (entry.state == SendState.FAILED || open) {
                FilledTonalButton({ RanobeAutoSync.retry(context, entry.key) }, Modifier.align(Alignment.End).padding(top = 8.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ranobe_send_again))
                }
            }
        }
    }
}

@Composable
private fun RanobeSendStatusPage(series: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val entries = rememberOutbox().filter { series == null || it.series == series }
    var filter by rememberSaveable { mutableStateOf<SendState?>(null) }
    val counts = SendState.entries.associateWith { state -> entries.count { it.state == state } }
    val shown = entries.filter { filter == null || it.state == filter }
        .sortedWith(compareBy<OutboxEntry> { if (it.state == SendState.FAILED) 0 else if (it.state == SendState.WAITING) 1 else 2 }.thenByDescending { it.at })

    VellumFullscreenPage(stringResource(R.string.ranobe_send_title), onDismiss) {
        item(key = "summary") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SendState.entries.forEach { state ->
                        CountTile(state, counts.getValue(state), filter == state, Modifier.weight(1f)) {
                            filter = if (filter == state) null else state
                        }
                    }
                }
                ShareBar(counts.getValue(SendState.WAITING), counts.getValue(SendState.SENT), counts.getValue(SendState.FAILED))
                AnimatedVisibility(entries.isNotEmpty() && counts[SendState.SENT] == entries.size) {
                    Text(stringResource(R.string.ranobe_send_all_done), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item(key = "retryAll") {
            AnimatedVisibility((counts[SendState.FAILED] ?: 0) > 1, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                Button({ RanobeAutoSync.retry(context) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.ranobe_send_again_all)) }
            }
        }
        items(shown, key = { it.key }) { EntryCard(it, Modifier.animateItem()) }
        if (entries.isEmpty()) item(key = "empty") {
            Column(Modifier.fillMaxWidth().padding(top = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                VellumFloatingOrb(Icons.AutoMirrored.Filled.Send)
                Text(stringResource(R.string.ranobe_send_empty_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.ranobe_send_empty_message), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Entry point in the series settings ([series] set) and on the account page (everything). */
@Composable
internal fun RanobeSendOverviewCard(series: String?) {
    val entries = rememberOutbox().filter { series == null || it.series == series }
    var open by rememberSaveable { mutableStateOf(false) }
    val state = when {
        entries.any { it.state == SendState.FAILED } -> SendState.FAILED
        entries.any { it.state == SendState.WAITING } -> SendState.WAITING
        else -> SendState.SENT
    }
    Surface(onClick = { open = true }, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            StateOrb(state)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ranobe_send_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(
                        R.string.ranobe_send_summary,
                        entries.count { it.state == SendState.WAITING },
                        entries.count { it.state == SendState.SENT },
                        entries.count { it.state == SendState.FAILED },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Default.ChevronRight, null)
        }
    }
    if (open) RanobeSendStatusPage(series) { open = false }
}

/** Under the reviews of a book: did this volume arrive, and if not, why. Hidden without a RanobeDB token. */
@Composable
internal fun RanobeBookSendStatus(book: RecentFileItem) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ranobedb", Context.MODE_PRIVATE) }
    val series = book.seriesName?.trim().orEmpty()
    if (series.isEmpty() || prefs.getString("token", "").isNullOrBlank()) return
    val entry = rememberOutbox().firstOrNull { it.key == book.bookId }
    var open by rememberSaveable { mutableStateOf(false) }
    val linked = prefs.getInt("series:$series", 0) != 0
    val auto = prefs.getBoolean("auto:$series", false)

    Column(Modifier.fillMaxWidth().padding(top = 8.dp).animateContentSize(spring(0.7f, Spring.StiffnessMediumLow))) {
        if (entry != null) {
            Surface(onClick = { open = true }, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StateOrb(entry.state, Modifier.graphicsLayer { scaleX = 0.8f; scaleY = 0.8f })
                    Spacer(Modifier.width(6.dp))
                    Text("RanobeDB · " + stateLabel(entry.state), style = MaterialTheme.typography.labelLarge)
                }
            }
        } else {
            val text = when {
                !linked -> R.string.ranobe_send_not_linked
                !auto -> R.string.ranobe_send_auto_off
                else -> R.string.ranobe_send_never
            }
            Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (linked && (entry == null || entry.state == SendState.SENT)) {
            AssistChip(
                onClick = { RanobeAutoSync.syncSeries(context, series, listOf(book)) },
                label = { Text(stringResource(R.string.ranobe_send_now)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(18.dp)) },
            )
        }
    }
    if (open) RanobeSendStatusPage(series) { open = false }
}
