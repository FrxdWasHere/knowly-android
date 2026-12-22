package io.github.frxdwashere.knowly.data.library.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeviceSettings
import io.github.frxdwashere.knowly.data.library.DeviceSettingsStore
import io.github.frxdwashere.knowly.data.library.mapping.deviceSettingsFrom
import io.github.frxdwashere.knowly.data.library.mapping.validEntryChoices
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
    val ENTRY_CHOICE = stringPreferencesKey("entry_choice")
    val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    val STUDY_GOAL = stringPreferencesKey("study_goal")
    val SUBJECTS = stringPreferencesKey("subjects")
    val STUDY_LEVEL = stringPreferencesKey("study_level")
    val DAILY_MINUTES = intPreferencesKey("daily_minutes")
    val EXAM_DATE = stringPreferencesKey("exam_date")
    val PREFERRED_MODE = stringPreferencesKey("preferred_mode")
    val NOTIFICATIONS = booleanPreferencesKey("notifications_wanted")
    val EXAM_PLAN_DATE = stringPreferencesKey("exam_plan_date")
    val EXAM_PLAN_CAPACITY = intPreferencesKey("exam_plan_capacity")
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
                entryChoice = preferences[DeviceSettingsKeys.ENTRY_CHOICE],
                onboardingDone = preferences[DeviceSettingsKeys.ONBOARDING_DONE],
                studyGoal = preferences[DeviceSettingsKeys.STUDY_GOAL],
                subjects = preferences[DeviceSettingsKeys.SUBJECTS],
                studyLevel = preferences[DeviceSettingsKeys.STUDY_LEVEL],
                dailyMinutes = preferences[DeviceSettingsKeys.DAILY_MINUTES],
                examDate = preferences[DeviceSettingsKeys.EXAM_DATE],
                preferredMode = preferences[DeviceSettingsKeys.PREFERRED_MODE],
                notificationsWanted = preferences[DeviceSettingsKeys.NOTIFICATIONS],
                examPlanDate = preferences[DeviceSettingsKeys.EXAM_PLAN_DATE],
                examPlanCapacity = preferences[DeviceSettingsKeys.EXAM_PLAN_CAPACITY],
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

    override suspend fun saveOnboarding(goal: String, subjects: String, level: String, dailyMinutes: Int, examDate: String, preferredMode: String, notificationsWanted: Boolean) {
        dataStore.edit {
            it[DeviceSettingsKeys.STUDY_GOAL] = goal
            it[DeviceSettingsKeys.SUBJECTS] = subjects
            it[DeviceSettingsKeys.STUDY_LEVEL] = level
            it[DeviceSettingsKeys.DAILY_MINUTES] = dailyMinutes
            it[DeviceSettingsKeys.EXAM_DATE] = examDate
            it[DeviceSettingsKeys.PREFERRED_MODE] = preferredMode
            it[DeviceSettingsKeys.NOTIFICATIONS] = notificationsWanted
            it[DeviceSettingsKeys.ONBOARDING_DONE] = true
        }
    }

    override suspend fun saveExamPlan(date: String, capacity: Int) {
        dataStore.edit {
            it[DeviceSettingsKeys.EXAM_PLAN_DATE] = date
            it[DeviceSettingsKeys.EXAM_PLAN_CAPACITY] = capacity.coerceIn(1, 200)
        }
    }

    override suspend fun setOnboardingDone(done: Boolean) {
        dataStore.edit { it[DeviceSettingsKeys.ONBOARDING_DONE] = done }
    }

    override suspend fun setEntryChoice(
        choice: String,
        profile: AppProfile,
        onboardingDone: Boolean?,
    ) {
        if (choice !in validEntryChoices) return
        // One edit: choice + profile (+ plan-done for existing
        // accounts) land together, never one without the other.
        dataStore.edit {
            it[DeviceSettingsKeys.ENTRY_CHOICE] = choice
            it[DeviceSettingsKeys.ACTIVE_PROFILE] = profile.name
            if (onboardingDone != null) {
                it[DeviceSettingsKeys.ONBOARDING_DONE] = onboardingDone
            }
        }
    }
}
