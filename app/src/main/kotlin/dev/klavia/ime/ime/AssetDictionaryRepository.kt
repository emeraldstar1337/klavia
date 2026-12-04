package dev.klavia.ime.ime

import android.content.Context
import dev.klavia.core.layout.KeyboardLayoutBuilder
import dev.klavia.core.model.FieldContext
import dev.klavia.core.model.ImeActionType
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.KeyboardLayer
import dev.klavia.core.model.ShiftState
import dev.klavia.engine.dict.DictionaryRepository
import dev.klavia.engine.dict.KdictReader
import dev.klavia.engine.dict.StaticDictionary
import dev.klavia.engine.geometry.LayoutGeometry
import dev.klavia.ime.data.ImportedDictionaryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Loads dictionaries offline from user-imported `.kdict` files first (if imported in Settings),
 * falling back cleanly to APK-bundled assets (`assets/dicts/{lang}.kdict`).
 *
 * Thread-safe & serialized per-language so concurrent startup/settings/onStartInput calls
 * NEVER load the same dictionary twice or spike heap/GC.
 */
class AssetDictionaryRepository(
    context: Context,
    private val scope: CoroutineScope,
) : DictionaryRepository {

    private val appContext = context.applicationContext
    private val dictionaries = ConcurrentHashMap<KeyboardLanguage, StaticDictionary>()
    private val loadedMtimes = ConcurrentHashMap<KeyboardLanguage, Long>()
    private val geometries = ConcurrentHashMap<KeyboardLanguage, LayoutGeometry>()
    private val loadLock = Any()

    fun startPreload(
        languages: List<KeyboardLanguage> = listOf(KeyboardLanguage.RU, KeyboardLanguage.EN),
    ) {
        syncEnabledLanguages(languages)
    }

    /**
     * Checks asynchronously whether any enabled language needs loading or was newly imported/removed.
     */
    fun syncEnabledLanguages(languages: List<KeyboardLanguage>) {
        val snapshot = languages.distinct()
        scope.launch(Dispatchers.IO) {
            for (lang in snapshot) {
                loadIfNeeded(lang)
            }
        }
    }

    private fun loadIfNeeded(language: KeyboardLanguage) {
        // Fast lock-free path when already loaded and no imported file exists / mtime unchanged
        val importedFile = ImportedDictionaryManager.fileFor(appContext, language)
        val currentMtime = if (importedFile.exists() && importedFile.length() > 16) importedFile.lastModified() else -1L
        val fastPrev = loadedMtimes[language]
        if (fastPrev != null && fastPrev == currentMtime && (currentMtime < 0L || dictionaries.containsKey(language))) {
            if (dictionaries.containsKey(language) || !hasBundledAsset(language)) {
                return
            }
        }

        synchronized(loadLock) {
            val freshMtime = if (importedFile.exists() && importedFile.length() > 16) importedFile.lastModified() else -1L
            val prevMtime = loadedMtimes[language]
            if (prevMtime != null && prevMtime == freshMtime) {
                return
            }

            val loaded: StaticDictionary? = if (freshMtime > 0L) {
                runCatching {
                    importedFile.inputStream().use { KdictReader.read(it) }
                }.getOrNull()
            } else if (hasBundledAsset(language)) {
                runCatching {
                    appContext.assets.open("dicts/${language.code}.kdict").use { KdictReader.read(it) }
                }.getOrNull()
            } else {
                null
            }

            loadedMtimes[language] = freshMtime
            if (loaded != null) {
                loaded.warmUp()
                dictionaries[language] = loaded
            } else {
                dictionaries.remove(language)
            }
        }
    }

    private fun hasBundledAsset(language: KeyboardLanguage): Boolean =
        language == KeyboardLanguage.RU || language == KeyboardLanguage.EN

    override fun dictionaryFor(language: KeyboardLanguage): StaticDictionary? = dictionaries[language]

    override fun geometryFor(language: KeyboardLanguage): LayoutGeometry =
        geometries.computeIfAbsent(language) {
            LayoutGeometry.fromLayout(
                KeyboardLayoutBuilder.build(
                    language = language,
                    layer = KeyboardLayer.LETTERS,
                    shiftState = ShiftState.OFF,
                    showNumberRow = false,
                    imeAction = ImeActionType.ENTER,
                    fieldContext = FieldContext.NORMAL,
                ),
            )
        }
}
