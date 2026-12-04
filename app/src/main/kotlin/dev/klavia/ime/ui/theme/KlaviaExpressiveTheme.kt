package dev.klavia.ime.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.klavia.core.model.ThemeMode
import dev.klavia.core.model.ThemePalette
import dev.klavia.ime.R

/**
 * Bundled Google Sans (OFL 1.1) variable font family with full Cyrillic + Latin coverage.
 */
@OptIn(ExperimentalTextApi::class)
val KlaviaGoogleSans = FontFamily(
    Font(
        resId = R.font.google_sans,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(450)),
    ),
    Font(
        resId = R.font.google_sans,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(550)),
    ),
    Font(
        resId = R.font.google_sans,
        weight = FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(650)),
    ),
    Font(
        resId = R.font.google_sans,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(750)),
    ),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val KlaviaTypography: Typography = run {
    val base = Typography()
    Typography(
        displayLarge = base.displayLarge.copy(fontFamily = KlaviaGoogleSans),
        displayMedium = base.displayMedium.copy(fontFamily = KlaviaGoogleSans),
        displaySmall = base.displaySmall.copy(fontFamily = KlaviaGoogleSans),
        headlineLarge = base.headlineLarge.copy(fontFamily = KlaviaGoogleSans),
        headlineMedium = base.headlineMedium.copy(fontFamily = KlaviaGoogleSans),
        headlineSmall = base.headlineSmall.copy(fontFamily = KlaviaGoogleSans),
        titleLarge = base.titleLarge.copy(fontFamily = KlaviaGoogleSans),
        titleMedium = base.titleMedium.copy(fontFamily = KlaviaGoogleSans),
        titleSmall = base.titleSmall.copy(fontFamily = KlaviaGoogleSans),
        bodyLarge = base.bodyLarge.copy(fontFamily = KlaviaGoogleSans),
        bodyMedium = base.bodyMedium.copy(fontFamily = KlaviaGoogleSans),
        bodySmall = base.bodySmall.copy(fontFamily = KlaviaGoogleSans),
        labelLarge = base.labelLarge.copy(fontFamily = KlaviaGoogleSans, fontWeight = FontWeight.Medium),
        labelMedium = base.labelMedium.copy(fontFamily = KlaviaGoogleSans, fontWeight = FontWeight.Medium),
        labelSmall = base.labelSmall.copy(fontFamily = KlaviaGoogleSans, fontWeight = FontWeight.Medium),
        displayLargeEmphasized = base.displayLargeEmphasized.copy(fontFamily = KlaviaGoogleSans),
        displayMediumEmphasized = base.displayMediumEmphasized.copy(fontFamily = KlaviaGoogleSans),
        displaySmallEmphasized = base.displaySmallEmphasized.copy(fontFamily = KlaviaGoogleSans),
        headlineLargeEmphasized = base.headlineLargeEmphasized.copy(fontFamily = KlaviaGoogleSans),
        headlineMediumEmphasized = base.headlineMediumEmphasized.copy(fontFamily = KlaviaGoogleSans),
        headlineSmallEmphasized = base.headlineSmallEmphasized.copy(fontFamily = KlaviaGoogleSans),
        titleLargeEmphasized = base.titleLargeEmphasized.copy(fontFamily = KlaviaGoogleSans),
        titleMediumEmphasized = base.titleMediumEmphasized.copy(fontFamily = KlaviaGoogleSans),
        titleSmallEmphasized = base.titleSmallEmphasized.copy(fontFamily = KlaviaGoogleSans),
        bodyLargeEmphasized = base.bodyLargeEmphasized.copy(fontFamily = KlaviaGoogleSans),
        bodyMediumEmphasized = base.bodyMediumEmphasized.copy(fontFamily = KlaviaGoogleSans),
        bodySmallEmphasized = base.bodySmallEmphasized.copy(fontFamily = KlaviaGoogleSans),
        labelLargeEmphasized = base.labelLargeEmphasized.copy(fontFamily = KlaviaGoogleSans, fontWeight = FontWeight.Bold),
        labelMediumEmphasized = base.labelMediumEmphasized.copy(fontFamily = KlaviaGoogleSans, fontWeight = FontWeight.Bold),
        labelSmallEmphasized = base.labelSmallEmphasized.copy(fontFamily = KlaviaGoogleSans, fontWeight = FontWeight.Bold),
    )
}

/**
 * Direction B ("Плавные капсулы") geometry tokens matching reference proportions.
 */
