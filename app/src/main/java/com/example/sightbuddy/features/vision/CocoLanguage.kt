package com.example.sightbuddy.features.vision

/**
 * Find objects' names in one language: what the 80 COCO objects (the set the
 * detector was trained on) are called, and the forms people say. One file per
 * language (`CocoEnglish`, `CocoFinnish`, `CocoPolish`), all reached through
 * [CocoNames]. The detector's own labels stay English everywhere.
 */
interface CocoLanguage {
    /** [label], the detector's English label, as shown and spoken. */
    fun displayName(label: String): String

    /**
     * Spoken form -> label: every name, plus synonyms and the inflected forms
     * people actually say ("kuppia", "butelkę"). Fuzzy matching covers the rest.
     */
    val aliases: Map<String, String>

    /**
     * Labels that count only with a further word in the phrase, because the
     * name alone means something else: in Polish "mysz" is also the animal, so
     * "mouse" needs "komputerow" (computer). The word is matched without
     * accents, as the matcher sees it.
     */
    val needsWord: Map<String, String> get() = emptyMap()

    /**
     * Two objects named in one phrase: ask which, rather than pick one. Off
     * for English, where "the cup on the table" names a table as a place.
     */
    val asksWhenTwoNamed: Boolean get() = false

    /**
     * Labels whose name in this language is spelled as in English ("pizza").
     * Every other label must have its own name: `EveryLanguageIsCompleteTest`
     * checks, so a forgotten one is not spoken in English.
     */
    val sameAsEnglish: Set<String> get() = emptySet()
}
