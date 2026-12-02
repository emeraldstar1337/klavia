package dev.klavia.ime.ui.panels

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EmojiPanel(
    recentEmojis: List<String>,
    isIncognito: Boolean,
    panelHeightDp: Int,
    onEmojiSelected: (String) -> Unit,
    onBackspace: () -> Unit,
    onBackToKeyboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val allTabs = remember(recentEmojis, isIncognito) {
        buildList {
            if (!isIncognito && recentEmojis.isNotEmpty()) {
                add(EmojiCategory(id = "recent", titleRu = "Недавние", icon = "🕒", emojis = recentEmojis))
            }
            addAll(EmojiData.categories)
        }
    }

    var selectedTabId by remember(allTabs) { mutableStateOf(allTabs.first().id) }
    val currentCategory = allTabs.firstOrNull { it.id == selectedTabId } ?: allTabs.first()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(panelHeightDp.dp),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(8),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(
                items = currentCategory.emojis,
                key = { emoji -> "${currentCategory.id}_$emoji" },
                contentType = { "emoji" },
            ) { emoji ->
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onEmojiSelected(emoji) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = emoji, fontSize = 23.sp)
                }
            }
        }

        // Bottom M3E category strip + АБВ + Backspace
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.secondaryContainer)
                    .clickable(onClick = onBackToKeyboard)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "АБВ",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = colors.onSecondaryContainer,
                )
            }

            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (tab in allTabs) {
                    val selected = tab.id == currentCategory.id
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(if (selected) 12.dp else 18.dp))
                            .background(if (selected) colors.primaryContainer else colors.surfaceContainer)
                            .clickable { selectedTabId = tab.id },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = tab.icon, fontSize = 16.sp)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.secondaryContainer)
                    .clickable(onClick = onBackspace),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Backspace,
                    contentDescription = "Удалить",
                    tint = colors.onSecondaryContainer,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}
