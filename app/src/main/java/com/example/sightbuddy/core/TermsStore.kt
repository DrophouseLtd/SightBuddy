package com.example.sightbuddy.core

import android.content.Context
import com.example.sightbuddy.core.language.Languages

/** Persists acceptance of privacy policy and terms of use (required before first tutorial). */
class TermsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasAcceptedTerms(): Boolean = prefs.getBoolean(KEY_TERMS_ACCEPTED, false)

    fun markTermsAccepted() {
        prefs.edit().putBoolean(KEY_TERMS_ACCEPTED, true).apply()
    }

    companion object {
        private const val PREFS = "sight_buddy_terms"
        private const val KEY_TERMS_ACCEPTED = "terms_accepted"
        /** The English pages; each language's own are in its pack ([Languages]). */
        const val TERMS_OF_USE_URL =
            "https://www.drophouse.uk/products/sightbuddy/termsofuse"
        const val PRIVACY_POLICY_URL =
            "https://www.drophouse.uk/products/sightbuddy/privacypolicy"

        /** The pages in the app's language, English if it has none yet. */
        fun termsOfUseUrl(): String = Languages.current().termsOfUseUrl
        fun privacyPolicyUrl(): String = Languages.current().privacyPolicyUrl
    }
}
