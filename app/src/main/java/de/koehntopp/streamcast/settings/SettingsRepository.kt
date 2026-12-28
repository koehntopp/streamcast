package de.koehntopp.streamcast.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode { AUTO, LIGHT, DARK }

/** Interface so unit tests can fake persistence without a Context. */
interface SettingsStore {
    val themeMode: Flow<ThemeMode>
    suspend fun setThemeMode(mode: ThemeMode)
}

private val Context.dataStore by preferencesDataStore(name = "streamcast-settings")

class SettingsRepository(private val context: Context) : SettingsStore {

    private val themeKey = stringPreferencesKey("theme_mode")

    /** AUTO is the default (ADR 0003). */
    override val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        prefs[themeKey]
            ?.let { stored -> runCatching { ThemeMode.valueOf(stored) }.getOrNull() }
            ?: ThemeMode.AUTO
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[themeKey] = mode.name }
    }
}