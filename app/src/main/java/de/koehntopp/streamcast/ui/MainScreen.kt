package de.koehntopp.streamcast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.sp
import de.koehntopp.streamcast.ui.theme.LocalStreamCastTones
import de.koehntopp.streamcast.ui.theme.StreamCastTones
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape
import dev.chrisbanes.haze.glass.GlassDefaults
import dev.chrisbanes.haze.glass.GlassOptics
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.alpha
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
import de.koehntopp.streamcast.data.EpisodeState
import de.koehntopp.streamcast.ui.theme.AmberDark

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
    onImportLibrary: () -> Unit,
    onExportLibrary: () -> Unit,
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
                onImportLibrary = onImportLibrary,
                onExportLibrary = onExportLibrary,
                onTheme = viewModel::openThemeDialog,
                onClearFilter = { viewModel.setFilter(null) },
            )
        },
        // The player floats over the list instead of sitting below it, so the
        // list shows through its glass; it takes care of its own insets.
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        val hazeState = rememberHazeState()
        var playerHeightPx by remember { mutableIntStateOf(0) }
        val playerHeight = with(LocalDensity.current) { playerHeightPx.toDp() }
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .windowInsetsPadding(
                    WindowInsets.systemBars.union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Horizontal),
                ),
        ) {
            // What the player's glass blurs: the ground too, so the glass shows
            // even over an empty list.
            Box(
                Modifier
                    .fillMaxSize()
                    .hazeSource(hazeState)
                    .background(MaterialTheme.colorScheme.background),
            ) {
                if (state.rows.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = playerHeight),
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
                            .hazeSource(hazeState),
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            // Room below for the last card to scroll clear of the player.
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = 4.dp,
                                bottom = playerHeight + 12.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                        shape = ContinuousRoundedCornerShape(22.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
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

            // The player is always visible, even when nothing is playing
            // (device feedback): controls stay disabled until connected.
            PlayerBar(
                state = state,
                viewModel = viewModel,
                hazeState = hazeState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { playerHeightPx = it.height },
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = playerHeight),
            )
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
            isPlaying = state.player.isPlaying && state.nowPlaying?.id == dialog.row.episode.id,
            onPlay = { viewModel.playEpisode(dialog.row) },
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
    onImportLibrary: () -> Unit,
    onExportLibrary: () -> Unit,
    onTheme: () -> Unit,
    onClearFilter: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            Text(
                text = state.filterTitle ?: stringResource(R.string.app_name),
                // A show name can be long: smaller than the app name.
                fontSize = if (state.filterTitle != null) 24.sp else 32.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.background,
        ),
        actions = {
            if (state.filterFeedUrl != null) {
                RoundIconButton(onClick = onClearFilter) {
                    Icon(Icons.Filled.Close, stringResource(R.string.clear_filter))
                }
            }
            RoundIconButton(onClick = onAdd) {
                Icon(Icons.Filled.Add, stringResource(R.string.add_podcast))
            }
            RoundIconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options))
            }
            Spacer(Modifier.width(8.dp))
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
                    text = { Text(stringResource(R.string.import_library)) },
                    onClick = { menuOpen = false; onImportLibrary() },
                    leadingIcon = { Icon(Icons.Filled.FileDownload, null) },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.export_library)) },
                    onClick = { menuOpen = false; onExportLibrary() },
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

