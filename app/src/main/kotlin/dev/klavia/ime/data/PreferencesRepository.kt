package dev.klavia.ime.data

import android.content.Context
import android.os.UserManager
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.klavia.core.model.HapticStrength
import dev.klavia.core.model.KeyCornerStyle
import dev.klavia.core.model.KeyboardHeightPreset
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.KlaviaSettings
import dev.klavia.core.model.OneHandedMode
import dev.klavia.core.model.ThemeMode
import dev.klavia.core.model.ThemePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Stores non-sensitive keyboard settings genuinely inside Device-Encrypted (DE) storage
 * (`/data/user_de/0/.../files/datastore/klavia_device_settings.preferences_pb`).
 *
 * Unlike `preferencesDataStore(...)` (which internally unwraps `thisRef.applicationContext`
 * back to Credential-Encrypted storage and fails during Direct Boot after a reboot),
 * building [PreferenceDataStoreFactory] directly against [Context.createDeviceProtectedStorageContext]
 * guarantees settings survive reboots and remain readable/writable on the BFU lock screen.
 */
class PreferencesRepository internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val scope: CoroutineScope,
    private val legacyCredentialFile: File? = null,
    private val isUserUnlockedProvider: () -> Boolean = { true },
) {
    private val legacyMigrationAttempted = AtomicBoolean(false)

    /**
     * Emits only real disk-backed settings read from [dataStore] (never the pre-load placeholder).
     * Retries transient IO errors rather than terminating the upstream flow permanently.
     */
    val persistedSettings: Flow<KlaviaSettings> = dataStore.data
        .retryWhen { cause, attempt ->
            if (cause is IOException && attempt < 3) {
                delay(150L * (attempt + 1))
                true
            } else {
                false
            }
        }
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { prefs -> prefs.toSettings() }

    val settings: StateFlow<KlaviaSettings> = persistedSettings
        .stateIn(scope, SharingStarted.Eagerly, KlaviaSettings())

    /**
     * One-time migration for devices that upgraded from v1.0.2 and rebooted straight into Direct Boot
     * before Klavia ran while unlocked: copies legacy CE preferences into the live DE store if DE is still empty.
     */
    fun migrateLegacyOnUserUnlocked() {
        val ceFile = legacyCredentialFile ?: return
        if (!isUserUnlockedProvider()) return
        if (!legacyMigrationAttempted.compareAndSet(false, true)) return

        scope.launch(Dispatchers.IO) {
            runCatching {
                if (!ceFile.isFile || ceFile.length() == 0L) return@runCatching
                val currentPrefs = dataStore.data.first()
                if (currentPrefs.asMap().isNotEmpty()) return@runCatching

                val tempScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                try {
                    val legacyStore = PreferenceDataStoreFactory.create(
                        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                        scope = tempScope,
                        produceFile = { ceFile },
                    )
                    val legacyPrefs = legacyStore.data.first()
                    if (legacyPrefs.asMap().isNotEmpty()) {
                        dataStore.edit { dst ->
                            if (dst.asMap().isEmpty()) {
                                for ((k, v) in legacyPrefs.asMap()) {
                                    @Suppress("UNCHECKED_CAST")
                                    dst[k as Preferences.Key<Any>] = v
                                }
                            }
                        }
                    }
                } finally {
                    tempScope.cancel()
                }
            }
        }
    }

    /**
     * Fires a settings update on the repository's durable process-wide scope so toggling a switch
     * and immediately closing SettingsActivity never cancels the disk write.
     */
    fun updateAsync(transform: (KlaviaSettings) -> KlaviaSettings) {
        scope.launch {
            runCatching { update(transform) }
        }
    }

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

    companion object {
        private const val DATASTORE_RELATIVE_PATH = "datastore/klavia_device_settings.preferences_pb"

        fun createForProcess(context: Context): PreferencesRepository {
            val appContext = context.applicationContext
            val deviceContext = appContext.createDeviceProtectedStorageContext()
            val userManager = appContext.getSystemService(UserManager::class.java)
            val isUnlocked = { userManager?.isUserUnlocked != false }

            val deFile = File(deviceContext.filesDir, DATASTORE_RELATIVE_PATH)
            val ceFile = runCatching { File(appContext.filesDir, DATASTORE_RELATIVE_PATH) }.getOrNull()

            // Seamlessly copy v1.0.2 settings out of Credential-Encrypted storage into Device-Encrypted storage
            // BEFORE DataStore opens the DE file whenever the device is unlocked.
            if (isUnlocked() && ceFile != null) {
                migrateLegacyFileIfNeeded(legacyCeFile = ceFile, targetDeFile = deFile)
            }

            val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val dataStore = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = repoScope,
                produceFile = {
                    deFile.parentFile?.mkdirs()
                    deFile
                },
            )
            return PreferencesRepository(
                dataStore = dataStore,
                scope = repoScope,
                legacyCredentialFile = ceFile,
                isUserUnlockedProvider = isUnlocked,
            )
        }

        internal fun migrateLegacyFileIfNeeded(legacyCeFile: File, targetDeFile: File): Boolean {
            if (targetDeFile.isFile && targetDeFile.length() > 0L) return false
            if (!legacyCeFile.isFile || legacyCeFile.length() == 0L) return false
            if (legacyCeFile.absolutePath == targetDeFile.absolutePath) return false

            return runCatching {
                val parent = targetDeFile.parentFile ?: return@runCatching false
                parent.mkdirs()
                val tmp = File(parent, "${targetDeFile.name}.migrating")
                legacyCeFile.inputStream().use { input ->
                    tmp.outputStream().use { output ->
                        input.copyTo(output)
                        output.fd.sync()
                    }
                }
                if (tmp.renameTo(targetDeFile)) {
                    true
                } else {
                    tmp.copyTo(targetDeFile, overwrite = true)
                    tmp.delete()
                    true
                }
            }.getOrDefault(false)
        }
    }
}
