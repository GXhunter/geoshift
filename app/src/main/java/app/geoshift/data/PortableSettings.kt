package app.geoshift.data

import kotlinx.serialization.Serializable

/** Only non-sensitive preferences. Never transfer permissions, scope, keys or search history. */
@Serializable
internal data class PortableSettings(
    val theme: ThemeMode,
    val haptics: Boolean,
    val glass: Boolean,
    val lowPower: Boolean,
    val joystickSize: Int,
    val opacity: Int,
    val dock: Boolean,
    val showMarkers: Boolean,
    val visualStyle: VisualStyle? = null,
) {
    fun applyTo(s: Settings) = s.copy(
        theme = theme, visualStyle = visualStyle ?: s.visualStyle, haptics = haptics, tabBarGlass = glass, lowPerformanceMode = lowPower,
        joystickSizeDp = joystickSize.coerceIn(144,216), joystickOpacity = opacity.coerceIn(40,100),
        joystickDock = dock, showEnvironmentMarkers = showMarkers,
    )

    companion object {
        fun from(s: Settings) = PortableSettings(s.theme, s.haptics, s.tabBarGlass, s.lowPerformanceMode,
            s.joystickSizeDp, s.joystickOpacity, s.joystickDock, s.showEnvironmentMarkers, s.visualStyle)
    }
}
