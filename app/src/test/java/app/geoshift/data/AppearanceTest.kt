package app.geoshift.data

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class AppearanceTest {
    @Test fun legacySettingsAndBackups() {
        val settings = Json.decodeFromString(Settings.serializer(), """{"theme":"DARK"}""")
        assertEquals(VisualStyle.AURORA, settings.visualStyle)
        assertEquals(ThemeMode.DARK, settings.theme)
        val old = Json.decodeFromString(PortableSettings.serializer(),
            """{"theme":"LIGHT","haptics":true,"glass":true,"lowPower":false,"joystickSize":172,"opacity":100,"dock":false,"showMarkers":true}""")
        val restored = old.applyTo(settings.copy(visualStyle = VisualStyle.FOREST))
        assertEquals(VisualStyle.FOREST, restored.visualStyle)
        assertEquals(ThemeMode.LIGHT, restored.theme)
    }

    @Test fun stylesPersistWithoutChangingPowerPreferences() {
        for (style in VisualStyle.entries) for (mode in ThemeMode.entries) for (low in listOf(false, true)) {
            val settings = Settings(visualStyle = style, theme = mode, lowPerformanceMode = low)
            val text = Json.encodeToString(PortableSettings.serializer(), PortableSettings.from(settings))
            val restored = Json.decodeFromString(PortableSettings.serializer(), text).applyTo(Settings())
            assertEquals(settings, restored)
            assertEquals(!low, restored.tabBarGlassEnabled)
            assertEquals(!low, restored.hapticsEnabled)
            assertTrue(restored.copy(lowPerformanceMode = false).tabBarGlassEnabled)
            assertFalse(restored.copy(tabBarGlass = false, lowPerformanceMode = false).tabBarGlassEnabled)
        }
    }
}
