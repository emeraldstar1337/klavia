package dev.klavia.ime.data

import android.content.Context
import android.net.Uri
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.engine.dict.KdictReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.InputStreamReader

data class ImportedDictInfo(
    val language: KeyboardLanguage,
    val wordCount: Int,
    val bigramCount: Int,
    val sizeBytes: Long,
)

sealed interface DictionaryImportResult {
    data class Success(val info: ImportedDictInfo) : DictionaryImportResult
    data class Failure(val reasonRu: String) : DictionaryImportResult
}

/**
 * 100% offline local dictionary importer (ZERO INTERNET permission).
 * Accepts:
 *  - Pre-compiled Klavia `.kdict` binaries (magic `KDCT`)
 *  - AOSP / HeliBoard `.combined` wordlists (`word=...,f=...` + `bigram=...,f=...`)
 *  - Plain-text frequency lists (`word freq`, `word\tfreq`, or Klavia `W\tword\tfreq\tflags`)
 * Stores validated `.kdict` files in Device-Encrypted storage for Direct Boot compatibility.
 */
object ImportedDictionaryManager {

    private const val DIR_NAME = "imported_dicts"
    private const val MAGIC = 0x4B444354 // "KDCT"
    private const val VERSION = 1
    private const val MAX_IMPORT_WORDS = 120_000
    private const val MAX_IMPORT_BIGRAMS = 60_000

    fun fileFor(context: Context, language: KeyboardLanguage): File {
        val dir = File(context.applicationContext.createDeviceProtectedStorageContext().filesDir, DIR_NAME)
        return File(dir, "${language.code}.kdict")
    }

    fun hasImported(context: Context, language: KeyboardLanguage): Boolean {
        val f = fileFor(context, language)
        return f.exists() && f.length() > 16
    }

    suspend fun inspectAll(context: Context): Map<KeyboardLanguage, ImportedDictInfo> = withContext(Dispatchers.IO) {
        val result = LinkedHashMap<KeyboardLanguage, ImportedDictInfo>()
        for (lang in KeyboardLanguage.entries) {
            val f = fileFor(context, lang)
            if (f.exists() && f.length() > 16) {
                runCatching {
                    val dict = f.inputStream().use { KdictReader.read(it) }
                    result[lang] = ImportedDictInfo(lang, dict.size, dict.bigramCount, f.length())
                }
            }
        }
        result
    }

