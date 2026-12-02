package dev.klavia.ime.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Size
import android.view.View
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
import java.util.concurrent.atomic.AtomicLong

/**
 * Bridges Android 11+ Inline Autofill (Bitwarden, KeePassDX, SMS OTP) into Klavia's M3E top strip.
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
        palette: ThemePalette,
        useDynamicColor: Boolean,
        darkTheme: Boolean,
        incognito: Boolean,
    ): InlineSuggestionsRequest {
        val density = context.resources.displayMetrics.density
        val minW = (64 * density).toInt()
        val maxW = (240 * density).toInt()
        val chipH = (34 * density).toInt()
        val padH = (12 * density).toInt()
        val iconSize = (18 * density).toInt()

        val scheme = KlaviaColorSchemes.resolve(
            context = context,
            palette = palette,
            useDynamicColor = useDynamicColor,
            darkTheme = darkTheme,
            incognito = incognito,
        )
        val chipBg = Icon.createWithResource(context, R.drawable.bg_inline_autofill_chip)
            .setTint(scheme.tertiaryContainer.toArgb())

        val style = InlineSuggestionUi.newStyleBuilder()
            .setChipStyle(
                ViewStyle.Builder()
                    .setBackground(chipBg)
                    .setPadding(padH, 0, padH, 0)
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
            .build()

        val stylesBundle = UiVersions.newStylesBuilder()
            .addStyle(style)
            .build()

        val spec = InlinePresentationSpec.Builder(Size(minW, chipH), Size(maxW, chipH))
            .setStyle(stylesBundle)
            .build()

        return InlineSuggestionsRequest.Builder(listOf(spec))
            .setMaxSuggestionCount(5)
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
        val targetSize = Size(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            (34 * density).toInt(),
        )
        val inflated = Array<View?>(suggestions.size) { null }
        var remaining = suggestions.size

        suggestions.forEachIndexed { idx, suggestion ->
            suggestion.inflate(context, targetSize, mainExecutor) { view ->
                if (requestGeneration.get() != gen) return@inflate
                inflated[idx] = view
                remaining--
                if (remaining <= 0 && requestGeneration.get() == gen) {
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
}
