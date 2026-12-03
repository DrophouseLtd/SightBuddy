package com.example.sightbuddy.features.vision

import android.util.Log
import com.example.sightbuddy.core.OpenAiTransport
import com.example.sightbuddy.core.language.EnglishLanguage
import com.example.sightbuddy.core.language.LanguagePack
import com.example.sightbuddy.core.language.Languages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.max
import com.example.sightbuddy.core.PrivateLog

class ObjectCommandResolver(
    private val transport: OpenAiTransport,
    private val model: String = "gpt-4o-mini",
    private val onQuotaExhausted: () -> Unit = {},
    private val onInstallRestricted: () -> Unit = {},
    private val messages: Messages = Messages(),
) {

    /**
     * The sentences the resolver speaks on its own, as opposed to the ones the
     * API writes. The caller passes localised text; the English defaults keep
     * previews and tests working without a Context.
     */
    class Messages(
        val didNotCatch: String = "I did not catch that. Please say an object name.",
        val couldNotMatch: String = "I could not safely match that. Please try again or open Browse Objects.",
        val sayAnotherWay: String = "Can you say that in another way?",
        val notSupported: String = "That object is not supported.",
        val notOnList: (String) -> String = { raw -> "I'm sorry I couldn't find \"$raw\" from the item list." },
    )

    sealed class ResolveResult {
        data class Activate(
            val item: String,
            val source: Source,
            val confidence: Float
        ) : ResolveResult()

        data class Clarify(
            val message: String,
            val options: List<String> = emptyList()
        ) : ResolveResult()

        data class Unavailable(
            val message: String,
            val suggestions: List<String> = emptyList()
        ) : ResolveResult()
    }

    enum class Source { LOCAL, API }

    private data class ScoredCandidate(
        val item: String,
        val score: Float,
        val matchDetail: String = "",
        val matchTokenCount: Int = 0
    )

    private data class ApiDecision(
        val action: String,
        val item: String?,
        val message: String,
        val confidence: Float
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val localActivationThreshold = 0.80f
    private val localOnlyActivationThreshold = 0.80f
    private val minApiActivationConfidence = 0.72f

    /**
     * Alias table actually used for matching: the English synonyms
     * ([CocoEnglish.aliases]) in every language, plus the app language's own
     * words ([CocoNames.spokenForms], empty in English).
     */
    private fun activeAliases(): Map<String, String> =
        CocoEnglish.aliases + CocoNames.spokenForms().mapKeys { (term, _) -> normalize(term) }

    /**
     * Every spoken form that should score against a given COCO item: the English
     * label always, plus the app language's names and forms. Fuzzy-matching
     * these locally keeps inflected words ("kirjaan", "tuolilla") off the API
     * path.
     */
    private fun surfaceForms(): Map<String, List<String>> {
        val forms = COCO_OBJECTS.associateWith { mutableListOf(normalize(it)) }
        CocoNames.spokenForms().forEach { (term, item) -> forms[item]?.add(normalize(term)) }
        return forms
    }

    /**
     * Resolve a voice command to a COCO object.
     *
     * Path 1 — Local: exact alias, embedded item/alias, or very-high-confidence fuzzy match → activate immediately.
     * Path 2 — API:   everything else is delegated to OpenAI for disambiguation.
     * Path 3 — Fail:  API unavailable/error → Unavailable with local suggestions.
     */
    suspend fun resolve(userInput: String, llmEnabled: Boolean = true): ResolveResult = withContext(Dispatchers.Default) {
        val raw = userInput.trim()
        if (raw.isBlank()) {
            return@withContext ResolveResult.Clarify(message = messages.didNotCatch)
        }

        val normalized = normalize(raw)
        // A label whose name alone means something else counts only with its
        // further word (CocoLanguage.needsWord: Polish "mysz" is also the animal).
        val needsWord = CocoNames.needsWord()
        val allowed = { item: String -> needsWord[item]?.let { normalized.contains(it) } ?: true }
        if (CocoNames.asksWhenTwoNamed()) {
            val targetTerms = activeAliases() + COCO_OBJECTS.associateWith { it }
            val matchedTerms = targetTerms.asSequence()
                .filter { (_, item) -> allowed(item) }
                .map { (term, item) -> normalize(term) to item }
                .filter { (term, _) -> hasPhrase(normalized, term) }
                .toList()
            // A compound label such as "hot dog" is one target, not hot dog plus dog.
            val targets = matchedTerms.asSequence()
                .filter { (term, _) ->
                    matchedTerms.none { (longer, _) ->
                        longer.length > term.length && hasPhrase(longer, term)
                    }
                }
                .map { it.second }.distinct().take(2).toList()
            if (targets.size > 1) return@withContext ResolveResult.Clarify(messages.couldNotMatch)
        }

        // --- Path 1a: direct alias lookup ---
        val directAlias = activeAliases()[normalized]
        if (directAlias != null && directAlias in COCO_OBJECTS && allowed(directAlias)) {
            PrivateLog.i(TAG) { "Resolved locally by alias: '$raw' -> '$directAlias'" }
            return@withContext ResolveResult.Activate(directAlias, Source.LOCAL, 1.0f)
        }

        // --- Path 1b: exact COCO label match (after normalization) ---
        val exactMatch = COCO_OBJECTS.find { normalize(it) == normalized && allowed(it) }
        if (exactMatch != null) {
            PrivateLog.i(TAG) { "Resolved locally by exact match: '$raw' -> '$exactMatch'" }
            return@withContext ResolveResult.Activate(exactMatch, Source.LOCAL, 1.0f)
        }

        // --- Path 1c: item/alias embedded inside a longer spoken phrase ---
        val embeddedMatch = findEmbeddedLocalMatch(normalized, allowed)
        if (embeddedMatch != null) {
            Log.i(
                TAG,
                "Resolved locally by embedded match: '$raw' -> '${embeddedMatch.item}' (${embeddedMatch.matchDetail})"
            )
            return@withContext ResolveResult.Activate(embeddedMatch.item, Source.LOCAL, embeddedMatch.score)
        }

        // --- Path 1d: very-high-confidence fuzzy match ---
        val scored = scoreCandidates(normalized).filter { allowed(it.item) }
        val top = scored.firstOrNull()
        val activationThreshold = if (llmEnabled) localActivationThreshold else localOnlyActivationThreshold
        if (top != null && top.score >= activationThreshold) {
            Log.i(TAG, "Resolved locally by fuzzy match: '${top.item}' (${top.score})")
            return@withContext ResolveResult.Activate(top.item, Source.LOCAL, top.score)
        }

        if (!llmEnabled) {
            PrivateLog.i(TAG) { "LLM disabled. Returning local-only unavailable for '$raw'" }
            return@withContext ResolveResult.Unavailable(
                message = itemListUnavailableMessage(raw)
            )
        }

        // --- Path 2: delegate to API ---
        val localHints = scored.take(3).map { it.item }
        PrivateLog.i(TAG) { "Local uncertain (top=${top?.item} score=${top?.score}). Calling API for '$raw'" }

        val apiResult = cancellable { resolveWithApi(raw, localHints) }
        if (apiResult != null) {
            return@withContext mapApiDecision(apiResult)
        }

        if (top != null && top.score >= localOnlyActivationThreshold) {
            Log.i(TAG, "API fallback failed. Resolved locally by relaxed fuzzy match: '${top.item}' (${top.score})")
            return@withContext ResolveResult.Activate(top.item, Source.LOCAL, top.score)
        }

        // --- Path 3: API unreachable, fail with the local-only item-list message ---
        Log.w(TAG, "API fallback failed. Returning ${localHints.size} suggestions")
        PrivateLog.i(TAG) { "API fallback failed for '$raw'. Suggestions: $localHints" }
        return@withContext ResolveResult.Unavailable(
            message = itemListUnavailableMessage(raw),
            suggestions = localHints
        )
    }

    private fun mapApiDecision(decision: ApiDecision): ResolveResult {
        return when (decision.action) {
            "activate" -> {
                val item = decision.item
                if (item != null && item in COCO_OBJECTS && decision.confidence >= minApiActivationConfidence) {
                    Log.i(TAG, "Resolved via API: '$item' (${decision.confidence})")
                    ResolveResult.Activate(item, Source.API, decision.confidence)
                } else {
                    Log.w(TAG, "API returned activate but failed validation (item=$item, conf=${decision.confidence})")
                    ResolveResult.Clarify(
                        message = decision.message.ifBlank { messages.couldNotMatch }
                    )
                }
            }
            "clarify" -> ResolveResult.Clarify(
                message = decision.message.ifBlank { messages.sayAnotherWay },
                options = listOfNotNull(decision.item).filter { it in COCO_OBJECTS }
            )
            else -> ResolveResult.Unavailable(
                message = decision.message.ifBlank { messages.notSupported }
            )
        }
    }

    // --- Text normalization ---

    private fun normalize(text: String): String =
        Languages.current().singular(foldForMatching(text))

    // --- Local fuzzy scoring ---

    private fun findEmbeddedLocalMatch(normalizedInput: String, allowed: (String) -> Boolean): ScoredCandidate? {
        if (normalizedInput.isBlank()) return null

        val inputTokens = normalizedInput.split(" ").filter { it.isNotBlank() }.toSet()
        if (inputTokens.isEmpty()) return null

        val compactInput = normalizedInput.replace(" ", "")
        val terms = COCO_OBJECTS.map { item -> item to item } +
            activeAliases().map { (term, item) -> term to item }

        return terms.asSequence()
            .mapNotNull { (term, item) ->
                if (item !in COCO_OBJECTS || !allowed(item)) return@mapNotNull null

                val normalizedTerm = normalize(term)
                val termTokens = normalizedTerm.split(" ").filter { it.isNotBlank() }
                if (termTokens.isEmpty()) return@mapNotNull null

                val phraseMatches = hasPhrase(normalizedInput, normalizedTerm)
                val allTokensMatch = termTokens.all { it in inputTokens }
                val anyTokenMatch = termTokens.any { it in inputTokens }
                val compactTokenMatch = termTokens.any { token ->
                    token.length >= MIN_EMBEDDED_TOKEN_LENGTH && compactInput.contains(token)
                }

                val score = when {
                    phraseMatches -> 1.0f
                    allTokensMatch -> 0.98f
                    anyTokenMatch -> 0.93f
                    compactTokenMatch -> 0.86f
                    else -> return@mapNotNull null
                }
                ScoredCandidate(
                    item = item,
                    score = score,
                    matchDetail = "term='$term', tokens=${termTokens.joinToString("+")}",
                    matchTokenCount = termTokens.size
                )
            }
            .sortedWith(
                compareByDescending<ScoredCandidate> { it.score }
                    .thenByDescending { it.matchTokenCount }
                    .thenBy { COCO_OBJECTS.indexOf(it.item) }
            )
            .firstOrNull()
    }

    private fun scoreCandidates(normalizedInput: String): List<ScoredCandidate> {
        val inputTokens = normalizedInput.split(" ").filter { it.isNotBlank() }.toSet()
        val forms = surfaceForms()
        return COCO_OBJECTS.map { item ->
            // Best score across the item's spoken forms. In English that is the label
            // and nothing else, so scoring is unchanged from before.
            val best = forms[item].orEmpty()
                .maxOfOrNull { scoreSurface(normalizedInput, inputTokens, it) } ?: 0f
            ScoredCandidate(item = item, score = best)
        }.sortedByDescending { it.score }
    }

    private fun scoreSurface(
        normalizedInput: String,
        inputTokens: Set<String>,
        normalizedItem: String,
    ): Float {
        val distanceScore = 1f - (levenshtein(normalizedInput, normalizedItem).toFloat() /
            max(normalizedInput.length, normalizedItem.length).toFloat())
        val itemTokens = normalizedItem.split(" ").filter { it.isNotBlank() }.toSet()
        val overlap = if (inputTokens.isEmpty() || itemTokens.isEmpty()) 0f
        else inputTokens.intersect(itemTokens).size.toFloat() / itemTokens.size.toFloat()
        val containment = if (normalizedItem.contains(normalizedInput) ||
            normalizedInput.contains(normalizedItem)
        ) 1f else 0f
        val score = (distanceScore * 0.55f) + (overlap * 0.30f) + (containment * 0.15f)
        return score.coerceIn(0f, 1f)
    }

    private fun itemListUnavailableMessage(raw: String): String = messages.notOnList(raw)

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in a.indices) {
            curr[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                curr[j + 1] = minOf(curr[j] + 1, prev[j + 1] + 1, prev[j] + cost)
            }
            for (k in prev.indices) prev[k] = curr[k]
        }
        return prev[b.length]
    }

    // --- OpenAI API fallback ---

    /**
     * Runs a blocking model call so that cancelling the caller (the 10 s limit in
     * Find objects) also stops an on-device answer, instead of waiting it out.
     */
    private suspend fun <T> cancellable(block: () -> T): T = coroutineScope {
        val work = async(Dispatchers.IO) { block() }
        try {
            work.await()
        } catch (e: CancellationException) {
            transport.cancelLocal()
            throw e
        }
    }

    private fun resolveWithApi(userText: String, localCandidates: List<String>): ApiDecision? {
        if (!transport.canAnswer()) {
            Log.w(TAG, "API fallback skipped: no AI available")
            return null
        }
        return try {
            val userPrompt = JSONObject()
                .put("user_text", userText)
                .put("allowed_items", COCO_OBJECTS)
                .put("local_candidates", localCandidates)
                .toString()

            val messages = org.json.JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt()))
                put(JSONObject().put("role", "user").put("content", userPrompt))
            }
            val body = JSONObject().apply {
                put("model", model)
                put("messages", messages)
                put("max_tokens", 120)
                put("temperature", 0.0)
            }
            val content = OpenAiTransport.executeChatCompletion(
                httpClient = httpClient,
                transport = transport,
                openAiRequestBody = body,
                logTag = TAG,
                onQuotaExhausted = onQuotaExhausted,
                onInstallRestricted = onInstallRestricted,
                registerCall = {},
            )
            parseApiDecision(content)
        } catch (e: Exception) {
            Log.w(TAG, "API parse/network error", e)
            null
        }
    }

    /**
     * The English prompt in every language (2.5.0), plus,
     * in any other language, one paragraph naming it (see [otherLanguageRule]).
     */
    private fun systemPrompt(): String = systemPrompt(Languages.current())

    private fun parseApiDecision(content: String): ApiDecision? {
        return try {
            // Small on-device models like to wrap JSON in a code fence.
            val start = content.indexOf('{')
            val end = content.lastIndexOf('}')
            val json = JSONObject(if (start >= 0 && end > start) content.substring(start, end + 1) else content)
            val actionRaw = json.optString("action", "unavailable")
            val action = when (actionRaw.lowercase(Locale.US)) {
                "activate", "clarify", "unavailable" -> actionRaw.lowercase(Locale.US)
                else -> "unavailable"
            }
            val item = if (!json.has("item") || json.isNull("item")) {
                null
            } else {
                json.optString("item", "").trim().ifBlank { null }
            }
            val message = json.optString("message", "")
            val confidence = json.optDouble("confidence", 0.0).toFloat().coerceIn(0f, 1f)
            ApiDecision(action = action, item = item, message = message, confidence = confidence)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse API JSON", e)
            PrivateLog.i(TAG) { "Unparsed API reply: $content" }
            null
        }
    }

    companion object {
        private const val TAG = "ObjectCommandResolver"
        private const val MIN_EMBEDDED_TOKEN_LENGTH = 3
        private val SYSTEM_PROMPT = """
            You are an object-command resolver for a vision assistant app used by visually impaired people.
            ${OpenAiTransport.LLM_USER_SAFETY_INSTRUCTION}
            The user spoke a voice command to find an object. Their speech may be noisy, contain extra words, or use everyday synonyms instead of the exact label.

            IMPORTANT — Synonym and common-name mapping:
            Users will say common names that are NOT on the allowed list but clearly refer to an item that IS.
            You MUST map these to the correct allowed item. Examples:
            - "mug", "coffee mug", "tea cup" → "cup"
            - "sofa" → "couch"
            - "fridge" → "refrigerator"
            - "phone", "mobile", "cellphone" → "cell phone"
            - "bike" → "bicycle"
            - "tv", "telly", "television" → "tv"
            - "plane" → "airplane"
            - "table" → "dining table"
            - "plant" → "potted plant"
            Apply the same reasoning to any other common synonym even if not listed above.

            Extract the intended object from the full sentence and map it to exactly one item from the allowed list.
            Return ONLY a JSON object with these keys:
            - action: "activate" if you can confidently match (even via synonym), "clarify" if truly ambiguous between multiple items, "unavailable" if the object genuinely does not exist on the list.
            - item: the exact string from allowed_items, or null.
            - message: a short TTS-friendly sentence for the user (80 words maximum).
            - confidence: a number between 0.0 and 1.0.
            Never return an item that is not in the allowed list.
        """.trimIndent()

        /**
         * The prompt for [language]: in English, [SYSTEM_PROMPT]; in any other
         * language, the same with [otherLanguageRule]. Internal for tests.
         */
        internal fun systemPrompt(language: LanguagePack): String =
            if (language === EnglishLanguage) SYSTEM_PROMPT
            else SYSTEM_PROMPT + "\n\n" + otherLanguageRule(language.englishName)

        /**
         * The user speaks [language], the items stay English: map the words
         * they meant, inflected and colloquial forms too, and write the message
         * in [language]. Built from the language's English name, so a new
         * language needs no prompt of its own.
         */
        private fun otherLanguageRule(language: String): String = """
            The user speaks ${language.uppercase(Locale.ROOT)}. The allowed_items list is in ENGLISH, and you must return an English item from it.
            Map the $language object the user meant to the matching English item, including inflected, plural and colloquial forms.
            Write message in $language.
        """.trimIndent()

        /**
         * [text] as the matcher compares it, in any language: lower case,
         * accents off Latin letters ("henkilö" -> "henkilo", "żółw" -> "zolw"),
         * letters and digits of any script kept, everything else a space.
         */
        internal fun foldForMatching(text: String): String {
            val camelSpaced = text.replace(CAMEL_CASE, "\$1 \$2")
            val lower = camelSpaced.lowercase(Locale.ROOT)
            // Accent marks are dropped after a Latin letter only: in other
            // scripts (Devanagari, Arabic) the marks are part of the letters.
            var latin = false
            val folded = buildString {
                Normalizer.normalize(lower, Normalizer.Form.NFD).forEach { c ->
                    val type = Character.getType(c)
                    val mark = type == Character.NON_SPACING_MARK.toInt() ||
                        type == Character.COMBINING_SPACING_MARK.toInt() ||
                        type == Character.ENCLOSING_MARK.toInt()
                    if (mark && latin) return@forEach
                    if (!mark) latin = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.LATIN
                    append(UNDECOMPOSABLE[c] ?: c.toString())
                }
            }
            return Normalizer.normalize(folded, Normalizer.Form.NFC)
                .replace(NOT_A_WORD, " ").replace(SPACES, " ").trim()
        }

        /** Whether [term] is a whole word or words of [text], both folded. */
        private fun hasPhrase(text: String, term: String): Boolean =
            term.isNotEmpty() && " $text ".contains(" $term ")

        private val CAMEL_CASE = Regex("(\\p{Ll})(\\p{Lu})")
        private val NOT_A_WORD = Regex("[^\\p{L}\\p{M}\\p{N}\\s]")
        private val SPACES = Regex("\\s+")
        // Latin letters with no accent to take off.
        private val UNDECOMPOSABLE = mapOf('ł' to "l", 'ı' to "i", 'ø' to "o", 'đ' to "d", 'ß' to "ss", 'æ' to "ae", 'œ' to "oe")
    }
}
