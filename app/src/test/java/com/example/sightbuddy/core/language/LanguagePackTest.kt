package com.example.sightbuddy.core.language

import com.example.sightbuddy.core.OpenAiTransport
import com.example.sightbuddy.core.TermsStore
import com.example.sightbuddy.features.chat.ChatPrompts
import com.example.sightbuddy.features.vision.ObjectCommandResolver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** The language packs' parts the rest of the app uses (2.5.0). */
class LanguagePackTest {

    private val savedLocale: Locale = Locale.getDefault()

    @After
    fun restoreLocale() = Locale.setDefault(savedLocale)

    // --- Whisper's made-up lines ---

    @Test
    fun `Whisper's subtitle credits are dropped, in any app language`() {
        for (tag in listOf("en", "fi", "pl")) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            assertTrue(MadeUpSpeech.isMadeUp("Napisy stworzone przez społeczność Amara.org"))
            assertTrue(MadeUpSpeech.isMadeUp("  thanks for watching "))
            assertTrue(MadeUpSpeech.isMadeUp("Thank you for watching."))
            assertTrue(MadeUpSpeech.isMadeUp("Subtitles by the Amara.org community"))
            // A credit naming the site, in a language with no list yet.
            assertTrue(MadeUpSpeech.isMadeUp("Tekstitys: Amara.org-yhteisö"))
        }
    }

    @Test
    fun `what the user says is kept`() {
        assertFalse(MadeUpSpeech.isMadeUp(""))
        assertFalse(MadeUpSpeech.isMadeUp("   "))
        assertFalse(MadeUpSpeech.isMadeUp("Thanks for watching the door, what is in front of me?"))
        assertFalse(MadeUpSpeech.isMadeUp("przeczytaj oryginał"))
        assertFalse(MadeUpSpeech.isMadeUp("Thank you"))
    }

    // --- The AI's language rules ---

    @Test
    fun `every language's rules name it in English`() {
        for (language in Languages.ALL) {
            val reply = OpenAiTransport.replyLanguageInstruction(language)
            assertEquals(" Reply in ${language.englishName} by default. If the user asks for another language, use that.", reply)
            val reading = OpenAiTransport.readingLanguageInstruction(language)
            assertTrue(reading.startsWith(reply))
            assertTrue(reading.endsWith("stays in its own language, unless the user asks for a translation."))
        }
    }

    @Test
    fun `the reading rule is the same for English, on both routes`() {
        Locale.setDefault(Locale.ENGLISH)
        for (onDevice in listOf(false, true)) {
            assertEquals(OpenAiTransport.readingLanguageInstruction(), ChatPrompts.languageRule(onDevice, reading = true))
        }
        assertEquals(OpenAiTransport.readingLanguageInstruction(), ChatPrompts.languageRule(onDevice = true))
        assertEquals(OpenAiTransport.replyLanguageInstruction(), ChatPrompts.languageRule(onDevice = false))
    }

    @Test
    fun `Find objects prompt - English as it was, other languages told to map to English items`() {
        val english = ObjectCommandResolver.systemPrompt(EnglishLanguage)
        assertFalse(english.contains("The user speaks"))
        for (language in listOf(FinnishLanguage, PolishLanguage)) {
            val prompt = ObjectCommandResolver.systemPrompt(language)
            assertTrue(prompt.startsWith(english))
            assertTrue(prompt, prompt.contains("The user speaks ${language.englishName.uppercase(Locale.ROOT)}."))
            assertTrue(prompt, prompt.contains("Write message in ${language.englishName}."))
        }
    }

    // --- Word matching, for any script ---

    @Test
    fun `matching folds Latin accents and keeps other scripts whole`() {
        assertEquals("henkilo", ObjectCommandResolver.foldForMatching("Henkilö"))
        assertEquals("zolw", ObjectCommandResolver.foldForMatching("żółw"))
        assertEquals("lyzka", ObjectCommandResolver.foldForMatching("łyżka"))
        assertEquals("kasik", ObjectCommandResolver.foldForMatching("kaşık"))
        assertEquals("kopek", ObjectCommandResolver.foldForMatching("köpek!"))
        assertEquals("ilk", ObjectCommandResolver.foldForMatching("ılk"))
        assertEquals("cell phone", ObjectCommandResolver.foldForMatching("cellPhone"))
        // Devanagari and Arabic: the marks are part of the letters, kept.
        assertEquals("कुत्ता", ObjectCommandResolver.foldForMatching("कुत्ता?"))
        assertEquals("كَلْب", ObjectCommandResolver.foldForMatching("كَلْب"))
    }

    @Test
    fun `plurals are dropped in English only`() {
        assertEquals("bottle", EnglishLanguage.singular("bottles"))
        assertEquals("horse", EnglishLanguage.singular("horses"))
        assertEquals("box", EnglishLanguage.singular("boxes"))
        assertEquals("glass", EnglishLanguage.singular("glass"))
        assertEquals("bus", EnglishLanguage.singular("bus"))
        assertEquals("kubkis", PolishLanguage.singular("kubkis"))
        assertEquals("kuppis", FinnishLanguage.singular("kuppis"))
    }

    // --- The legal pages ---

    @Test
    fun `the legal pages follow the app language, English where it has none`() {
        Locale.setDefault(Locale.forLanguageTag("fi"))
        assertEquals("https://www.drophouse.uk/products/sightbuddy/tietosuojaseloste/", TermsStore.privacyPolicyUrl())
        assertEquals("https://www.drophouse.uk/products/sightbuddy/kayttoehdot/", TermsStore.termsOfUseUrl())
        Locale.setDefault(Locale.forLanguageTag("pl"))
        assertEquals("https://www.drophouse.uk/products/sightbuddy/polityka-prywatnosci/", TermsStore.privacyPolicyUrl())
        assertEquals("https://www.drophouse.uk/products/sightbuddy/warunki-korzystania/", TermsStore.termsOfUseUrl())
        for (tag in listOf("en", "xx")) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            assertEquals(TermsStore.PRIVACY_POLICY_URL, TermsStore.privacyPolicyUrl())
            assertEquals(TermsStore.TERMS_OF_USE_URL, TermsStore.termsOfUseUrl())
        }
    }
}
