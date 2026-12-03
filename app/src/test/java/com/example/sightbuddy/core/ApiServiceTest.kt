package com.example.sightbuddy.core

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * OpenRouter (public issue #12): the service is told by the key, OpenRouter's
 * keys starting `sk-or-`. The same three models are asked for by OpenRouter's
 * names, and an OpenRouter key never reaches OpenAI.
 */
class ApiServiceTest {

    @Test
    fun theKeySaysWhichService() {
        assertEquals(ApiService.OPENROUTER, ApiService.forKey("sk-or-v1-0123abcd"))
        assertEquals(ApiService.OPENROUTER, ApiService.forKey("  sk-or-v1-0123abcd\n"))
        assertEquals(ApiService.OPENAI, ApiService.forKey("sk-proj-0123abcd"))
        assertEquals(ApiService.OPENAI, ApiService.forKey("sk-0123abcd"))
        assertEquals(ApiService.OPENAI, ApiService.forKey(""))
    }

    @Test
    fun openRouterAsksForTheSameModelsByItsNames() {
        assertEquals("openai/gpt-4o-mini", ApiService.OPENROUTER.model("gpt-4o-mini"))
        assertEquals("openai/gpt-4o", ApiService.OPENROUTER.model("gpt-4o"))
        assertEquals("openai/gpt-4.1", ApiService.OPENROUTER.model("gpt-4.1"))
        assertEquals("openai/gpt-4o", ApiService.OPENROUTER.model("openai/gpt-4o"))
        assertEquals("gpt-4o", ApiService.OPENAI.model("gpt-4o"))
    }

    private fun transport(key: String) = OpenAiTransport(apiKeyProvider = { key })

    private fun body() = JSONObject().put("model", "gpt-4o").put("max_tokens", 150)

    private fun sentJson(request: okhttp3.Request): JSONObject {
        val buffer = Buffer()
        request.body!!.writeTo(buffer)
        return JSONObject(buffer.readUtf8())
    }

    @Test
    fun anOpenRouterKeyGoesToOpenRouter_withItsModelName() {
        val original = body()
        val request = transport("sk-or-v1-abc").buildChatCompletionsRequest(original)
        assertEquals("openrouter.ai", request.url.host)
        assertEquals("Bearer sk-or-v1-abc", request.header("Authorization"))
        val sent = sentJson(request)
        assertEquals("openai/gpt-4o", sent.getString("model"))
        assertEquals(150, sent.getInt("max_tokens"))
        // The caller's body is left as it was (it may be sent again).
        assertEquals("gpt-4o", original.getString("model"))
    }

    @Test
    fun anOpenAiKeyGoesToOpenAi_unchanged() {
        val request = transport("sk-proj-abc").buildChatCompletionsRequest(body())
        assertEquals("api.openai.com", request.url.host)
        assertEquals("gpt-4o", sentJson(request).getString("model"))
    }

    @Test
    fun speechRecognitionIsOpenAiOnly() {
        assertTrue(transport("sk-proj-abc").canTranscribe())
        assertFalse(transport("sk-or-v1-abc").canTranscribe())
        assertFalse(OpenAiTransport(apiKeyProvider = { "sk-proj-abc" }, apiAllowed = { false }).canTranscribe())
    }

    private fun clientAnswering(code: Int, body: String = "{}") = OkHttpClient.Builder()
        .addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
        .build()

    private fun ask(t: OpenAiTransport, client: OkHttpClient) = OpenAiTransport.executeChatCompletion(
        httpClient = client,
        transport = t,
        openAiRequestBody = body(),
        logTag = "test",
        registerCall = {},
    )

    @Test
    fun noCreditsLeft_isSaidAsSuch() {
        val t = transport("sk-or-v1-abc")
        assertEquals(t.errors.noCredits, ask(t, clientAnswering(402)))
    }

    @Test
    fun aRefusedRequestIsNotCalledABadKey() {
        for (key in listOf("sk-or-v1-abc", "sk-proj-abc")) {
            val t = transport(key)
            assertEquals(t.errors.refused, ask(t, clientAnswering(403)))
            assertEquals(t.errors.keyRejected, ask(t, clientAnswering(401)))
        }
    }

    @Test
    fun anOpenRouterAnswerIsReadLikeOpenAis() {
        val reply = """{"choices":[{"message":{"role":"assistant","content":" A red mug. "}}]}"""
        assertEquals("A red mug.", ask(transport("sk-or-v1-abc"), clientAnswering(200, reply)))
    }
}