object KlaviaDirectionBTokens {
    val ShellTopRadius = 28.dp             // M3 CornerExtraLarge
    val LetterRestRadius = 28.dp           // True tall stadium capsule (clamped to exact half-width)
    val LetterPressedRadius = 8.dp         // M3 CornerSmall
    val ModifierRestRadius = 28.dp         // True CornerFull pill/circle
    val ModifierPressedRadius = 8.dp       // M3 CornerSmall
    val ToggleSelectedRadius = 12.dp       // M3 CornerMedium (M3E toggle round <-> square morph)
    val PrimaryActionRestRadius = 22.dp    // M3 CornerLargeIncreased sculpted primary pill
    val PrimaryActionPressedRadius = 12.dp // M3 CornerMedium
    val NumpadRestRadius = 28.dp           // Large soft capsule
    val NumpadPressedRadius = 12.dp        // M3 CornerMedium
    val KeyPopupRadius = 16.dp             // M3 CornerLarge
    val TopBarHeight = 50.dp
    const val PressedScale = 0.93f
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KlaviaExpressiveTheme(
    palette: ThemePalette,
    themeMode: ThemeMode,
    useDynamicColor: Boolean,
    incognito: Boolean = false,
    amoledBlack: Boolean = false,
    customAccentArgb: Long? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val target = remember(context, palette, useDynamicColor, darkTheme, incognito, amoledBlack, customAccentArgb) {
        KlaviaColorSchemes.resolve(
            context = context,
            palette = palette,
            useDynamicColor = useDynamicColor,
            darkTheme = darkTheme,
            incognito = incognito,
            amoledBlack = amoledBlack,
            customAccentArgb = customAccentArgb,
        )
    }

    val motion = remember { MotionScheme.expressive() }
    val effectsSpec = remember(motion) { motion.defaultEffectsSpec<Color>() }

    val primary = animateColorAsState(target.primary, effectsSpec, label = "primary").value
    val onPrimary = animateColorAsState(target.onPrimary, effectsSpec, label = "onPrimary").value
    val primaryContainer = animateColorAsState(target.primaryContainer, effectsSpec, label = "primaryContainer").value
    val onPrimaryContainer = animateColorAsState(target.onPrimaryContainer, effectsSpec, label = "onPrimaryContainer").value
    val secondaryContainer = animateColorAsState(target.secondaryContainer, effectsSpec, label = "secondaryContainer").value
    val onSecondaryContainer = animateColorAsState(target.onSecondaryContainer, effectsSpec, label = "onSecondaryContainer").value
    val tertiary = animateColorAsState(target.tertiary, effectsSpec, label = "tertiary").value
    val onTertiary = animateColorAsState(target.onTertiary, effectsSpec, label = "onTertiary").value
    val tertiaryContainer = animateColorAsState(target.tertiaryContainer, effectsSpec, label = "tertiaryContainer").value
    val onTertiaryContainer = animateColorAsState(target.onTertiaryContainer, effectsSpec, label = "onTertiaryContainer").value
    val surfaceContainer = animateColorAsState(target.surfaceContainer, effectsSpec, label = "surfaceContainer").value
    val surfaceContainerHigh = animateColorAsState(target.surfaceContainerHigh, effectsSpec, label = "surfaceContainerHigh").value
    val surfaceContainerHighest = animateColorAsState(target.surfaceContainerHighest, effectsSpec, label = "surfaceContainerHighest").value
    val onSurface = animateColorAsState(target.onSurface, effectsSpec, label = "onSurface").value
    val onSurfaceVariant = animateColorAsState(target.onSurfaceVariant, effectsSpec, label = "onSurfaceVariant").value

    // Memoize ColorScheme so typing keystrokes never allocate a new ColorScheme or recompose all 35 keys
    val animatedScheme: ColorScheme = remember(
        target,
        primary,
        onPrimary,
        primaryContainer,
        onPrimaryContainer,
        secondaryContainer,
        onSecondaryContainer,
        tertiary,
        onTertiary,
        tertiaryContainer,
        onTertiaryContainer,
        surfaceContainer,
        surfaceContainerHigh,
        surfaceContainerHighest,
        onSurface,
        onSurfaceVariant,
    ) {
        target.copy(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = onTertiary,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            surfaceContainerHighest = surfaceContainerHighest,
            onSurface = onSurface,
            onSurfaceVariant = onSurfaceVariant,
        )
    }

    MaterialExpressiveTheme(
        colorScheme = animatedScheme,
        motionScheme = motion,
        typography = KlaviaTypography,
        content = content,
    )
}
