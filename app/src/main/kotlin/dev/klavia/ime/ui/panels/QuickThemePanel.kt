package dev.klavia.ime.ui.panels

import android.os.Build
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.klavia.core.model.KlaviaSettings
import dev.klavia.core.model.ThemeMode
import dev.klavia.core.model.ThemePalette
import dev.klavia.ime.ui.theme.KlaviaColorSchemes

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QuickThemePanel(
    settings: KlaviaSettings,
    panelHeightDp: Int,
    onToggleDynamicColor: (Boolean) -> Unit,
    onSelectPalette: (ThemePalette) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onToggleBorders: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onBackToKeyboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(panelHeightDp.dp)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Row 1: M3E Connected Button Group for Theme Mode (2dp inner gap)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val modes = ThemeMode.entries
            modes.forEachIndexed { idx, mode ->
                val selected = settings.themeMode == mode
                val shape = when {
                    selected -> RoundedCornerShape(20.dp)
                    idx == 0 -> RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp, topEnd = 6.dp, bottomEnd = 6.dp)
                    idx == modes.lastIndex -> RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp)
                    else -> RoundedCornerShape(6.dp)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(shape)
                        .background(if (selected) colors.primary else colors.secondaryContainer)
                        .clickable { onSelectThemeMode(mode) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = mode.displayNameRu,
                        style = if (selected) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge,
                        color = if (selected) colors.onPrimary else colors.onSecondaryContainer,
                    )
                }
            }
        }

        // Row 2: Palettes + Dynamic Color
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val dynSelected = settings.useDynamicColor
                val dynRadius by animateDpAsState(
                    targetValue = if (dynSelected) 12.dp else 20.dp,
                    animationSpec = motion.fastSpatialSpec(),
                    label = "dynRadius",
                )
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(dynRadius))
                        .background(if (dynSelected) colors.tertiaryContainer else colors.surfaceContainerHigh)
                        .clickable { onToggleDynamicColor(!dynSelected) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Обои",
                        style = if (dynSelected) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge,
                        color = if (dynSelected) colors.onTertiaryContainer else colors.onSurface,
                    )
                }
            }

            ThemePalette.entries.forEach { pal ->
                val selected = !settings.useDynamicColor && settings.palette == pal
                val swatchRadius by animateDpAsState(
                    targetValue = if (selected) 12.dp else 22.dp,
                    animationSpec = motion.fastSpatialSpec(),
                    label = "swatchRadius",
                )
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(swatchRadius))
                        .background(KlaviaColorSchemes.swatchColor(pal))
                        .clickable {
                            if (settings.useDynamicColor) onToggleDynamicColor(false)
                            onSelectPalette(pal)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = pal.displayNameRu,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        // Row 3: Key borders toggle + Back + All Settings
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.secondaryContainer)
                    .clickable(onClick = onBackToKeyboard)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Готово",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = colors.onSecondaryContainer,
                )
            }

            val borderRadius by animateDpAsState(
                targetValue = if (settings.showKeyBorders) 12.dp else 20.dp,
                animationSpec = motion.fastSpatialSpec(),
                label = "borderRadius",
            )
            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(borderRadius))
                    .background(if (settings.showKeyBorders) colors.primaryContainer else colors.surfaceContainerHigh)
                    .clickable { onToggleBorders(!settings.showKeyBorders) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (settings.showKeyBorders) "Рамки: вкл" else "Рамки: выкл",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (settings.showKeyBorders) colors.onPrimaryContainer else colors.onSurface,
                )
            }

            Row(
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.surfaceContainerHigh)
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = colors.onSurface,
                    modifier = Modifier.size(17.dp),
                )
                Text(
                    text = "Все",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface,
                )
            }
        }
    }
}
