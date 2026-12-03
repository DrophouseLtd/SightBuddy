package com.example.sightbuddy.core

import android.content.Context
import android.content.res.Configuration
import com.example.sightbuddy.core.language.Languages
import java.util.Locale

/**
 * The app's display language, chosen once during onboarding and applied to the
 * whole resource stack.
 *
 * Kept out of [SettingsManager] deliberately: the choice has to be read in
 * `attachBaseContext`, before any UI or view model exists, so it is a plain
 * SharedPreferences lookup with no coroutine machinery behind it.
 *
 * Applying the locale through [wrap] means every localised resource follows
 * automatically — `values-fi`, `values-pl` and so on for text, including the
 * spoken direction cues — without any per-call-site language branching.
 *
 * The app's languages are [Languages.ALL] (one pack each); onboarding and
 * the Settings picker show them as [SUPPORTED].
 */
class LanguageStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** False until the user has made the mandatory onboarding choice. */
    fun hasChosen(): Boolean = prefs.contains(KEY_LANGUAGE)

    fun language(): String = prefs.getString(KEY_LANGUAGE, LANG_EN) ?: LANG_EN

    /** Whether the on-phone models (Whisper base.en, Gemma) serve the app's language: English only. */
    fun servedByLocalModels(): Boolean = Languages.forTag(language()).localModels

    fun setLanguage(tag: String) {
        prefs.edit().putString(KEY_LANGUAGE, tag).apply()
    }

    companion object {
        private const val PREFS = "sight_buddy_language"
        private const val KEY_LANGUAGE = "app_language"

        const val LANG_EN = "en"

        /** The app's languages, in the order the pickers show them ([Languages.ALL]). */
        val SUPPORTED: List<String> get() = Languages.ALL.map { it.tag }

        /** The language's name in itself ("Suomi"), as the pickers show it. */
        fun ownNameRes(tag: String): Int = Languages.forTag(tag).ownName

        /** The language's name in the app's language ("Finnish"). */
        fun languageNameRes(tag: String): Int = Languages.forTag(tag).name

        fun localeOf(tag: String): Locale = Locale.forLanguageTag(tag)

        /** Returns [base] re-configured so all resources resolve in [tag]. */
        fun wrap(base: Context, tag: String): Context {
            val locale = localeOf(tag)
            Locale.setDefault(locale)
            val config = Configuration(base.resources.configuration)
            config.setLocale(locale)
            config.setLayoutDirection(locale)
            return base.createConfigurationContext(config)
        }
    }
}
