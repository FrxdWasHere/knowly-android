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
}
