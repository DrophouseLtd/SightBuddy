package com.example.sightbuddy.core.language

import java.util.Locale

/**
 * Lines OpenAI's Whisper writes for silence or noise: subtitle credits it
 * learned from videos, such as "Napisy stworzone przez społeczność Amara.org"
 * (heard in testing, 2026-12-01). A transcript that is only such a line is
 * dropped as nothing heard, rather than sent to the AI as the user's question.
 *
 * Each language lists its own ([LanguagePack.madeUpSpeech]); all of them are
 * checked whatever the app's language. A transcript naming Amara.org, the
 * subtitle site, is dropped in any language.
 */
object MadeUpSpeech {
    fun isMadeUp(transcript: String): Boolean {
        val heard = fold(transcript)
        if (heard.isEmpty()) return false
        if (AMARA in heard) return true
        return Languages.ALL.any { language -> language.madeUpSpeech.any { fold(it) == heard } }
    }

    private const val AMARA = "amara org"

    private val NOT_A_WORD = Regex("[^\\p{L}\\p{M}\\p{N}]+")

    /** Lower case, punctuation and spacing ignored: "Thanks for watching!" = "thanks for watching". */
    private fun fold(text: String): String =
        text.lowercase(Locale.ROOT).replace(NOT_A_WORD, " ").trim()
}
