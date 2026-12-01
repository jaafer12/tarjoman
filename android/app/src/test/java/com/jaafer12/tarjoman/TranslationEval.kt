package com.jaafer12.tarjoman

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Measures translation quality on the fixed sentence set, with the app's own code:
 *  - Gemini: GeminiSmart.translate, as the app calls it with a key (no conversation context);
 *  - plain: Google with IraqiStandard, what users without a working Gemini get (and Google on the raw words, to compare).
 * Skipped unless -PevalKeysFile points at a file of FREE test keys (comma or line separated, outside the repo).
 * Cost: one Gemini request per sentence (gemini-3.1-flash-lite, its fallback only if that fails), spread over the keys.
 * Writes build/eval-report.txt; it reports, it does not fail the build.
 */
class TranslationEval {
    @Test fun run() = runBlocking {
        val path = System.getProperty("tarjoman.evalKeysFile").orEmpty()
        assumeTrue("no -PevalKeysFile: eval skipped", path.isNotBlank())
        val plainOnly = path == "none" // the plain path only: no Gemini, no key, nothing spent
        val keys = if (plainOnly) emptyList() else File(path).readText().split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        assumeTrue("keys file is empty", plainOnly || keys.isNotEmpty())
        val cases = EvalSet.load()
        val report = StringBuilder()
        var gPass = 0; var gErr = 0; var pPass = 0; var rawPass = 0; var arCases = 0
        for ((i, c) in cases.withIndex()) {
            // keys in turn, about one request every 2 s overall: well inside each free key's per-minute limit
            if (i > 0) Thread.sleep(if (plainOnly) 300 else 2000)
            val gemini = if (plainOnly) Result.failure(IllegalStateException("not run"))
                else runCatching { GeminiSmart.translate(c.text, c.from, keys[i % keys.size]) }
                    .recoverCatching { if (keys.size > 1) GeminiSmart.translate(c.text, c.from, keys[(i + 1) % keys.size]) else throw it }
            val plain = runCatching { googleTranslate(if (c.from == Lang.AR) IraqiStandard.convert(c.text) else c.text, c.from) }
            val raw = if (c.from == Lang.AR) runCatching { googleTranslate(c.text, c.from) } else null

            val gp = gemini.getOrNull()?.let { c.problems(it) }
            val pp = plain.getOrNull()?.let { c.problems(it) }
            if (gemini.isFailure) gErr++ else if (gp!!.isEmpty()) gPass++
            if (pp?.isEmpty() == true) pPass++
            if (raw != null) { arCases++; if (raw.getOrNull()?.let { c.problems(it) }?.isEmpty() == true) rawPass++ }

            val geminiBad = !plainOnly && (gemini.isFailure || gp!!.isNotEmpty())
            if (geminiBad || pp?.isNotEmpty() != false) {
                report.append("line ${c.line} [${c.from.code}] ${c.text}\n")
                if (!plainOnly) report.append("  gemini: ").append(gemini.fold({ "$it  ${gp!!.joinToString("; ")}" }, { "ERROR ${it::class.simpleName}: ${it.message}" })).append('\n')
                report.append("  plain:  ").append(plain.fold({ "$it  ${pp!!.joinToString("; ")}" }, { "ERROR ${it::class.simpleName}" })).append('\n')
            }
        }
        val n = cases.size
        val summary = "Tarjoman translation eval, ${n} sentences\n" +
            (if (plainOnly) "  Gemini: not run\n" else "  Gemini: $gPass/$n passed" + (if (gErr > 0) " ($gErr errors)" else "") + "\n") +
            "  plain (Google + Iraqi words): $pPass/$n passed\n" +
            "  Google on the raw Iraqi words: $rawPass/$arCases Arabic sentences passed\n\n" +
            (if (report.isEmpty()) "Everything passed.\n" else "Failed sentences:\n$report")
        File("build/eval-report.txt").apply { parentFile.mkdirs() }.writeText(summary)
        println(summary)
    }
}
