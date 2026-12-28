package de.koehntopp.streamcast.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.koehntopp.streamcast.chapter.ChapterNav
import de.koehntopp.streamcast.data.Availability
import de.koehntopp.streamcast.data.Chapter
import de.koehntopp.streamcast.data.Episode
import de.koehntopp.streamcast.data.EpisodeState
import de.koehntopp.streamcast.data.LibraryFile
import de.koehntopp.streamcast.data.LibraryRepository
import de.koehntopp.streamcast.data.Podcast
import de.koehntopp.streamcast.data.mapParallel
import de.koehntopp.streamcast.opml.Opml
import de.koehntopp.streamcast.opml.OpmlEntry
import de.koehntopp.streamcast.player.PlaybackUi
import de.koehntopp.streamcast.player.PlayerUiState
import de.koehntopp.streamcast.search.AddInput
import de.koehntopp.streamcast.search.AddInputClassifier
import de.koehntopp.streamcast.search.PodcastSearchProvider
import de.koehntopp.streamcast.search.PodcastSearchResult
import de.koehntopp.streamcast.settings.SettingsStore
import de.koehntopp.streamcast.settings.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

data class EpisodeRow(
    val episode: Episode,
    val podcast: Podcast,
)

data class ImportCandidate(
    val title: String,
    val feedUrl: String,
    val availability: Availability,
) {
    val selectable: Boolean get() = availability is Availability.Available
}

sealed interface MainDialog {
    data object None : MainDialog
    data object AddPodcast : MainDialog
    data object Importing : MainDialog
    data class ImportSelect(val candidates: List<ImportCandidate>) : MainDialog
    data object Theme : MainDialog
    data class UnsubscribeConfirm(val podcast: Podcast, val episodeCount: Int) : MainDialog
    data class EpisodeMenu(val episode: Episode) : MainDialog
    /** [row] carries the full episode, description included. */
    data class EpisodeInfo(val row: EpisodeRow) : MainDialog
}

data class MainUiState(
    val rows: List<EpisodeRow> = emptyList(),
    /** Episode loaded in the player; independent of the filter on [rows]. */
    val nowPlayingRow: EpisodeRow? = null,
    /** Episodes the "More…" button would add; 0 hides the button. */
    val moreCount: Int = 0,
    val podcasts: List<Podcast> = emptyList(),
    val filterFeedUrl: String? = null,
    val dialog: MainDialog = MainDialog.None,
    val addQuery: String = "",
    val addResults: List<PodcastSearchResult> = emptyList(),
    val addBusy: Boolean = false,
    val addError: String? = null,
    val importProgress: String? = null,
    val isRefreshing: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.AUTO,
    val player: PlayerUiState = PlayerUiState(),
    val chapters: List<Chapter> = emptyList(),
    val message: String? = null,
) {
    val nowPlaying: Episode? get() = nowPlayingRow?.episode

    val currentChapterIndex: Int
        get() = ChapterNav.currentIndex(chapters, player.positionMs)

    val filterTitle: String?
        get() = filterFeedUrl?.let { url -> podcasts.firstOrNull { it.feedUrl == url }?.title }
}

