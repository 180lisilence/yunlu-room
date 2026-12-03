package com.yunlu.kongjian.core.rules

import java.io.File

/**
 * Pure decisions pulled out of the Android-bound scanners so they can be unit
 * tested without a device. Everything here is "wrong once, costly" logic:
 * which copy of a duplicate is kept, what counts as a whitelisted path, how
 * long the trash keeps entries, and how versions are compared.
 */
object CleanRules {

    val ARCHIVE_EXTENSIONS = listOf(
        ".apk", ".apks", ".xapk", ".zip", ".rar", ".7z", ".tar", ".gz",
    )

    /** Trash retention window, in days. */
    const val TRASH_RETENTION_DAYS = 7L

    /** Files below this size are never hashed for duplicate detection. */
    const val DUPLICATE_MIN_BYTES = 64L * 1024L

    fun isArchiveName(name: String): Boolean {
        if (name.isBlank()) return false
        val lower = name.lowercase()
        return ARCHIVE_EXTENSIONS.any { lower.endsWith(it) }
    }

    /**
     * Whitelist matching: exact hit, or anything nested below the entry.
     * `/DCIM/Backup` therefore also covers `/DCIM/Backup/2024/01.jpg`.
     */
    fun matchesExclude(path: String, entries: Collection<String>): Boolean {
        if (path.isBlank() || entries.isEmpty()) return false
        for (entry in entries) {
            if (entry.isBlank()) continue
            if (path == entry) return true
            val prefix = if (entry.endsWith("/")) entry else "$entry/"
            if (path.startsWith(prefix)) return true
        }
        return false
    }

    fun retentionCutoff(now: Long, days: Long = TRASH_RETENTION_DAYS): Long =
        now - days * 24L * 60L * 60L * 1000L

    /**
     * Picks which copy of a duplicate group survives: the shortest path, which
     * in practice is the shallower, more "original looking" one. Returns false
     * when the group is too small to contain a duplicate at all.
     */
    fun pickKeeperIndex(paths: List<String>): Int {
        if (paths.isEmpty()) return -1
        var best = 0
        for (i in paths.indices) {
            val a = paths[i]
            val b = paths[best]
            if (a.length < b.length || (a.length == b.length && a < b)) best = i
        }
        return best
    }

    /** Copies that a duplicate group may offer for deletion. */
    fun duplicatesToDelete(paths: List<String>): List<String> {
        if (paths.size < 2) return emptyList()
        val keep = pickKeeperIndex(paths)
        return paths.filterIndexed { index, _ -> index != keep }
    }

    /** Numeric dotted-version comparison; missing segments count as 0. */
    fun compareVersion(a: String, b: String): Int {
        val left = a.split('.').map { it.toIntOrNull() ?: 0 }
        val right = b.split('.').map { it.toIntOrNull() ?: 0 }
        val size = maxOf(left.size, right.size)
        for (i in 0 until size) {
            val x = left.getOrElse(i) { 0 }
            val y = right.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }

    /**
     * Path safety: an update or a restore must never write outside the target
     * root. Used before restoring a trashed item to its recorded location.
     */
    fun isUnderRoot(path: String, root: String): Boolean {
        if (path.isBlank() || root.isBlank()) return false
        val cleanRoot = root.trimEnd('/')
        return path == cleanRoot || path.startsWith("$cleanRoot/")
    }

    /** Same-directory helper used when restoring to a path that is gone. */
    fun parentOf(path: String): String? {
        val index = path.lastIndexOf('/')
        if (index <= 0) return null
        return path.substring(0, index)
    }

    /** True when [file] already sits inside the app trash folder. */
    fun isInTrash(file: File, trashRoot: File): Boolean =
        isUnderRoot(file.absolutePath.replace('\\', '/'), trashRoot.absolutePath.replace('\\', '/'))

    /** Characters a filesystem name cannot safely carry; replaced with `_`. */
    private val UNSAFE_FILE_CHARS = Regex("[^\\p{L}\\p{N}._-]")

    /**
     * Sanitizes a label/version fragment before it becomes an extracted file
     * or folder name: illegal characters collapse to `_`, long labels are
     * trimmed, and a blank result falls back to [fallback].
     */
    fun safeFileName(raw: String, fallback: String, maxLength: Int = 40): String {
        if (raw.isBlank()) return fallback
        val cleaned = UNSAFE_FILE_CHARS.replace(raw, "_").take(maxLength)
        return cleaned.ifBlank { fallback }
    }
}
