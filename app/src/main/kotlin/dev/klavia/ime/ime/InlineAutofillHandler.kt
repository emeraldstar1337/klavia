package dev.klavia.ime.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.ImageViewStyle
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import androidx.compose.ui.graphics.toArgb
import dev.klavia.core.model.ThemePalette
import dev.klavia.ime.R
import dev.klavia.ime.ui.theme.KlaviaColorSchemes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Bridges Android 11+ Inline Autofill (Bitwarden, KeePassDX, Google Password Manager, SMS OTP)
 * into Klavia's M3E top strip.
 */
class InlineAutofillHandler(
    private val context: Context,
) {
    private val _inlineViews = MutableStateFlow<List<View>>(emptyList())
    val inlineViews: StateFlow<List<View>> = _inlineViews.asStateFlow()

    private val requestGeneration = AtomicLong(0L)

    @RequiresApi(Build.VERSION_CODES.R)
    @SuppressLint("RestrictedApi")
    fun createRequest(
        uiExtras: Bundle,
        palette: ThemePalette,
        useDynamicColor: Boolean,
        darkTheme: Boolean,
        incognito: Boolean,
        amoledBlack: Boolean = false,
        customAccentArgb: Long? = null,
    ): InlineSuggestionsRequest {
        val dm = context.resources.displayMetrics
        val density = dm.density
        val screenWidthDp = dm.widthPixels / density

        // TopBarHeight is 50dp with 4dp vertical padding -> 42dp inner height.
        // Center strip sits between [ Master 38dp ] and [ Clipboard 38dp ][ Emoji 38dp ].
        // Keep maxH = 42dp (>= 40dp required by Bitwarden / AndroidX InlineSuggestionUi) and
        // maxW matched to the center strip so pills stay cleanly rounded without clipping flat.
        val availableCenterDp = (screenWidthDp - 16f - (38f * 3f) - (6f * 3f) - 6f).coerceIn(200f, 280f)

        val minW = (32 * density).toInt()
        val maxW = (availableCenterDp * density).toInt()
        val minH = (26 * density).toInt()
        val maxH = (42 * density).toInt()
        val padH = (11 * density).toInt()
        val singlePad = (8 * density).toInt()
        val iconSize = (18 * density).toInt()
        val subPadStart = (4 * density).toInt()

        val scheme = KlaviaColorSchemes.resolve(
            context = context,
            palette = palette,
            useDynamicColor = useDynamicColor,
            darkTheme = darkTheme,
            incognito = incognito,
            amoledBlack = amoledBlack,
            customAccentArgb = customAccentArgb,
        )
        val chipBg = Icon.createWithResource(context, R.drawable.bg_inline_autofill_chip)
            .setTint(scheme.tertiaryContainer.toArgb())
        val singleIconBg = Icon.createWithResource(context, R.drawable.bg_inline_autofill_chip)
            .setTint(scheme.secondaryContainer.toArgb())

        val style = InlineSuggestionUi.newStyleBuilder()
            .setChipStyle(
                ViewStyle.Builder()
                    .setBackground(chipBg)
                    .setPadding(padH, 0, padH, 0)
                    .build(),
            )
            .setSingleIconChipStyle(
                ViewStyle.Builder()
                    .setBackground(singleIconBg)
                    .setPadding(singlePad, 0, singlePad, 0)
                    .build(),
            )
            .setSingleIconChipIconStyle(
                ImageViewStyle.Builder()
                    .setMaxWidth(iconSize)
                    .setMaxHeight(iconSize)
                    .build(),
            )
            .setTitleStyle(
                TextViewStyle.Builder()
                    .setTextColor(scheme.onTertiaryContainer.toArgb())
                    .setTextSize(13f)
                    .build(),
            )
            .setSubtitleStyle(
                TextViewStyle.Builder()
                    .setTextColor(scheme.onTertiaryContainer.copy(alpha = 0.78f).toArgb())
                    .setTextSize(11f)
                    .setPadding(subPadStart, 0, 0, 0)
                    .build(),
            )
            .setStartIconStyle(
                ImageViewStyle.Builder()
                    .setMaxWidth(iconSize)
                    .setMaxHeight(iconSize)
                    .build(),
            )
            .setEndIconStyle(
                ImageViewStyle.Builder()
                    .setMaxWidth(iconSize)
                    .setMaxHeight(iconSize)
                    .build(),
            )
            .build()

        val stylesBundle = UiVersions.newStylesBuilder()
            .addStyle(style)
            .build()

        val spec = InlinePresentationSpec.Builder(Size(minW, minH), Size(maxW, maxH))
            .setStyle(stylesBundle)
            .build()

        // Supply explicit specs for multiple slots so Bitwarden includes both vault picker and credentials.
        val specs = List(MAX_SPEC_SLOTS) { spec }

        return InlineSuggestionsRequest.Builder(specs)
            .setMaxSuggestionCount(InlineSuggestionsRequest.SUGGESTION_COUNT_UNLIMITED)
            .setSupportedLocales(context.resources.configuration.locales)
            .setExtras(uiExtras)
            .build()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun onResponse(response: InlineSuggestionsResponse, mainExecutor: Executor): Boolean {
        val gen = requestGeneration.incrementAndGet()
        val suggestions = response.inlineSuggestions
        if (suggestions.isEmpty()) {
            _inlineViews.value = emptyList()
            return true
        }

        val density = context.resources.displayMetrics.density
        val preferredH = (38 * density).toInt()
        // Put pinned vault chips (e.g. Bitwarden shield button) FIRST so users can always open the vault immediately.
        val ordered = suggestions.sortedBy { if (it.info.isPinned) 0 else 1 }
        val inflated = arrayOfNulls<View>(ordered.size)
        val remaining = AtomicInteger(ordered.size)

        ordered.forEachIndexed { idx, suggestion ->
            val spec = suggestion.info.inlinePresentationSpec
            val targetH = if (spec.minSize.height <= spec.maxSize.height) {
                preferredH.coerceIn(spec.minSize.height, spec.maxSize.height)
            } else {
                preferredH
            }
            val targetSize = Size(ViewGroup.LayoutParams.WRAP_CONTENT, targetH)
            val result = runCatching {
                suggestion.inflate(context, targetSize, mainExecutor) { view ->
                    if (requestGeneration.get() != gen) return@inflate
                    if (view != null) {
                        view.setZOrderedOnTop(true)
                        inflated[idx] = view
                    }
                    // Coalesce into a single UI update once all chips finish inflating (avoids recomposition storms)
                    if (remaining.decrementAndGet() <= 0 && requestGeneration.get() == gen) {
                        _inlineViews.value = inflated.filterNotNull()
                    }
                }
            }
            if (result.isFailure) {
                if (remaining.decrementAndGet() <= 0 && requestGeneration.get() == gen) {
                    _inlineViews.value = inflated.filterNotNull()
                }
            }
        }
        return true
    }

    fun clear() {
        requestGeneration.incrementAndGet()
        _inlineViews.value = emptyList()
    }

    companion object {
        private const val MAX_SPEC_SLOTS = 6
    }
}
