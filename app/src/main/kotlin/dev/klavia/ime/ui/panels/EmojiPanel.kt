package dev.klavia.ime.ui.panels

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.klavia.ime.ui.theme.KlaviaGoogleSans

private enum class EmojiTab { RECENT, ALL }

/**
 * 2-tab Emoji panel rendering all 1,721 official Unicode 18.0 emojis in Google's Android 17 Noto 3D style
 * on every Android version (API 26+):
 * - Tab 1: "Недавние" (Recents)
 * - Tab 2: "Все" (Single smooth scrollable grid of all 1,721 emojis)
 * Uses exact fillMaxSize() inside the fixed-height panel container so entering/leaving never resizes the IME window.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EmojiPanel(
    emojiPack: Noto3dEmojiPack?,
    recentEmojis: List<String>,
    isIncognito: Boolean,
    onEmojiSelected: (String) -> Unit,
    onBackspace: () -> Unit,
    onBackToKeyboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val allEmojis by (emojiPack?.allEmojis?.collectAsState() ?: remember { mutableStateOf(EmojiData.fallbackEmojis) })

    var selectedTab by remember {
        mutableStateOf(if (!isIncognito && recentEmojis.isNotEmpty()) EmojiTab.RECENT else EmojiTab.ALL)
    }

    val displayedEmojis = if (selectedTab == EmojiTab.RECENT) {
        if (isIncognito) emptyList() else recentEmojis
    } else {
        allEmojis
    }

    val allGridState = rememberLazyGridState()
    val recentGridState = rememberLazyGridState()

    Column(
        modifier = modifier.fillMaxSize(),
    ) {
        if (displayedEmojis.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (isIncognito) {
                        "В режиме Инкогнито недавние отключены"
                    } else {
                        "Недавние смайлики появятся здесь"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        } else {
            LazyVerticalGrid(
                state = if (selectedTab == EmojiTab.RECENT) recentGridState else allGridState,
                columns = GridCells.Fixed(8),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(
                    items = displayedEmojis,
                    key = { emoji -> "${selectedTab.name}_$emoji" },
                    contentType = { "emoji3d" },
                ) { emoji ->
                    Noto3dEmojiCell(
                        emoji = emoji,
                        emojiPack = emojiPack,
                        onClick = { onEmojiSelected(emoji) },
                    )
                }
            }
        }

        // Bottom strip: АБВ · [ Недавние | Все ] (M3E Connected 2-tab group) · Backspace
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.secondaryContainer)
                    .clickable(onClick = onBackToKeyboard)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "АБВ",
                    fontFamily = KlaviaGoogleSans,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = colors.onSecondaryContainer,
                )
            }

            // 2-tab M3E Connected Button Group
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val recentSel = selectedTab == EmojiTab.RECENT
                val allSel = selectedTab == EmojiTab.ALL

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(
                            if (recentSel) {
                                RoundedCornerShape(20.dp)
                            } else {
                                RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp, topEnd = 6.dp, bottomEnd = 6.dp)
                            },
                        )
                        .background(if (recentSel) colors.primary else colors.surfaceContainerHigh)
                        .clickable { selectedTab = EmojiTab.RECENT }
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (recentSel) Icons.Rounded.Schedule else Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = if (recentSel) colors.onPrimary else colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Недавние",
                        fontFamily = KlaviaGoogleSans,
                        fontWeight = if (recentSel) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp,
                        color = if (recentSel) colors.onPrimary else colors.onSurface,
                        modifier = Modifier.padding(start = 5.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(
                            if (allSel) {
                                RoundedCornerShape(20.dp)
                            } else {
                                RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp)
                            },
                        )
                        .background(if (allSel) colors.primary else colors.surfaceContainerHigh)
                        .clickable { selectedTab = EmojiTab.ALL }
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (allSel) Icons.Rounded.EmojiEmotions else Icons.Outlined.EmojiEmotions,
                        contentDescription = null,
                        tint = if (allSel) colors.onPrimary else colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Все",
                        fontFamily = KlaviaGoogleSans,
                        fontWeight = if (allSel) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp,
                        color = if (allSel) colors.onPrimary else colors.onSurface,
                        modifier = Modifier.padding(start = 5.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.secondaryContainer)
                    .clickable(onClick = onBackspace),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Backspace,
                    contentDescription = "Удалить",
                    tint = colors.onSecondaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun Noto3dEmojiCell(
    emoji: String,
    emojiPack: Noto3dEmojiPack?,
    onClick: () -> Unit,
) {
    // Synchronous O(1) cache check avoids any 1-frame flicker on preloaded/scrolled items
    var bitmap by remember(emoji, emojiPack) {
        mutableStateOf<ImageBitmap?>(emojiPack?.getCachedBitmap(emoji))
    }
    val hasPackGlyph = emojiPack != null && emojiPack.hasGlyph(emoji)

    if (bitmap == null && emojiPack != null) {
        LaunchedEffect(emoji, emojiPack) {
            bitmap = emojiPack.loadBitmap(emoji)
        }
    }

    Box(
        modifier = Modifier
            .height(42.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val img = bitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = emoji,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.Medium,
                modifier = Modifier.size(30.dp),
            )
        } else if (!hasPackGlyph) {
            // Fallback for rare legacy recent emojis outside the pack
            Text(text = emoji, fontSize = 24.sp)
        }
    }
}
