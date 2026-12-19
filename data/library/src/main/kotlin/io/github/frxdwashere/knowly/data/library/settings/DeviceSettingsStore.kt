package io.github.frxdwashere.knowly.data.library.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeviceSettings
import io.github.frxdwashere.knowly.data.library.DeviceSettingsStore
import io.github.frxdwashere.knowly.data.library.mapping.deviceSettingsFrom
import io.github.frxdwashere.knowly.data.library.mapping.validLanguageTags
import io.github.frxdwashere.knowly.data.library.mapping.validThemes
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * Device-local settings via DataStore Preferences (Wave 3 slice A).
 *
 * Theme, language, Potato mode, and the active profile live here and
 * nowhere else: they are never written to Room settings_json, never
 * part of import/export payloads, and Potato in particular is stripped
 * from backups on both import and export (Phase 0 ruling 7).
 */

private val Context.deviceSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "device_settings",
)

private object DeviceSettingsKeys {
    val THEME = stringPreferencesKey("theme")
    val LANGUAGE_TAG = stringPreferencesKey("language_tag")
    val POTATO_MODE = booleanPreferencesKey("potato_mode")
    val ACTIVE_PROFILE = stringPreferencesKey("active_profile")
}

class DataStoreDeviceSettingsStore(
    private val dataStore: DataStore<Preferences>,
) : DeviceSettingsStore {

    constructor(context: Context) : this(context.applicationContext.deviceSettingsDataStore)

    override val settings: Flow<DeviceSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences ->
            deviceSettingsFrom(
                theme = preferences[DeviceSettingsKeys.THEME],
                languageTag = preferences[DeviceSettingsKeys.LANGUAGE_TAG],
                potatoMode = preferences[DeviceSettingsKeys.POTATO_MODE],
                activeProfile = preferences[DeviceSettingsKeys.ACTIVE_PROFILE],
            )
        }

    override suspend fun setTheme(theme: String) {
        if (theme !in validThemes) return
        dataStore.edit { it[DeviceSettingsKeys.THEME] = theme }
    }

    override suspend fun setLanguageTag(tag: String) {
        if (tag !in validLanguageTags) return
        dataStore.edit { it[DeviceSettingsKeys.LANGUAGE_TAG] = tag }
    }

    override suspend fun setPotatoMode(enabled: Boolean) {
        dataStore.edit { it[DeviceSettingsKeys.POTATO_MODE] = enabled }
    }

    override suspend fun setActiveProfile(profile: AppProfile) {
        dataStore.edit { it[DeviceSettingsKeys.ACTIVE_PROFILE] = profile.name }
    }
}
