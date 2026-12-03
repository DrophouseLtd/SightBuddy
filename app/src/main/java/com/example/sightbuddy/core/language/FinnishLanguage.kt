package com.example.sightbuddy.core.language

import com.example.sightbuddy.R
import com.example.sightbuddy.features.vision.CocoFinnish

object FinnishLanguage : LanguagePack {
    override val tag = "fi"
    override val englishName = "Finnish"
    override val ownName = R.string.language_finnish
    override val name = R.string.language_name_finnish
    override val objects = CocoFinnish
    override val readOriginal = setOf("lue alkuperäinen")
    override val madeUpSpeech = emptySet<String>()
    override val privacyPolicyUrl = "https://www.drophouse.uk/products/sightbuddy/tietosuojaseloste/"
    override val termsOfUseUrl = "https://www.drophouse.uk/products/sightbuddy/kayttoehdot/"
}
