package dev.klavia.dictcompiler

import java.io.File

fun main(args: Array<String>) {
    val argMap = mutableMapOf<String, String>()
    var i = 0
    while (i < args.size) {
        if (args[i].startsWith("--") && i + 1 < args.size) {
            argMap[args[i].removePrefix("--")] = args[i + 1]
            i += 2
        } else {
            i++
        }
    }

    val inputDir = argMap["corpora-dir"]
    val outputDir = argMap["out-dir"]
    if (inputDir != null && outputDir != null) {
        val outRoot = File(outputDir).apply { mkdirs() }
        val pairs = listOf(
            "ru" to File(inputDir, "ru_corpus.txt"),
            "en" to File(inputDir, "en_corpus.txt"),
        )
        for ((lang, src) in pairs) {
            require(src.exists()) { "Missing corpus file: ${src.absolutePath}" }
            val corpus = src.bufferedReader(Charsets.UTF_8).use { CorpusParser.parse(it) }
            val outFile = File(outRoot, "$lang.kdict")
            outFile.outputStream().use { KdictCompiler.compile(lang, corpus, it) }
            println("Compiled $lang.kdict: ${corpus.words.size} words, ${corpus.bigrams.size} bigrams (${outFile.length() / 1024} KB)")
        }
        return
    }

    val inputPath = requireNotNull(argMap["input"]) { "Missing --input" }
    val outputPath = requireNotNull(argMap["output"]) { "Missing --output" }
    val lang = requireNotNull(argMap["lang"]) { "Missing --lang" }

    val srcFile = File(inputPath)
    val outFile = File(outputPath).apply { parentFile?.mkdirs() }
    val corpus = srcFile.bufferedReader(Charsets.UTF_8).use { CorpusParser.parse(it) }
    outFile.outputStream().use { KdictCompiler.compile(lang, corpus, it) }
}
