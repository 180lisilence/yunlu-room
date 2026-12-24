package com.yunlu.kongjian.data

import android.content.Context
import android.os.Environment
import com.yunlu.kongjian.core.rules.CleanRules
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * User-owned guard rails around the cleaner: the enhanced-mode switch, the
 * first-run explainer flag, and the whitelist of paths the scanner must never
 * surface again.
 *
 * The whitelist matches by prefix, so excluding `/DCIM/Backup` also hides every
 * file below it. Keep it in SharedPreferences: it is a handful of strings and
 * losing it only means a path can be scanned again, never data loss.
 */
@Singleton
class SafeStore @Inject constructor(@ApplicationContext private val context: Context) {

    private val prefs = context.getSharedPreferences("yunlu_guard", Context.MODE_PRIVATE)

    /** Enhanced mode = the user opted into "all files access" powered scans. */
    var enhanced: Boolean
        get() = prefs.getBoolean(KEY_ENHANCED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENHANCED, value).apply()

    /** Whether the one-time permission explainer has been shown. */
    var introSeen: Boolean
        get() = prefs.getBoolean(KEY_INTRO, false)
        set(value) = prefs.edit().putBoolean(KEY_INTRO, value).apply()

    fun whitelist(): List<String> =
        (prefs.getStringSet(KEY_WHITE, emptySet()) ?: emptySet()).sorted()

    fun isExcluded(path: String): Boolean =
        CleanRules.matchesExclude(path, prefs.getStringSet(KEY_WHITE, emptySet()) ?: emptySet())

    fun addExclude(path: String) {
        if (path.isBlank()) return
        val all = (prefs.getStringSet(KEY_WHITE, emptySet()) ?: emptySet()).toMutableSet()
        all.add(path)
        prefs.edit().putStringSet(KEY_WHITE, all).apply()
    }

    fun removeExclude(path: String) {
        val all = (prefs.getStringSet(KEY_WHITE, emptySet()) ?: emptySet()).toMutableSet()
        if (all.remove(path)) prefs.edit().putStringSet(KEY_WHITE, all).apply()
    }

    fun clearExcludes() {
        prefs.edit().remove(KEY_WHITE).apply()
    }

    /** Applies the whitelist to a scan result. */
    fun filter(items: List<JunkItem>): List<JunkItem> =
        if (items.isEmpty()) items else items.filterNot { isExcluded(it.path) }

    private companion object {
        const val KEY_ENHANCED = "enhanced"
        const val KEY_INTRO = "intro_seen"
        const val KEY_WHITE = "whitelist"
    }
}

/** One moved-aside item sitting in the trash folder, restorable for 7 days. */
data class TrashEntry(
    val id: String,
    val name: String,
    val originalPath: String,
    val trashPath: String,
    val bytes: Long,
    val isDirectory: Boolean,
    val deletedAt: Long,
    val source: String,
)

/**
 * Soft delete. Instead of unlinking files, cleaning moves them into
 * `.yunlu_trash/` on the same volume, so a "restore" is a rename back and costs
 * no data copy. Entries older than [RETENTION_DAYS] are swept on the next scan.
 *
 * The index lives inside the trash folder itself, so wiping the folder wipes the
 * bookkeeping with it and nothing is left pointing at missing files.
 */
@Singleton
class JunkTrash @Inject constructor(@ApplicationContext private val context: Context) {

    private val root: File
        get() = File(Environment.getExternalStorageDirectory() ?: context.filesDir, TRASH_DIR)

    private fun indexFile(): File = File(root, "index.json")

    /** Serializes index read-modify-write and file moves so concurrent passes stay consistent. */
    private val lock = Any()

