package com.pov.browser.extensions

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.json.JSONObject

/** The colors an extension gives the browser. */
data class ExtensionTheme(val light: ThemeColors?, val dark: ThemeColors?) {
    fun colors(darkTheme: Boolean): ThemeColors? = if (darkTheme) dark else light

    fun toJson(): JSONObject = JSONObject().putOpt("light", light?.toJson()).putOpt("dark", dark?.toJson())

    companion object {
        @Throws(InvalidExtension::class)
        fun parse(json: JSONObject): ExtensionTheme {
            val theme = ExtensionTheme(json.optJSONObject("light")?.let(ThemeColors::parse), json.optJSONObject("dark")?.let(ThemeColors::parse))
            if (theme.light == null && theme.dark == null) throw InvalidExtension("a theme needs light or dark colors")
            return theme
        }
    }
}

/** Four colors, from which all others follow; [surface] is for cards, menus and the address bar. */
data class ThemeColors(val primary: Int, val background: Int, val surface: Int, val text: Int) {
    fun toJson(): JSONObject = JSONObject().put("primary", hex(primary)).put("background", hex(background)).put("surface", hex(surface)).put("text", hex(text))

    fun on(base: ColorScheme): ColorScheme {
        val primary = Color(primary)
        val background = Color(background)
        val surface = Color(surface)
        val text = Color(text)
        val soft = lerp(surface, text, 0.75f)
        val container = lerp(surface, primary, 0.3f)
        return base.copy(
            primary = primary,
            onPrimary = readableOn(primary),
            primaryContainer = container,
            onPrimaryContainer = readableOn(container),
            secondary = primary,
            onSecondary = readableOn(primary),
            secondaryContainer = container,
            onSecondaryContainer = readableOn(container),
            tertiary = primary,
            onTertiary = readableOn(primary),
            tertiaryContainer = container,
            onTertiaryContainer = readableOn(container),
            background = background,
            onBackground = text,
            surface = background,
            onSurface = text,
            surfaceVariant = surface,
            onSurfaceVariant = soft,
            surfaceBright = surface,
            surfaceDim = background,
            surfaceContainerLowest = background,
            surfaceContainerLow = lerp(background, surface, 0.5f),
            surfaceContainer = surface,
            surfaceContainerHigh = surface,
            surfaceContainerHighest = lerp(surface, text, 0.08f),
            outline = lerp(surface, text, 0.5f),
            outlineVariant = lerp(surface, text, 0.2f),
        )
    }

    companion object {
        private val HEX = Regex("#[0-9A-Fa-f]{6}")

        @Throws(InvalidExtension::class)
        fun parse(json: JSONObject): ThemeColors {
            fun color(key: String): Int {
                val value = json.optString(key)
                if (!HEX.matches(value)) throw InvalidExtension("the theme color $key must look like #1a2b3c")
                return 0xFF000000.toInt() or value.drop(1).toInt(16)
            }
            val colors = ThemeColors(color("primary"), color("background"), color("surface"), color("text"))
            // The user must still be able to find the way to turn it off.
            if (contrast(colors.text, colors.background) < MIN_CONTRAST || contrast(colors.text, colors.surface) < MIN_CONTRAST) {
                throw InvalidExtension("the theme text is hard to read: its contrast must be at least $MIN_CONTRAST")
            }
            return colors
        }

        private fun hex(color: Int): String = "#%06x".format(color and 0xFFFFFF)

        private const val MIN_CONTRAST = 4.5f
    }
}

internal fun contrast(a: Int, b: Int): Float {
    val (low, high) = listOf(Color(a).luminance(), Color(b).luminance()).sorted()
    return (high + 0.05f) / (low + 0.05f)
}

private fun readableOn(color: Color): Color = if (color.luminance() > 0.18f) Color.Black else Color.White