/** A 48dp round button on a card-coloured disc, for the top bar. */
@Composable
private fun RoundIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    val tones = LocalStreamCastTones.current
    OutlinedIconButton(
        onClick = onClick,
        colors = IconButtonDefaults.outlinedIconButtonColors(
            containerColor = tones.card.copy(alpha = 0.8f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = BorderStroke(1.dp, tones.hairline),
        modifier = Modifier
            .padding(start = 8.dp)
            .size(48.dp),
        content = content,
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
    onOpenInfo: () -> Unit,
    onLongPress: () -> Unit,
) {
    val episode = row.episode
    // Unplayed stands out, finished steps back, started is in between. The
    // loaded episode is never greyed out, or it would be hard to read on its
    // highlight.
    val greyedOut = episode.section == ListSection.FINISHED && !isCurrent
    val finishedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    val tones = LocalStreamCastTones.current
    val shape = ContinuousRoundedCornerShape(22.dp)
    val finished = episode.state == EpisodeState.LISTENED
    val started = !finished && episode.positionMs > 0
    val duration = TimeUtil.formatDurationShort(episode.durationMs)
    val timeText = when {
        finished -> stringResource(R.string.listened)
        started && episode.durationMs > 0 ->
            stringResource(R.string.time_left, TimeUtil.formatTimeLeft(episode))
        started -> stringResource(R.string.played_time, TimeUtil.formatMs(episode.positionMs))
        else -> null
    }
    // Each episode is a card of its own (device feedback, 2027-01-01). The
    // playing one is amber with an outline, finished ones sink into the ground.
    val (cardColor, outline, elevation) = when {
        isCurrent -> Triple(tones.playingCard, BorderStroke(1.5.dp, tones.playingOutline), 8.dp)
        greyedOut -> Triple(tones.card.copy(alpha = 0.35f), BorderStroke(0.5.dp, tones.hairline), 0.dp)
        else -> Triple(tones.card, BorderStroke(0.5.dp, tones.hairline), 3.dp)
    }
    val shadowColor = if (isCurrent) MaterialTheme.colorScheme.primary else tones.shadow
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = shadowColor.copy(alpha = 0.12f),
                spotColor = shadowColor.copy(alpha = 0.2f),
            )
            .clip(shape)
            .background(cardColor)
            .border(outline, shape)
            .semantics { selected = isCurrent }
            .combinedClickable(
                onClickLabel = stringResource(R.string.show_info),
                onClick = onOpenInfo,
                onLongClick = onLongPress,
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(
            url = episode.artworkUrl ?: row.podcast.artworkUrl,
            // Only started episodes have a bar, so they stand out (ADR 0001).
            progress = if (started) TimeUtil.progressFraction(episode) else 0f,
            modifier = Modifier
                .size(64.dp)
                .alpha(if (greyedOut) 0.5f else 1f),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row {
                if (episode.starred) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = stringResource(R.string.starred),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(top = 2.dp, end = 4.dp)
                            .size(20.dp),
                    )
                }
                Text(
                    text = episode.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (episode.state == EpisodeState.NEW) FontWeight.Bold else null,
                    color = if (greyedOut) finishedColor else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = listOfNotNull(
                    timeText,
                    TimeUtil.formatDateCompact(episode.publishedAt).takeIf { it.isNotEmpty() },
                    duration.takeIf { it.isNotEmpty() && !started && !finished },
                    row.podcast.title,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = if (greyedOut) {
                    finishedColor
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Cover(url: String?, progress: Float, modifier: Modifier = Modifier) {
    val shape = ContinuousRoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            // Keeps white artwork from melting into a white card.
            .border(0.5.dp, LocalStreamCastTones.current.hairline, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            // Not a play arrow: tapping the cover opens the episode info.
            imageVector = Icons.Filled.Podcasts,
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
        if (progress > 0f) {
            // Dark track and light amber in both themes: they lie on the artwork,
            // not on the screen background.
            // A rounded bar inset from the cover's edges.
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f)),
            ) {
                Box(
                    Modifier
                        // Visible even when only just started.
                        .fillMaxWidth(progress.coerceAtLeast(0.08f))
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(AmberDark),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerBar(
    state: MainUiState,
    viewModel: MainViewModel,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
) {
    val player = state.player
    val chapters = state.chapters
    val backTarget = ChapterNav.backTarget(chapters, player.positionMs)
    val nextTarget = ChapterNav.nextTarget(chapters, player.positionMs)
    val tones = LocalStreamCastTones.current
    val glass = rememberPlayerGlass(tones)

    // A glass capsule floating above the list, which shows blurred through it.
    Box(
        modifier
            .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Bottom))
            .padding(start = 10.dp, end = 10.dp, bottom = 12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .hazeGlass(HazeInput.Sources(hazeState), style = glass)
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp),
        ) {
            // Only chapters here: the list already marks the playing episode.
            if (chapters.isNotEmpty()) {
                ChapterLine(
                    chapters = chapters,
                    currentIndex = state.currentChapterIndex,
                    positionMs = player.positionMs,
                    durationMs = player.durationMs,
                    onSelect = viewModel::selectChapter,
                )
                Spacer(Modifier.height(2.dp))
            }

            val timeStyle = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = TimeUtil.formatMs(player.positionMs),
                    style = timeStyle,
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
                    style = timeStyle,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Skip buttons stay active without chapters (ADR 0001).
                PlayerIconButton(
                    onClick = { viewModel.skip(-30_000) },
                    enabled = player.isConnected,
                    icon = Icons.Filled.Replay30,
                    label = stringResource(R.string.skip_back_30),
                )
                PlayerIconButton(
                    onClick = viewModel::chapterBack,
                    enabled = backTarget != null,
                    icon = Icons.Filled.SkipPrevious,
                    label = stringResource(R.string.chapter_back),
                )
                FilledIconButton(
                    onClick = viewModel::playPause,
                    enabled = player.isConnected,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(72.dp)
                        .shadow(
                            elevation = if (player.isConnected) 10.dp else 0.dp,
                            shape = CircleShape,
                            ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                            spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                        ),
                ) {
                    Icon(
                        imageVector = if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(
                            if (player.isPlaying) R.string.pause else R.string.play,
                        ),
                        modifier = Modifier.size(34.dp),
                    )
                }
                PlayerIconButton(
                    onClick = viewModel::chapterForward,
                    enabled = nextTarget != null,
                    icon = Icons.Filled.SkipNext,
                    label = stringResource(R.string.chapter_forward),
                )
                PlayerIconButton(
                    onClick = { viewModel.skip(30_000) },
                    enabled = player.isConnected,
                    icon = Icons.Filled.Forward30,
                    label = stringResource(R.string.skip_forward_30),
                )
            }
        }
    }
}

@Composable
private fun PlayerIconButton(
    onClick: () -> Unit,
    enabled: Boolean,
    icon: ImageVector,
    label: String,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(56.dp)) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(30.dp))
    }
}

/**
 * The player's glass. Haze picks light or dark glass from the system
 * setting; the app has its own theme switch, so both are written out here.
 */
@Composable
private fun rememberPlayerGlass(tones: StreamCastTones): GlassStyle = remember(tones) {
    GlassStyle.regular.then {
        shape(ContinuousRoundedCornerShape(34.dp))
        // Blurred enough that the titles underneath don't compete with the player.
        optics(GlassOptics.regular.copy(blurRadius = OpticalSizeValue.Fixed(48.dp)))
        tint(tones.glassTint)
        fallbackColor(tones.glassFallback)
        if (tones.isDark) {
            specularIntensity(0.38f)
            edgeShadow(Color.Black.copy(alpha = 0.32f))
            ambientResponse(0.08f)
            contrast(-0.31f)
            whitePoint(-0.23f)
            chromaMultiplier(1.25f)
            edgeOutline(Color.Black.copy(alpha = 0.6f), 0.7.dp, topAndBottomStrength = 0.1f)
            rimHighlight(0.25f, 1.dp, 0f)
        } else {
            specularIntensity(GlassDefaults.specularIntensity)
            edgeShadow(GlassDefaults.edgeShadow)
            ambientResponse(GlassDefaults.ambientResponse)
            contrast(GlassDefaults.contrast)
            whitePoint(GlassDefaults.whitePoint)
            chromaMultiplier(GlassDefaults.chromaMultiplier)
            edgeOutline(Color.Black.copy(alpha = 0.3f), 0.7.dp, topAndBottomStrength = 0.42f)
            rimHighlight(0.7f, 1.dp, 0f)
        }
    }
}

/** Marks what is playing, in the episode list and in the chapter list. */
@Composable
internal fun playingBackground(): Color = LocalStreamCastTones.current.playingCard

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
            colors = SliderDefaults.colors(
                inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            ),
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