class MainViewModel(
    private val repository: LibraryRepository,
    private val searchProvider: PodcastSearchProvider,
    private val settings: SettingsStore,
    private val playback: PlaybackUi,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var episodesCache: List<Episode> = emptyList()
    private var podcastsCache: List<Podcast> = emptyList()
    private var podcastsByUrl: Map<String, Podcast> = emptyMap()

    /** How far back the unfiltered list goes; starts over when an episode is started. */
    private var weeksShown = EpisodeWindow.STEP_WEEKS
    private var nextWeeks: Int? = null
    private var lastStartedId: String? = null

    private var searchJob: Job? = null
    private var importJob: Job? = null
    private var importedCount = 0
    private var chapterJob: Job? = null
    private var chapterEpisodeId: String? = null

    init {
        viewModelScope.launch {
            repository.episodes.collect { list ->
                episodesCache = list
                recompute()
            }
        }
        viewModelScope.launch {
            repository.podcasts.collect { list ->
                podcastsCache = list
                recompute()
            }
        }
        viewModelScope.launch {
            settings.themeMode.collect { mode ->
                _uiState.update { it.copy(themeMode = mode) }
            }
        }
        viewModelScope.launch {
            playback.state.collect(::onPlayerState)
        }
    }

    // ---------------------------------------------------------------- library

    private fun recompute() {
        val filter = _uiState.value.filterFeedUrl
        podcastsByUrl = podcastsCache.associateBy { it.feedUrl }
        // A single show is listed completely, so its archive stays easy to browse.
        val window = if (filter == null) {
            EpisodeWindow.of(episodesCache, weeksShown, now(), lastStartedId ?: chapterEpisodeId)
        } else {
            EpisodeWindow(episodesCache.filter { it.podcastFeedUrl == filter }, null, 0)
        }
        nextWeeks = window.nextWeeks
        val rows = window.visible
            // The sort is stable, so each section stays newest first.
            .sortedBy { it.section }
            .map(::rowFor)
        _uiState.update { it.copy(rows = rows, moreCount = window.nextCount, podcasts = podcastsCache) }
        updateNowPlaying(_uiState.value.player)
    }

    private fun rowFor(episode: Episode) = EpisodeRow(
        episode = episode,
        podcast = podcastsByUrl[episode.podcastFeedUrl]
            ?: Podcast(episode.podcastFeedUrl, hostOf(episode.podcastFeedUrl), null),
    )

    /** The "More…" button: goes back another four weeks. */
    fun showMore() {
        weeksShown = nextWeeks ?: return
        recompute()
    }

    fun setFilter(feedUrl: String?) {
        _uiState.update { it.copy(filterFeedUrl = feedUrl, dialog = MainDialog.None) }
        recompute()
    }

    /** Pull-to-refresh: fetches every subscribed show, whatever the filter. */
    fun refresh() {
        if (_uiState.value.isRefreshing) return
        _uiState.update { it.copy(isRefreshing = true) }
        viewModelScope.launch {
            val total = podcastsCache.size
            try {
                val failed = total - repository.refreshAll()
                if (failed > 0) showMessage("Could not refresh $failed of $total shows")
            } finally {
                _uiState.update { it.copy(isRefreshing = false) }
            }
        }
    }

    fun openEpisodeMenu(episodeId: String) {
        val episode = episodesCache.find { it.id == episodeId } ?: return
        _uiState.update { it.copy(dialog = MainDialog.EpisodeMenu(episode)) }
    }

    fun openEpisodeInfo(episodeId: String) {
        viewModelScope.launch {
            val episode = repository.episode(episodeId) ?: return@launch
            _uiState.update { it.copy(dialog = MainDialog.EpisodeInfo(rowFor(episode))) }
        }
    }

    fun markListened(episodeId: String) {
        viewModelScope.launch {
            repository.markListened(episodeId)
            closeDialog()
        }
    }

    fun markNew(episodeId: String) {
        viewModelScope.launch {
            repository.markNew(episodeId)
            closeDialog()
        }
    }

    /** From the long-press menu, which closes, or the info window, which stays open. */
    fun toggleStar(episodeId: String) {
        val starred = !(episodesCache.find { it.id == episodeId } ?: return).starred
        viewModelScope.launch {
            repository.setStarred(episodeId, starred)
            _uiState.update { state ->
                val dialog = state.dialog
                state.copy(
                    dialog = if (dialog is MainDialog.EpisodeInfo) {
                        val row = dialog.row
                        dialog.copy(row = row.copy(episode = row.episode.copy(starred = starred)))
                    } else {
                        MainDialog.None
                    },
                )
            }
        }
    }

    fun requestUnsubscribe(podcast: Podcast) {
        viewModelScope.launch {
            val count = repository.episodeCountFor(podcast.feedUrl)
            _uiState.update {
                it.copy(dialog = MainDialog.UnsubscribeConfirm(podcast, count))
            }
        }
    }

    fun confirmUnsubscribe(podcast: Podcast) {
        viewModelScope.launch {
            // Stop first: once the episodes are gone, nowPlaying is too.
            if (_uiState.value.nowPlaying?.podcastFeedUrl == podcast.feedUrl) {
                playback.stopAndClear()
            }
            repository.unsubscribe(podcast.feedUrl)
            if (_uiState.value.filterFeedUrl == podcast.feedUrl) {
                _uiState.update { it.copy(filterFeedUrl = null) }
                recompute()
            }
            _uiState.update {
                it.copy(dialog = MainDialog.None, message = "Unsubscribed from ${podcast.title}")
            }
        }
    }

    // --------------------------------------------------------------- playback

    /** The button in the info window, which closes. */
    fun playEpisode(row: EpisodeRow) {
        closeDialog()
        val nowPlaying = _uiState.value.nowPlaying
        if (nowPlaying?.id == row.episode.id) {
            playback.playPause()
        } else {
            playback.play(
                episodeId = row.episode.id,
                uri = row.episode.audioUrl,
                startMs = row.episode.resumePositionMs,
            )
            // Found something: done browsing the older episodes.
            lastStartedId = row.episode.id
            weeksShown = EpisodeWindow.STEP_WEEKS
            recompute()
        }
    }

    fun playPause() = playback.playPause()

    fun skip(deltaMs: Long) = playback.skip(deltaMs)

    fun seekTo(positionMs: Long) = playback.seekTo(positionMs)

    fun chapterBack() {
        val state = _uiState.value
        val target = ChapterNav.backTarget(state.chapters, state.player.positionMs) ?: return
        playback.seekTo(state.chapters[target].startMs)
    }

    fun chapterForward() {
        val state = _uiState.value
        val target = ChapterNav.nextTarget(state.chapters, state.player.positionMs) ?: return
        playback.seekTo(state.chapters[target].startMs)
    }

    fun selectChapter(index: Int) {
        val chapters = _uiState.value.chapters
        if (index in chapters.indices) playback.seekTo(chapters[index].startMs)
    }

    private fun onPlayerState(playerState: PlayerUiState) {
        // Report a failure once, when it appears.
        val error = playerState.error
        if (error != null && error != _uiState.value.player.error) showMessage(error)

        updateNowPlaying(playerState)
    }

    /** Runs when the player or the library changes; either can arrive first. */
    private fun updateNowPlaying(playerState: PlayerUiState) {
        val nowPlaying = playerState.mediaUri?.let { uri ->
            episodesCache.find { it.audioUrl == uri }
        }

        if (nowPlaying?.id != chapterEpisodeId) {
            chapterEpisodeId = nowPlaying?.id
            chapterJob?.cancel()
            chapterJob = if (nowPlaying != null) {
                viewModelScope.launch {
                    launch { repository.loadChapters(nowPlaying.id) }
                    repository.chapters(nowPlaying.id).collect { chapters ->
                        _uiState.update { it.copy(chapters = chapters) }
                    }
                }
            } else {
                _uiState.update { it.copy(chapters = emptyList()) }
                null
            }
        }

        _uiState.update {
            it.copy(player = playerState, nowPlayingRow = nowPlaying?.let(::rowFor))
        }
    }

    // ----------------------------------------------------------- add podcast

    fun openAddDialog() {
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                dialog = MainDialog.AddPodcast,
                addQuery = "",
                addResults = emptyList(),
                addBusy = false,
                addError = null,
            )
        }
    }

    fun onQueryChange(text: String) {
        searchJob?.cancel()
        _uiState.update { it.copy(addQuery = text, addBusy = false, addError = null) }
        when (val input = AddInputClassifier.classify(text)) {
            is AddInput.FeedUrl -> {
                // A pasted feed URL skips search and subscribes directly (ADR 0004).
                searchJob = viewModelScope.launch {
                    delay(URL_SETTLE_MS)
                    subscribeToUrl(input.url)
                }
            }

            is AddInput.Query -> {
                _uiState.update { it.copy(addResults = emptyList()) }
                if (text.trim().length >= 2) {
                    searchJob = viewModelScope.launch {
                        delay(SEARCH_DEBOUNCE_MS)
                        _uiState.update { it.copy(addBusy = true) }
                        runCatching { searchProvider.search(text) }
                            .onSuccess { results ->
                                _uiState.update {
                                    it.copy(addResults = results, addBusy = false, addError = null)
                                }
                            }
                            .onFailure { error ->
                                // Superseded by newer input: not an error.
                                if (error is CancellationException) throw error
                                _uiState.update {
                                    it.copy(addBusy = false, addError = error.friendlyMessage())
                                }
                            }
                    }
                }
            }
        }
    }

    fun subscribeToUrl(feedUrl: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(addBusy = true, addError = null) }
            repository.subscribe(feedUrl)
                .onSuccess { podcast ->
                    _uiState.update {
                        it.copy(
                            dialog = MainDialog.None,
                            addBusy = false,
                            addQuery = "",
                            addResults = emptyList(),
                            message = "Added ${podcast.title}",
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(addBusy = false, addError = error.friendlyMessage()) }
                }
        }
    }

    // ------------------------------------------------------------------ OPML

    fun importOpml(xml: String) {
        importJob?.cancel()
        importedCount = 0
        importJob = viewModelScope.launch {
            val entries = try {
                Opml.parse(xml)
            } catch (_: Exception) {
                _uiState.update { it.copy(dialog = MainDialog.None, message = "That file is not valid OPML") }
                return@launch
            }
            if (entries.isEmpty()) {
                _uiState.update { it.copy(dialog = MainDialog.None, message = "No subscriptions found in that file") }
                return@launch
            }
            _uiState.update {
                it.copy(dialog = MainDialog.Importing, importProgress = "Checking 0/${entries.size} feeds…")
            }
            var checked = 0
            val candidates = entries.mapParallel { entry ->
                val availability = repository.checkFeed(entry.feedUrl)
                checked++
                _uiState.update {
                    it.copy(importProgress = "Checking $checked/${entries.size} feeds…")
                }
                ImportCandidate(entry.title, entry.feedUrl, availability)
            }
            _uiState.update {
                it.copy(dialog = MainDialog.ImportSelect(candidates), importProgress = null)
            }
        }
    }

    fun confirmImport(selectedUrls: List<String>) {
        importedCount = 0
        importJob = viewModelScope.launch {
            val total = selectedUrls.size
            _uiState.update {
                it.copy(dialog = MainDialog.Importing, importProgress = "Subscribing 0/$total…")
            }
            var failed = 0
            selectedUrls.mapParallel { url ->
                repository.subscribe(url)
                    .onSuccess { importedCount++ }
                    .onFailure { failed++ }
                _uiState.update {
                    it.copy(importProgress = "Subscribing ${importedCount + failed}/$total…")
                }
            }
            val ok = importedCount
            val message = buildString {
                append("Imported $ok subscription")
                if (ok != 1) append("s")
                if (failed > 0) append(", $failed failed")
            }
            _uiState.update {
                it.copy(dialog = MainDialog.None, importProgress = null, message = message)
            }
        }
    }

    /** Stops the check or the subscribing; shows already added are kept. */
    fun cancelImport() {
        importJob?.cancel()
        val message =
            if (importedCount > 0) "Import stopped after $importedCount added" else "Import cancelled"
        _uiState.update {
            it.copy(dialog = MainDialog.None, importProgress = null, message = message)
        }
    }

    suspend fun exportEntries(): List<OpmlEntry> =
        repository.allPodcasts().map { OpmlEntry(it.title, it.feedUrl) }

    // ---------------------------------------------------------- library file

    /** [open] returns the chosen file; it runs off the main thread. */
    fun exportLibrary(open: () -> OutputStream?) {
        viewModelScope.launch {
            val message = try {
                val library = repository.library()
                withContext(io) {
                    LibraryFile.write(library, checkNotNull(open()) { "no such file" })
                }
                "Library exported (${showCount(library.podcasts.size)})"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Export failed"
            }
            showMessage(message)
        }
    }

    fun importLibrary(open: () -> InputStream?) {
        importJob?.cancel()
        importedCount = 0
        importJob = viewModelScope.launch {
            _uiState.update {
                it.copy(dialog = MainDialog.Importing, importProgress = "Importing library…")
            }
            val library = try {
                withContext(io) { open()?.let(LibraryFile::read) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val message = if (library == null) {
                "That file is not a StreamCast library"
            } else {
                try {
                    repository.addLibrary(library)
                    "Library imported (${showCount(library.podcasts.size)})"
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    "Import failed"
                }
            }
            _uiState.update {
                it.copy(dialog = MainDialog.None, importProgress = null, message = message)
            }
        }
    }

    private fun showCount(count: Int) = if (count == 1) "1 show" else "$count shows"

    // ----------------------------------------------------------------- theme

    fun openThemeDialog() {
        _uiState.update { it.copy(dialog = MainDialog.Theme) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settings.setThemeMode(mode)
            closeDialog()
        }
    }

    // --------------------------------------------------------------- dialogs

    fun closeDialog() {
        _uiState.update { it.copy(dialog = MainDialog.None) }
    }

    fun showMessage(message: String) {
        _uiState.update { it.copy(message = message) }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    override fun onCleared() {
        playback.release()
    }

    private fun hostOf(url: String): String =
        runCatching { java.net.URL(url).host }.getOrNull() ?: url

    private fun Throwable.friendlyMessage(): String = when {
        this is de.koehntopp.streamcast.feed.FeedException.Http ->
            "Server returned HTTP $code"

        this is de.koehntopp.streamcast.feed.FeedException.NotAFeed ->
            "That does not look like a podcast feed"

        this is de.koehntopp.streamcast.feed.FeedException.EmptyBody ->
            "The server sent an empty response"

        else -> message ?: "Could not load the feed"
    }

    companion object {
        const val SEARCH_DEBOUNCE_MS = 350L
        const val URL_SETTLE_MS = 700L
    }
}