    suspend fun deleteImported(context: Context, language: KeyboardLanguage) = withContext(Dispatchers.IO) {
        runCatching { fileFor(context, language).delete() }
    }

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        language: KeyboardLanguage,
    ): DictionaryImportResult = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val header = ByteArray(4)
            val headerRead = resolver.openInputStream(uri)?.use { it.read(header) } ?: 0
            if (headerRead < 4) {
                return@withContext DictionaryImportResult.Failure("Файл пустой или недоступен")
            }

            val isBinaryKdict = header[0] == 0x4B.toByte() &&
                header[1] == 0x44.toByte() &&
                header[2] == 0x43.toByte() &&
                header[3] == 0x54.toByte()

            val targetFile = fileFor(context, language)
            targetFile.parentFile?.mkdirs()
            val tempFile = File(targetFile.parentFile, "${language.code}.kdict.tmp")

            try {
                if (isBinaryKdict) {
                    resolver.openInputStream(uri)?.use { input ->
                        tempFile.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@withContext DictionaryImportResult.Failure("Не удалось открыть файл")
                    // Validate binary structure before swapping into place
                    val validated = tempFile.inputStream().use { KdictReader.read(it) }
                    moveTempIntoPlace(tempFile, targetFile)
                    DictionaryImportResult.Success(
                        ImportedDictInfo(language, validated.size, validated.bigramCount, targetFile.length()),
                    )
                } else {
                    val parsed = resolver.openInputStream(uri)?.use { input ->
                        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                            parseTextWordlist(reader)
                        }
                    } ?: return@withContext DictionaryImportResult.Failure("Не удалось прочитать текстовый словарь")

                    if (parsed.words.isEmpty()) {
                        return@withContext DictionaryImportResult.Failure("В файле не найдено подходящих слов (поддерживаются .kdict, AOSP .combined и списки частот .txt)")
                    }

                    writeBinaryKdict(language.code, parsed, tempFile)
                    val validated = tempFile.inputStream().use { KdictReader.read(it) }
                    moveTempIntoPlace(tempFile, targetFile)
                    DictionaryImportResult.Success(
                        ImportedDictInfo(language, validated.size, validated.bigramCount, targetFile.length()),
                    )
                }
            } finally {
                if (tempFile.exists()) {
                    runCatching { tempFile.delete() }
                }
            }
        }.getOrElse { err ->
            DictionaryImportResult.Failure("Ошибка импорта: ${err.message ?: "неверный формат"}")
        }
    }

    private fun moveTempIntoPlace(tempFile: File, targetFile: File) {
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
    }

    private data class ParsedWord(val word: String, val freq: Int, val flags: Int)
    private data class ParsedBigram(val prev: String, val next: String, val weight: Int)
    private data class ParsedImport(val words: List<ParsedWord>, val bigrams: List<ParsedBigram>)

    private fun parseTextWordlist(reader: BufferedReader): ParsedImport {
        val words = LinkedHashMap<String, ParsedWord>(16_384)
        val bigrams = ArrayList<ParsedBigram>(8_192)
        var currentAospWord: String? = null
        var lineIndex = 0

        reader.forEachLine { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("dictionary=")) {
                return@forEachLine
            }
            lineIndex++

            when {
                // AOSP / HeliBoard .combined format
                trimmed.startsWith("word=") -> {
                    val parts = trimmed.split(',')
                    val word = parts[0].substringAfter("word=").trim()
                    var freq = 100
                    var notAWord = false
                    var offensive = false
                    for (i in 1 until parts.size) {
                        val p = parts[i].trim()
                        when {
                            p.startsWith("f=") -> freq = p.substringAfter("f=").toIntOrNull() ?: 100
                            p == "not_a_word=true" -> notAWord = true
                            p == "possibly_offensive=true" -> offensive = true
                        }
                    }
                    if (!notAWord && isValidWord(word)) {
                        currentAospWord = word.lowercase()
                        val key = word.lowercase()
                        val prev = words[key]
                        val clamped = freq.coerceIn(1, 255)
                        if (prev == null || clamped > prev.freq) {
                            words[key] = ParsedWord(word, clamped, if (offensive) KdictReader.FLAG_OFFENSIVE else 0)
                        }
                    } else {
                        currentAospWord = null
                    }
                }
                trimmed.startsWith("bigram=") && currentAospWord != null -> {
                    if (bigrams.size < MAX_IMPORT_BIGRAMS) {
                        val parts = trimmed.split(',')
                        val next = parts[0].substringAfter("bigram=").trim().lowercase()
                        val rawF = parts.getOrNull(1)?.substringAfter("f=")?.toIntOrNull() ?: 1
                        val weight = when (rawF) {
                            1 -> 190
                            2 -> 155
                            3 -> 125
                            else -> rawF.coerceIn(1, 255)
                        }
                        if (isValidWord(next)) {
                            bigrams += ParsedBigram(currentAospWord!!, next, weight)
                        }
                    }
                }
                // Klavia corpus text format: W\tword\tfreq\tflags or B\tprev\tnext\tweight
                trimmed.startsWith("W\t") -> {
                    val parts = trimmed.split('\t')
                    if (parts.size >= 3 && isValidWord(parts[1])) {
                        val w = parts[1]
                        val f = (parts[2].toIntOrNull() ?: 100).coerceIn(1, 255)
                        val fl = parts.getOrNull(3)?.toIntOrNull() ?: 0
                        val key = w.lowercase()
                        val prev = words[key]
                        if (prev == null || f > prev.freq) words[key] = ParsedWord(w, f, fl)
                    }
                }
                trimmed.startsWith("B\t") -> {
                    val parts = trimmed.split('\t')
                    if (parts.size >= 4 && bigrams.size < MAX_IMPORT_BIGRAMS) {
                        val wt = (parts[3].toIntOrNull() ?: 120).coerceIn(1, 255)
                        bigrams += ParsedBigram(parts[1].lowercase(), parts[2].lowercase(), wt)
                    }
                }
                // Plain word list or "word freq" / "word\tfreq"
                else -> {
                    val parts = trimmed.split('\t', ' ', ';').filter { it.isNotEmpty() }
                    val w = parts.firstOrNull().orEmpty()
                    if (isValidWord(w)) {
                        val rawNum = parts.getOrNull(1)?.toLongOrNull()
                        val freq = if (rawNum != null) {
                            if (rawNum <= 255L) {
                                rawNum.toInt().coerceIn(1, 255)
                            } else {
                                (kotlin.math.ln(rawNum.toDouble() + 1.0) * 14.0).toInt().coerceIn(20, 240)
                            }
                        } else {
                            (220 - (lineIndex / 400)).coerceIn(25, 220)
                        }
                        val key = w.lowercase()
                        val prev = words[key]
                        if (prev == null || freq > prev.freq) words[key] = ParsedWord(w, freq, 0)
                    }
                }
            }
        }

        val sortedWords = words.values
            .sortedWith(compareByDescending<ParsedWord> { it.freq }.thenBy { it.word })
            .take(MAX_IMPORT_WORDS)
        return ParsedImport(sortedWords, bigrams)
    }

    private fun isValidWord(w: String): Boolean {
        if (w.isEmpty() || w.length > 32) return false
        var hasLetter = false
        for (c in w) {
            if (c.isLetter()) {
                hasLetter = true
            } else if (c != '\'' && c != '-') {
                return false
            }
        }
        return hasLetter
    }

    private fun writeBinaryKdict(langCode: String, parsed: ParsedImport, outFile: File) {
        val wordIndex = HashMap<String, Int>(parsed.words.size * 2)
        parsed.words.forEachIndexed { idx, entry ->
            wordIndex[entry.word.lowercase()] = idx
        }

        val resolvedBigrams = parsed.bigrams.mapNotNull { bi ->
            val pId = wordIndex[bi.prev] ?: return@mapNotNull null
            val nId = wordIndex[bi.next] ?: return@mapNotNull null
            Triple(pId, nId, bi.weight)
        }.sortedWith(compareBy<Triple<Int, Int, Int>> { it.first }.thenByDescending { it.third }.thenBy { it.second })

        DataOutputStream(BufferedOutputStream(outFile.outputStream(), 32 * 1024)).use { dos ->
            dos.writeInt(MAGIC)
            dos.writeShort(VERSION)
            dos.writeUTF(langCode)
            dos.writeInt(parsed.words.size)
            for (entry in parsed.words) {
                dos.writeUTF(entry.word)
                dos.writeByte(entry.freq.coerceIn(1, 255))
                dos.writeByte(entry.flags)
            }
            dos.writeInt(resolvedBigrams.size)
            for ((p, n, w) in resolvedBigrams) {
                dos.writeInt(p)
                dos.writeInt(n)
                dos.writeByte(w.coerceIn(1, 255))
            }
            dos.flush()
        }
    }
}
