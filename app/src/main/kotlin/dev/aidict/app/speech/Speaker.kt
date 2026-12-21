package dev.aidict.app.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import dev.aidict.model.Languages
import java.util.Locale

/** 发音：优先播放词典里的真人录音（维基共享资源），否则用系统 TTS。 */
class Speaker(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: Pair<String, String>? = null
    private var player: MediaPlayer? = null

    private fun ensureTts() {
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            pending?.let { (t, l) -> pending = null; speak(t, l) }
        }
    }

    fun speak(text: String, lang: String) {
        ensureTts()
        val t = tts ?: return
        if (!ready) { pending = text to lang; return }
        val locale = when (lang) {
            "zh" -> Locale.SIMPLIFIED_CHINESE
            "en" -> Locale.US
            else -> Locale.forLanguageTag(Languages.get(lang)?.code ?: lang)
        }
        if (t.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) t.language = locale
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "aidict")
    }

    /** 能否用系统 TTS 读这种语言（没有语音包时界面隐藏按钮）。 */
    fun canSpeak(lang: String): Boolean {
        ensureTts()
        val t = tts ?: return false
        if (!ready) return true
        return t.isLanguageAvailable(Locale.forLanguageTag(lang)) >= TextToSpeech.LANG_AVAILABLE
    }

    fun play(url: String, fallbackText: String, lang: String) {
        stop()
        val mp = MediaPlayer()
        player = mp
        runCatching {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(url)
            mp.setOnPreparedListener { it.start() }
            mp.setOnErrorListener { _, _, _ -> speak(fallbackText, lang); true }
            mp.setOnCompletionListener { it.release(); if (player === it) player = null }
            mp.prepareAsync()
        }.onFailure { speak(fallbackText, lang) }
    }

    fun stop() {
        player?.runCatching { stop(); release() }
        player = null
        tts?.stop()
    }
}
