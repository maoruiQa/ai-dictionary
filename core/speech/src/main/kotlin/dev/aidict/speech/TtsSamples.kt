package dev.aidict.speech

/** 设置页「试听」用的示例句。 */
object TtsSamples {
    private val samples = mapOf(
        "zh" to "你好，欢迎使用 AI 词典。",
        "en" to "Hello! This is how this voice sounds.",
        "de" to "Guten Tag! So klingt diese Stimme.",
        "fr" to "Bonjour ! Voici à quoi ressemble cette voix.",
        "es" to "¡Hola! Así suena esta voz.",
        "it" to "Ciao! Ecco come suona questa voce.",
        "pt" to "Olá! É assim que esta voz soa.",
        "nl" to "Hallo! Zo klinkt deze stem.",
        "pl" to "Dzień dobry! Tak brzmi ten głos.",
        "cs" to "Dobrý den! Takhle zní tento hlas.",
        "sv" to "Hej! Så här låter den här rösten.",
        "tr" to "Merhaba! Bu ses böyle duyuluyor.",
        "vi" to "Xin chào! Đây là giọng đọc này.",
        "id" to "Halo! Beginilah suara ini.",
        "ja" to "こんにちは。この声はこんな感じです。",
        "ko" to "안녕하세요. 이 목소리는 이렇게 들립니다.",
        "ru" to "Здравствуйте! Так звучит этот голос.",
        "uk" to "Добрий день! Так звучить цей голос.",
        "el" to "Γεια σας! Έτσι ακούγεται αυτή η φωνή.",
        "ar" to "مرحبا! هكذا يبدو هذا الصوت.",
        "hi" to "नमस्ते! यह आवाज़ ऐसी सुनाई देती है।",
        "th" to "สวัสดีครับ นี่คือเสียงพูดนี้",
    )

    fun of(lang: String): String = samples[lang] ?: samples.getValue("en")
}
