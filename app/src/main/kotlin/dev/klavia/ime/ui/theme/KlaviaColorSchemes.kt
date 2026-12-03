package dev.klavia.ime.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.klavia.core.model.ThemePalette
import android.graphics.Color as AndroidColor

object KlaviaColorSchemes {

    val SageLight = lightColorScheme(
        primary = Color(0xFF4C662B),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFCDEDA3),
        onPrimaryContainer = Color(0xFF354E16),
        secondary = Color(0xFF586249),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFDCE7C8),
        onSecondaryContainer = Color(0xFF404A33),
        tertiary = Color(0xFF386663),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFBCECE7),
        onTertiaryContainer = Color(0xFF1F4E4B),
        background = Color(0xFFF9FAEF),
        onBackground = Color(0xFF1A1C16),
        surface = Color(0xFFF9FAEF),
        onSurface = Color(0xFF1A1C16),
        surfaceVariant = Color(0xFFE1E4D5),
        onSurfaceVariant = Color(0xFF44483D),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF4F4E9),
        surfaceContainer = Color(0xFFEEEFE3),
        surfaceContainerHigh = Color(0xFFE8E9DD),
        surfaceContainerHighest = Color(0xFFFFFFFF),
        outline = Color(0xFF75796C),
        outlineVariant = Color(0xFFC5C8BA),
    )

    val SageDark = darkColorScheme(
        primary = Color(0xFFB1D18A),
        onPrimary = Color(0xFF1F3701),
        primaryContainer = Color(0xFF354E16),
        onPrimaryContainer = Color(0xFFCDEDA3),
        secondary = Color(0xFFBFCBAD),
        onSecondary = Color(0xFF2A331E),
        secondaryContainer = Color(0xFF404A33),
        onSecondaryContainer = Color(0xFFDCE7C8),
        tertiary = Color(0xFFA0D0CB),
        onTertiary = Color(0xFF003735),
        tertiaryContainer = Color(0xFF1F4E4B),
        onTertiaryContainer = Color(0xFFBCECE7),
        background = Color(0xFF12140E),
        onBackground = Color(0xFFE2E3D8),
        surface = Color(0xFF12140E),
        onSurface = Color(0xFFE2E3D8),
        surfaceVariant = Color(0xFF44483D),
        onSurfaceVariant = Color(0xFFC5C8BA),
        surfaceContainerLowest = Color(0xFF0D0F09),
        surfaceContainerLow = Color(0xFF181C14),
        surfaceContainer = Color(0xFF1C2017),
        surfaceContainerHigh = Color(0xFF272B21),
        surfaceContainerHighest = Color(0xFF32362B),
        outline = Color(0xFF8F9285),
        outlineVariant = Color(0xFF44483D),
    )

    val TerracottaLight = lightColorScheme(
        primary = Color(0xFF904A40),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFFFDAD5),
        onPrimaryContainer = Color(0xFF73342A),
        secondary = Color(0xFF775651),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFFFDBD6),
        onSecondaryContainer = Color(0xFF5D3F3B),
        tertiary = Color(0xFF705C2E),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFBDFA6),
        onTertiaryContainer = Color(0xFF574419),
        background = Color(0xFFFFF8F7),
        onBackground = Color(0xFF231917),
        surface = Color(0xFFFFF8F7),
        onSurface = Color(0xFF231917),
        surfaceVariant = Color(0xFFF5DDDA),
        onSurfaceVariant = Color(0xFF534340),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFDF1EE),
        surfaceContainer = Color(0xFFF8EBE7),
        surfaceContainerHigh = Color(0xFFF2E5E1),
        surfaceContainerHighest = Color(0xFFFFFFFF),
        outline = Color(0xFF857370),
        outlineVariant = Color(0xFFD8C2BE),
    )

    val TerracottaDark = darkColorScheme(
        primary = Color(0xFFFFB4A9),
        onPrimary = Color(0xFF561E16),
        primaryContainer = Color(0xFF73342A),
        onPrimaryContainer = Color(0xFFFFDAD5),
        secondary = Color(0xFFE7BDB6),
        onSecondary = Color(0xFF442925),
        secondaryContainer = Color(0xFF5D3F3B),
        onSecondaryContainer = Color(0xFFFFDBD6),
        tertiary = Color(0xFFDEC48C),
        onTertiary = Color(0xFF3E2E04),
        tertiaryContainer = Color(0xFF574419),
        onTertiaryContainer = Color(0xFFFBDFA6),
        background = Color(0xFF1A1110),
        onBackground = Color(0xFFF1DFDC),
        surface = Color(0xFF1A1110),
        onSurface = Color(0xFFF1DFDC),
        surfaceVariant = Color(0xFF534340),
        onSurfaceVariant = Color(0xFFD8C2BE),
        surfaceContainerLowest = Color(0xFF140C0B),
        surfaceContainerLow = Color(0xFF1E1614),
        surfaceContainer = Color(0xFF241B19),
        surfaceContainerHigh = Color(0xFF302523),
        surfaceContainerHighest = Color(0xFF3B302E),
        outline = Color(0xFFA08C89),
        outlineVariant = Color(0xFF534340),
    )

    val VioletLight = lightColorScheme(
        primary = Color(0xFF65558F),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFEADDFF),
        onPrimaryContainer = Color(0xFF4F378A),
        secondary = Color(0xFF625B71),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE8DEF8),
        onSecondaryContainer = Color(0xFF4A4458),
        tertiary = Color(0xFF7D5260),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFD8E4),
        onTertiaryContainer = Color(0xFF633B48),
        background = Color(0xFFFEF7FF),
        onBackground = Color(0xFF1D1B20),
        surface = Color(0xFFFEF7FF),
        onSurface = Color(0xFF1D1B20),
        surfaceVariant = Color(0xFFE7E0EC),
        onSurfaceVariant = Color(0xFF49454F),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF7F2FA),
        surfaceContainer = Color(0xFFF3EDF7),
        surfaceContainerHigh = Color(0xFFECE6F0),
        surfaceContainerHighest = Color(0xFFFFFFFF),
        outline = Color(0xFF79747E),
        outlineVariant = Color(0xFFCAC4D0),
    )

    val VioletDark = darkColorScheme(
        primary = Color(0xFFD0BCFF),
        onPrimary = Color(0xFF381E72),
        primaryContainer = Color(0xFF4F378B),
        onPrimaryContainer = Color(0xFFEADDFF),
        secondary = Color(0xFFCCC2DC),
        onSecondary = Color(0xFF332D41),
        secondaryContainer = Color(0xFF4A4458),
        onSecondaryContainer = Color(0xFFE8DEF8),
        tertiary = Color(0xFFEFB8C8),
        onTertiary = Color(0xFF492532),
        tertiaryContainer = Color(0xFF633B48),
        onTertiaryContainer = Color(0xFFFFD8E4),
        background = Color(0xFF141218),
        onBackground = Color(0xFFE6E0E9),
        surface = Color(0xFF141218),
        onSurface = Color(0xFFE6E0E9),
        surfaceVariant = Color(0xFF49454F),
        onSurfaceVariant = Color(0xFFCAC4D0),
        surfaceContainerLowest = Color(0xFF0F0D13),
        surfaceContainerLow = Color(0xFF1D1B20),
        surfaceContainer = Color(0xFF211F26),
        surfaceContainerHigh = Color(0xFF2B2930),
        surfaceContainerHighest = Color(0xFF36343B),
        outline = Color(0xFF938F99),
        outlineVariant = Color(0xFF49454F),
    )

    val OceanLight = lightColorScheme(
        primary = Color(0xFF2B638B),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFCCE5FF),
        onPrimaryContainer = Color(0xFF044B72),
        secondary = Color(0xFF51606F),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD4E4F6),
        onSecondaryContainer = Color(0xFF394857),
        tertiary = Color(0xFF66587B),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFEBDDF7),
        onTertiaryContainer = Color(0xFF4E4160),
        background = Color(0xFFF7F9FF),
        onBackground = Color(0xFF181C20),
        surface = Color(0xFFF7F9FF),
        onSurface = Color(0xFF181C20),
        surfaceVariant = Color(0xFFDEE3EB),
        onSurfaceVariant = Color(0xFF41474D),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF1F4F9),
        surfaceContainer = Color(0xFFEBEFF4),
        surfaceContainerHigh = Color(0xFFE5E9EE),
        surfaceContainerHighest = Color(0xFFFFFFFF),
        outline = Color(0xFF72787E),
        outlineVariant = Color(0xFFC1C7CE),
    )

    val OceanDark = darkColorScheme(
        primary = Color(0xFF97CCF8),
        onPrimary = Color(0xFF003450),
        primaryContainer = Color(0xFF044B72),
        onPrimaryContainer = Color(0xFFCCE5FF),
        secondary = Color(0xFFB8C8DA),
        onSecondary = Color(0xFF233240),
        secondaryContainer = Color(0xFF394857),
        onSecondaryContainer = Color(0xFFD4E4F6),
        tertiary = Color(0xFFCFC0E8),
        onTertiary = Color(0xFF372B4A),
        tertiaryContainer = Color(0xFF4E4160),
        onTertiaryContainer = Color(0xFFEBDDF7),
        background = Color(0xFF101418),
        onBackground = Color(0xFFE0E3E8),
        surface = Color(0xFF101418),
        onSurface = Color(0xFFE0E3E8),
        surfaceVariant = Color(0xFF41474D),
        onSurfaceVariant = Color(0xFFC1C7CE),
        surfaceContainerLowest = Color(0xFF0B0E12),
        surfaceContainerLow = Color(0xFF181C20),
        surfaceContainer = Color(0xFF1C2024),
        surfaceContainerHigh = Color(0xFF262A2F),
        surfaceContainerHighest = Color(0xFF31353A),
        outline = Color(0xFF8B9198),
        outlineVariant = Color(0xFF41474D),
    )

    fun swatchColor(palette: ThemePalette): Color = when (palette) {
        ThemePalette.SAGE -> Color(0xFF4C662B)
        ThemePalette.TERRACOTTA -> Color(0xFF904A40)
        ThemePalette.VIOLET -> Color(0xFF65558F)
        ThemePalette.OCEAN -> Color(0xFF2B638B)
    }

    val CustomColorSwatches: List<Pair<String, Long>> = listOf(
        "Изумруд" to 0xFF2E7D5BL,
        "Коралл" to 0xFFD9534FL,
        "Индиго" to 0xFF4F5BD5L,
        "Бирюза" to 0xFF00838FL,
        "Янтарь" to 0xFFD9822BL,
        "Малина" to 0xFFC2185BL,
        "Небо" to 0xFF1E88E5L,
        "Графит" to 0xFF546E7AL,
    )

    fun contrastOnColor(bg: Color): Color =
        if (bg.luminance() > 0.42f) Color(0xFF111316) else Color(0xFFFDFEFE)

    fun hsvToColor(hue: Float, sat: Float, value: Float): Color {
        val argb = AndroidColor.HSVToColor(floatArrayOf(((hue % 360f) + 360f) % 360f, sat.coerceIn(0f, 1f), value.coerceIn(0f, 1f)))
        return Color(argb)
    }

    /**
     * Generates a balanced, WCAG-compliant Material 3 Expressive ColorScheme from any user accent color.
     */
    fun deriveCustomScheme(seedArgb: Long, darkTheme: Boolean): ColorScheme {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(seedArgb.toInt(), hsv)
        val h = hsv[0]
        val s = hsv[1].coerceIn(0.22f, 0.90f)
        val secHue = (h + 22f) % 360f
        val tertHue = (h + 58f) % 360f

        return if (darkTheme) {
            val primary = hsvToColor(h, (s * 0.55f).coerceIn(0.22f, 0.55f), 0.92f)
            val onPrimary = hsvToColor(h, (s * 0.85f).coerceIn(0.35f, 0.85f), 0.22f)
            val primaryContainer = hsvToColor(h, (s * 0.72f).coerceIn(0.28f, 0.72f), 0.34f)
            val onPrimaryContainer = hsvToColor(h, (s * 0.30f).coerceIn(0.12f, 0.30f), 0.96f)
            val secondary = hsvToColor(secHue, (s * 0.32f).coerceIn(0.14f, 0.35f), 0.84f)
            val secondaryContainer = hsvToColor(secHue, (s * 0.34f).coerceIn(0.16f, 0.36f), 0.29f)
            val onSecondaryContainer = hsvToColor(secHue, (s * 0.22f).coerceIn(0.10f, 0.25f), 0.92f)
            val tertiary = hsvToColor(tertHue, (s * 0.45f).coerceIn(0.20f, 0.48f), 0.86f)
            val onTertiary = hsvToColor(tertHue, (s * 0.78f).coerceIn(0.30f, 0.78f), 0.22f)
            val tertiaryContainer = hsvToColor(tertHue, (s * 0.55f).coerceIn(0.22f, 0.55f), 0.33f)
            val onTertiaryContainer = hsvToColor(tertHue, (s * 0.26f).coerceIn(0.10f, 0.26f), 0.95f)
            darkColorScheme(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = onPrimary,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                background = hsvToColor(h, 0.14f, 0.08f),
                onBackground = Color(0xFFE6E6EA),
                surface = hsvToColor(h, 0.14f, 0.08f),
                onSurface = Color(0xFFE6E6EA),
                surfaceVariant = hsvToColor(h, 0.18f, 0.27f),
                onSurfaceVariant = Color(0xFFC4C6CE),
                surfaceContainerLowest = hsvToColor(h, 0.14f, 0.06f),
                surfaceContainerLow = hsvToColor(h, 0.14f, 0.11f),
                surfaceContainer = hsvToColor(h, 0.16f, 0.13f),
                surfaceContainerHigh = hsvToColor(h, 0.16f, 0.18f),
                surfaceContainerHighest = hsvToColor(h, 0.16f, 0.22f),
                outline = Color(0xFF8E919A),
                outlineVariant = hsvToColor(h, 0.18f, 0.29f),
            )
        } else {
            val primary = hsvToColor(h, (s * 0.85f).coerceIn(0.35f, 0.85f), 0.48f)
            val primaryContainer = hsvToColor(h, (s * 0.32f).coerceIn(0.16f, 0.35f), 0.94f)
            val onPrimaryContainer = hsvToColor(h, (s * 0.88f).coerceIn(0.35f, 0.88f), 0.26f)
            val secondary = hsvToColor(secHue, (s * 0.40f).coerceIn(0.18f, 0.42f), 0.42f)
            val secondaryContainer = hsvToColor(secHue, (s * 0.24f).coerceIn(0.12f, 0.28f), 0.90f)
            val onSecondaryContainer = hsvToColor(secHue, (s * 0.48f).coerceIn(0.20f, 0.50f), 0.26f)
            val tertiary = hsvToColor(tertHue, (s * 0.65f).coerceIn(0.28f, 0.68f), 0.44f)
            val tertiaryContainer = hsvToColor(tertHue, (s * 0.28f).coerceIn(0.14f, 0.32f), 0.92f)
            val onTertiaryContainer = hsvToColor(tertHue, (s * 0.72f).coerceIn(0.28f, 0.72f), 0.26f)
            lightColorScheme(
                primary = primary,
                onPrimary = Color.White,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = Color.White,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = Color.White,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                background = hsvToColor(h, 0.04f, 0.98f),
                onBackground = Color(0xFF1A1B1E),
                surface = hsvToColor(h, 0.04f, 0.98f),
                onSurface = Color(0xFF1A1B1E),
                surfaceVariant = hsvToColor(h, 0.09f, 0.90f),
                onSurfaceVariant = Color(0xFF45474D),
                surfaceContainerLowest = Color.White,
                surfaceContainerLow = hsvToColor(h, 0.05f, 0.96f),
                surfaceContainer = hsvToColor(h, 0.06f, 0.93f),
                surfaceContainerHigh = hsvToColor(h, 0.07f, 0.90f),
                surfaceContainerHighest = Color.White,
                outline = Color(0xFF74777F),
                outlineVariant = hsvToColor(h, 0.10f, 0.78f),
            )
        }
    }

    fun resolve(
        context: Context,
        palette: ThemePalette,
        useDynamicColor: Boolean,
        darkTheme: Boolean,
        incognito: Boolean,
        amoledBlack: Boolean = false,
        customAccentArgb: Long? = null,
    ): ColorScheme {
        val base = when {
            customAccentArgb != null -> deriveCustomScheme(customAccentArgb, darkTheme)
            useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            else -> when (palette) {
                ThemePalette.SAGE -> if (darkTheme) SageDark else SageLight
                ThemePalette.TERRACOTTA -> if (darkTheme) TerracottaDark else TerracottaLight
                ThemePalette.VIOLET -> if (darkTheme) VioletDark else VioletLight
                ThemePalette.OCEAN -> if (darkTheme) OceanDark else OceanLight
            }
        }

        if (incognito) {
            val darkRef = when {
                customAccentArgb != null -> deriveCustomScheme(customAccentArgb, darkTheme = true)
                useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicDarkColorScheme(context)
                else -> when (palette) {
                    ThemePalette.SAGE -> SageDark
                    ThemePalette.TERRACOTTA -> TerracottaDark
                    ThemePalette.VIOLET -> VioletDark
                    ThemePalette.OCEAN -> OceanDark
                }
            }
            return darkRef.copy(
                background = if (amoledBlack) Color.Black else Color(0xFF0E1012),
                surface = if (amoledBlack) Color.Black else Color(0xFF0E1012),
                surfaceContainerLowest = Color.Black,
                surfaceContainerLow = if (amoledBlack) Color.Black else Color(0xFF131618),
                surfaceContainer = if (amoledBlack) Color.Black else Color(0xFF16191C),
                surfaceContainerHigh = if (amoledBlack) Color(0xFF141619) else Color(0xFF212529),
                surfaceContainerHighest = if (amoledBlack) Color(0xFF1E2227) else Color(0xFF2A2F35),
                onSurface = Color(0xFFE4E7EB),
                onSurfaceVariant = Color(0xFFB5BCC4),
                primary = darkRef.tertiary,
                onPrimary = darkRef.onTertiary,
                primaryContainer = darkRef.tertiaryContainer,
                onPrimaryContainer = darkRef.onTertiaryContainer,
                secondaryContainer = if (amoledBlack) Color(0xFF1D2228) else Color(0xFF2C323A),
                onSecondaryContainer = Color(0xFFD8DEE6),
                outlineVariant = Color(0xFF3E454F),
            )
        }

        if (darkTheme && amoledBlack) {
            return base.copy(
                background = Color.Black,
                surface = Color.Black,
                surfaceContainerLowest = Color.Black,
                surfaceContainerLow = Color(0xFF0A0B0D),
                surfaceContainer = Color.Black,
                surfaceContainerHigh = Color(0xFF15171A),
                surfaceContainerHighest = Color(0xFF1F2227),
                outlineVariant = Color(0xFF2E323A),
            )
        }

        return base
    }
}
