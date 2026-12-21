package dev.aidict.speech

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okio.Buffer
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TtsApiTest {
    private val server = MockWebServer()
    private val client = TtsApiClient()
    private val mp3 = byteArrayOf(0x49, 0x44, 0x33, 4, 0, 0)

    @get:Rule val tmp = TemporaryFolder()

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun base() = server.url("/v1").toString()

    private fun audio() = MockResponse.Builder().code(200).headers(headersOf("Content-Type", "audio/mpeg")).body(Buffer().write(mp3)).build()

    @Test fun openAiCompatibleSpeech() = runTest {
        server.enqueue(audio())
        val cfg = TtsApiConfig(TtsApiProtocol.OPENAI, base(), model = "tts-x", voice = "alloy", voices = mapOf("de" to "onyx"))
        val a = client.synthesize(cfg, "k1", "Haus", "de", 1.25f).getOrThrow()
        assertContentEquals(mp3, a.bytes)
        assertEquals("audio/mpeg", a.mime)
        val r = server.takeRequest()
        assertEquals("/v1/audio/speech", r.target)
        assertEquals("Bearer k1", r.headers["Authorization"])
        val body = Json.parseToJsonElement(r.body!!.utf8()).jsonObject
        assertEquals("tts-x", body["model"]!!.jsonPrimitive.content)
        assertEquals("Haus", body["input"]!!.jsonPrimitive.content)
        assertEquals("onyx", body["voice"]!!.jsonPrimitive.content)
        assertEquals("1.25", body["speed"]!!.jsonPrimitive.content)
    }

    @Test fun azureSsmlEscapesTextAndPicksVoicePerLanguage() = runTest {
        server.enqueue(audio())
        val cfg = TtsApiConfig(TtsApiProtocol.AZURE, server.url("/").toString())
        client.synthesize(cfg, "azk", "a<b & 'c'", "ja", 0.8f).getOrThrow()
        val r = server.takeRequest()
        assertEquals("/cognitiveservices/v1", r.target)
        assertEquals("azk", r.headers["Ocp-Apim-Subscription-Key"])
        val ssml = r.body!!.utf8()
        assertContains(ssml, "xml:lang='ja-JP'")
        assertContains(ssml, "ja-JP-NanamiNeural")
        assertContains(ssml, "rate='-19%'")
        assertContains(ssml, "a&lt;b &amp; &apos;c&apos;")
    }

    @Test fun azureRegionBecomesEndpoint() {
        val r = client.buildRequest(TtsApiConfig(TtsApiProtocol.AZURE, "westeurope"), "k", "x", "de", 1f)
        assertEquals("https://westeurope.tts.speech.microsoft.com/cognitiveservices/v1", r.url.toString())
    }

    @Test fun googleDecodesBase64AudioContent() = runTest {
        val b64 = Base64.getEncoder().encodeToString(mp3)
        server.enqueue(MockResponse.Builder().code(200).headers(headersOf("Content-Type", "application/json")).body("""{"audioContent":"$b64"}""").build())
        val a = client.synthesize(TtsApiConfig(TtsApiProtocol.GOOGLE, base()), "gk", "你好", "zh").getOrThrow()
        assertContentEquals(mp3, a.bytes)
        val r = server.takeRequest()
        assertEquals("/v1/text:synthesize", r.target)
        assertEquals("gk", r.headers["X-Goog-Api-Key"])
        val voice = Json.parseToJsonElement(r.body!!.utf8()).jsonObject["voice"]!!.jsonObject
        assertEquals("cmn-CN", voice["languageCode"]!!.jsonPrimitive.content)
    }

    @Test fun elevenLabsPathHeaderAndFormat() = runTest {
        server.enqueue(audio())
        client.synthesize(TtsApiConfig(TtsApiProtocol.ELEVENLABS, base(), "eleven_multilingual_v2", "VOICE1"), "ek", "Hola", "es").getOrThrow()
        val r = server.takeRequest()
        assertEquals("/v1/text-to-speech/VOICE1?output_format=mp3_44100_128", r.target)
        assertEquals("ek", r.headers["xi-api-key"])
        assertContains(r.body!!.utf8(), "\"model_id\":\"eleven_multilingual_v2\"")
    }

    @Test fun customTemplateEncodesPlaceholders() = runTest {
        server.enqueue(audio())
        val tpl = server.url("/tts").toString() + "?t={text}&l={locale}&v={voice}"
        client.synthesize(TtsApiConfig(TtsApiProtocol.CUSTOM, tpl, voice = "x y"), null, "Grüß Gott & so", "de").getOrThrow()
        val r = server.takeRequest()
        assertEquals("GET", r.method)
        assertEquals("/tts?t=Gr%C3%BC%C3%9F%20Gott%20%26%20so&l=de-DE&v=x%20y", r.target)
        assertEquals(null, r.headers["Authorization"])
    }

    @Test fun jsonErrorIsAFailureNotAudio() = runTest {
        server.enqueue(MockResponse.Builder().code(200).headers(headersOf("Content-Type", "application/json")).body("""{"error":"quota"}""").build())
        val r = client.synthesize(TtsApiConfig(TtsApiProtocol.OPENAI, base(), "m"), "k", "x", "en")
        assertTrue(r.isFailure)
        assertContains(r.exceptionOrNull()!!.message!!, "quota")
        server.enqueue(MockResponse.Builder().code(401).body("bad key").build())
        assertContains(client.synthesize(TtsApiConfig(TtsApiProtocol.OPENAI, base(), "m"), "k", "x", "en").exceptionOrNull()!!.message!!, "401")
    }

    @Test fun plainHttpToPublicHostIsRefused() = runTest {
        val r = client.synthesize(TtsApiConfig(TtsApiProtocol.OPENAI, "http://example.com/v1", "m"), "secret", "x", "en")
        assertTrue(r.isFailure)
        assertContains(r.exceptionOrNull()!!.message!!, "local network")
    }

    // ---------------------------------------------------------------- 解压

    private fun tarBz2(entries: List<Pair<String, String>>): File {
        val f = tmp.newFile("a.tar.bz2")
        TarArchiveOutputStream(BZip2CompressorOutputStream(f.outputStream())).use { tar ->
            for ((name, text) in entries) {
                val bytes = text.toByteArray()
                tar.putArchiveEntry(TarArchiveEntry(name).apply { size = bytes.size.toLong() })
                tar.write(bytes)
                tar.closeArchiveEntry()
            }
        }
        return f
    }

    @Test fun extractsTarBz2Atomically() {
        val a = tarBz2(listOf("vits-x/model.onnx" to "M", "vits-x/espeak-ng-data/de_dict" to "D"))
        val dest = File(tmp.root, "voices/vits-x")
        Archives.extractTarBz2(a, dest)
        assertEquals("M", File(dest, "vits-x/model.onnx").readText())
        assertEquals("D", File(dest, "vits-x/espeak-ng-data/de_dict").readText())
        assertFalse(File(tmp.root, "voices/vits-x.extracting").exists())
    }

    @Test fun refusesPathTraversal() {
        val a = tarBz2(listOf("ok.txt" to "1", "../../evil.txt" to "2"))
        val dest = File(tmp.root, "voices/v")
        assertFailsWith<java.io.IOException> { Archives.extractTarBz2(a, dest) }
        assertFalse(File(tmp.root, "evil.txt").exists())
        assertFalse(dest.exists())
    }
}
