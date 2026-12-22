package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeviceSettings

/**
 * Pure device-settings validation/defaulting (Wave 3 slice A), split
 * from the DataStore store so it unit-tests on plain JVM. Device
 * settings are device-local only: theme, language, Potato mode, and
 * the active profile never enter import/export payloads.
 */

val validThemes: Set<String> = setOf("system", "light", "dark")
val validLanguageTags: Set<String> = setOf("system", "en", "fil")
val validEntryChoices: Set<String> =
    setOf("new_account", "existing_account", "local", "demo", "signed_out")

/**
 * Pure validation/defaulting for stored values, unit-tested without
 * Android: unknown theme/language/profile values fall back to the
 * [DeviceSettings] defaults instead of crashing the shell.
 */
fun deviceSettingsFrom(
    theme: String?,
    languageTag: String?,
    potatoMode: Boolean?,
    activeProfile: String?,
    entryChoice: String? = null,
    onboardingDone: Boolean? = null,
    studyGoal: String? = null,
    subjects: String? = null,
    studyLevel: String? = null,
    dailyMinutes: Int? = null,
    examDate: String? = null,
    preferredMode: String? = null,
    notificationsWanted: Boolean? = null,
    examPlanDate: String? = null,
    examPlanCapacity: Int? = null,
): DeviceSettings = DeviceSettings(
    theme = theme?.takeIf { it in validThemes } ?: "system",
    languageTag = languageTag?.takeIf { it in validLanguageTags } ?: "system",
    potatoMode = potatoMode ?: false,
    activeProfile = activeProfile
        ?.let { runCatching { AppProfile.valueOf(it) }.getOrNull() }
        ?: AppProfile.DEMO,
    // Unknown/corrupt choice = no choice: the login page shows first
    // rather than guessing a route into the app.
    entryChoice = entryChoice?.takeIf { it in validEntryChoices } ?: "",
    onboardingDone = onboardingDone ?: false,
    studyGoal = studyGoal ?: "",
    subjects = subjects ?: "",
    studyLevel = studyLevel ?: "",
    dailyMinutes = dailyMinutes ?: 0,
    examDate = examDate ?: "",
    preferredMode = preferredMode ?: "",
    notificationsWanted = notificationsWanted ?: false,
    // Planner date must be a real ISO date; capacity clamps to web 1..200.
    examPlanDate = examPlanDate
        ?.takeIf { runCatching { java.time.LocalDate.parse(it) }.isSuccess } ?: "",
    examPlanCapacity = (examPlanCapacity ?: 30).coerceIn(1, 200),
)

