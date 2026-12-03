package dev.klavia.ime.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.klavia.core.model.HapticStrength
import dev.klavia.core.model.KeyCornerStyle
import dev.klavia.core.model.KeyboardHeightPreset
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.KlaviaSettings
import dev.klavia.core.model.OneHandedMode
import dev.klavia.core.model.ThemeMode
import dev.klavia.core.model.ThemePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

private val Context.klaviaDevicePrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "klavia_device_settings",
)

/**
 * Stores non-sensitive keyboard settings in Device-Encrypted storage so Klavia
 * renders with user preferences immediately in Direct Boot (BFU lock screen).
 */
class PreferencesRepository(
    context: Context,
    scope: CoroutineScope,
) {
    private val deviceContext: Context = context.applicationContext.createDeviceProtectedStorageContext()
    private val dataStore: DataStore<Preferences> = deviceContext.klaviaDevicePrefsDataStore

    val settings: StateFlow<KlaviaSettings> = dataStore.data
        .catch { err ->
            if (err is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw err
        }
        .map { prefs -> prefs.toSettings() }
        .stateIn(scope, SharingStarted.Eagerly, KlaviaSettings())

    suspend fun update(transform: (KlaviaSettings) -> KlaviaSettings) {
        dataStore.edit { prefs ->
            val updated = transform(prefs.toSettings())
            prefs[Keys.USE_DYNAMIC_COLOR] = updated.useDynamicColor
            prefs[Keys.PALETTE] = updated.palette.name
            prefs[Keys.THEME_MODE] = updated.themeMode.name
            prefs[Keys.AMOLED_BLACK] = updated.amoledBlack
            if (updated.customAccentArgb != null) {
                prefs[Keys.CUSTOM_ACCENT_ARGB] = updated.customAccentArgb!!
            } else {
                prefs.remove(Keys.CUSTOM_ACCENT_ARGB)
            }
            prefs[Keys.KEY_CORNER_STYLE] = updated.keyCornerStyle.name
            prefs[Keys.SHOW_KEY_BORDERS] = updated.showKeyBorders
            prefs[Keys.HEIGHT_PRESET] = updated.heightPreset.name
            prefs[Keys.SHOW_NUMBER_ROW] = updated.showNumberRow
            prefs[Keys.ONE_HANDED_MODE] = updated.oneHandedMode.name
            prefs[Keys.SPLIT_ON_WIDE] = updated.splitLayoutOnWideScreens
            prefs[Keys.FORCE_SPLIT] = updated.forceSplitLayout
            prefs[Keys.ENABLED_LANGUAGES] = updated.enabledLanguages
                .ifEmpty { listOf(KeyboardLanguage.RU) }
                .joinToString(",") { it.name }
            prefs[Keys.ACTIVE_LANGUAGE] = updated.activeLanguage.name
            prefs[Keys.AUTO_CAPITALIZE] = updated.autoCapitalize
            prefs[Keys.DOUBLE_SPACE_PERIOD] = updated.doubleSpacePeriod
            prefs[Keys.AUTO_RETURN_LETTERS] = updated.autoReturnToLettersAfterSpace
            prefs[Keys.HAPTIC_STRENGTH] = updated.hapticStrength.name
            prefs[Keys.SOUND_ON_KEYPRESS] = updated.soundOnKeypress
            prefs[Keys.SHOW_SUGGESTIONS] = updated.showSuggestions
            prefs[Keys.EXPAND_PRIMARY_SUGGESTION] = updated.expandPrimarySuggestion
            prefs[Keys.HIGHLIGHT_PRIMARY_SUGGESTION] = updated.highlightPrimarySuggestion
            if (updated.suggestionHighlightArgb != null) {
                prefs[Keys.SUGGESTION_HIGHLIGHT_ARGB] = updated.suggestionHighlightArgb!!
            } else {
                prefs.remove(Keys.SUGGESTION_HIGHLIGHT_ARGB)
            }
            prefs[Keys.AUTO_CORRECT] = updated.autoCorrect
            prefs[Keys.NEXT_WORD_PREDICTION] = updated.nextWordPrediction
            prefs[Keys.HIDE_OFFENSIVE] = updated.hideOffensiveWords
            prefs[Keys.GLIDE_TYPING] = updated.glideTypingEnabled
            prefs[Keys.SHOW_GLIDE_TRAIL] = updated.showGlideTrail
            prefs[Keys.SPACEBAR_CURSOR] = updated.spacebarCursorControl
            prefs[Keys.BACKSPACE_SWIPE] = updated.backspaceSwipeDelete
            prefs[Keys.CLIPBOARD_HISTORY] = updated.clipboardHistoryEnabled
            prefs[Keys.CLIPBOARD_RETENTION_HOURS] = updated.clipboardRetentionHours
        }
    }

    private fun Preferences.toSettings(): KlaviaSettings {
        val defaults = KlaviaSettings()
        val enabledLangs = this[Keys.ENABLED_LANGUAGES]
            ?.split(',')
            ?.mapNotNull { runCatching { KeyboardLanguage.valueOf(it) }.getOrNull() }
            ?.distinct()
            ?.takeIf { it.isNotEmpty() }
            ?: defaults.enabledLanguages

        val activeLang = this[Keys.ACTIVE_LANGUAGE]
            ?.let { runCatching { KeyboardLanguage.valueOf(it) }.getOrNull() }
            ?.takeIf { it in enabledLangs }
            ?: enabledLangs.first()

        return KlaviaSettings(
            useDynamicColor = this[Keys.USE_DYNAMIC_COLOR] ?: defaults.useDynamicColor,
            palette = this[Keys.PALETTE]?.let { runCatching { ThemePalette.valueOf(it) }.getOrNull() } ?: defaults.palette,
            themeMode = this[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: defaults.themeMode,
            amoledBlack = this[Keys.AMOLED_BLACK] ?: defaults.amoledBlack,
            customAccentArgb = this[Keys.CUSTOM_ACCENT_ARGB],
            keyCornerStyle = this[Keys.KEY_CORNER_STYLE]?.let { runCatching { KeyCornerStyle.valueOf(it) }.getOrNull() }
                ?: defaults.keyCornerStyle,
            showKeyBorders = this[Keys.SHOW_KEY_BORDERS] ?: defaults.showKeyBorders,
            heightPreset = this[Keys.HEIGHT_PRESET]?.let { runCatching { KeyboardHeightPreset.valueOf(it) }.getOrNull() }
                ?: defaults.heightPreset,
            showNumberRow = this[Keys.SHOW_NUMBER_ROW] ?: defaults.showNumberRow,
            oneHandedMode = this[Keys.ONE_HANDED_MODE]?.let { runCatching { OneHandedMode.valueOf(it) }.getOrNull() }
                ?: defaults.oneHandedMode,
            splitLayoutOnWideScreens = this[Keys.SPLIT_ON_WIDE] ?: defaults.splitLayoutOnWideScreens,
            forceSplitLayout = this[Keys.FORCE_SPLIT] ?: defaults.forceSplitLayout,
            enabledLanguages = enabledLangs,
            activeLanguage = activeLang,
            autoCapitalize = this[Keys.AUTO_CAPITALIZE] ?: defaults.autoCapitalize,
            doubleSpacePeriod = this[Keys.DOUBLE_SPACE_PERIOD] ?: defaults.doubleSpacePeriod,
            autoReturnToLettersAfterSpace = this[Keys.AUTO_RETURN_LETTERS] ?: defaults.autoReturnToLettersAfterSpace,
            hapticStrength = this[Keys.HAPTIC_STRENGTH]?.let { runCatching { HapticStrength.valueOf(it) }.getOrNull() }
                ?: defaults.hapticStrength,
            soundOnKeypress = this[Keys.SOUND_ON_KEYPRESS] ?: defaults.soundOnKeypress,
            showSuggestions = this[Keys.SHOW_SUGGESTIONS] ?: defaults.showSuggestions,
            expandPrimarySuggestion = this[Keys.EXPAND_PRIMARY_SUGGESTION] ?: defaults.expandPrimarySuggestion,
            highlightPrimarySuggestion = this[Keys.HIGHLIGHT_PRIMARY_SUGGESTION] ?: defaults.highlightPrimarySuggestion,
            suggestionHighlightArgb = this[Keys.SUGGESTION_HIGHLIGHT_ARGB],
            autoCorrect = this[Keys.AUTO_CORRECT] ?: defaults.autoCorrect,
            nextWordPrediction = this[Keys.NEXT_WORD_PREDICTION] ?: defaults.nextWordPrediction,
            hideOffensiveWords = this[Keys.HIDE_OFFENSIVE] ?: defaults.hideOffensiveWords,
            glideTypingEnabled = this[Keys.GLIDE_TYPING] ?: defaults.glideTypingEnabled,
            showGlideTrail = this[Keys.SHOW_GLIDE_TRAIL] ?: defaults.showGlideTrail,
            spacebarCursorControl = this[Keys.SPACEBAR_CURSOR] ?: defaults.spacebarCursorControl,
            backspaceSwipeDelete = this[Keys.BACKSPACE_SWIPE] ?: defaults.backspaceSwipeDelete,
            clipboardHistoryEnabled = this[Keys.CLIPBOARD_HISTORY] ?: defaults.clipboardHistoryEnabled,
            clipboardRetentionHours = this[Keys.CLIPBOARD_RETENTION_HOURS] ?: defaults.clipboardRetentionHours,
        )
    }

    private object Keys {
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val PALETTE = stringPreferencesKey("palette")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AMOLED_BLACK = booleanPreferencesKey("amoled_black")
        val CUSTOM_ACCENT_ARGB = longPreferencesKey("custom_accent_argb")
        val KEY_CORNER_STYLE = stringPreferencesKey("key_corner_style")
        val SHOW_KEY_BORDERS = booleanPreferencesKey("show_key_borders")
        val HEIGHT_PRESET = stringPreferencesKey("height_preset")
        val SHOW_NUMBER_ROW = booleanPreferencesKey("show_number_row")
        val ONE_HANDED_MODE = stringPreferencesKey("one_handed_mode")
        val SPLIT_ON_WIDE = booleanPreferencesKey("split_on_wide")
        val FORCE_SPLIT = booleanPreferencesKey("force_split")
        val ENABLED_LANGUAGES = stringPreferencesKey("enabled_languages")
        val ACTIVE_LANGUAGE = stringPreferencesKey("active_language")
        val AUTO_CAPITALIZE = booleanPreferencesKey("auto_capitalize")
        val DOUBLE_SPACE_PERIOD = booleanPreferencesKey("double_space_period")
        val AUTO_RETURN_LETTERS = booleanPreferencesKey("auto_return_letters")
        val HAPTIC_STRENGTH = stringPreferencesKey("haptic_strength")
        val SOUND_ON_KEYPRESS = booleanPreferencesKey("sound_on_keypress")
        val SHOW_SUGGESTIONS = booleanPreferencesKey("show_suggestions")
        val EXPAND_PRIMARY_SUGGESTION = booleanPreferencesKey("expand_primary_suggestion")
        val HIGHLIGHT_PRIMARY_SUGGESTION = booleanPreferencesKey("highlight_primary_suggestion")
        val SUGGESTION_HIGHLIGHT_ARGB = longPreferencesKey("suggestion_highlight_argb")
        val AUTO_CORRECT = booleanPreferencesKey("auto_correct")
        val NEXT_WORD_PREDICTION = booleanPreferencesKey("next_word_prediction")
        val HIDE_OFFENSIVE = booleanPreferencesKey("hide_offensive")
        val GLIDE_TYPING = booleanPreferencesKey("glide_typing")
        val SHOW_GLIDE_TRAIL = booleanPreferencesKey("show_glide_trail")
        val SPACEBAR_CURSOR = booleanPreferencesKey("spacebar_cursor")
        val BACKSPACE_SWIPE = booleanPreferencesKey("backspace_swipe")
        val CLIPBOARD_HISTORY = booleanPreferencesKey("clipboard_history")
        val CLIPBOARD_RETENTION_HOURS = intPreferencesKey("clipboard_retention_hours")
    }
}
