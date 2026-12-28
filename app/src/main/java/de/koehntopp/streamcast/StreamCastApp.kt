package de.koehntopp.streamcast

import android.app.Application
import android.content.Context
import de.koehntopp.streamcast.data.AppDatabase
import de.koehntopp.streamcast.data.LibraryRepository
import de.koehntopp.streamcast.data.LibraryRepositoryImpl
import de.koehntopp.streamcast.feed.FeedFetcher
import de.koehntopp.streamcast.feed.HttpFetcher
import de.koehntopp.streamcast.search.ItunesSearchProvider
import de.koehntopp.streamcast.search.PodcastSearchProvider
import de.koehntopp.streamcast.settings.SettingsRepository
import de.koehntopp.streamcast.worker.RefreshWorker

class StreamCastApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        RefreshWorker.schedule(this)
    }

    /** Hand-rolled DI: one lazy holder per dependency, fakes swap in for tests. */
    class AppContainer(context: Context) {
        private val appContext = context.applicationContext

        val database: AppDatabase by lazy { AppDatabase.instance(appContext) }
        val fetcher: FeedFetcher by lazy { HttpFetcher() }
        val libraryRepository: LibraryRepository by lazy {
            LibraryRepositoryImpl(database.libraryDao(), fetcher)
        }
        val searchProvider: PodcastSearchProvider by lazy { ItunesSearchProvider(fetcher) }
        val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }
    }
}