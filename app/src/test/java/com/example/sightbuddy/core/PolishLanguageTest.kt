package com.example.sightbuddy.core

import com.example.sightbuddy.R
import com.example.sightbuddy.core.language.Languages
import com.example.sightbuddy.core.stt.SpeechAvailability
import com.example.sightbuddy.core.stt.SpeechEngine
import com.example.sightbuddy.features.chat.ChatPrompts
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PolishLanguageTest {
    @Test
    fun onlyEnglishSelectsEnglishOnlySpeech() {
        assertTrue(Languages.forTag("en").localModels)
        org.junit.Assert.assertFalse(Languages.forTag("pl").localModels)
        org.junit.Assert.assertFalse(Languages.forTag("fi").localModels)
        // What the app does with it: the English-only speech model is never
        // used, or offered for download, in another language, even when it is
        // on the phone.
        for (tag in listOf("fi", "pl")) {
            val speech = SpeechAvailability(
                modelServesLanguage = Languages.forTag(tag).localModels,
                modelDownloaded = true,
            )
            assertEquals(tag, SpeechEngine.PLATFORM, speech.engine)
            org.junit.Assert.assertFalse(tag, speech.downloadRelevant)
        }
        val english = SpeechAvailability(
            modelServesLanguage = Languages.forTag("en").localModels,
            modelDownloaded = true,
        )
        assertEquals(SpeechEngine.WHISPER, english.engine)
    }

    /**
     * Settings offers every language at once, as onboarding does (it used to
     * cycle en -> fi -> pl, so Polish was two restarts away from English).
     * One list says which languages the app has; both pickers use it.
     */
    @Test
    fun everyLanguageIsOfferedInOnePicker() {
        assertEquals(listOf("en", "fi", "pl"), LanguageStore.SUPPORTED)
        assertEquals(R.string.language_english, LanguageStore.ownNameRes("en"))
        assertEquals(R.string.language_finnish, LanguageStore.ownNameRes("fi"))
        assertEquals(R.string.language_polish, LanguageStore.ownNameRes("pl"))
        assertEquals(R.string.language_name_polish, LanguageStore.languageNameRes("pl"))
    }

    @Test
    fun polishPromptPreservesLanguageOfReadText() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("pl"))
            assertTrue(OpenAiTransport.replyLanguageInstruction().contains("Reply in Polish by default."))
            for (onDevice in listOf(false, true)) {
                val rule = ChatPrompts.languageRule(onDevice, reading = true)
                assertTrue(rule.contains("Reply in Polish by default."))
                assertTrue(rule.contains("stays in its own language"))
            }
        } finally {
            Locale.setDefault(previous)
        }
    }
}
