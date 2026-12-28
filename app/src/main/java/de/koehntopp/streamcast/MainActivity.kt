package de.koehntopp.streamcast

import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.koehntopp.streamcast.opml.Opml
import de.koehntopp.streamcast.player.PlayerManager
import de.koehntopp.streamcast.ui.MainScreen
import de.koehntopp.streamcast.ui.MainViewModel
import de.koehntopp.streamcast.ui.theme.StreamCastTheme
import de.koehntopp.streamcast.ui.theme.isDark
import kotlinx.coroutines.launch
import java.time.LocalDate

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: MainViewModel

    /** OPML import: pick a file, read it, hand it to the ViewModel. */
    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                lifecycleScope.launch {
                    val xml = runCatching {
                        contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                    if (xml != null) {
                        viewModel.importOpml(xml)
                    } else {
                        viewModel.showMessage("Could not read that file")
                    }
                }
            }
        }

    /** OPML export: pick a destination, then write the subscriptions into it. */
    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/xml")) { uri ->
            if (uri != null) {
                lifecycleScope.launch {
                    val entries = viewModel.exportEntries()
                    runCatching {
                        contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                            writer.write(Opml.build(entries))
                        }
                    }
                        .onSuccess {
                            viewModel.showMessage("Exported ${entries.size} subscriptions")
                        }
                        .onFailure {
                            viewModel.showMessage("Export failed")
                        }
                }
            }
        }

    /** Library export: everything, for a backup or a move to another install. */
    private val exportLibraryLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/gzip")) { uri ->
            if (uri != null) {
                val resolver = applicationContext.contentResolver
                // "wt" also empties a longer file that is being replaced.
                viewModel.exportLibrary { resolver.openOutputStream(uri, "wt") }
            }
        }

    private val importLibraryLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                val resolver = applicationContext.contentResolver
                viewModel.importLibrary { resolver.openInputStream(uri) }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val app = application as StreamCastApp
        viewModel = ViewModelProvider(
            this,
            viewModelFactory {
                initializer {
                    MainViewModel(
                        repository = app.container.libraryRepository,
                        searchProvider = app.container.searchProvider,
                        settings = app.container.settingsRepository,
                        // Owned by the ViewModel, so it survives rotation with it.
                        playback = PlayerManager(app).apply { connect() },
                    )
                }
            },
        )[MainViewModel::class.java]

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val dark = state.themeMode.isDark()
            LaunchedEffect(dark) { styleSystemBars(dark) }
            StreamCastTheme(state.themeMode) {
                MainScreen(
                    viewModel = viewModel,
                    onImportOpml = { importLauncher.launch(arrayOf("*/*")) },
                    onExportOpml = { exportLauncher.launch("streamcast-subscriptions.opml") },
                    onImportLibrary = { importLibraryLauncher.launch(arrayOf("*/*")) },
                    onExportLibrary = {
                        exportLibraryLauncher.launch("streamcast-library-${LocalDate.now()}.json.gz")
                    },
                )
            }
        }
    }

    /** Icon colours follow the app's theme, which can differ from the system's. */
    private fun styleSystemBars(dark: Boolean) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
        )
    }

    private companion object {
        // Behind the navigation buttons on Android versions without their own scrim.
        val LIGHT_SCRIM = Color.argb(0xE6, 0xFF, 0xFF, 0xFF)
        val DARK_SCRIM = Color.argb(0x80, 0x1B, 0x1B, 0x1B)
    }
}
