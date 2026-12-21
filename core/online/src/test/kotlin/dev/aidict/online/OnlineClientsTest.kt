package dev.aidict.online

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals

class OnlineClientsTest {
    @Test
    fun stripsWiktionaryHtml() {
        assertEquals(
            "A surname",
            stripHtml("<span class=\"x\">A <a rel=\"mw:WikiLink\" href=\"/wiki/surname\">surname</a></span><link rel=\"mw:PageProp/Category\" href=\"./C\">"),
        )
    }

    @Test
    fun languageToolParsesMatches() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse.Builder().body(
                """{"matches":[{"message":"Groß-/Kleinschreibung","offset":4,"length":4,"replacements":[{"value":"Haus"}],"rule":{"id":"DE_CASE","category":{"name":"Rechtschreibung"}}}]}""",
            ).build(),
        )
        server.start()
        val issues = LanguageToolClient(Http.client, server.url("/").toString().trimEnd('/')).check("Das haus", "de")
        assertEquals(1, issues.size)
        assertEquals(listOf("Haus"), issues[0].replacements)
        assertEquals("language=de-DE", server.takeRequest().body!!.utf8().split('&').first { it.startsWith("language") })
        server.close()
    }
}
