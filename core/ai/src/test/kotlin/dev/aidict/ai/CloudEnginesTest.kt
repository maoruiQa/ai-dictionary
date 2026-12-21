package dev.aidict.ai

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CloudEnginesTest {
    private fun sse(vararg events: String) = MockResponse.Builder()
        .addHeader("Content-Type", "text/event-stream")
        .body(events.joinToString("") { "$it\n\n" })
        .build()

    private fun text(events: List<GenerateEvent>) = events.filterIsInstance<GenerateEvent.Token>().joinToString("") { it.text }

    @Test
    fun joinKeepsQueryOfBaseUrl() {
        assertEquals("https://x/v1/chat/completions", CloudHttp.join("https://x/v1/", "chat/completions"))
        assertEquals(
            "https://r.openai.azure.com/openai/deployments/d/chat/completions?api-version=2024-10-21",
            CloudHttp.join("https://r.openai.azure.com/openai/deployments/d?api-version=2024-10-21", "/chat/completions"),
        )
    }

    @Test
    fun headersRoundTrip() {
        val h = CloudHttp.parseHeaders("HTTP-Referer: https://example.org\nbad line\n X-Title : AI Dictionary ")
        assertEquals(mapOf("HTTP-Referer" to "https://example.org", "X-Title" to "AI Dictionary"), h)
        assertEquals(h, CloudHttp.parseHeaders(CloudHttp.formatHeaders(h)))
    }

    @Test
    fun openAiCustomAuthHeaderAndExtraHeaders() = runBlocking {
        val server = MockWebServer()
        server.enqueue(sse("data: {\"choices\":[{\"delta\":{\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}", "data: [DONE]"))
        server.start()
        val p = CloudProfile("p", "Azure", ApiProtocol.OPENAI_CHAT, server.url("/openai/deployments/d").toString() + "?api-version=1", "m",
            authHeader = "api-key", extraHeaders = mapOf("X-Test" to "1"))
        val events = CloudEngines.create(p, "secret").generate(GenerateRequest(listOf(ChatMessage(Role.USER, "hi")))).toList()
        assertEquals("ok", text(events))
        val r = server.takeRequest()
        assertEquals("/openai/deployments/d/chat/completions?api-version=1", r.target)
        assertEquals("secret", r.headers["api-key"])
        assertNull(r.headers["Authorization"])
        assertEquals("1", r.headers["X-Test"])
        server.close()
    }

    @Test
    fun geminiStreamsTextSkipsThoughtsAndMapsFinishReason() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            sse(
                "data: {\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"thinking…\",\"thought\":true}]}}]}",
                "data: {\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"Hal\"}]}}]}",
                "data: {\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"lo\"}]},\"finishReason\":\"MAX_TOKENS\"}],\"usageMetadata\":{\"candidatesTokenCount\":2}}",
            ),
        )
        server.start()
        val p = CloudProfile("g", "Gemini", ApiProtocol.GEMINI, server.url("/v1beta").toString(), "models/gemini-x")
        val events = CloudEngines.create(p, "gk").generate(
            GenerateRequest(listOf(ChatMessage(Role.SYSTEM, "be brief"), ChatMessage(Role.USER, "hi"), ChatMessage(Role.ASSISTANT, "hey"), ChatMessage(Role.USER, "again")), expectJson = true),
        ).toList()
        assertEquals("Hallo", text(events))
        assertEquals(GenerateEvent.Done(StopKind.MAX_TOKENS, 2), events.last())
        val r = server.takeRequest()
        assertEquals("/v1beta/models/gemini-x:streamGenerateContent?alt=sse", r.target)
        assertEquals("gk", r.headers["x-goog-api-key"])
        val body = r.body!!.utf8()
        assertTrue("\"systemInstruction\"" in body && "\"role\":\"model\"" in body && "application/json" in body, body)
        server.close()
    }

    @Test
    fun anthropicCompatibleEndpointUsesPlainMessagesApi() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            sse(
                "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"m\",\"content\":[],\"stop_reason\":null,\"stop_sequence\":null,\"usage\":{\"input_tokens\":3,\"output_tokens\":1}}}",
                "event: content_block_start\ndata: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}",
                "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"Hal\"}}",
                "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"lo\"}}",
                "event: content_block_stop\ndata: {\"type\":\"content_block_stop\",\"index\":0}",
                "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\",\"stop_sequence\":null},\"usage\":{\"output_tokens\":2}}",
                "event: message_stop\ndata: {\"type\":\"message_stop\"}",
            ),
        )
        server.start()
        val p = CloudProfile("a", "Compat", ApiProtocol.ANTHROPIC, server.url("/anthropic").toString(), "some-model")
        val events = CloudEngines.create(p, "ak").generate(GenerateRequest(listOf(ChatMessage(Role.SYSTEM, "sys"), ChatMessage(Role.USER, "hi")))).toList()
        assertEquals("Hallo", text(events))
        assertEquals(GenerateEvent.Done(StopKind.END, 2), events.last())
        val r = server.takeRequest()
        assertEquals("/anthropic/v1/messages", r.url.encodedPath)
        assertEquals("ak", r.headers["x-api-key"])
        assertNull(r.headers["Authorization"])
        assertNull(r.headers["anthropic-beta"])
        val body = r.body!!.utf8()
        assertFalse("fallbacks" in body || "output_config" in body, body)
        server.close()
    }

    @Test
    fun anthropicRefusesPlainHttpOnPublicHost() = runBlocking {
        val p = CloudProfile("a", "x", ApiProtocol.ANTHROPIC, "http://api.example.com", "m")
        val f = CloudEngines.create(p, "k").generate(GenerateRequest(listOf(ChatMessage(Role.USER, "hi")))).toList().single() as GenerateEvent.Failure
        assertTrue("https" in f.message)
    }

    @Test
    fun officialFeaturesOnlyForSupportedModels() {
        assertTrue(ClaudeEngine.supportsFallbacks("claude-opus-5-5"))
        assertFalse(ClaudeEngine.supportsFallbacks("claude-haiku-5-5"))
        assertTrue(ClaudeEngine.supportsEffort("claude-haiku-5-5"))
        assertFalse(ClaudeEngine.supportsEffort("claude-haiku-4-5"))
        assertTrue(CloudHttp.isOfficialAnthropic("https://api.anthropic.com"))
        assertFalse(CloudHttp.isOfficialAnthropic("https://api.deepseek.com/anthropic"))
    }

    @Test
    fun listsOpenAiAndGeminiModels() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse.Builder().body("{\"data\":[{\"id\":\"b\"},{\"id\":\"a\"}]}").build())
        server.enqueue(MockResponse.Builder().body("{\"models\":[{\"name\":\"models/g1\",\"supportedGenerationMethods\":[\"generateContent\"]},{\"name\":\"models/embed\",\"supportedGenerationMethods\":[\"embedContent\"]}],\"nextPageToken\":\"t2\"}").build())
        server.enqueue(MockResponse.Builder().body("{\"models\":[{\"name\":\"models/g2\"}]}").build())
        server.start()
        val oa = CloudEngines.listModels(CloudProfile("o", "o", ApiProtocol.OPENAI_CHAT, server.url("/v1").toString(), ""), "k")
        assertEquals(listOf("a", "b"), oa.getOrThrow())
        assertEquals("Bearer k", server.takeRequest().headers["Authorization"])
        val g = CloudEngines.listModels(CloudProfile("g", "g", ApiProtocol.GEMINI, server.url("/v1beta").toString(), ""), "k")
        assertEquals(listOf("g1", "g2"), g.getOrThrow())
        server.takeRequest()
        assertTrue(server.takeRequest().target.endsWith("pageToken=t2"))
        server.close()
    }
}
