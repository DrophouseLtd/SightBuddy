package com.example.sightbuddy.core

/**
 * Where the user's own key sends AI requests (public issue #12). Told by the
 * key alone, with no setting: OpenRouter's keys start `sk-or-` (`sk-or-v1-`),
 * OpenAI's `sk-proj-` or, older, `sk-`.
 *
 * OpenRouter answers the same Chat Completions requests. The app asks it for
 * the same three OpenAI models by OpenRouter's names for them. It has no
 * speech recognition endpoint, so with an OpenRouter key speech is recognised
 * on the phone ([transcriptionUrl] is null).
 */
enum class ApiService(val chatUrl: String, val transcriptionUrl: String?) {
    OPENAI(
        chatUrl = "https://api.openai.com/v1/chat/completions",
        transcriptionUrl = "https://api.openai.com/v1/audio/transcriptions",
    ),
    OPENROUTER(
        chatUrl = "https://openrouter.ai/api/v1/chat/completions",
        transcriptionUrl = null,
    ),
    ;

    /** [id] as this service names it: OpenRouter prefixes the maker, `openai/gpt-4o`. */
    fun model(id: String): String = when {
        this == OPENROUTER && '/' !in id -> "openai/$id"
        else -> id
    }

    companion object {
        private const val OPENROUTER_KEY_PREFIX = "sk-or-"

        fun forKey(key: String): ApiService =
            if (key.trim().startsWith(OPENROUTER_KEY_PREFIX)) OPENROUTER else OPENAI
    }
}
