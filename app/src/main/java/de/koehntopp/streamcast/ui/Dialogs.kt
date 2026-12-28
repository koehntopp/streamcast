package de.koehntopp.streamcast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import de.koehntopp.streamcast.R
import de.koehntopp.streamcast.data.Availability
import de.koehntopp.streamcast.data.Podcast
import de.koehntopp.streamcast.settings.ThemeMode

/** Search field that also accepts a pasted feed URL (ADR 0004). */
@Composable
fun AddPodcastDialog(state: MainUiState, viewModel: MainViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::closeDialog,
        title = { Text(stringResource(R.string.add_podcast)) },
        text = {
            Column {
                OutlinedTextField(
                    value = state.addQuery,
                    onValueChange = viewModel::onQueryChange,
                    label = { Text(stringResource(R.string.search_or_paste_url)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.addBusy) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                    )
                }
                state.addError?.let { error ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (state.addResults.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(state.addResults, key = { it.feedUrl }) { result ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.subscribeToUrl(result.feedUrl) }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = result.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = result.author,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(Icons.Filled.Add, contentDescription = null)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = viewModel::closeDialog) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

/**
 * OPML import step 2: every feed was checked for availability; duplicates and
 * broken feeds are shown disabled (ADR 0004).
 */
@Composable
fun ImportSelectDialog(
    candidates: List<ImportCandidate>,
    onConfirm: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val selectableUrls = candidates.filter { it.selectable }.map { it.feedUrl }
    var selected by remember { mutableStateOf(selectableUrls.toSet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_subscriptions)) },
        text = {
            Column {
                TextButton(
                    onClick = {
                        selected =
                            if (selected.size == selectableUrls.size) emptySet()
                            else selectableUrls.toSet()
                    },
                ) {
                    Text(
                        stringResource(
                            if (selected.size == selectableUrls.size) R.string.deselect_all
                            else R.string.select_all,
                        ),
                    )
                }
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(candidates, key = { it.feedUrl }) { candidate ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = candidate.selectable) {
                                    selected = if (candidate.feedUrl in selected) {
                                        selected - candidate.feedUrl
                                    } else {
                                        selected + candidate.feedUrl
                                    }
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = candidate.feedUrl in selected,
                                onCheckedChange = null,
                                enabled = candidate.selectable,
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 4.dp),
                            ) {
                                Text(
                                    text = candidate.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (candidate.selectable) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                Text(
                                    text = when (val availability = candidate.availability) {
                                        Availability.AlreadySubscribed ->
                                            stringResource(R.string.already_subscribed)

                                        is Availability.Unavailable ->
                                            stringResource(R.string.unavailable, availability.reason)

                                        Availability.Available -> candidate.feedUrl
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selected.toList()) },
                enabled = selected.isNotEmpty(),
            ) {
                Text(stringResource(R.string.import_count, selected.size))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
fun ImportingDialog(message: String, onCancel: () -> Unit) {
    AlertDialog(
        // Back cancels; a stray tap outside does not.
        onDismissRequest = onCancel,
        properties = DialogProperties(dismissOnClickOutside = false),
        confirmButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel))
            }
        },
        text = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                Text(message)
            }
        },
    )
}

@Composable
fun ThemeDialog(
    current: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.theme)) },
        text = {
            Column {
                ThemeMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(mode) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = current == mode, onClick = null)
                        Text(
                            text = stringResource(mode.labelRes()),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.AUTO -> R.string.theme_auto
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}

@Composable
fun UnsubscribeConfirmDialog(
    podcast: Podcast,
    episodeCount: Int,
    onConfirm: (Podcast) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.unsubscribe_confirm_title, podcast.title))
        },
        text = {
            Text(stringResource(R.string.unsubscribe_confirm_body, episodeCount))
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(podcast) },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text(stringResource(R.string.unsubscribe))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

/** Play button and full episode text, opened by tapping a row (ADR 0001). */
@Composable
fun EpisodeInfoDialog(
    row: EpisodeRow,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onToggleStar: () -> Unit,
    onDismiss: () -> Unit,
) {
    val episode = row.episode
    val linkStyle = SpanStyle(
        color = MaterialTheme.colorScheme.primary,
        textDecoration = TextDecoration.Underline,
    )
    val notes = remember(episode.description, linkStyle) {
        episode.description?.takeIf { it.isNotBlank() }?.let {
            AnnotatedString.fromHtml(ShowNotes.toHtml(it), TextLinkStyles(linkStyle))
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row {
                Text(
                    text = episode.title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onToggleStar) {
                    Icon(
                        imageVector = if (episode.starred) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = stringResource(
                            if (episode.starred) R.string.unstar else R.string.star,
                        ),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        text = {
            Column {
                Text(
                    text = listOf(
                        row.podcast.title,
                        TimeUtil.formatDateCompact(episode.publishedAt),
                        TimeUtil.formatDurationShort(episode.durationMs),
                    ).filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                // Stays a small window; long texts scroll.
                Text(
                    text = notes ?: AnnotatedString(stringResource(R.string.no_description)),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
        },
        // Below the scrolling text, so the play button is always in reach.
        confirmButton = {
            Box(Modifier.fillMaxWidth()) {
                FilledIconButton(
                    onClick = onPlay,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(72.dp),
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(
                            if (isPlaying) R.string.pause else R.string.play,
                        ),
                        modifier = Modifier.size(36.dp),
                    )
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterEnd)) {
                    Text(stringResource(R.string.close))
                }
            }
        },
    )
}

/** Long-press menu on an episode row (ADR 0001). */
@Composable
fun EpisodeMenuDialog(
    state: MainUiState,
    episodeId: String,
    viewModel: MainViewModel,
) {
    val row = state.rows.firstOrNull { it.episode.id == episodeId }
    val podcast = row?.podcast
    val filtering = podcast != null && state.filterFeedUrl == podcast.feedUrl

    AlertDialog(
        onDismissRequest = viewModel::closeDialog,
        text = {
            Column {
                if (row != null) {
                    MenuAction(
                        stringResource(if (row.episode.starred) R.string.unstar else R.string.star),
                    ) {
                        viewModel.toggleStar(episodeId)
                    }
                }
                MenuAction(stringResource(R.string.mark_listened)) {
                    viewModel.markListened(episodeId)
                }
                MenuAction(stringResource(R.string.mark_new)) {
                    viewModel.markNew(episodeId)
                }
                if (podcast != null) {
                    val filterLabel = if (filtering) {
                        stringResource(R.string.clear_filter)
                    } else {
                        stringResource(R.string.show_only, podcast.title)
                    }
                    MenuAction(filterLabel) {
                        viewModel.setFilter(if (filtering) null else podcast.feedUrl)
                    }
                    MenuAction(stringResource(R.string.unsubscribe), destructive = true) {
                        viewModel.requestUnsubscribe(podcast)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::closeDialog) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

@Composable
private fun MenuAction(
    text: String,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = if (destructive) {
            ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
            )
        } else {
            ButtonDefaults.textButtonColors()
        },
    ) {
        Text(text, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Start)
    }
}