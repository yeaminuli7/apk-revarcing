package com.example.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

/**
 * Where the free API keys come from.
 *
 * Nothing is bundled with the app: tapping "Get free key" opens the provider's
 * own page in the phone's browser, the user signs in there, copies the key and
 * pastes it into Settings → AI keys. Both providers below have a free tier that
 * is enough for transcription + translation on this app.
 */
object ApiKeyHelp {

    const val GEMINI_URL = "https://aistudio.google.com/app/apikey"
    const val GROQ_URL = "https://console.groq.com/keys"

    data class Provider(
        val id: String,
        val title: String,
        val badge: String,
        val what: String,
        val steps: String,
        val url: String
    )

    /** Groq first: one free key unlocks Whisper transcription *and* many LLMs. */
    val providers: List<Provider> = listOf(
        Provider(
            id = "groq",
            title = "Groq",
            badge = "free tier · many models",
            what = "Whisper large-v3 transcription plus fast Llama models — one key, many models, no card needed.",
            steps = "console.groq.com → Sign in → API Keys → Create API Key → copy the gsk_… key",
            url = GROQ_URL
        ),
        Provider(
            id = "gemini",
            title = "Google Gemini",
            badge = "free tier",
            what = "Audio understanding (transcribes the video straight from the file) and subtitle translation.",
            steps = "aistudio.google.com/app/apikey → Sign in with Google → Create API key → copy the AIza… key",
            url = GEMINI_URL
        )
    )

    fun providerFor(key: String): Provider? = when {
        key.startsWith("gsk_") -> providers.firstOrNull { it.id == "groq" }
        key.startsWith("AIza") -> providers.firstOrNull { it.id == "gemini" }
        else -> null
    }

    /** Always opens the real browser, never an in-app screen. */
    fun open(context: Context, url: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            Log.w("ApiKeyHelp", "cannot open $url: ${t.message}")
            false
        }
    }
}
