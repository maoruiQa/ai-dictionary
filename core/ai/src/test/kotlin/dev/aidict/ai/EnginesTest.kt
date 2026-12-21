package dev.aidict.ai

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EnginesTest {
    @Test
    fun thinkFilterStripsReasoningAcrossChunks() {
        val f = ThinkFilter()
        val out = listOf("Hel", "lo <thi", "nk>secret", " stuff</th", "ink> world").joinToString("") { f.feed(it) } + f.flush()
        assertEquals("Hello  world", out)
    }

    @Test
    fun openAiCompatibleStreamsTokens() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse.Builder()
                .addHeader("Content-Type", "text/event-stream")
                .body(
                    "data: {\"choices\":[{\"delta\":{\"content\":\"Hal\"}}]}\n\n" +
                        "data: {\"choices\":[{\"delta\":{\"content\":\"lo\"}}]}\n\n" +
                        "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}],\"usage\":{\"completion_tokens\":2}}\n\n" +
                        "data: [DONE]\n\n",
                )
                .build(),
        )
        server.start()
        val engine = OpenAiCompatEngine(server.url("/v1").toString(), "k", "m")
        val events = engine.generate(GenerateRequest(listOf(ChatMessage(Role.USER, "hi")))).toList()
        assertEquals("Hallo", events.filterIsInstance<GenerateEvent.Token>().joinToString("") { it.text })
        assertEquals(GenerateEvent.Done(StopKind.END, 2), events.last())
        val recorded = server.takeRequest()
        assertEquals("Bearer k", recorded.headers["Authorization"])
        assertTrue(recorded.body!!.utf8().contains("\"stream\":true"))
        server.close()
    }

    @Test
    fun openAiCompatibleReportsAuthFailure() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse.Builder().code(401).body("{\"error\":\"bad key\"}").build())
        server.start()
        val events = OpenAiCompatEngine(server.url("/v1").toString(), "bad", "m")
            .generate(GenerateRequest(listOf(ChatMessage(Role.USER, "hi")))).toList()
        val f = events.single() as GenerateEvent.Failure
        assertEquals(FailureKind.AUTH, f.kind)
        server.close()
    }
}
