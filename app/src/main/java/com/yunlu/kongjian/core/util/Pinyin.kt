package com.yunlu.kongjian.core.util

import android.icu.text.Transliterator
import android.os.Build
import java.util.concurrent.ConcurrentHashMap

/**
 * Pinyin search support: turns a Chinese label into "yunlukongjian" plus its
 * initials "ylkj", so users can type either pinyin or initials.
 *
 * Uses the platform ICU "Han-Latin" transliterator (API 29+ guaranteed; on
 * older releases we fall back to an empty key, i.e. plain substring search).
 *
 * Performance notes, learned on the emulator: the list sorts ~200 apps and asks
 * for both keys per label. `Transliterator` instances are not thread-safe, so a
 * single shared instance turned every list build into a lock convoy (one label
 * waited 289 ms for another's transliteration). Two fixes here:
 *  - one instance per thread (`ThreadLocal`), so no lock is shared at all;
 *  - a label→keys cache, so a list rebuild is a map lookup, not an ICU call.
 */
object Pinyin {
    private const val CACHE_LIMIT = 5000

    private val cache = ConcurrentHashMap<String, Pair<String, String>>()

    private val local = object : ThreadLocal<Transliterator?>() {
        override fun initialValue(): Transliterator? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
            return runCatching {
                Transliterator.getInstance("Han-Latin; Latin-ASCII; Lower()")
            }.getOrNull()
        }
    }

    private fun keys(text: String): Pair<String, String> {
        if (text.isBlank()) return "" to ""
        cache[text]?.let { return it }
        val t = local.get()
        val raw = if (t == null) {
            ""
        } else {
            runCatching { t.transliterate(text) }.getOrDefault("")
        }
        val full = raw.filter { it.isLetterOrDigit() }.lowercase()
        val initials = raw.split(' ')
            .mapNotNull { syllable -> syllable.trim().firstOrNull { it.isLetter() } }
            .joinToString("")
            .lowercase()
        val value = full to initials
        if (cache.size >= CACHE_LIMIT) cache.clear()
        cache[text] = value
        return value
    }

    /** "云麓空间" -> "yunlukongjian"; empty when the platform cannot transliterate. */
    fun full(text: String): String = keys(text).first

    /** "云麓空间" -> "ylkj" (first letter of each syllable). */
    fun initials(text: String): String = keys(text).second
}
