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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class AssetDictionaryRepository(
    context: Context,
    scope: CoroutineScope,
) : DictionaryRepository {

    private val appContext = context.applicationContext
    private val dictionaries = ConcurrentHashMap<KeyboardLanguage, StaticDictionary>()
    private val geometries = ConcurrentHashMap<KeyboardLanguage, LayoutGeometry>()

    init {
        scope.launch(Dispatchers.IO) {
            preload(KeyboardLanguage.RU)
            preload(KeyboardLanguage.EN)
        }
    }

    private fun preload(language: KeyboardLanguage) {
        if (dictionaries.containsKey(language)) return
        runCatching {
            appContext.assets.open("dicts/${language.code}.kdict").use { stream ->
                dictionaries[language] = KdictReader.read(stream)
            }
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