    fun entries(): List<TrashEntry> = synchronized(lock) {
        val file = indexFile()
        if (!file.exists()) return emptyList()
        val text = runCatching { file.readText() }.getOrNull() ?: return emptyList()
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        val out = ArrayList<TrashEntry>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            out.add(
                TrashEntry(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    originalPath = o.optString("original"),
                    trashPath = o.optString("trash"),
                    bytes = o.optLong("bytes"),
                    isDirectory = o.optBoolean("dir"),
                    deletedAt = o.optLong("at"),
                    source = o.optString("source"),
                ),
            )
        }
        out.sortedByDescending { it.deletedAt }
    }

    fun totalBytes(): Long = synchronized(lock) { entries().sumOf { it.bytes } }

    /**
     * Moves [items] into the trash and returns the entries actually moved.
     * A rename is used first (same volume, instant); copy+delete is the fallback
     * for the rare case where the rename is refused.
     */
    fun move(items: List<JunkItem>, source: String): List<TrashEntry> = synchronized(lock) {
        if (items.isEmpty()) return emptyList()
        val stamp = System.currentTimeMillis()
        val bucket = File(root, stamp.toString())
        runCatching { bucket.mkdirs() }.getOrDefault(false)
        val moved = ArrayList<TrashEntry>()
        var seq = 0
        for (item in items) {
            val src = File(item.path)
            if (!src.exists()) continue
            seq++
            val safeName = item.label
                .replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
                .take(48)
                .ifBlank { "item" }
            val target = File(bucket, "${seq}_$safeName")
            val ok = runCatching {
                if (src.renameTo(target)) {
                    true
                } else {
                    if (src.isDirectory) {
                        src.copyRecursively(target, overwrite = true)
                        src.deleteRecursively()
                    } else {
                        src.copyTo(target, overwrite = true)
                        src.delete()
                    }
                }
            }.getOrDefault(false)
            if (!ok) continue
            moved.add(
                TrashEntry(
                    id = "$stamp-$seq",
                    name = item.label,
                    originalPath = item.path,
                    trashPath = target.absolutePath,
                    bytes = item.bytes,
                    isDirectory = item.isDirectory,
                    deletedAt = stamp,
                    source = source,
                ),
            )
        }
        if (moved.isNotEmpty()) save(entries() + moved)
        return moved
    }

    /** Puts one entry back where it came from. */
    fun restore(entry: TrashEntry): Boolean = synchronized(lock) {
        val from = File(entry.trashPath)
        if (!from.exists()) {
            removeFromIndex(entry.id)
            return false
        }
        val to = File(entry.originalPath)
        if (to.exists()) return false
        to.parentFile?.let { runCatching { it.mkdirs() } }
        val ok = runCatching {
            if (from.renameTo(to)) {
                true
            } else {
                if (from.isDirectory) {
                    from.copyRecursively(to, overwrite = true)
                    from.deleteRecursively()
                } else {
                    from.copyTo(to, overwrite = true)
                    from.delete()
                }
            }
        }.getOrDefault(false)
        if (ok) removeFromIndex(entry.id)
        return ok
    }

    /** Empties the whole trash; returns how many bytes were reclaimed. */
    fun purge(): Long = synchronized(lock) {
        val bytes = totalBytes()
        runCatching { root.deleteRecursively() }
        bytes
    }

    /** Drops entries older than the retention window. */
    fun purgeOlderThan(days: Long = CleanRules.TRASH_RETENTION_DAYS): Int = synchronized(lock) {
        val cutoff = CleanRules.retentionCutoff(System.currentTimeMillis(), days)
        val all = entries()
        val stale = all.filter { it.deletedAt < cutoff }
        if (stale.isEmpty()) return 0
        for (entry in stale) {
            runCatching { File(entry.trashPath).deleteRecursively() }
        }
        runCatching { File(root, "index.json").delete() }
        save(all - stale.toSet())
        stale.size
    }

    private fun removeFromIndex(id: String) {
        synchronized(lock) { save(entries().filterNot { it.id == id }) }
    }

    private fun save(list: List<TrashEntry>) {
        synchronized(lock) {
            if (list.isEmpty()) {
                runCatching { indexFile().delete() }
                return
            }
            val array = JSONArray()
            for (e in list) {
                array.put(
                    JSONObject().apply {
                        put("id", e.id)
                        put("name", e.name)
                        put("original", e.originalPath)
                        put("trash", e.trashPath)
                        put("bytes", e.bytes)
                        put("dir", e.isDirectory)
                        put("at", e.deletedAt)
                        put("source", e.source)
                    },
                )
            }
            runCatching {
                root.mkdirs()
                indexFile().writeText(array.toString())
            }
        }
    }

    private companion object {
        const val TRASH_DIR = ".yunlu_trash"
    }
}

/** One cleaning pass, kept so the user can see *what* went where. */
data class CleanRecord(
    val id: String,
    val at: Long,
    val source: String,
    val count: Int,
    val bytes: Long,
    val paths: List<String>,
    val entryIds: List<String>,
)

/**
 * Append-only audit trail of cleanings, capped at [MAX_RECORDS]. Paths are kept
 * so "what did I delete last week" is answerable without a debugger.
 */
@Singleton
class CleanLog @Inject constructor(@ApplicationContext private val context: Context) {

    private val prefs = context.getSharedPreferences("yunlu_clean_log", Context.MODE_PRIVATE)

    /** Serializes the read-modify-write cycles so two concurrent passes cannot overwrite each other. */
    private val lock = Any()

    fun list(): List<CleanRecord> = synchronized(lock) {
        val text = prefs.getString(KEY, null) ?: return emptyList()
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        val out = ArrayList<CleanRecord>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            out.add(
                CleanRecord(
                    id = o.optString("id"),
                    at = o.optLong("at"),
                    source = o.optString("source"),
                    count = o.optInt("count"),
                    bytes = o.optLong("bytes"),
                    paths = o.optJSONArray("paths").toStringList(),
                    entryIds = o.optJSONArray("ids").toStringList(),
                ),
            )
        }
        out
    }

    fun add(record: CleanRecord) = synchronized(lock) {
        val kept = (listOf(record) + list()).take(MAX_RECORDS)
        save(kept)
    }

    fun clear() = synchronized(lock) {
        prefs.edit().remove(KEY).apply()
    }

    /** Drops one pass from the trail (used after an undo). */
    fun remove(id: String) = synchronized(lock) {
        save(list().filterNot { it.id == id })
    }

    private fun save(list: List<CleanRecord>) = synchronized(lock) {
        val array = JSONArray()
        for (r in list) {
            array.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("at", r.at)
                    put("source", r.source)
                    put("count", r.count)
                    put("bytes", r.bytes)
                    put("paths", JSONArray(r.paths))
                    put("ids", JSONArray(r.entryIds))
                },
            )
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        val out = ArrayList<String>(length())
        for (i in 0 until length()) out.add(optString(i))
        return out
    }

    private companion object {
        const val KEY = "records"
        const val MAX_RECORDS = 60
    }
}
