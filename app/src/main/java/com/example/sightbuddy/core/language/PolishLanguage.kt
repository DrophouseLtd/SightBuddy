package com.example.sightbuddy.core.language

import com.example.sightbuddy.R
import com.example.sightbuddy.features.vision.CocoPolish

object PolishLanguage : LanguagePack {
    override val tag = "pl"
    override val englishName = "Polish"
    override val ownName = R.string.language_polish
    override val name = R.string.language_name_polish
    override val objects = CocoPolish
    override val readOriginal = setOf("przeczytaj oryginał", "odczytaj oryginał")
    override val privacyPolicyUrl = "https://www.drophouse.uk/products/sightbuddy/polityka-prywatnosci/"
    override val termsOfUseUrl = "https://www.drophouse.uk/products/sightbuddy/warunki-korzystania/"

    // From a list of Whisper's known lines (scraibe, after openai/whisper
    // discussion 928); the first was heard in testing on 2026-12-01.
    override val madeUpSpeech = setOf(
        "Napisy stworzone przez społeczność Amara.org",
        "Napisy wykonane przez społeczność Amara.org",
        "Zdjęcia i napisy stworzone przez społeczność Amara.org",
        "Tłumaczenie i napisy stworzone przez społeczność Amara.org",
        "Napisy stworzone przez społeczności Amara.org",
        "Tłumaczenie stworzone przez społeczność Amara.org",
        "Napisy robione przez społeczność Amara.org",
    )
}
