package com.yunlu.kongjian.core.util

import android.icu.text.Transliterator
import android.os.Build

/**
 * Pinyin search support: turns a Chinese label into "yunlukongjian" plus its
 * initials "ylkj", so users can type either pinyin or initials.
 *
 * Uses the platform ICU "Han-Latin" transliterator (API 29+ guaranteed; on
 * older releases we fall back to an empty key, i.e. plain substring search).
 */
object Pinyin {
    @Volatile
    private var transliterator: Transliterator? = null

    private fun transliterator(): Transliterator? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        transliterator?.let { return it }
        return synchronized(this) {
            transliterator ?: runCatching {
                Transliterator.getInstance("Han-Latin; Latin-ASCII; Lower()")
            }.getOrNull().also { transliterator = it }
        }
    }

    /** "云麓空间" -> "yunlukongjian"; empty when the platform cannot transliterate. */
    fun full(text: String): String {
        val t = transliterator() ?: return ""
        val raw = runCatching { t.transliterate(text) }.getOrDefault("")
        return raw.filter { it.isLetterOrDigit() }.lowercase()
    }

    /** "云麓空间" -> "ylkj" (first letter of each syllable). */
    fun initials(text: String): String {
        val t = transliterator() ?: return ""
        val raw = runCatching { t.transliterate(text) }.getOrDefault("")
        return raw.split(' ')
            .mapNotNull { syllable -> syllable.trim().firstOrNull { it.isLetter() } }
            .joinToString("")
            .lowercase()
    }
}
