package com.example.sightbuddy.core.language

import com.example.sightbuddy.R
import com.example.sightbuddy.features.vision.CocoEnglish

object EnglishLanguage : LanguagePack {
    override val tag = "en"
    override val englishName = "English"
    override val ownName = R.string.language_english
    override val name = R.string.language_name_english
    override val objects = CocoEnglish
    override val localModels = true

    /**
     * The last word made singular: "buses" -> "bus", "boxes" -> "box",
     * "glasses" -> "glass", "horses" -> "horse", "bottles" -> "bottle",
     * "cars" -> "car". "glass" stays as it is.
     */
    override fun singular(text: String): String = when {
        text.length > 4 && PLURAL_ES.containsMatchIn(text) -> text.dropLast(2)
        text.length > 3 && text.endsWith("s") && !text.endsWith("ss") -> text.dropLast(1)
        else -> text
    }

    override val readOriginal = setOf("read original", "read the original")

    // Reported on OpenAI's forum for silence and noise.
    override val madeUpSpeech = setOf(
        "Thank you for watching.",
        "Thanks for watching!",
        "Subtitles by the Amara.org community",
    )

    private val PLURAL_ES = Regex("(x|z|ch|sh|ss|us)es$")
}
