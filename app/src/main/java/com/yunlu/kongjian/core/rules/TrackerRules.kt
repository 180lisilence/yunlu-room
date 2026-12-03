package com.yunlu.kongjian.core.rules

/**
 * V3 B11: tracker / analytics identifier matching, pure JVM.
 *
 * The Android side reads strings out of the dex; this object decides whether a
 * collected identifier matches a known tracker family, and groups the hits.
 * Signatures are simple substring matches against lower-cased fragments, kept
 * conservative to avoid false positives on ordinary app package names.
 */
object TrackerRules {

    /** A known tracker family with the fragments that identify it. */
    data class TrackerFamily(
        val key: String,
        val label: String,
        val fragments: List<String>,
    )

    /**
     * Built-in known SDKs. Fragments are lower-cased distinctive substrings.
     * Deliberately limited to common Chinese / global analytics & ad SDKs.
     */
    val FAMILIES: List<TrackerFamily> = listOf(
        TrackerFamily("umeng", "友盟统计", listOf("umeng", "umanalytics", "com/umeng")),
        TrackerFamily("baidu", "百度统计/联盟", listOf("baidu.mobstat", "mtj.android", "com/baidu/mobstat")),
        TrackerFamily("tencent-ta", "腾讯移动分析", listOf("ttma", "mt.a.tencent", "com/tencent/ttma")),
        TrackerFamily("alibaba-umeng", "阿里友盟", listOf("alibaba.mob", "umengcloud")),
        TrackerFamily("google-firebase", "Firebase 分析", listOf("firebase.analytics", "google.firebase", "firebase/analytics", "com/google/firebase/analytics")),
        TrackerFamily("google-ads", "Google AdMob", listOf("admob", "google.ads", "com/google/ads")),
        TrackerFamily("appsflyer", "AppsFlyer", listOf("appsflyer", "com/appsflyer")),
        TrackerFamily("sensors", "神策数据", listOf("sensorsdata", "com/sensorsdata")),
        TrackerFamily("geetest", "极验验证", listOf("geetest", "com/geetest")),
        TrackerFamily("bugly", "腾讯 Bugly", listOf("bugly", "com/tencent/bugly")),
    )

    /** Match one collected identifier against known families; null when none. */
    fun matchFamily(identifier: String): TrackerFamily? {
        val lower = identifier.lowercase()
        return FAMILIES.firstOrNull { family ->
            family.fragments.any { lower.contains(it) }
        }
    }

    /** Group hits by family key, de-duplicated. Returns family key -> matched identifiers. */
    fun groupByIdentifiers(identifiers: List<String>): Map<String, List<String>> {
        val result = linkedMapOf<String, MutableList<String>>()
        identifiers.forEach { id ->
            val family = matchFamily(id) ?: return@forEach
            result.getOrPut(family.key) { mutableListOf() }.add(id)
        }
        return result.mapValues { it.value.distinct() }
    }

    /** Count of distinct tracker families present in the identifier set. */
    fun familyCount(identifiers: List<String>): Int = groupByIdentifiers(identifiers).size

    /**
     * Privacy rating 0..5 derived from how many distinct trackers are present.
     * 0 trackers -> 5 (best); each tracker lowers the score, floor 0.
     */
    fun privacyRating(identifiers: List<String>): Int {
        val count = familyCount(identifiers)
        return (5 - count).coerceIn(0, 5)
    }
}
