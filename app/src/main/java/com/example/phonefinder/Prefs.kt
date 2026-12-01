package com.example.phonefinder

import android.content.Context

object Prefs {
    private const val FILE = "phonefinder"
    private const val KEY_PHRASE = "phrase"
    const val DEFAULT_PHRASE = "marco polo phone"

    fun phrase(context: Context): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY_PHRASE, DEFAULT_PHRASE) ?: DEFAULT_PHRASE

    fun setPhrase(context: Context, phrase: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putString(KEY_PHRASE, normalize(phrase)).apply()
    }

    /** Lowercase, letters/apostrophes only, single spaces — the form Vosk returns. */
    fun normalize(text: String): String =
        text.lowercase()
            .replace(Regex("[^a-z' ]"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
}
