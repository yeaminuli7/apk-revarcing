package com.example.tts

/**
 * The single line every voice preview speaks.
 *
 * It used to be a greeting ("assalamu alaikum…"), which made the preview sound
 * like a random sentence instead of a check of the voice. Every preview now says
 * the same thing — "This is my voice for BalaSpeak" — in the voice's own
 * language, so the user hears the sentence they expect and can tell at once
 * whether the voice, its language and its pitch are right.
 */
object VoiceSamples {

    private val lines: Map<String, String> = mapOf(
        "en" to "This is my voice for BalaSpeak.",
        "bn" to "এটি বালা স্পিকের জন্য আমার কণ্ঠস্বর।",
        "hi" to "यह BalaSpeak के लिए मेरी आवाज़ है।",
        "ur" to "یہ BalaSpeak کے لیے میری آواز ہے۔",
        "ar" to "هذا صوتي من أجل BalaSpeak.",
        "fa" to "این صدای من برای BalaSpeak است.",
        "es" to "Esta es mi voz para BalaSpeak.",
        "fr" to "Ceci est ma voix pour BalaSpeak.",
        "de" to "Das ist meine Stimme für BalaSpeak.",
        "it" to "Questa è la mia voce per BalaSpeak.",
        "pt" to "Esta é a minha voz para o BalaSpeak.",
        "ru" to "Это мой голос для BalaSpeak.",
        "uk" to "Це мій голос для BalaSpeak.",
        "zh" to "这是我为 BalaSpeak 准备的声音。",
        "ja" to "これはBalaSpeakのための私の声です。",
        "ko" to "이것은 BalaSpeak을 위한 제 목소리입니다.",
        "tr" to "Bu, BalaSpeak için benim sesim.",
        "id" to "Ini adalah suara saya untuk BalaSpeak.",
        "ms" to "Ini ialah suara saya untuk BalaSpeak.",
        "th" to "นี่คือเสียงของฉันสำหรับ BalaSpeak",
        "vi" to "Đây là giọng nói của tôi cho BalaSpeak.",
        "nl" to "Dit is mijn stem voor BalaSpeak.",
        "pl" to "To jest mój głos dla BalaSpeak.",
        "ta" to "இது BalaSpeak-க்கான என் குரல்.",
        "te" to "ఇది BalaSpeak కోసం నా స్వరం.",
        "ml" to "ഇത് BalaSpeak-നുള്ള എന്റെ ശബ്ദമാണ്.",
        "kn" to "ಇದು BalaSpeak ಗಾಗಿ ನನ್ನ ಧ್ವನಿ.",
        "gu" to "આ BalaSpeak માટે મારો અવાજ છે.",
        "mr" to "हे BalaSpeak साठी माझा आवाज आहे.",
        "pa" to "ਇਹ BalaSpeak ਲਈ ਮੇਰੀ ਆਵਾਜ਼ ਹੈ।",
        "ne" to "यो BalaSpeak का लागि मेरो आवाज हो।",
        "si" to "මෙය BalaSpeak සඳහා මගේ හඬයි.",
        "my" to "ဤသည် BalaSpeak အတွက် ကျွန်ုပ်၏ အသံ ဖြစ်သည်။",
        "km" to "នេះជាសំឡេងរបស់ខ្ញុំសម្រាប់ BalaSpeak។",
        "sw" to "Hii ni sauti yangu kwa BalaSpeak.",
        "he" to "זה הקול שלי עבור BalaSpeak.",
        "el" to "Αυτή είναι η φωνή μου για το BalaSpeak.",
        "cs" to "Toto je můj hlas pro BalaSpeak.",
        "sk" to "Toto je môj hlas pre BalaSpeak.",
        "ro" to "Aceasta este vocea mea pentru BalaSpeak.",
        "hu" to "Ez az én hangom a BalaSpeak számára.",
        "bg" to "Това е моят глас за BalaSpeak.",
        "hr" to "Ovo je moj glas za BalaSpeak.",
        "sv" to "Det här är min röst för BalaSpeak.",
        "da" to "Dette er min stemme til BalaSpeak.",
        "fi" to "Tämä on ääneni BalaSpeakille.",
        "no" to "Dette er stemmen min for BalaSpeak.",
        "az" to "Bu, BalaSpeak üçün mənim səsimdir.",
        "kk" to "Бұл BalaSpeak үшін менің дауысым.",
        "uz" to "Bu BalaSpeak uchun mening ovozim."
    )

    /** Preview line for a language tag ("bn", "en-GB", "pt_BR", …). */
    fun line(langCode: String?): String {
        val code = (langCode ?: "en")
            .lowercase()
            .substringBefore('-')
            .substringBefore('_')
            .ifBlank { "en" }
        return lines[code] ?: lines.getValue("en")
    }
}
