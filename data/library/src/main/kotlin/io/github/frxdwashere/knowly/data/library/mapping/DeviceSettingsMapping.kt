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
): DeviceSettings = DeviceSettings(
    theme = theme?.takeIf { it in validThemes } ?: "system",
    languageTag = languageTag?.takeIf { it in validLanguageTags } ?: "system",
    potatoMode = potatoMode ?: false,
    activeProfile = activeProfile
        ?.let { runCatching { AppProfile.valueOf(it) }.getOrNull() }
        ?: AppProfile.DEMO,
)

