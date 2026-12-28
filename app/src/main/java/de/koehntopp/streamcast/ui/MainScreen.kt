package de.koehntopp.streamcast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import de.koehntopp.streamcast.R
import de.koehntopp.streamcast.chapter.ChapterNav
import de.koehntopp.streamcast.data.Chapter
import de.koehntopp.streamcast.data.EpisodeState
import de.koehntopp.streamcast.player.PlayerUiState
import java.util.Locale

/**
 * The one and only screen (ADR 0001): episode list, persistent player bar,
 * and every dialog hung off it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onImportOpml: () -> Unit,
    onExportOpml: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            LibraryTopBar(
                state = state,
                onAdd = viewModel::openAddDialog,
                onImport = onImportOpml,
                onExport = onExportOpml,
                onTheme = viewModel::openThemeDialog,
                onClearFilter = { viewModel.setFilter(null) },
            )
        },
        bottomBar = {
            // The player is always visible, even when nothing is playing
            // (device feedback): controls stay disabled until connected.
            PlayerBar(state, viewModel)
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        if (state.rows.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.empty_library),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(32.dp),
                )
            }
        } else {
            val listState = rememberLazyListState()
            val (finished, open) = remember(state.rows) {
                state.rows.partition { it.episode.section == ListSection.FINISHED }
            }
            val moreTapped = remember { mutableStateOf(false) }
            KeepScrollPosition(listState, open, finished, state.moreCount > 0, moreTapped)
            val episodeItems: LazyListScope.(List<EpisodeRow>) -> Unit = { rows ->
                items(rows, key = { it.episode.id }) { row ->
                    EpisodeRow(
                        row = row,
                        isCurrent = state.nowPlaying?.id == row.episode.id,
                        isPlaying = state.player.isPlaying,
                        onPlay = { viewModel.playEpisode(row) },
                        onOpenInfo = { viewModel.openEpisodeInfo(row.episode.id) },
                        onLongPress = { viewModel.openEpisodeMenu(row.episode.id) },
                    )
                }
            }
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    episodeItems(open)
                    // Before the finished ones, where the older episodes will appear.
                    if (state.moreCount > 0) {
                        item(key = MORE_KEY) {
                            FilledTonalButton(
                                onClick = {
                                    moreTapped.value = true
                                    viewModel.showMore()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                                    .height(56.dp),
                            ) {
                                Text(stringResource(R.string.more_episodes, state.moreCount))
                            }
                        }
                    }
                    episodeItems(finished)
                }
            }
        }
    }

    when (val dialog = state.dialog) {
        is MainDialog.AddPodcast -> AddPodcastDialog(state, viewModel)
        is MainDialog.Importing -> ImportingDialog(
            message = state.importProgress ?: stringResource(R.string.importing),
            onCancel = viewModel::cancelImport,
        )

        is MainDialog.ImportSelect -> ImportSelectDialog(
            candidates = dialog.candidates,
            onConfirm = viewModel::confirmImport,
            onDismiss = viewModel::closeDialog,
        )

        is MainDialog.Theme -> ThemeDialog(
            current = state.themeMode,
            onSelect = viewModel::setThemeMode,
            onDismiss = viewModel::closeDialog,
        )

        is MainDialog.UnsubscribeConfirm -> UnsubscribeConfirmDialog(
            podcast = dialog.podcast,
            episodeCount = dialog.episodeCount,
            onConfirm = viewModel::confirmUnsubscribe,
            onDismiss = viewModel::closeDialog,
        )

        is MainDialog.EpisodeMenu -> EpisodeMenuDialog(
            state = state,
            episodeId = dialog.episode.id,
            viewModel = viewModel,
        )

        is MainDialog.EpisodeInfo -> EpisodeInfoDialog(
            row = dialog.row,
            onToggleStar = { viewModel.toggleStar(dialog.row.episode.id) },
            onDismiss = viewModel::closeDialog,
        )

        MainDialog.None -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryTopBar(
    state: MainUiState,
    onAdd: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onTheme: () -> Unit,
    onClearFilter: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            Text(
                text = state.filterTitle ?: stringResource(R.string.app_name),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        actions = {
            if (state.filterFeedUrl != null) {
                IconButton(onClick = onClearFilter) {
                    Icon(Icons.Filled.Close, stringResource(R.string.clear_filter))
                }
            }
            IconButton(onClick = onAdd) {
                Icon(Icons.Filled.Add, stringResource(R.string.add_podcast))
            }
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.import_opml)) },
                    onClick = { menuOpen = false; onImport() },
                    leadingIcon = { Icon(Icons.Filled.FileDownload, null) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.export_opml)) },
                    onClick = { menuOpen = false; onExport() },
                    leadingIcon = { Icon(Icons.Filled.FileUpload, null) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.theme)) },
                    onClick = { menuOpen = false; onTheme() },
                    leadingIcon = { Icon(Icons.Filled.Palette, null) },
                )
            }
        },
    )
}

/**
 * A LazyColumn follows its first visible item when that item moves. Stay put
 * instead when the item changed sections (finished, starred), after "More…"
 * (the item may be an old episode that is always listed, and end up below
 * everything added), and at the very top, where new episodes should come into
 * view. When the item is gone because the list went back to 4 weeks, the first
 * visible one that remains, such as the episode just started, keeps its place
 * on the screen.
 */
