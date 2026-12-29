package dev.klavia.engine.dict

import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.engine.geometry.LayoutGeometry

data class UserWordEntry(
    val word: String,
    val frequency: Int,
    val language: KeyboardLanguage,
)

interface UserDictionarySource {
    fun lookupPrefix(prefix: String, language: KeyboardLanguage, limit: Int = 8): List<UserWordEntry>
    fun lookupExact(word: String, language: KeyboardLanguage): UserWordEntry?
    fun nextWords(previousWord: String, language: KeyboardLanguage, limit: Int = 5): List<String>

    /**
     * Returns true when the user previously reverted or rejected auto-correcting [typedWord] into [candidateWord].
     */
    fun isAutoCorrectRejected(
        typedWord: String,
        candidateWord: String,
        language: KeyboardLanguage,
    ): Boolean = false
}

object EmptyUserDictionarySource : UserDictionarySource {
    override fun lookupPrefix(prefix: String, language: KeyboardLanguage, limit: Int): List<UserWordEntry> = emptyList()
    override fun lookupExact(word: String, language: KeyboardLanguage): UserWordEntry? = null
    override fun nextWords(previousWord: String, language: KeyboardLanguage, limit: Int): List<String> = emptyList()
}

interface DictionaryRepository {
    fun dictionaryFor(language: KeyboardLanguage): StaticDictionary?
    fun geometryFor(language: KeyboardLanguage): LayoutGeometry
}

data class SuggestionCandidate(
    val word: String,
    val score: Double,
    val isVerbatim: Boolean = false,
    val isAutoCorrectTarget: Boolean = false,
)

data class SuggestionResult(
    val candidates: List<SuggestionCandidate>,
    val shouldAutoCorrect: Boolean,
)

data class TypedTouchPoint(
    val x: Float,
    val y: Float,
)

interface SuggestionEngine {
    fun suggest(
        composing: String,
        previousWord: String?,
        language: KeyboardLanguage,
        allowUserHistory: Boolean,
        hideOffensive: Boolean,
        maxResults: Int = 3,
        touchPoints: List<TypedTouchPoint?> = emptyList(),
    ): SuggestionResult
}

data class GlidePoint(
    val x: Float,
    val y: Float,
    val tMs: Long = 0L,
)

interface GlideDecoder {
    fun decode(
        points: List<GlidePoint>,
        previousWord: String?,
        language: KeyboardLanguage,
        geometry: LayoutGeometry,
        allowUserHistory: Boolean,
        hideOffensive: Boolean,
        maxResults: Int = 3,
    ): List<SuggestionCandidate>
}
