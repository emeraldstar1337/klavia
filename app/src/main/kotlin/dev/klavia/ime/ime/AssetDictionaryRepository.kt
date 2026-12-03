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
 * Automatically detects newly imported/deleted dictionaries on input start with zero restarts.
 */
class AssetDictionaryRepository(
    context: Context,
    private val scope: CoroutineScope,
) : DictionaryRepository {

    private val appContext = context.applicationContext
    private val dictionaries = ConcurrentHashMap<KeyboardLanguage, StaticDictionary>()
    private val loadedMtimes = ConcurrentHashMap<KeyboardLanguage, Long>()
    private val geometries = ConcurrentHashMap<KeyboardLanguage, LayoutGeometry>()

    @Volatile
    private var readyCallback: (KeyboardLanguage, LayoutGeometry) -> Unit = { _, _ -> }

    fun startPreload(
        languages: List<KeyboardLanguage> = listOf(KeyboardLanguage.RU, KeyboardLanguage.EN),
        onDictionaryReady: (KeyboardLanguage, LayoutGeometry) -> Unit = { _, _ -> },
    ) {
        readyCallback = onDictionaryReady
        scope.launch(Dispatchers.IO) {
            for (lang in languages) {
                loadIfNeeded(lang)
            }
        }
    }

    /**
     * Checks asynchronously whether any enabled language needs loading or was newly imported/removed.
     */
    fun syncEnabledLanguages(languages: List<KeyboardLanguage>) {
        scope.launch(Dispatchers.IO) {
            for (lang in languages) {
                loadIfNeeded(lang)
            }
        }
    }

    private fun loadIfNeeded(language: KeyboardLanguage) {
        val importedFile = ImportedDictionaryManager.fileFor(appContext, language)
        val currentMtime = if (importedFile.exists() && importedFile.length() > 16) importedFile.lastModified() else -1L
        val prevMtime = loadedMtimes[language]
        if (prevMtime != null && prevMtime == currentMtime && dictionaries.containsKey(language)) {
            return
        }

        val loaded: StaticDictionary? = if (currentMtime > 0L) {
            runCatching {
                importedFile.inputStream().use { KdictReader.read(it) }
            }.getOrNull()
        } else {
            runCatching {
                appContext.assets.open("dicts/${language.code}.kdict").use { KdictReader.read(it) }
            }.getOrNull()
        }

        loadedMtimes[language] = currentMtime
        if (loaded != null) {
            loaded.warmUp()
            dictionaries[language] = loaded
            readyCallback(language, geometryFor(language))
        } else {
            dictionaries.remove(language)
        }
    }

    override fun dictionaryFor(language: KeyboardLanguage): StaticDictionary? = dictionaries[language]

    override fun geometryFor(language: KeyboardLanguage): LayoutGeometry =
        geometries.getOrPut(language) {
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