@Composable
private fun KeepScrollPosition(
    listState: LazyListState,
    open: List<EpisodeRow>,
    finished: List<EpisodeRow>,
    hasMore: Boolean,
    moreTapped: MutableState<Boolean>,
) {
    // Item keys in list order, each with its section.
    val sections = remember(open, finished, hasMore) {
        buildMap<Any, ListSection?> {
            open.forEach { put(it.episode.id, it.episode.section) }
            if (hasMore) put(MORE_KEY, null)
            finished.forEach { put(it.episode.id, it.episode.section) }
        }
    }
    val keys = remember(sections) { sections.keys.toList() }
    val previous = remember { PreviousSections(sections) }
    SideEffect {
        val before = previous.value
        previous.value = sections
        val index = listState.firstVisibleItemIndex
        val offset = listState.firstVisibleItemScrollOffset
        val firstKey = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key
        if (firstKey == null || keys.getOrNull(index) == firstKey) return@SideEffect
        val stay = moreTapped.value ||
            firstKey == MORE_KEY ||
            (firstKey in sections && before[firstKey] != sections[firstKey]) ||
            (index == 0 && offset == 0)
        if (stay) {
            listState.requestScrollToItem(index, offset)
        } else if (firstKey !in sections) {
            listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key in sections }?.let {
                listState.requestScrollToItem(keys.indexOf(it.key), -it.offset)
            }
        }
    }
    // Runs after the SideEffect above: the tap applies to one change only.
    LaunchedEffect(keys) { moreTapped.value = false }
}

/** Plain holder: changing it must not trigger a recomposition. */
private class PreviousSections(var value: Map<Any, ListSection?>)

private const val MORE_KEY = "more"

