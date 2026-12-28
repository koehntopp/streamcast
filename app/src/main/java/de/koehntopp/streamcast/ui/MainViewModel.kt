package de.koehntopp.streamcast.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.koehntopp.streamcast.chapter.ChapterNav
import de.koehntopp.streamcast.data.Availability
import de.koehntopp.streamcast.data.Chapter
import de.koehntopp.streamcast.data.Episode
import de.koehntopp.streamcast.data.EpisodeState
import de.koehntopp.streamcast.data.LibraryRepository
import de.koehntopp.streamcast.data.Podcast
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
}

data class MainUiState(
    val rows: List<EpisodeRow> = emptyList(),
    val podcasts: List<Podcast> = emptyList(),
    val filterFeedUrl: String? = null,
    val dialog: MainDialog = MainDialog.None,
    val addQuery: String = "",
    val addResults: List<PodcastSearchResult> = emptyList(),
    val addBusy: Boolean = false,
    val addError: String? = null,
    val importProgress: String? = null,
    val themeMode: ThemeMode = ThemeMode.AUTO,
    val player: PlayerUiState = PlayerUiState(),
    val chapters: List<Chapter> = emptyList(),
    val message: String? = null,
) {
    /** Episode currently loaded in the player, matched by audio URL. */
    val nowPlaying: Episode?
        get() = player.mediaUri?.let { uri -> rows.firstOrNull { it.episode.audioUrl == uri }?.episode }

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
) : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var episodesCache: List<Episode> = emptyList()
    private var podcastsCache: List<Podcast> = emptyList()

    private var searchJob: Job? = null
    private var chapterJob: Job? = null
    private var chapterEpisodeId: String? = null
    private var lastSavedPositionMs = -1L
    private var wasPlaying = false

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
        val podcastsById = podcastsCache.associateBy { it.feedUrl }
        val rows = episodesCache
            .filter { filter == null || it.podcastFeedUrl == filter }
            .map { episode ->
                EpisodeRow(
                    episode = episode,
                    podcast = podcastsById[episode.podcastFeedUrl]
                        ?: Podcast(episode.podcastFeedUrl, hostOf(episode.podcastFeedUrl), null),
                )
            }
        _uiState.update { it.copy(rows = rows, podcasts = podcastsCache) }
    }

    fun setFilter(feedUrl: String?) {
        _uiState.update { it.copy(filterFeedUrl = feedUrl, dialog = MainDialog.None) }
        recompute()
    }

    fun openEpisodeMenu(episodeId: String) {
        val episode = episodesCache.find { it.id == episodeId } ?: return
        _uiState.update { it.copy(dialog = MainDialog.EpisodeMenu(episode)) }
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
            repository.unsubscribe(podcast.feedUrl)
            if (_uiState.value.nowPlaying?.podcastFeedUrl == podcast.feedUrl) {
                playback.stopAndClear()
            }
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

    fun playEpisode(row: EpisodeRow) {
        val nowPlaying = _uiState.value.nowPlaying
        if (nowPlaying?.id == row.episode.id) {
            playback.playPause()
        } else {
            playback.play(row.episode.audioUrl)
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
        val nowPlaying = playerState.mediaUri?.let { uri ->
            episodesCache.find { it.audioUrl == uri }
        }

        if (nowPlaying?.id != chapterEpisodeId) {
            chapterEpisodeId = nowPlaying?.id
            chapterJob?.cancel()
            chapterJob = if (nowPlaying != null) {
                viewModelScope.launch {
                    repository.chapters(nowPlaying.id).collect { chapters ->
                        _uiState.update { it.copy(chapters = chapters) }
                    }
                }
            } else {
                _uiState.update { it.copy(chapters = emptyList()) }
                null
            }
        }

        // Persist position: every 5 s while playing, and immediately on pause.
        if (nowPlaying != null) {
            val jumped = playerState.positionMs - lastSavedPositionMs >= 5_000
            val paused = wasPlaying && !playerState.isPlaying
            if (jumped || paused) {
                lastSavedPositionMs = playerState.positionMs
                viewModelScope.launch { repository.updatePosition(nowPlaying.id, playerState.positionMs) }
            }
        }
        wasPlaying = playerState.isPlaying

        _uiState.update { it.copy(player = playerState) }
    }

    // ----------------------------------------------------------- add podcast

    fun openAddDialog() {
        _uiState.update {
            it.copy(dialog = MainDialog.AddPodcast, addQuery = "", addResults = emptyList(), addError = null)
        }
    }

    fun onQueryChange(text: String) {
        _uiState.update { it.copy(addQuery = text, addError = null) }
        searchJob?.cancel()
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
        viewModelScope.launch {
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
            val candidates = entries.mapIndexed { index, entry ->
                val availability = repository.checkFeed(entry.feedUrl)
                _uiState.update {
                    it.copy(importProgress = "Checking ${index + 1}/${entries.size} feeds…")
                }
                ImportCandidate(entry.title, entry.feedUrl, availability)
            }
            _uiState.update {
                it.copy(dialog = MainDialog.ImportSelect(candidates), importProgress = null)
            }
        }
    }

    fun confirmImport(selectedUrls: List<String>) {
        viewModelScope.launch {
            _uiState.update { it.copy(dialog = MainDialog.Importing, importProgress = "Subscribing…") }
            var ok = 0
            var failed = 0
            for (url in selectedUrls) {
                repository.subscribe(url)
                    .onSuccess { ok++ }
                    .onFailure { failed++ }
            }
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

    suspend fun exportEntries(): List<OpmlEntry> =
        repository.allPodcasts().map { OpmlEntry(it.title, it.feedUrl) }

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