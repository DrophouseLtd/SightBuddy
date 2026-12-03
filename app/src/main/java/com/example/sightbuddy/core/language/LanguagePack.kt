package com.example.sightbuddy.core.language

import androidx.annotation.StringRes
import com.example.sightbuddy.core.TermsStore
import com.example.sightbuddy.features.vision.CocoLanguage
import java.util.Locale

/**
 * Everything the app's code needs to know about one of its languages, in one
 * place (2.5.0). Code asks [Languages.current] instead
 * of comparing language codes, so a new language is a new pack in
 * [Languages.ALL], its `values-xx/strings.xml`, and nothing else.
 *
 * Screen text stays in Android's resources (`res/values-xx/strings.xml`),
 * which Android picks by the app's language; a pack only names its strings.
 * `EveryLanguageIsCompleteTest` checks each pack and its strings.
 */
interface LanguagePack {
    /** The language code, as Android and the speech services know it: "pl". */
    val tag: String

    /** Its name in English, for the AI's instructions: "Polish". */
    val englishName: String

    /** Its name in itself, as the language pickers show it: "Polski". */
    @get:StringRes val ownName: Int

    /** Its name in the app's language: "Polish", "puola". */
    @get:StringRes val name: Int

    /** Find objects' names for the 80 objects, and the forms people say. */
    val objects: CocoLanguage

    /**
     * The spoken word made singular, for matching object names, where the
     * language makes plurals by an ending the matcher can drop. Most do not:
     * the forms people say go in [objects] instead.
     */
    fun singular(text: String): String = text

    /** "Read original" in this language, said alone as a message (Text chat). */
    val readOriginal: Set<String>

    /**
     * What OpenAI's Whisper is known to write for silence or noise in this
     * language (subtitle credits it learned from videos): a transcript that
     * is only one of these is dropped. Empty until one is seen.
     */
    val madeUpSpeech: Set<String>

    /**
     * Whether the app's on-phone models serve it: Whisper `base.en` and
     * Gemma are offered in English only.
     */
    val localModels: Boolean get() = false

    /**
     * The privacy policy and terms of use on the website, in this language
     * (each app language ships with its own, from 2.5.0).
     * English until the language has its pages.
     */
    val privacyPolicyUrl: String get() = TermsStore.PRIVACY_POLICY_URL
    val termsOfUseUrl: String get() = TermsStore.TERMS_OF_USE_URL
}

/** The app's languages: the one list (onboarding and Settings show it). */
object Languages {
    val ALL: List<LanguagePack> = listOf(EnglishLanguage, FinnishLanguage, PolishLanguage)

    /** The pack for [tag]; English for a language the app does not have. */
    fun forTag(tag: String): LanguagePack = ALL.firstOrNull { it.tag == tag } ?: EnglishLanguage

    /** The app's language, as set in `attachBaseContext` (`LanguageStore.wrap`). */
    fun current(): LanguagePack = forTag(Locale.getDefault().language)
}
