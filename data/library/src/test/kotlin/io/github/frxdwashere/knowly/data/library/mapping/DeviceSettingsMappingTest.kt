package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeviceSettings
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pure device-settings defaults/validation (no Android runtime). */
class DeviceSettingsMappingTest {

    @Test fun defaultsWhenNothingStored() {
        assertEquals(
            DeviceSettings(),
            deviceSettingsFrom(null, null, null, null),
        )
        assertEquals(AppProfile.DEMO, deviceSettingsFrom(null, null, null, null).activeProfile)
    }

    @Test fun storedValuesRoundTrip() {
        val settings = deviceSettingsFrom("dark", "fil", true, "LOCAL")
        assertEquals("dark", settings.theme)
        assertEquals("fil", settings.languageTag)
        assertEquals(true, settings.potatoMode)
        assertEquals(AppProfile.LOCAL, settings.activeProfile)
    }

    @Test fun invalidValuesFallBackToDefaults() {
        val settings = deviceSettingsFrom("neon", "xx", null, "ACCOUNT")
        assertEquals("system", settings.theme)
        assertEquals("system", settings.languageTag)
        assertEquals(false, settings.potatoMode)
        assertEquals(AppProfile.DEMO, settings.activeProfile)
    }

    @Test fun entryChoiceRoundTripsAndValidates() {
        // No choice stored yet: login page first.
        assertEquals("", deviceSettingsFrom(null, null, null, null).entryChoice)
        for (choice in listOf("new_account", "existing_account", "local", "demo", "signed_out")) {
            assertEquals(
                choice,
                deviceSettingsFrom(null, null, null, null, entryChoice = choice)
                    .entryChoice,
            )
        }
        // Unknown/corrupt choice falls back to "no choice" rather
        // than guessing a route into the app.
        assertEquals(
            "",
            deviceSettingsFrom(null, null, null, null, entryChoice = "account")
                .entryChoice,
        )
    }

    @Test fun examPlanValidatesAndClamps() {
        val ok = deviceSettingsFrom(
            null, null, null, null,
            examPlanDate = "2026-12-25", examPlanCapacity = 45,
        )
        assertEquals("2026-12-25", ok.examPlanDate)
        assertEquals(45, ok.examPlanCapacity)
        val bad = deviceSettingsFrom(
            null, null, null, null,
            examPlanDate = "next Friday", examPlanCapacity = 10_000,
        )
        assertEquals("", bad.examPlanDate)
        assertEquals(200, bad.examPlanCapacity)
        assertEquals(
            1,
            deviceSettingsFrom(null, null, null, null, examPlanCapacity = 0)
                .examPlanCapacity,
        )
        assertEquals(30, deviceSettingsFrom(null, null, null, null).examPlanCapacity)
    }
}
