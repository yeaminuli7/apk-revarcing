package com.example.util

/**
 * How BalaSpeak wants subtitles to read.
 *
 * Subtitles are dialogue, so a literal, dictionary-style rendering is wrong even
 * when every word is "correct": viewers get stiff, bookish lines that nobody says
 * out loud. The rules below are baked into the app (no setting, nothing to type) —
 * whichever language the user picks, the text comes back spoken-style.
 */
object TranslateStyle {

    /** Plain-language rules appended to every subtitle translation prompt. */
    fun spokenRules(targetLanguage: String): String = """
        HOW IT MUST SOUND IN $targetLanguage:
        - Write the way people actually talk. A native speaker should read it and hear a person, not a textbook.
        - When the source uses a hard, formal, technical or rare word, use the everyday word a normal speaker would say instead.
        - Untranslatable idioms: give the natural expression in $targetLanguage, never a word-for-word rendering.
        - Keep it short and easy to read on screen: same meaning, fewer and simpler words.
        - Keep names, numbers and the tone (polite, rude, joking) of the speaker.
        - Never mix the source language into the line, never explain, never add or drop a line.
    """.trimIndent()
}
