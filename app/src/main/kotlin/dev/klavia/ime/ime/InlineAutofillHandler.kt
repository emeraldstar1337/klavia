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
import android.widget.inline.InlineContentView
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
        // Generous bounds so both compact pinned icon chips (e.g. Bitwarden shield) and wide
        // credential chips match the Autofill provider's presentation spec cleanly.
        val minW = (32 * density).toInt()
        val maxW = minOf(dm.widthPixels, (320 * density).toInt()).coerceAtLeast((220 * density).toInt())
        val minH = (26 * density).toInt()
        val maxH = (40 * density).toInt()
        val padH = (12 * density).toInt()
        val singlePad = (8 * density).toInt()
        val iconSize = (20 * density).toInt()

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
                    .setTextColor(scheme.onTertiaryContainer.copy(alpha = 0.8f).toArgb())
                    .setTextSize(11f)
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

        return InlineSuggestionsRequest.Builder(listOf(spec))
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
        val preferredH = (36 * density).toInt()
        val inflated = arrayOfNulls<View>(suggestions.size)

        // Show regular suggestions first and pinned utility icons (e.g. "Open Bitwarden") cleanly ordered
        val ordered = suggestions.sortedBy { if (it.info.isPinned) 1 else 0 }

        ordered.forEachIndexed { idx, suggestion ->
            val spec = suggestion.info.inlinePresentationSpec
            val targetH = if (spec != null && spec.minSize.height <= spec.maxSize.height) {
                preferredH.coerceIn(spec.minSize.height, spec.maxSize.height)
            } else {
                preferredH
            }
            val targetSize = Size(ViewGroup.LayoutParams.WRAP_CONTENT, targetH)
            runCatching {
                suggestion.inflate(context, targetSize, mainExecutor) { view ->
                    if (requestGeneration.get() != gen) return@inflate
                    if (view != null) {
                        if (view is InlineContentView) {
                            view.setZOrderedOnTop(true)
                        }
                        inflated[idx] = view
                        // Emit progressively so the first ready Bitwarden chip renders immediately
                        _inlineViews.value = inflated.filterNotNull()
                    }
                }
            }
        }
        return true
    }

    fun clear() {
        requestGeneration.incrementAndGet()
        _inlineViews.value = emptyList()
    }
}
