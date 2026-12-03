package com.example.sightbuddy.core

import com.example.sightbuddy.core.language.LanguagePack
import com.example.sightbuddy.core.language.Languages
import android.util.Log
import com.example.sightbuddy.core.llm.LocalAnswerer
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import com.example.sightbuddy.core.llm.PromptTooLongException
import java.util.concurrent.atomic.AtomicLong

/**
 * Sends Chat Completions requests **directly to OpenAI, or to OpenRouter** for
 * an OpenRouter key ([ApiService]), using the user's own API key
 * (bring-your-own-key mode). No proxy, no server of ours — usage and billing
 * go straight to the user's own account.
 *
 * Also the one place that decides where an answer comes from: OpenAI when the
 * user allows it and the device is online, otherwise the on-device model.
 *
 * **Privacy gate.** [apiAllowed] is the user's "Use API" switch. While it is
 * off, [isConfigured] is false, [apiKey] is empty and no request can be built,
 * whatever key is stored. Every OpenAI call in the app (chat and transcription)
 * goes through this class, so this is the only gate there has to be.
 */
class OpenAiTransport(
    private val apiKeyProvider: () -> String,
    val errors: Errors = Errors(),
    private val apiAllowed: () -> Boolean = { true },
    private val online: () -> Boolean = { true },
    /** The on-device model, or null when it is not installed. */
    @Volatile var local: LocalAnswerer? = null,
    /** The user's "Use local chat AI" switch. */
    private val localAllowed: () -> Boolean = { true },
) {

    /**
     * Failure messages, which are spoken to the user and so must be in the app
     * language. Passed in already localised; the English defaults keep the class
     * usable without a Context.
     */
    class Errors(
        val noKey: String = "No API key set. Add your OpenAI or OpenRouter API key in settings to use AI features.",
        val network: String = "Could not reach the AI service. Check your internet connection.",
        val keyRejected: String = "Your API key was rejected. Please check it in settings.",
        val rateLimited: String = "Rate limit or spending cap reached. Please try again later.",
        val noCredits: String = "Your OpenRouter credits, or this key's spending limit, have run out. Please check your OpenRouter account.",
        val refused: String = "The AI service refused this request. Your key may be restricted or at its spending limit, or the request was flagged. Please check your account.",
        val service: (Int) -> String = { code -> "AI service error ($code). Please try again." },
        val apiOff: String = "AI answers are off. Turn on Use API in settings, or install the on-device model.",
        val localFailed: String = "The on-device model could not answer. Please try again.",
        val tooLong: String = "Sorry, your message was too long. Can you summarize it?",
        val chatFull: String = "This chat has reached its maximum length. You can save it with Save chat under More. Capture again to start a new chat.",
        val unreadable: String = UNREADABLE_RESPONSE,
    )

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    /** True only when the user allows the API **and** a key is stored. */
    fun isConfigured(): Boolean = apiAllowed() && apiKeyProvider().isNotBlank()

    /** Counts [cancelLocal]s, so an on-device answer given up on purpose is not called a failure. */
    private val localCancels = AtomicLong()

    /** Stops an on-device answer in progress (the OkHttp call is cancelled by its owner). */
    fun cancelLocal() {
        localCancels.incrementAndGet()
        local?.cancel()
    }

    /** Whether any answer is possible: OpenAI, or the on-device model. */
    fun canAnswer(): Boolean = isConfigured() || usableLocal() != null

    private fun usableLocal(): LocalAnswerer? = local?.takeIf { localAllowed() && it.isReady() }

    /**
     * Whether the next answer comes from the on-device model rather than
     * OpenAI: the choice [executeChatCompletion] makes. The prompts read it,
     * since what they ask differs by route.
     */
    fun answersOnDevice(): Boolean = !(isConfigured() && online()) && usableLocal() != null

    /** The user's key, for requests this class does not build itself. Empty while the API is off. */
    fun apiKey(): String = if (apiAllowed()) apiKeyProvider().trim() else ""

    /** Where the stored key sends requests. */
    fun service(): ApiService = ApiService.forKey(apiKeyProvider())

    /**
     * Whether recordings can go to the key's service for speech recognition:
     * OpenAI only. An OpenRouter key must never be sent to OpenAI.
     */
    fun canTranscribe(): Boolean = isConfigured() && service().transcriptionUrl != null

    fun buildChatCompletionsRequest(openAiRequestBody: JSONObject): Request {
        // Last line of defence: nothing reaches OpenAI while the user has said no.
        check(isConfigured()) { "OpenAI request built while the API is not allowed" }
        val service = service()
        // A copy: the caller's body keeps OpenAI's model name.
        val body = JSONObject(openAiRequestBody.toString())
        body.optString("model").takeIf { it.isNotEmpty() }?.let { body.put("model", service.model(it)) }
        return Request.Builder()
            .url(service.chatUrl)
            .addHeader("Authorization", "Bearer ${apiKeyProvider().trim()}")
            .addHeader("Content-Type", "application/json")
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
    }

    companion object {
        /** Logcat tag saying where each answer came from. */
        const val ROUTE_TAG = "AI-ROUTE"

        /**
         * Appended to every LLM system prompt. The model must weigh user safety in all replies.
         */
        const val LLM_USER_SAFETY_INSTRUCTION: String =
            "Always prioritize user safety in your responses and avoid guidance that could put the user at risk."

        /**
         * Appended to system prompts to keep answers short enough to listen to.
         *
         * A target rather than a hard limit. As a limit it truncated reasoning
         * mid-thought on questions that genuinely needed more, which reads as the
         * assistant refusing to engage.
         */
        const val LLM_MAX_WORDS_INSTRUCTION: String =
            "Keep replies brief, aiming for 80 words or fewer. Shorter is better. " +
                "Never pad an answer, and stop as soon as the question is answered."

        const val LLM_MAX_OUTPUT_TOKENS: Int = 150

        /**
         * What a request cancelled on purpose returns (a new picture, a question
         * that replaces the description, leaving the feature): nothing to say,
         * and no answer to keep. It used to be said as a network error.
         */
        const val CANCELLED: String = ""

        /** What a reply OpenAI sent but that could not be parsed is said as. */
        const val UNREADABLE_RESPONSE: String = "I received a response but couldn't read it. Please try again."

        /**
         * Words of questions and answers in one chat before it is full. It used to
         * end the chat silently; now the chat stays, to be saved, and new questions
         * are told it is full.
         */
        const val CHAT_WORD_LIMIT: Int = 500

        /**
         * Appended to prompts so the reply is in the app's language by default
         * (2.5.0): someone who speaks English
         * into a Finnish app is answered in Finnish, unless they ask for
         * another language. One English sentence, built from the language's
         * English name, so a new language needs no prompt of its own.
         *
         * Until 2.5.0 the Finnish and Polish forms were written in those
         * languages, as an instruction in the target language was thought to
         * steer the reply more reliably: checked on the phone before release.
         */
        fun replyLanguageInstruction(): String = replyLanguageInstruction(Languages.current())

        internal fun replyLanguageInstruction(language: LanguagePack): String =
            " Reply in ${language.englishName} by default. If the user asks for another language, use that."

        /**
         * [replyLanguageInstruction] for a chat answer to the user's message,
         * which may read text out in full (issue #13): the AI's own words in
         * the app language, the text it reads out in its own. Otherwise the
         * reply language outweighs the reading and the page is translated.
         */
        fun readingLanguageInstruction(): String = readingLanguageInstruction(Languages.current())

        internal fun readingLanguageInstruction(language: LanguagePack): String =
            replyLanguageInstruction(language) +
                " Text you read out from a picture or a page stays in its own language, unless the user asks for a translation."

        /**
         * Runs a chat/completions request against OpenAI with the user's key.
         * [registerCall] receives the in-flight [Call] or null when finished.
         * [onQuotaExhausted] / [onInstallRestricted] are legacy hooks kept for
         * caller compatibility; only [onQuotaExhausted] fires (on HTTP 429).
         * Returns [CANCELLED] when the call, or the on-device answer, was cancelled.
         *
         * [onDelta] (issue #24): the on-device answer is handed over as it is
         * written, each call with the new text, from the model's own thread.
         * The return value is still the whole answer, and an answer cancelled
         * part way is [CANCELLED], not the part written. OpenAI's answer is not
         * streamed (the API is frozen): it comes whole as the return value, and
         * so does an error said in an answer's place; neither goes to [onDelta].
         */
        fun executeChatCompletion(
            httpClient: OkHttpClient,
            transport: OpenAiTransport,
            openAiRequestBody: JSONObject,
            logTag: String,
            onQuotaExhausted: () -> Unit = {},
            @Suppress("UNUSED_PARAMETER") onInstallRestricted: () -> Unit = {},
            registerCall: (Call?) -> Unit,
            onDelta: ((String) -> Unit)? = null,
        ): String {
            val local = transport.usableLocal()
            if (local != null && transport.answersOnDevice()) {
                Log.i(ROUTE_TAG, if (onDelta == null) "$logTag: on device" else "$logTag: on device, streamed")
                val cancels = transport.localCancels.get()
                return try {
                    if (onDelta == null) {
                        local.complete(openAiRequestBody)
                            ?: if (transport.localCancels.get() != cancels) CANCELLED else transport.errors.localFailed
                    } else {
                        val text = local.stream(openAiRequestBody, onDelta)
                        when {
                            transport.localCancels.get() != cancels -> CANCELLED
                            text.isNullOrBlank() -> transport.errors.localFailed
                            else -> text.trim()
                        }
                    }
                } catch (e: PromptTooLongException) {
                    if (e.chatTooLong) transport.errors.chatFull else transport.errors.tooLong
                }
            }
            if (!transport.isConfigured()) {
                Log.i(ROUTE_TAG, "$logTag: nothing available")
                return if (transport.apiAllowed()) transport.errors.noKey else transport.errors.apiOff
            }
            Log.i(ROUTE_TAG, "$logTag: ${transport.service()}")
            val request = transport.buildChatCompletionsRequest(openAiRequestBody)
            val call = httpClient.newCall(request)
            registerCall(call)
            // The body is read inside the same guard, and while the call is still
            // registered: a cancel can land after the headers, while the reply is
            // still arriving, and that is not a network error either.
            val (response, responseBody) = try {
                val r = call.execute()
                r to r.body?.string().orEmpty()
            } catch (e: Exception) {
                // Cancelled by its owner, not lost on the way: nothing went wrong.
                if (call.isCanceled()) {
                    Log.i(logTag, "Chat request cancelled")
                    return CANCELLED
                }
                Log.e(logTag, "Chat request failed", e)
                return transport.errors.network
            } finally {
                registerCall(null)
            }
            if (response.code == 401) {
                return transport.errors.keyRejected
            }
            // Refused, not a bad key: OpenRouter's moderation or guardrails, a
            // key's spending limit, or (OpenAI) a project without access.
            if (response.code == 403) {
                return transport.errors.refused
            }
            if (response.code == 429) {
                onQuotaExhausted()
                return transport.errors.rateLimited
            }
            // OpenRouter: no credits left, or the key's own spending limit reached.
            if (response.code == 402) {
                onQuotaExhausted()
                return transport.errors.noCredits
            }
            if (!response.isSuccessful) {
                Log.e(logTag, "Chat API error ${response.code}")
                PrivateLog.i(logTag) { "Chat API error body: $responseBody" }
                if (responseBody.contains("context_length_exceeded")) return transport.errors.tooLong
                return transport.errors.service(response.code)
            }
            return try {
                val json = JSONObject(responseBody)
                json.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                    .trim()
            } catch (e: Exception) {
                Log.e(logTag, "Failed to parse chat response", e)
                transport.errors.unreadable
            }
        }
    }
}
