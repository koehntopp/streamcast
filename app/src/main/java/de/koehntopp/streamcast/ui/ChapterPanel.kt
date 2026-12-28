package de.koehntopp.streamcast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import de.koehntopp.streamcast.R
import de.koehntopp.streamcast.chapter.ChapterNav
import de.koehntopp.streamcast.data.Chapter
import kotlinx.coroutines.launch

/** Share of the window the panel covers when it opens. */
private const val OPEN_FRACTION = 0.66f

/**
 * Keeps what is left of a drag or fling at the end of the list. Otherwise it
 * moves the panel, and scrolling back to the first chapters closes it.
 */
private val keepInList = object : NestedScrollConnection {
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = available

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
}

/** The current chapter; a tap or a swipe up opens the chapter panel (ADR 0001). */
@Composable
fun ChapterLine(
    chapters: List<Chapter>,
    currentIndex: Int,
    positionMs: Long,
    durationMs: Long,
    onSelect: (Int) -> Unit,
) {
    var open by rememberSaveable(chapters.first().episodeId) { mutableStateOf(false) }
    val swipeThreshold = with(LocalDensity.current) { 24.dp.toPx() }
    var swiped by remember { mutableFloatStateOf(0f) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = stringResource(R.string.show_chapters),
                role = Role.Button,
            ) { open = true }
            .draggable(
                state = rememberDraggableState { delta ->
                    swiped += delta
                    if (swiped < -swipeThreshold) open = true
                },
                orientation = Orientation.Vertical,
                onDragStarted = { swiped = 0f },
            )
            .heightIn(min = 48.dp),
    ) {
        Text(
            text = chapters.getOrNull(currentIndex)?.let { chapterTitle(it, currentIndex) }
                ?: stringResource(R.string.chapters),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        ChapterCount(chapters, currentIndex)
        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null)
    }

    if (open) {
        ChapterPanel(chapters, currentIndex, positionMs, durationMs, onSelect) { open = false }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChapterPanel(
    chapters: List<Chapter>,
    currentIndex: Int,
    positionMs: Long,
    durationMs: Long,
    onSelect: (Int) -> Unit,
    onClosed: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // Opens at the current chapter, with the one before it above.
    val firstShown = (currentIndex - 1).coerceAtLeast(0)
    val listState = rememberLazyListState(firstShown)

    val windowHeight = LocalWindowInfo.current.containerSize.height
    // Again after a rotation, when fewer chapters may fit.
    LaunchedEffect(windowHeight) { listState.scrollToItem(firstShown) }
    val density = LocalDensity.current
    val bars = WindowInsets.systemBars
    // Dragged up, the panel still ends below the status bar.
    val maxHeight = windowHeight - bars.getTop(density) - bars.getBottom(density) -
        with(density) { 16.dp.toPx() }
    var height by remember(windowHeight) {
        mutableFloatStateOf((windowHeight * OPEN_FRACTION).coerceAtMost(maxHeight))
    }
    // Dragging up first enlarges the panel, then scrolls the list. Only the
    // part above the list drags it down again, which closes it.
    val enlarge = remember(windowHeight, maxHeight) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val fits = !listState.canScrollForward && !listState.canScrollBackward
                if (available.y >= 0 || fits) return Offset.Zero
                val before = height
                height = (before - available.y).coerceAtMost(maxHeight).coerceAtLeast(before)
                return Offset(0f, before - height)
            }
        }
    }

    // As wide as the widest time, so the titles line up at any font size.
    val timeStyle = MaterialTheme.typography.bodyMedium
    val measurer = rememberTextMeasurer()
    val timeWidth = remember(chapters, timeStyle, density) {
        with(density) {
            chapters.maxOf {
                measurer.measure(TimeUtil.formatMs(it.startMs), timeStyle).size.width
            }.toDp()
        }
    }

    ModalBottomSheet(onDismissRequest = onClosed, sheetState = sheetState, dragHandle = null) {
        Column(
            Modifier
                .heightIn(max = with(density) { height.toDp() })
                .nestedScroll(enlarge),
        ) {
            // Scrolls nothing itself: passes drags on to the panel like the list does.
            Column(
                Modifier
                    .fillMaxWidth()
                    .scrollable(rememberScrollableState { 0f }, Orientation.Vertical),
            ) {
                BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.chapters),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    ChapterCount(chapters, currentIndex)
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .nestedScroll(keepInList),
            ) {
                itemsIndexed(chapters) { index, chapter ->
                    ChapterRow(
                        chapter = chapter,
                        index = index,
                        timeWidth = timeWidth,
                        isCurrent = index == currentIndex,
                        progress = {
                            ChapterNav.progress(chapters, index, positionMs, durationMs)
                        },
                        onClick = {
                            onSelect(index)
                            scope.launch { sheetState.hide() }.invokeOnCompletion { onClosed() }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ChapterRow(
    chapter: Chapter,
    index: Int,
    timeWidth: Dp,
    isCurrent: Boolean,
    progress: () -> Float,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isCurrent) playingBackground() else Color.Transparent)
            .semantics { selected = isCurrent }
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                text = TimeUtil.formatMs(chapter.startMs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                // Never cut off by rounding of the measured width.
                softWrap = false,
                overflow = TextOverflow.Visible,
                modifier = Modifier.width(timeWidth),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = chapterTitle(chapter, index),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.Bold else null,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isCurrent) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(progress())
                    .height(4.dp)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

/** "5 of 12", or nothing before the first chapter. */
@Composable
private fun ChapterCount(chapters: List<Chapter>, currentIndex: Int) {
    if (currentIndex in chapters.indices) {
        Text(
            text = stringResource(R.string.chapter_count, currentIndex + 1, chapters.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun chapterTitle(chapter: Chapter, index: Int): String =
    chapter.title.ifBlank { stringResource(R.string.chapter_number, index + 1) }
