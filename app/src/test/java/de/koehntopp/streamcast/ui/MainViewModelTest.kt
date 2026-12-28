package de.koehntopp.streamcast.ui

import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import de.koehntopp.streamcast.data.Availability
import de.koehntopp.streamcast.data.Chapter
import de.koehntopp.streamcast.data.Episode
import de.koehntopp.streamcast.data.EpisodeState
import de.koehntopp.streamcast.data.Library
import de.koehntopp.streamcast.data.LibraryFile
import de.koehntopp.streamcast.data.LibraryRepository
import de.koehntopp.streamcast.data.Podcast
import de.koehntopp.streamcast.feed.FeedException
import de.koehntopp.streamcast.opml.OpmlEntry
import de.koehntopp.streamcast.player.PlaybackUi
import de.koehntopp.streamcast.player.PlayerUiState
import de.koehntopp.streamcast.search.PodcastSearchProvider
import de.koehntopp.streamcast.search.PodcastSearchResult
import de.koehntopp.streamcast.settings.SettingsStore
import de.koehntopp.streamcast.settings.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.yield
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var repo: FakeRepository
    private lateinit var search: FakeSearch
    private lateinit var settings: FakeSettings
    private lateinit var playback: FakePlayback

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repo = FakeRepository()
        search = FakeSearch()
        settings = FakeSettings()
        playback = FakePlayback()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun newViewModel() = MainViewModel(repo, search, settings, playback, now = { now }, io = testDispatcher)

    /** Episodes are published at 0, so by default everything is recent. */
    private var now = 0L

    // ------------------------------------------------------------- fixtures

    private val showA = Podcast("https://a.example/feed", "Show A", null)
    private val showB = Podcast("https://b.example/feed", "Show B", null)

    private fun episode(id: String, feedUrl: String = showA.feedUrl) = Episode(
        id = id,
        podcastFeedUrl = feedUrl,
        title = "Episode $id",
        publishedAt = 0,
        audioUrl = "https://cdn.example/$id.mp3",
        artworkUrl = null,
        description = null,
        durationMs = 60_000,
    )

    private val threeChapters = listOf(
        Chapter("1", 0, 0, "Intro"),
        Chapter("1", 1, 60_000, "Main"),
        Chapter("1", 2, 120_000, "Outro"),
    )

    private val opmlThree =
        """
        <?xml version="1.0"?>
        <opml version="2.0"><body>
          <outline text="Show A" xmlUrl="https://a.example/feed"/>
          <outline text="Show B" xmlUrl="https://b.example/feed"/>
          <outline text="Show C" xmlUrl="https://c.example/feed"/>
        </body></opml>
        """.trimIndent()

    // ---------------------------------------------------------------- tests

    @Test
    fun `rows come from the library and the filter narrows the list`() = runTest(testDispatcher) {
        val orphan = episode("4", "https://orphan.example/feed.xml")
        repo.episodesFlow.value = listOf(episode("1"), episode("2", showB.feedUrl), episode("3"), orphan)
        repo.podcastsFlow.value = listOf(showA, showB)
        runCurrent()

        val vm = newViewModel()
        runCurrent()

        val state = vm.uiState.value
        assertEquals(4, state.rows.size)
        assertEquals(2, state.podcasts.size)
        // A row whose podcast is missing gets a placeholder named after its host.
        assertEquals(
            "orphan.example",
            state.rows.first { it.episode.id == "4" }.podcast.title,
        )

        vm.setFilter(showA.feedUrl)
        assertEquals(listOf("1", "3"), vm.uiState.value.rows.map { it.episode.id })
        assertEquals("Show A", vm.uiState.value.filterTitle)

        vm.setFilter(null)
        assertEquals(4, vm.uiState.value.rows.size)
    }

    @Test
    fun `episode menu opens and mark actions go to the repository`() = runTest(testDispatcher) {
        repo.episodesFlow.value = listOf(episode("1"))
        runCurrent()

        val vm = newViewModel()
        runCurrent()

        vm.openEpisodeMenu("1")
        assertEquals(MainDialog.EpisodeMenu(episode("1")), vm.uiState.value.dialog)

        vm.openEpisodeMenu("nope") // unknown id changes nothing
        assertEquals(MainDialog.EpisodeMenu(episode("1")), vm.uiState.value.dialog)

        vm.markListened("1")
        runCurrent()
        assertEquals(listOf("1"), repo.markedListened)
        assertEquals(MainDialog.None, vm.uiState.value.dialog)

        vm.openEpisodeMenu("1")
        vm.markNew("1")
        runCurrent()
        assertEquals(listOf("1"), repo.markedNew)
        assertEquals(MainDialog.None, vm.uiState.value.dialog)
    }

    @Test
    fun `unsubscribe asks for confirmation, stops the playing show and clears the filter`() =
        runTest(testDispatcher) {
            repo.episodesFlow.value = listOf(episode("1"))
            repo.podcastsFlow.value = listOf(showA)
            playback.stateFlow.value = PlayerUiState(
                mediaUri = "https://cdn.example/1.mp3",
                isPlaying = true,
            )
            runCurrent()
            val vm = newViewModel()
            runCurrent()
            vm.setFilter(showA.feedUrl)

            vm.requestUnsubscribe(showA)
            runCurrent()
            val dialog = vm.uiState.value.dialog
            assertTrue(dialog is MainDialog.UnsubscribeConfirm)
            dialog as MainDialog.UnsubscribeConfirm
            assertEquals(showA, dialog.podcast)
            assertEquals(1, dialog.episodeCount)

            vm.confirmUnsubscribe(showA)
            runCurrent()
            assertEquals(listOf(showA.feedUrl), repo.unsubscribed)
            assertEquals(1, playback.stopAndClearCalls)
            assertNull(vm.uiState.value.filterFeedUrl)
            assertEquals("Unsubscribed from Show A", vm.uiState.value.message)
            assertEquals(MainDialog.None, vm.uiState.value.dialog)
        }

    @Test
    fun `playing the current episode toggles it, another one loads`() = runTest(testDispatcher) {
        repo.episodesFlow.value = listOf(episode("1"), episode("2"))
        repo.podcastsFlow.value = listOf(showA)
        playback.stateFlow.value = PlayerUiState(
            mediaUri = "https://cdn.example/1.mp3",
            isPlaying = true,
        )
        runCurrent()
        val vm = newViewModel()
        runCurrent()

        vm.playEpisode(EpisodeRow(episode("1"), showA))
        assertEquals(1, playback.playPauseCalls)
        assertTrue(playback.played.isEmpty())

        vm.playEpisode(EpisodeRow(episode("2"), showA))
        assertEquals(listOf("https://cdn.example/2.mp3"), playback.played)

        vm.skip(-30_000)
        vm.seekTo(42_000)
        assertEquals(listOf(-30_000L), playback.skips)
        assertEquals(listOf(42_000L), playback.seeks)
    }

    @Test
    fun `chapters follow the playing episode and clear when playback stops`() =
        runTest(testDispatcher) {
            repo.episodesFlow.value = listOf(episode("1"))
            repo.chapterFlows["1"] = MutableStateFlow(threeChapters)
            playback.stateFlow.value = PlayerUiState(
                mediaUri = "https://cdn.example/1.mp3",
                positionMs = 70_000,
                isPlaying = true,
            )
            runCurrent()
            val vm = newViewModel()
            runCurrent()
            assertEquals(threeChapters, vm.uiState.value.chapters)
            assertEquals(1, vm.uiState.value.currentChapterIndex)

            playback.stateFlow.value = PlayerUiState()
            runCurrent()
            assertTrue(vm.uiState.value.chapters.isEmpty())
        }

    @Test
    fun `chapter buttons seek to chapter marks`() = runTest(testDispatcher) {
        repo.episodesFlow.value = listOf(episode("1"))
        repo.chapterFlows["1"] = MutableStateFlow(threeChapters)
        playback.stateFlow.value = PlayerUiState(
            mediaUri = "https://cdn.example/1.mp3",
            positionMs = 70_000,
        )
        runCurrent()
        val vm = newViewModel()
        runCurrent()

        vm.chapterBack() // 70 s is past the restart window: back to Intro at 0
        vm.chapterForward() // still at 70 s: forward to Outro at 120 s
        vm.selectChapter(1) // Main at 60 s
        vm.selectChapter(9) // out of range: ignored
        assertEquals(listOf(0L, 120_000L, 60_000L), playback.seeks)
    }

    @Test
    fun `chapter buttons do nothing without chapters`() = runTest(testDispatcher) {
        runCurrent()
        val vm = newViewModel()
        runCurrent()
        vm.chapterBack()
        vm.chapterForward()
        vm.selectChapter(0)
        assertTrue(playback.seeks.isEmpty())
    }

    @Test
    fun `playing an episode resumes at its saved position`() = runTest(testDispatcher) {
        val vm = newViewModel()
        runCurrent()
        vm.playEpisode(EpisodeRow(episode("1").copy(positionMs = 30_000), showA))
        assertEquals(listOf(30_000L), playback.startPositions)
        assertEquals(listOf("1"), playback.playedIds)
    }

    @Test
    fun `a playback error is reported once per failure`() = runTest(testDispatcher) {
        val vm = newViewModel()
        runCurrent()
        playback.stateFlow.value = PlayerUiState(error = "broken")
        runCurrent()
        assertEquals("broken", vm.uiState.value.message)

        vm.consumeMessage()
        playback.stateFlow.value = PlayerUiState(error = "broken", positionMs = 1)
        runCurrent()
        assertNull(vm.uiState.value.message)

        playback.stateFlow.value = PlayerUiState() // retry
        runCurrent()
        playback.stateFlow.value = PlayerUiState(error = "broken")
        runCurrent()
        assertEquals("broken", vm.uiState.value.message)
    }

    @Test
    fun `the player keeps its episode while another show is filtered`() = runTest(testDispatcher) {
        val vm = newViewModel()
        playback.stateFlow.value = PlayerUiState(mediaUri = "https://cdn.example/1.mp3")
        runCurrent()
        // The library arrives after the player state.
        repo.podcastsFlow.value = listOf(showA, showB)
        repo.episodesFlow.value = listOf(episode("1"), episode("2", showB.feedUrl))
        runCurrent()
        vm.setFilter(showB.feedUrl)

        assertEquals(listOf("2"), vm.uiState.value.rows.map { it.episode.id })
        assertEquals("1", vm.uiState.value.nowPlaying?.id)
        assertEquals(showA, vm.uiState.value.nowPlayingRow?.podcast)
        assertEquals(listOf("1"), repo.chapterLoads)
    }

    @Test
    fun `typing during a search shows neither an error nor a stuck progress bar`() =
        runTest(testDispatcher) {
            search.hangOn = "slow"
            val vm = newViewModel()
            vm.onQueryChange("slow")
            advanceTimeBy(MainViewModel.SEARCH_DEBOUNCE_MS + 1)
            assertTrue(vm.uiState.value.addBusy)

            vm.onQueryChange("s")
            runCurrent()
            assertNull(vm.uiState.value.addError)
            assertFalse(vm.uiState.value.addBusy)
        }

    @Test
    fun `finished episodes go last, otherwise the order is kept`() = runTest(testDispatcher) {
        repo.episodesFlow.value = listOf(
            episode("1").copy(state = EpisodeState.LISTENED),
            episode("2"),
            episode("3").copy(state = EpisodeState.IN_PROGRESS),
            episode("4").copy(state = EpisodeState.LISTENED),
            episode("5"),
        )
        val vm = newViewModel()
        runCurrent()
        assertEquals(
            listOf("2", "3", "5", "1", "4"),
            vm.uiState.value.rows.map { it.episode.id },
        )
    }

    @Test
    fun `tapping an episode opens its info and only the button there plays it`() = runTest(testDispatcher) {
        repo.podcastsFlow.value = listOf(showA)
        repo.episodesFlow.value = listOf(episode("1").copy(description = "All about it"))
        val vm = newViewModel()
        runCurrent()
        vm.openEpisodeInfo("1")
        runCurrent()
        val dialog = vm.uiState.value.dialog as MainDialog.EpisodeInfo
        assertEquals("All about it", dialog.row.episode.description)
        assertEquals(showA, dialog.row.podcast)
        assertTrue(playback.played.isEmpty())

        vm.playEpisode(dialog.row)
        assertEquals(listOf("1"), playback.playedIds)
        assertEquals(MainDialog.None, vm.uiState.value.dialog)
    }

    @Test
    fun `older episodes wait behind the more button, except in a filtered list`() =
        runTest(testDispatcher) {
            val week = 7 * 24 * 60 * 60 * 1000L
            now = 20 * week
            repo.episodesFlow.value = listOf(19, 14, 3).mapIndexed { index, publishedWeek ->
                episode("$index").copy(publishedAt = publishedWeek * week)
            }
            val vm = newViewModel()
            runCurrent()
            fun ids() = vm.uiState.value.rows.map { it.episode.id }
            assertEquals(listOf("0"), ids())
            assertEquals(1, vm.uiState.value.moreCount)

            vm.setFilter(showA.feedUrl)
            assertEquals(listOf("0", "1", "2"), ids())
            assertEquals(0, vm.uiState.value.moreCount)

            vm.setFilter(null)
            vm.showMore()
            assertEquals(listOf("0", "1"), ids())
            vm.showMore()
            assertEquals(listOf("0", "1", "2"), ids())
            assertEquals(0, vm.uiState.value.moreCount)
        }

    @Test
    fun `starting an older episode goes back to four weeks but keeps it listed`() =
        runTest(testDispatcher) {
            val week = 7 * 24 * 60 * 60 * 1000L
            now = 20 * week
            repo.episodesFlow.value = listOf(19, 14, 13).mapIndexed { index, publishedWeek ->
                episode("$index").copy(publishedAt = publishedWeek * week)
            }
            val vm = newViewModel()
            runCurrent()
            fun ids() = vm.uiState.value.rows.map { it.episode.id }
            vm.showMore()
            assertEquals(listOf("0", "1", "2"), ids())

            vm.openEpisodeInfo("2")
            runCurrent()
            assertEquals(listOf("0", "1", "2"), ids())

            vm.playEpisode(vm.uiState.value.rows.last())
            assertEquals(listOf("0", "2"), ids())
            assertEquals(1, vm.uiState.value.moreCount)
        }

    @Test
    fun `starred episodes come first and the info window stays open`() = runTest(testDispatcher) {
        repo.episodesFlow.value = listOf(
            episode("1"),
            episode("2").copy(state = EpisodeState.LISTENED),
            episode("3"),
        )
        val vm = newViewModel()
        runCurrent()
        fun ids() = vm.uiState.value.rows.map { it.episode.id }

        vm.openEpisodeInfo("3")
        runCurrent()
        vm.toggleStar("3")
        runCurrent()
        assertEquals(listOf("3", "1", "2"), ids())
        assertTrue((vm.uiState.value.dialog as MainDialog.EpisodeInfo).row.episode.starred)

        vm.openEpisodeMenu("3")
        vm.toggleStar("3")
        runCurrent()
        assertEquals(listOf("1", "3", "2"), ids())
        assertEquals(MainDialog.None, vm.uiState.value.dialog)
    }

    @Test
    fun `pull to refresh runs once at a time and reports failures`() = runTest(testDispatcher) {
        repo.podcastsFlow.value = listOf(showA, showB)
        repo.refreshResult = 1
        val vm = newViewModel()
        runCurrent()
        vm.refresh()
        vm.refresh()
        runCurrent()
        assertTrue(vm.uiState.value.isRefreshing)
        advanceUntilIdle()
        assertEquals(1, repo.refreshCalls)
        assertFalse(vm.uiState.value.isRefreshing)
        assertEquals("Could not refresh 1 of 2 shows", vm.uiState.value.message)
    }

    @Test
    fun `import checks feeds in parallel and can be cancelled`() = runTest(testDispatcher) {
        repo.checkDelayMs = 10_000
        val vm = newViewModel()
        vm.importOpml(opmlThree)
        advanceTimeBy(10_001) // one timeout's worth, not three
        assertTrue(vm.uiState.value.dialog is MainDialog.ImportSelect)

        vm.importOpml(opmlThree)
        runCurrent()
        assertEquals(MainDialog.Importing, vm.uiState.value.dialog)
        vm.cancelImport()
        advanceUntilIdle()
        assertEquals(MainDialog.None, vm.uiState.value.dialog)
        assertNull(vm.uiState.value.importProgress)
        assertEquals("Import cancelled", vm.uiState.value.message)
    }

    @Test
    fun `the player connection is released with the view model`() = runTest(testDispatcher) {
        val store = ViewModelStore()
        store.put("main", newViewModel())
        runCurrent()
        assertEquals(0, playback.releaseCalls)
        store.clear()
        assertEquals(1, playback.releaseCalls)
    }

    @Test
    fun `pasted feed URL subscribes after the settle delay`() = runTest(testDispatcher) {
        val url = "https://new.example/feed"
        repo.subscribeResults[url] = Result.success(Podcast(url, "New Show", null))
        runCurrent()
        val vm = newViewModel()
        runCurrent()

        vm.openAddDialog()
        assertEquals(MainDialog.AddPodcast, vm.uiState.value.dialog)

        vm.onQueryChange(url)
        advanceTimeBy(600)
        assertTrue(repo.subscribed.isEmpty()) // settle delay not elapsed yet

        advanceTimeBy(200) // past the 700 ms settle
        advanceUntilIdle()
        assertEquals(listOf(url), repo.subscribed)
        assertEquals(MainDialog.None, vm.uiState.value.dialog)
        assertEquals("Added New Show", vm.uiState.value.message)
        assertFalse(vm.uiState.value.addBusy)
    }

    @Test
    fun `a failed URL subscribe shows the error inside the dialog`() = runTest(testDispatcher) {
        val url = "https://broken.example/feed"
        repo.subscribeResults[url] = Result.failure(FeedException.Http(404))
        runCurrent()
        val vm = newViewModel()
        runCurrent()

        vm.openAddDialog()
        vm.onQueryChange(url)
        advanceUntilIdle()

        assertEquals(MainDialog.AddPodcast, vm.uiState.value.dialog) // stays open
        assertEquals("Server returned HTTP 404", vm.uiState.value.addError)
        assertFalse(vm.uiState.value.addBusy)
    }

    @Test
    fun `typed queries search after the debounce`() = runTest(testDispatcher) {
        val results = listOf(
            PodcastSearchResult("Found Show", "Author", "https://f.example/feed", null),
        )
        search.result = Result.success(results)
        runCurrent()
        val vm = newViewModel()
        runCurrent()

        vm.openAddDialog()
        vm.onQueryChange("kotlin")
        advanceTimeBy(300)
        assertTrue(search.queries.isEmpty()) // debounce not elapsed yet

        advanceTimeBy(100) // past the 350 ms debounce
        advanceUntilIdle()
        assertEquals(listOf("kotlin"), search.queries)

        assertEquals(results, vm.uiState.value.addResults)
        assertFalse(vm.uiState.value.addBusy)
        assertNull(vm.uiState.value.addError)
    }

    @Test
    fun `search failure shows a friendly error`() = runTest(testDispatcher) {
        search.result = Result.failure(Exception("network down"))
        runCurrent()
        val vm = newViewModel()
        runCurrent()

        vm.openAddDialog()
        vm.onQueryChange("kotlin")
        advanceUntilIdle()

        assertEquals("network down", vm.uiState.value.addError)
        assertFalse(vm.uiState.value.addBusy)
        assertTrue(vm.uiState.value.addResults.isEmpty())
    }

    @Test
    fun `import checks every feed then offers a selection list`() = runTest(testDispatcher) {
        repo.checkResults["https://b.example/feed"] = Availability.AlreadySubscribed
        repo.checkResults["https://c.example/feed"] = Availability.Unavailable("timeout")
        repo.defaultSubscribeResult = Result.success(Podcast("x", "x", null))
        runCurrent()
        val vm = newViewModel()
        runCurrent()

        vm.importOpml(opmlThree)
        advanceUntilIdle()

        assertEquals(
            listOf("https://a.example/feed", "https://b.example/feed", "https://c.example/feed"),
            repo.feedChecks,
        )
        val dialog = vm.uiState.value.dialog
        assertTrue(dialog is MainDialog.ImportSelect)
        dialog as MainDialog.ImportSelect
        assertEquals(listOf("Show A", "Show B", "Show C"), dialog.candidates.map { it.title })
        assertEquals(listOf(true, false, false), dialog.candidates.map { it.selectable })

        vm.confirmImport(listOf("https://a.example/feed", "https://c.example/feed"))
        advanceUntilIdle()
        assertEquals(
            listOf("https://a.example/feed", "https://c.example/feed"),
            repo.subscribed,
        )
        assertEquals("Imported 2 subscriptions", vm.uiState.value.message)
        assertEquals(MainDialog.None, vm.uiState.value.dialog)
        assertNull(vm.uiState.value.importProgress)
    }

    @Test
    fun `import reports per-feed failures`() = runTest(testDispatcher) {
        repo.subscribeResults["https://a.example/feed"] =
            Result.success(Podcast(showA.feedUrl, "Show A", null))
        repo.subscribeResults["https://c.example/feed"] = Result.failure(Exception("gone"))
        runCurrent()
        val vm = newViewModel()
        runCurrent()

        vm.importOpml(opmlThree)
        advanceUntilIdle()
        vm.confirmImport(listOf("https://a.example/feed", "https://c.example/feed"))
        advanceUntilIdle()

        assertEquals("Imported 1 subscription, 1 failed", vm.uiState.value.message)
    }

    @Test
    fun `invalid or empty OPML is reported`() = runTest(testDispatcher) {
        runCurrent()
        val vm = newViewModel()
        runCurrent()

        vm.importOpml("<opml><body></wrong></body></opml>")
        advanceUntilIdle()
        assertEquals("That file is not valid OPML", vm.uiState.value.message)
        assertEquals(MainDialog.None, vm.uiState.value.dialog)

        vm.importOpml("""<?xml version="1.0"?><opml version="2.0"><body></body></opml>""")
        advanceUntilIdle()
        assertEquals("No subscriptions found in that file", vm.uiState.value.message)
    }

    @Test
    fun `export maps every podcast to an opml entry`() = runTest(testDispatcher) {
        repo.podcastList = listOf(showA, showB)
        val vm = newViewModel()
        runCurrent()

        assertEquals(
            listOf(OpmlEntry("Show A", showA.feedUrl), OpmlEntry("Show B", showB.feedUrl)),
            vm.exportEntries(),
        )
    }

    @Test
    fun `theme selection persists and closes the dialog`() = runTest(testDispatcher) {
        runCurrent()
        val vm = newViewModel()
        runCurrent()
        vm.openThemeDialog()
        assertEquals(MainDialog.Theme, vm.uiState.value.dialog)

        vm.setThemeMode(ThemeMode.DARK)
        runCurrent()
        assertEquals(listOf(ThemeMode.DARK), settings.themes)
        assertEquals(ThemeMode.DARK, vm.uiState.value.themeMode)
        assertEquals(MainDialog.None, vm.uiState.value.dialog)
    }

    @Test
    fun `messages reach the ui once and can be consumed`() = runTest(testDispatcher) {
        val vm = newViewModel()
        runCurrent()
        vm.uiState.test {
            val initial = awaitItem()
            assertNull(initial.message)

            vm.showMessage("hello")
            assertEquals("hello", awaitItem().message)

            vm.consumeMessage()
            assertNull(awaitItem().message)
        }
    }

    // ---------------------------------------------------------------- fakes

    @Test
    fun `an exported library file can be imported again`() = runTest(testDispatcher) {
        val library = Library(listOf(showA), listOf(episode("e1")), emptyList())
        repo.libraryResult = library
        val vm = newViewModel()
        val file = ByteArrayOutputStream()
        vm.exportLibrary { file }
        advanceUntilIdle()
        assertEquals("Library exported (1 show)", vm.uiState.value.message)

        vm.importLibrary { file.toByteArray().inputStream() }
        advanceUntilIdle()
        assertEquals(listOf(library), repo.addedLibraries)
        assertEquals("Library imported (1 show)", vm.uiState.value.message)
        assertEquals(MainDialog.None, vm.uiState.value.dialog)
    }

    @Test
    fun `library files that cannot be opened, read or stored are reported`() = runTest(testDispatcher) {
        val vm = newViewModel()
        fun message(): String? {
            advanceUntilIdle()
            assertEquals(MainDialog.None, vm.uiState.value.dialog)
            return vm.uiState.value.message.also { vm.consumeMessage() }
        }
        vm.exportLibrary { null }
        assertEquals("Export failed", message())
        vm.exportLibrary { throw IOException("disk full") }
        assertEquals("Export failed", message())

        val refused = "That file is not a StreamCast library"
        vm.importLibrary { null }
        assertEquals(refused, message())
        vm.importLibrary { "<opml/>".byteInputStream() }
        assertEquals(refused, message())
        assertTrue(repo.addedLibraries.isEmpty())

        val file = ByteArrayOutputStream().also { LibraryFile.write(repo.libraryResult, it) }
        repo.addLibraryError = IllegalStateException("database")
        vm.importLibrary { file.toByteArray().inputStream() }
        assertEquals("Import failed", message())
    }

    private class FakeRepository : LibraryRepository {
        val episodesFlow = MutableStateFlow<List<Episode>>(emptyList())
        val podcastsFlow = MutableStateFlow<List<Podcast>>(emptyList())
        val chapterFlows = mutableMapOf<String, MutableStateFlow<List<Chapter>>>()

        val subscribed = mutableListOf<String>()
        val unsubscribed = mutableListOf<String>()
        val markedListened = mutableListOf<String>()
        val markedNew = mutableListOf<String>()
        val positions = mutableListOf<Pair<String, Long>>()
        val feedChecks = mutableListOf<String>()
        val chapterLoads = mutableListOf<String>()

        val checkResults = mutableMapOf<String, Availability>()
        val subscribeResults = mutableMapOf<String, Result<Podcast>>()
        var defaultSubscribeResult: Result<Podcast> =
            Result.failure(Exception("subscribe not stubbed"))
        var podcastList: List<Podcast> = emptyList()

        override val episodes = episodesFlow
        override val podcasts = podcastsFlow

        override fun episodesFor(feedUrl: String): Flow<List<Episode>> =
            episodesFlow.map { list -> list.filter { it.podcastFeedUrl == feedUrl } }

        override suspend fun allPodcasts(): List<Podcast> = podcastList

        override suspend fun isSubscribed(feedUrl: String): Boolean =
            podcastsFlow.value.any { it.feedUrl == feedUrl }

        override suspend fun subscribe(feedUrl: String): Result<Podcast> {
            subscribed += feedUrl
            return subscribeResults[feedUrl] ?: defaultSubscribeResult
        }

        override suspend fun unsubscribe(feedUrl: String) {
            unsubscribed += feedUrl
            // Like Room: observers see the deletion before this returns.
            episodesFlow.value = episodesFlow.value.filter { it.podcastFeedUrl != feedUrl }
            yield()
        }

        var refreshResult = 0
        var refreshCalls = 0
        var checkDelayMs = 0L

        override suspend fun refreshAll(): Int {
            refreshCalls++
            delay(1_000)
            return refreshResult
        }

        override suspend fun markListened(episodeId: String) {
            markedListened += episodeId
        }

        override suspend fun markNew(episodeId: String) {
            markedNew += episodeId
        }

        override suspend fun updatePosition(episodeId: String, positionMs: Long) {
            positions += episodeId to positionMs
        }

        override suspend fun episodeCountFor(feedUrl: String): Int =
            episodesFlow.value.count { it.podcastFeedUrl == feedUrl }

        override fun chapters(episodeId: String): Flow<List<Chapter>> =
            chapterFlows.getOrPut(episodeId) { MutableStateFlow(emptyList()) }

        override suspend fun setStarred(episodeId: String, starred: Boolean) {
            episodesFlow.value = episodesFlow.value.map {
                if (it.id == episodeId) it.copy(starred = starred) else it
            }
        }

        override suspend fun loadChapters(episodeId: String) {
            chapterLoads += episodeId
        }

        override suspend fun episode(id: String): Episode? =
            episodesFlow.value.find { it.id == id }

        var libraryResult = Library(emptyList(), emptyList(), emptyList())
        var addLibraryError: Exception? = null
        val addedLibraries = mutableListOf<Library>()

        override suspend fun library(): Library = libraryResult

        override suspend fun addLibrary(library: Library) {
            addLibraryError?.let { throw it }
            addedLibraries += library
        }

        override suspend fun checkFeed(url: String): Availability {
            feedChecks += url
            delay(checkDelayMs)
            return checkResults[url] ?: Availability.Available
        }
    }

    private class FakeSearch : PodcastSearchProvider {
        var result: Result<List<PodcastSearchResult>> = Result.success(emptyList())
        val queries = mutableListOf<String>()
        var hangOn: String? = null

        override suspend fun search(query: String): List<PodcastSearchResult> {
            queries += query
            if (query == hangOn) awaitCancellation()
            return result.getOrThrow()
        }
    }

    private class FakeSettings : SettingsStore {
        private val themeFlow = MutableStateFlow(ThemeMode.AUTO)
        override val themeMode: Flow<ThemeMode> = themeFlow
        val themes = mutableListOf<ThemeMode>()

        override suspend fun setThemeMode(mode: ThemeMode) {
            themes += mode
            themeFlow.value = mode
        }
    }

    private class FakePlayback : PlaybackUi {
        val stateFlow = MutableStateFlow(PlayerUiState())
        override val state = stateFlow

        val played = mutableListOf<String>()
        val seeks = mutableListOf<Long>()
        val skips = mutableListOf<Long>()
        var playPauseCalls = 0
        var stopAndClearCalls = 0

        val playedIds = mutableListOf<String>()
        val startPositions = mutableListOf<Long>()
        var releaseCalls = 0

        override fun play(episodeId: String, uri: String, startMs: Long) {
            playedIds += episodeId
            played += uri
            startPositions += startMs
        }

        override fun release() {
            releaseCalls++
        }

        override fun playPause() {
            playPauseCalls++
        }

        override fun skip(deltaMs: Long) {
            skips += deltaMs
        }

        override fun seekTo(positionMs: Long) {
            seeks += positionMs
        }

        override fun stopAndClear() {
            stopAndClearCalls++
        }
    }
}