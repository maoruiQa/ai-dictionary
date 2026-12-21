package dev.aidict.app.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import dev.aidict.speech.TtsLocales
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/** 系统自带的 TextToSpeech（取决于手机装了哪些语音包）。 */
class SystemTts(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready: CompletableDeferred<Boolean>? = null

    @Synchronized
    private fun init(): CompletableDeferred<Boolean> {
        ready?.let { return it }
        val d = CompletableDeferred<Boolean>()
        ready = d
        tts = TextToSpeech(context.applicationContext) { status -> d.complete(status == TextToSpeech.SUCCESS) }
        return d
    }

    private suspend fun engine(): TextToSpeech? {
        val ok = withTimeoutOrNull(5000) { init().await() } ?: false
        return if (ok) tts else null
    }

    private fun locale(lang: String): Locale = when (lang) {
        "zh" -> Locale.SIMPLIFIED_CHINESE
        "en" -> Locale.US
        else -> Locale.forLanguageTag(TtsLocales.bcp47(lang))
    }

    suspend fun supports(lang: String): Boolean {
        val t = engine() ?: return false
        return t.isLanguageAvailable(locale(lang)) >= TextToSpeech.LANG_AVAILABLE
    }

    /** 朗读；系统没有这种语言的语音时返回 false，由调用方换别的引擎。 */
    suspend fun speak(text: String, lang: String, speed: Float): Boolean {
        val t = engine() ?: return false
        val loc = locale(lang)
        if (t.isLanguageAvailable(loc) < TextToSpeech.LANG_AVAILABLE) return false
        t.language = loc
        t.setSpeechRate(speed)
        return t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "aidict") == TextToSpeech.SUCCESS
    }

    fun stop() { tts?.stop() }

    /** 系统中安装的 TTS 引擎包名与名称（设置页展示用）。 */
    suspend fun engines(): List<Pair<String, String>> = engine()?.engines?.map { it.name to it.label }.orEmpty()
}
