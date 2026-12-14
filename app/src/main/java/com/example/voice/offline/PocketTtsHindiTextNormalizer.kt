package com.example.voice.offline

import com.example.data.voice.HinglishTtsNormalizer
import java.util.Locale

/**
 * Normalizes Maya's Hinglish / Hindi text for `saryps-labs/pocket-tts-hindi`:
 * - Converts Romanized Hindi words to Devanagari via [HinglishTtsNormalizer].
 * - Removes punctuation clutter per `saryps-labs/pocket-tts-hindi` (`bundle.json`
 *   `"append_terminal_punctuation": false` recommendation).
 * - Splits multi-sentence responses into bounded clauses for crisp synthesis without EOS truncation.
 */
object PocketTtsHindiTextNormalizer {
    private val URL_REGEX = Regex("https?://\\S+")
    private val MARKDOWN_LINK_REGEX = Regex("\\[(.*?)\\]\\(.*?\\)")
    private val MARKDOWN_CHARS_REGEX = Regex("[*_`#>~|\\[\\](){}]")
    private val EMOJI_SURROGATE_REGEX = Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF]+")
    private val SENTENCE_SPLIT_REGEX = Regex("[.!?।\\n]+")
    private val CLAUSE_PUNCT_REGEX = Regex("[,;:—–\\-\"'“”‘’/]+")
    private val EXTRA_SPACE_REGEX = Regex("\\s+")
    private val SYMBOL_STRIP_REGEX = Regex("[^\\p{L}\\p{N}\\p{M}\\s]")

    fun normalizeForPocketTts(rawText: String, languageKey: String = "hinglish"): String {
        if (rawText.isBlank()) return ""
        val sanitized = sanitizeMarkdownAndEmoji(rawText)
        if (sanitized.isBlank()) return ""

        val effectiveLang = if (languageKey.equals("english", ignoreCase = true)) "hinglish" else languageKey
        val hindiText = HinglishTtsNormalizer.toTtsFriendlyHinglish(sanitized, effectiveLang)
        return cleanPlainHindiClause(hindiText).ifBlank { cleanPlainHindiClause(sanitized) }
    }

    fun splitClauses(
        rawText: String,
        languageKey: String = "hinglish",
        maxCharsPerClause: Int = 150,
    ): List<String> {
        if (rawText.isBlank()) return emptyList()
        val sanitized = sanitizeMarkdownAndEmoji(rawText)
        if (sanitized.isBlank()) return emptyList()

        val effectiveLang = if (languageKey.equals("english", ignoreCase = true)) "hinglish" else languageKey
        val hindiText = HinglishTtsNormalizer.toTtsFriendlyHinglish(sanitized, effectiveLang)

        val result = ArrayList<String>()
        for (rawSentence in hindiText.split(SENTENCE_SPLIT_REGEX)) {
            val cleaned = cleanPlainHindiClause(rawSentence)
            if (cleaned.isBlank()) continue
            if (cleaned.length <= maxCharsPerClause) {
                result.add(cleaned)
            } else {
                // Split overly long sentences at word boundaries so Pocket TTS stays well within maxFrames.
                val words = cleaned.split(' ')
                val current = StringBuilder()
                for (w in words) {
                    if (w.isBlank()) continue
                    if (current.isNotEmpty() && current.length + 1 + w.length > maxCharsPerClause) {
                        result.add(current.toString().trim())
                        current.clear()
                    }
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(w)
                }
                if (current.isNotEmpty()) {
                    result.add(current.toString().trim())
                }
            }
        }
        if (result.isEmpty()) {
            val fallback = cleanPlainHindiClause(sanitized)
            if (fallback.isNotBlank()) result.add(fallback)
        }
        return result
    }

    private fun sanitizeMarkdownAndEmoji(rawText: String): String =
        rawText
            .replace(URL_REGEX, " ")
            .replace(MARKDOWN_LINK_REGEX, "$1")
            .replace(MARKDOWN_CHARS_REGEX, " ")
            .replace(EMOJI_SURROGATE_REGEX, " ")
            .replace(EXTRA_SPACE_REGEX, " ")
            .trim()

    private fun cleanPlainHindiClause(text: String): String {
        return text
            .replace(CLAUSE_PUNCT_REGEX, " ")
            .replace(SYMBOL_STRIP_REGEX, " ")
            .replace(EXTRA_SPACE_REGEX, " ")
            .trim()
    }
}