@Composable
private fun EpisodeRow(
    row: EpisodeRow,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onOpenInfo: () -> Unit,
    onLongPress: () -> Unit,
) {
    val episode = row.episode
    // Fixed footprint for cover and play button on every row, so played and
    // unplayed episodes look identical apart from the progress strip (device
    // feedback; ADR 0001).
    val artSize = 64.dp
    // Unplayed stands out, finished steps back, started is in between. The
    // loaded episode is never greyed out, or it would be hard to read on its
    // highlight.
    val greyedOut = episode.section == ListSection.FINISHED && !isCurrent
    val finishedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    val stateText = when {
        episode.state == EpisodeState.LISTENED ->
            stringResource(R.string.listened)

        episode.positionMs > 0 ->
            stringResource(R.string.played_time, TimeUtil.formatMs(episode.positionMs))

        else -> null
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isCurrent) playingBackground() else Color.Transparent)
            .semantics { selected = isCurrent }
            .combinedClickable(
                onClickLabel = stringResource(R.string.show_info),
                onClick = onOpenInfo,
                onLongClick = onLongPress,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(
                url = episode.artworkUrl ?: row.podcast.artworkUrl,
                modifier = Modifier.size(artSize),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (episode.starred) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = stringResource(R.string.starred),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .size(20.dp),
                        )
                    }
                    Text(
                        text = episode.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (episode.state == EpisodeState.NEW) FontWeight.Bold else null,
                        color = if (greyedOut) finishedColor else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = listOfNotNull(
                        stateText,
                        TimeUtil.formatDateCompact(episode.publishedAt).takeIf { it.isNotEmpty() },
                        TimeUtil.formatDurationShort(episode.durationMs).takeIf { it.isNotEmpty() },
                        row.podcast.title,
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (greyedOut) {
                        finishedColor
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            // Round like the player's button, as wide as the cover (device
            // feedback; ADR 0001).
            FilledIconButton(
                onClick = onPlay,
                modifier = Modifier.size(artSize),
            ) {
                Icon(
                    imageVector = if (isCurrent && isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(
                        if (isCurrent && isPlaying) R.string.pause else R.string.play,
                    ),
                    modifier = Modifier.fillMaxSize(0.5f),
                )
            }
        }
        // Progress strip below every item, spanning from the cover's left
        // corner to the button's right corner — not literally edge to edge
        // (device feedback).
        LinearProgressIndicator(
            progress = { TimeUtil.progressFraction(episode) },
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .height(4.dp),
        )
    }
}

@Composable
private fun Cover(url: String?, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxSize(0.4f),
        )
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerBar(state: MainUiState, viewModel: MainViewModel) {
    val player = state.player
    val chapters = state.chapters
    val backTarget = ChapterNav.backTarget(chapters, player.positionMs)
    val nextTarget = ChapterNav.nextTarget(chapters, player.positionMs)

    Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Column(
            // Inside the Surface, so its colour still reaches the screen edge.
            modifier = Modifier
                .windowInsetsPadding(
                    WindowInsets.systemBars.union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                )
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            // Only chapters here: the list already marks the playing episode.
            if (chapters.isNotEmpty()) {
                ChapterPicker(
                    chapters = chapters,
                    currentIndex = state.currentChapterIndex,
                    onSelect = viewModel::selectChapter,
                )
                Spacer(Modifier.height(2.dp))
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = TimeUtil.formatMs(player.positionMs),
                    style = MaterialTheme.typography.labelSmall,
                )
                SeekBarWithBubble(
                    positionMs = player.positionMs,
                    durationMs = player.durationMs,
                    enabled = player.durationMs > 0,
                    onSeek = viewModel::seekTo,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                )
                Text(
                    text = if (player.durationMs > 0) {
                        "-" + TimeUtil.formatMs(player.durationMs - player.positionMs)
                    } else {
                        ""
                    },
                    style = MaterialTheme.typography.labelSmall,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Skip buttons stay active without chapters (ADR 0001).
                IconButton(onClick = { viewModel.skip(-30_000) }, enabled = player.isConnected) {
                    Icon(Icons.Filled.Replay30, stringResource(R.string.skip_back_30))
                }
                IconButton(
                    onClick = viewModel::chapterBack,
                    enabled = backTarget != null,
                ) {
                    Icon(Icons.Filled.SkipPrevious, stringResource(R.string.chapter_back))
                }
                FilledIconButton(
                    onClick = viewModel::playPause,
                    enabled = player.isConnected,
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        imageVector = if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(
                            if (player.isPlaying) R.string.pause else R.string.play,
                        ),
                        modifier = Modifier.size(28.dp),
                    )
                }
                IconButton(
                    onClick = viewModel::chapterForward,
                    enabled = nextTarget != null,
                ) {
                    Icon(Icons.Filled.SkipNext, stringResource(R.string.chapter_forward))
                }
                IconButton(onClick = { viewModel.skip(30_000) }, enabled = player.isConnected) {
                    Icon(Icons.Filled.Forward30, stringResource(R.string.skip_forward_30))
                }
            }
        }
    }
}

/** Current chapter across the full width; opens the chapter list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChapterPicker(
    chapters: List<Chapter>,
    currentIndex: Int,
    onSelect: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = chapters.getOrNull(currentIndex)?.title?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.chapters),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = stringResource(R.string.chapters),
            )
        }
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            chapters.forEachIndexed { index, chapter ->
                val isCurrent = index == currentIndex
                DropdownMenuItem(
                    text = {
                        Text(
                            chapter.title.ifBlank {
                                String.format(Locale.US, "Chapter %d", index + 1)
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(index)
                    },
                    trailingIcon = {
                        Text(
                            TimeUtil.formatMs(chapter.startMs),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    modifier = Modifier
                        .background(if (isCurrent) playingBackground() else Color.Transparent)
                        .semantics { selected = isCurrent },
                )
            }
        }
    }
}

/** Marks what is playing, in the episode list and in the chapter list. */
@Composable
private fun playingBackground(): Color = MaterialTheme.colorScheme.primaryContainer

/**
 * Draggable seek position; while dragging, a time bubble follows the thumb
 * (ADR 0001).
 */
@Composable
private fun SeekBarWithBubble(
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val baseFraction =
        if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val shown = dragFraction ?: baseFraction

    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        Slider(
            value = shown,
            onValueChange = { fraction -> if (enabled) dragFraction = fraction },
            onValueChangeFinished = {
                dragFraction?.let { onSeek(TimeUtil.seekFractionToMs(it, durationMs)) }
                dragFraction = null
            },
            valueRange = 0f..1f,
            enabled = enabled,
        )
        dragFraction?.let { fraction ->
            val density = LocalDensity.current
            val bubbleHalf = with(density) { 32.dp.toPx() }
            // Keep the bubble inside the track: its centre follows the thumb,
            // clamped half a bubble width from either edge.
            val centerX = (fraction * width).coerceIn(bubbleHalf, width - bubbleHalf)
            val xPx = centerX - width / 2f
            Surface(
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(x = with(density) { xPx.toDp() }, y = (-14).dp),
            ) {
                Text(
                    text = TimeUtil.formatMs(TimeUtil.seekFractionToMs(fraction, durationMs)),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}