package de.koehntopp.streamcast

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var playerManager: PlayerManager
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        playerManager = PlayerManager(this, lifecycleScope)
        playerManager.connect()

        val app = application as StreamCastApp
        viewModel = ViewModelProvider(
            this,
            viewModelFactory {
                initializer {
                    MainViewModel(
                        repository = app.container.libraryRepository,
                        searchProvider = app.container.searchProvider,
                        settings = app.container.settingsRepository,
                        playback = playerManager,
                    )
                }
            },
        )[MainViewModel::class.java]

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            StreamCastTheme(state.themeMode) {
                MainScreen(
                    viewModel = viewModel,
                    onImportOpml = { importLauncher.launch(arrayOf("*/*")) },
                    onExportOpml = { exportLauncher.launch("streamcast-subscriptions.opml") },
                )
            }
        }
    }

    override fun onDestroy() {
        // The playback service keeps playing; only the controller goes away.
        playerManager.release()
        super.onDestroy()
    }
}