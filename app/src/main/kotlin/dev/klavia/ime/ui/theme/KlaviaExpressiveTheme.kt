package dev.klavia.ime.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.klavia.core.model.ThemeMode
import dev.klavia.core.model.ThemePalette

/**
 * Direction B ("Плавные капсулы") geometry tokens mapped onto M3 Expressive's 10-step corner scale.
 */
object KlaviaDirectionBTokens {
    val ShellTopRadius = 28.dp             // M3 CornerExtraLarge
    val LetterRestRadius = 16.dp           // M3 CornerLarge (capsule on 11-key Cyrillic rows)
    val LetterPressedRadius = 8.dp         // M3 CornerSmall
    val ModifierRestRadius = 24.dp         // Optical CornerFull for 42–54dp keys (animatable smoothly)
    val ModifierPressedRadius = 8.dp       // M3 CornerSmall
    val ToggleSelectedRadius = 12.dp       // M3 CornerMedium (M3E toggle round <-> square morph)
    val PrimaryActionRestRadius = 20.dp    // M3 CornerLargeIncreased (deliberate shape tension)
    val PrimaryActionPressedRadius = 12.dp // M3 CornerMedium
    val NumpadRestRadius = 24.dp           // Large soft capsule
    val NumpadPressedRadius = 12.dp        // M3 CornerMedium
    val KeyPopupRadius = 16.dp             // M3 CornerLarge
    val TopBarHeight = 46.dp
    const val PressedScale = 0.93f
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KlaviaExpressiveTheme(
    palette: ThemePalette,
    themeMode: ThemeMode,
    useDynamicColor: Boolean,
    incognito: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val target = KlaviaColorSchemes.resolve(
        context = context,
        palette = palette,
        useDynamicColor = useDynamicColor,
        darkTheme = darkTheme,
        incognito = incognito,
    )

    val motion = MotionScheme.expressive()
    val effectsSpec = motion.defaultEffectsSpec<Color>()

    val animatedScheme: ColorScheme = target.copy(
        primary = animateColorAsState(target.primary, effectsSpec, label = "primary").value,
        onPrimary = animateColorAsState(target.onPrimary, effectsSpec, label = "onPrimary").value,
        primaryContainer = animateColorAsState(target.primaryContainer, effectsSpec, label = "primaryContainer").value,
        onPrimaryContainer = animateColorAsState(target.onPrimaryContainer, effectsSpec, label = "onPrimaryContainer").value,
        secondaryContainer = animateColorAsState(target.secondaryContainer, effectsSpec, label = "secondaryContainer").value,
        onSecondaryContainer = animateColorAsState(target.onSecondaryContainer, effectsSpec, label = "onSecondaryContainer").value,
        tertiary = animateColorAsState(target.tertiary, effectsSpec, label = "tertiary").value,
        onTertiary = animateColorAsState(target.onTertiary, effectsSpec, label = "onTertiary").value,
        tertiaryContainer = animateColorAsState(target.tertiaryContainer, effectsSpec, label = "tertiaryContainer").value,
        onTertiaryContainer = animateColorAsState(target.onTertiaryContainer, effectsSpec, label = "onTertiaryContainer").value,
        surfaceContainer = animateColorAsState(target.surfaceContainer, effectsSpec, label = "surfaceContainer").value,
        surfaceContainerHigh = animateColorAsState(target.surfaceContainerHigh, effectsSpec, label = "surfaceContainerHigh").value,
        surfaceContainerHighest = animateColorAsState(target.surfaceContainerHighest, effectsSpec, label = "surfaceContainerHighest").value,
        onSurface = animateColorAsState(target.onSurface, effectsSpec, label = "onSurface").value,
        onSurfaceVariant = animateColorAsState(target.onSurfaceVariant, effectsSpec, label = "onSurfaceVariant").value,
    )

    MaterialExpressiveTheme(
        colorScheme = animatedScheme,
        motionScheme = motion,
        content = content,
    )
}
