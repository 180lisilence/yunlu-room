package com.yunlu.kongjian.core.rules

/**
 * V3 B16: rescue pack (误删急救包) retention rules, pure JVM.
 *
 * Before an app is uninstalled the client keeps a local backup of its APK set.
 * This object decides which backups survive the cap: newest first, by time and
 * version, then pruned by count and age.
 */
object RescueRules {

    /** One locally kept backup of an uninstalled app. */
    data class RescueEntry(
        val packageName: String,
        val versionCode: Long,
        val archivedTime: Long,
        val sizeBytes: Long,
    )

    /** Defaults from the V3 plan: keep the 20 most recent, drop entries older than 30 days. */
    const val DEFAULT_MAX_ENTRIES = 20
    const val DEFAULT_MAX_AGE_DAYS = 30L
    const val DEFAULT_MAX_TOTAL_BYTES = 2L * 1024L * 1024L * 1024

    /** Newest first: time desc, then versionCode desc as a tie-break. */
    fun sortNewestFirst(entries: List<RescueEntry>): List<RescueEntry> =
        entries.sortedWith(
            compareByDescending<RescueEntry> { it.archivedTime }
                .thenByDescending { it.versionCode },
        )

    /** Entries older than [maxAgeDays] are expired relative to [now]. */
    fun expired(entries: List<RescueEntry>, now: Long, maxAgeDays: Long = DEFAULT_MAX_AGE_DAYS): List<RescueEntry> {
        val cutoff = now - maxAgeDays * 24L * 60 * 60 * 1000
        return entries.filter { it.archivedTime < cutoff }
    }

    /**
     * After dropping expired entries, keep at most [maxEntries] and stop adding
     * once total size reaches [maxTotalBytes]. Returns the entries to keep,
     * newest first.
     */
    fun prune(
        entries: List<RescueEntry>,
        now: Long,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): List<RescueEntry> {
        val alive = sortNewestFirst(entries.filter { it.archivedTime >= now - DEFAULT_MAX_AGE_DAYS * 24L * 60 * 60 * 1000 })
        val kept = mutableListOf<RescueEntry>()
        var bytes = 0L
        for (entry in alive) {
            if (kept.size >= maxEntries) break
            if (bytes + entry.sizeBytes > maxTotalBytes) break
            kept += entry
            bytes += entry.sizeBytes
        }
        return kept
    }

    /** Entries that [prune] would remove under the same policy. */
    fun evicted(
        entries: List<RescueEntry>,
        now: Long,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): List<RescueEntry> {
        val keep = prune(entries, now, maxEntries, maxTotalBytes).map { it.packageName to it.archivedTime }.toSet()
        return entries.filter { (it.packageName to it.archivedTime) !in keep }
    }
}
