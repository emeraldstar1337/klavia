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
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.toArgb
import dev.klavia.core.model.ThemePalette
import dev.klavia.ime.R
import dev.klavia.ime.ui.theme.KlaviaColorSchemes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

@Immutable
data class InlineAutofillState(
    val pinnedViews: List<View> = emptyList(),
    val regularViews: List<View> = emptyList(),
) {
    val isEmpty: Boolean get() = pinnedViews.isEmpty() && regularViews.isEmpty()
}

/**
 * Bridges Android 11+ Inline Autofill (Bitwarden, KeePassDX, Google Password Manager, SMS OTP)
 * into Klavia's M3E top strip.
 *
 * Key invariants:
 * - Provides MAX_INLINE_SUGGESTIONS explicit presentation specs (not just 1) so password managers
 *   like Bitwarden include BOTH matching credentials AND the "Open Bitwarden vault" picker chip.
 * - Bounds regular chip maxW to the real available center strip width so rounded corners are never
 *   clipped flat and secondary chips remain reachable.
 * - Keeps pinned suggestions (isPinned == true, e.g. Bitwarden shield icon) in a dedicated fixed
 *   slot so the user can always open the vault directly.
 */
class InlineAutofillHandler(
    private val context: Context,
) {
    private val _inlineState = MutableStateFlow(InlineAutofillState())
    val inlineState: StateFlow<InlineAutofillState> = _inlineState.asStateFlow()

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

        // Center strip sits between [ Master 38dp ] and [ Clipboard 38dp ][ Emoji 38dp ] plus shell/row padding.
        val availableCenterDp = (screenWidthDp - 16f - (38f * 3f) - (6f * 3f) - 4f).coerceAtLeast(156f)
        // Leave breathing room so rounded corners stay crisp and a pinned vault chip fits cleanly beside a credential chip.
        val regularMaxWDp = (availableCenterDp - 44f).coerceIn(136f, 220f)

        val minW = (32 * density).toInt()
        val maxW = (regularMaxWDp * density).toInt()
        val minH = (28 * density).toInt()
        val maxH = (36 * density).toInt()
        val padH = (10 * density).toInt()
        val singlePad = (7 * density).toInt()
        val iconSize = (18 * density).toInt()
        val marginSmall = (4 * density).toInt()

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
                    .setLayoutMargin(marginSmall, 0, marginSmall, 0)
                    .build(),
            )
            .setSubtitleStyle(
                TextViewStyle.Builder()
                    .setTextColor(scheme.onTertiaryContainer.copy(alpha = 0.78f).toArgb())
                    .setTextSize(11f)
                    .setLayoutMargin(0, 0, marginSmall, 0)
                    .build(),
            )
            .setStartIconStyle(
                ImageViewStyle.Builder()
                    .setMaxWidth(iconSize)
                    .setMaxHeight(iconSize)
                    .setLayoutMargin(0, 0, marginSmall, 0)
                    .build(),
            )
            .setEndIconStyle(
                ImageViewStyle.Builder()
                    .setMaxWidth(iconSize)
                    .setMaxHeight(iconSize)
                    .setLayoutMargin(marginSmall, 0, 0, 0)
                    .build(),
            )
            .build()

        val stylesBundle = UiVersions.newStylesBuilder()
            .addStyle(style)
            .build()

        val regularSpec = InlinePresentationSpec.Builder(Size(minW, minH), Size(maxW, maxH))
            .setStyle(stylesBundle)
            .build()

        // Provide explicit specs for every slot (Bitwarden checks inlinePresentationSpecs.size to
        // decide how many credentials + "Open Bitwarden vault" chips to return).
        val specs = List(MAX_INLINE_SUGGESTIONS) { regularSpec }

        return InlineSuggestionsRequest.Builder(specs)
            .setMaxSuggestionCount(MAX_INLINE_SUGGESTIONS)
            .setSupportedLocales(context.resources.configuration.locales)
            .setExtras(uiExtras)
            .build()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun onResponse(response: InlineSuggestionsResponse, mainExecutor: Executor): Boolean {
        val gen = requestGeneration.incrementAndGet()
        val suggestions = response.inlineSuggestions
        if (suggestions.isEmpty()) {
            _inlineState.value = InlineAutofillState()
            return true
        }

        val density = context.resources.displayMetrics.density
        val preferredH = (36 * density).toInt()

        val pinnedEntries = suggestions.filter { it.info.isPinned }
        val regularEntries = suggestions.filterNot { it.info.isPinned }

        val inflatedPinned = arrayOfNulls<View>(pinnedEntries.size)
        val inflatedRegular = arrayOfNulls<View>(regularEntries.size)

        fun publish() {
            if (requestGeneration.get() != gen) return
            _inlineState.value = InlineAutofillState(
                pinnedViews = inflatedPinned.filterNotNull(),
                regularViews = inflatedRegular.filterNotNull(),
            )
        }

        fun inflateInto(
            list: List<android.view.inputmethod.InlineSuggestion>,
            target: Array<View?>,
        ) {
            list.forEachIndexed { idx, suggestion ->
                val spec = suggestion.info.inlinePresentationSpec
                val targetH = if (spec.minSize.height <= spec.maxSize.height) {
                    preferredH.coerceIn(spec.minSize.height, spec.maxSize.height)
                } else {
                    preferredH
                }
                val targetSize = Size(ViewGroup.LayoutParams.WRAP_CONTENT, targetH)
                runCatching {
                    suggestion.inflate(context, targetSize, mainExecutor) { view ->
                        if (requestGeneration.get() != gen) return@inflate
                        if (view != null) {
                            view.setZOrderedOnTop(true)
                            target[idx] = view
                            publish()
                        }
                    }
                }
            }
        }

        inflateInto(pinnedEntries, inflatedPinned)
        inflateInto(regularEntries, inflatedRegular)
        return true
    }

    fun clear() {
        requestGeneration.incrementAndGet()
        _inlineState.value = InlineAutofillState()
    }

    companion object {
        private const val MAX_INLINE_SUGGESTIONS = 6
    }
}
