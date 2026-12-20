package io.github.frxdwashere.knowly.feature.home

/**
 * Language setting values stored in DeviceSettings.languageTag.
 * "system" follows the device language (Wave 4 H13); existing stored
 * "en"/"fil" values keep working unchanged.
 */
const val LANGUAGE_SYSTEM: String = "system"
const val LANGUAGE_ENGLISH: String = "en"
const val LANGUAGE_FILIPINO: String = "fil"

/**
 * Resolve the stored language choice to a concrete tag Knowly ships.
 * Filipino system locales ("fil", legacy "tl", with any region) map to
 * Filipino; everything else falls back to English, the other shipped
 * language. Pure and unit-tested.
 */
fun resolveLanguageTag(storedTag: String, systemLanguageTag: String?): String =
    when (storedTag.lowercase()) {
        LANGUAGE_FILIPINO -> LANGUAGE_FILIPINO
        LANGUAGE_ENGLISH -> LANGUAGE_ENGLISH
        else -> {
            val system = systemLanguageTag.orEmpty().lowercase()
            val language = system.substringBefore('-').substringBefore('_')
            if (language == LANGUAGE_FILIPINO || language == "tl") {
                LANGUAGE_FILIPINO
            } else {
                LANGUAGE_ENGLISH
            }
        }
    }
