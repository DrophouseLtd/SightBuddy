package com.example.sightbuddy.features.vision

import com.example.sightbuddy.core.language.Languages

/**
 * Find objects' names in the app's language: the one place the app asks.
 * Each language's names are in its own file ([CocoLanguage]), named by its
 * pack ([com.example.sightbuddy.core.language.LanguagePack.objects]).
 */
object CocoNames {
    private fun language(): CocoLanguage = Languages.current().objects

    /** [label] as shown and spoken in the app's language: "cup" -> "kuppi". */
    fun displayName(label: String): String = language().displayName(label)

    /**
     * The app language's own spoken forms; empty in English, whose synonyms
     * ([CocoEnglish.aliases]) the matcher always uses.
     */
    fun spokenForms(): Map<String, String> =
        language().takeIf { it !== CocoEnglish }?.aliases.orEmpty()

    /** See [CocoLanguage.needsWord]. */
    fun needsWord(): Map<String, String> = language().needsWord

    /** See [CocoLanguage.asksWhenTwoNamed]. */
    fun asksWhenTwoNamed(): Boolean = language().asksWhenTwoNamed
}
