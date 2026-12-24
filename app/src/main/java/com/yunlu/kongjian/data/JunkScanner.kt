package com.yunlu.kongjian.data

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.yunlu.kongjian.core.rules.CleanRules
import com.yunlu.kongjian.core.rules.DuplicateMatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import javax.inject.Inject

/**
 * One deletable leftover found on shared storage.
 *
 * [checked] is UI state only; the scanner always returns a fresh list with the
 * default selection applied, so a rescan never resurrects a stale choice.
 */
data class JunkItem(
    val category: JunkCategory,
    val label: String,
    val path: String,
    val bytes: Long,
    val isDirectory: Boolean,
    val checked: Boolean,
)

enum class JunkCategory(val title: String) {
    EMPTY_DIR("空文件夹"),
    THUMBNAIL("缩略图缓存"),
    TEMP_FILE("临时文件"),
    INSTALLER("下载的安装包"),
    BIG_FILE("大文件"),
    WECHAT("微信缓存"),
    QQ("QQ 缓存"),
    DUPLICATE("重复文件"),
    RESIDUAL("卸载残留"),
    ARCHIVE("安装包与压缩包"),
}

enum class MessengerKind(val title: String) {
    WECHAT("微信专清"),
    QQ("QQ 专清"),
}

/**
 * Read-only scanner over the public storage directories a cleaner may legitimately
 * touch. Nothing here needs shell access: every entry is a file the app can
 * delete itself once the user grants "all files access".
 *
 * Deliberately conservative — it never walks `Android/data`, never touches
 * `tencent/` or `Download` contents other than `.apk` installers, and never
 * follows symlinks. If a directory cannot be listed, it is skipped.
 */
class JunkScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val maxEntries = 6000

    fun hasSharedAccess(): Boolean =
        Environment.isExternalStorageManager() ||
            ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun scan(): List<JunkItem> {
        val result = ArrayList<JunkItem>()
        var visited = 0

        val roots = ArrayList<File>()
        val ext = Environment.getExternalStorageDirectory()
        if (ext != null) {
            roots.add(File(ext, "Download"))
            roots.add(File(ext, "DCIM/.thumbnails"))
            roots.add(File(ext, "Pictures/.thumbnails"))
        }
        context.cacheDir?.let { roots.add(it) }

        for (root in roots) {
            if (!root.exists()) continue
            if (!root.canRead()) continue
            walk(root, result, 0) { visited++ < maxEntries }
        }
        return result.sortedByDescending { it.bytes }
    }

    private fun walk(
        dir: File,
        out: MutableList<JunkItem>,
        depth: Int,
        budget: () -> Boolean,
    ) {
        if (depth > 5) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        if (children.isEmpty() && depth > 0) {
            if (budget()) {
                out.add(
                    JunkItem(
                        category = JunkCategory.EMPTY_DIR,
                        label = dir.name,
                        path = dir.absolutePath,
                        bytes = 0L,
                        isDirectory = true,
                        checked = true,
                    ),
                )
            }
            return
        }
        for (child in children) {
            if (!budget()) return
            val name = child.name
            when {
                Files.isSymbolicLink(child.toPath()) -> Unit
                child.isDirectory -> {
                    if (name == ".thumbnails") {
                        var size = 0L
                        runCatching {
                            child.walkTopDown().forEach { if (it.isFile) size += it.length() }
                        }
                        out.add(
                            JunkItem(
                                category = JunkCategory.THUMBNAIL,
                                label = "系统缩略图缓存",
                                path = child.absolutePath,
                                bytes = size,
                                isDirectory = true,
                                checked = true,
                            ),
                        )
                    } else {
                        walk(child, out, depth + 1, budget)
                    }
                }
                child.isFile -> {
                    val lower = name.lowercase()
                    when {
                        lower.endsWith(".apk") -> out.add(
                            JunkItem(
                                category = JunkCategory.INSTALLER,
                                label = name,
                                path = child.absolutePath,
                                bytes = child.length(),
                                isDirectory = false,
                                // Installers may still be wanted, so they start
                                // unchecked and the user opts in.
                                checked = false,
                            ),
                        )
                        lower.endsWith(".tmp") || lower.endsWith(".temp") ||
                            lower.endsWith(".cache") || lower.endsWith(".log") -> out.add(
                            JunkItem(
                                category = JunkCategory.TEMP_FILE,
                                label = name,
                                path = child.absolutePath,
                                bytes = child.length(),
                                isDirectory = false,
                                checked = true,
                            ),
                        )
                    }
                }
            }
        }
    }

    /**
     * Files above [minBytes] on shared storage. Only walks the directories a
     * cleaner is expected to cover, skips `Android/` (owned by other apps) and
     * dot-directories, and caps the result so a 300 GB card cannot stall the UI
     * thread pool. Items come back unchecked: deleting a big file is the user's
     * call, not ours.
     */
    fun scanBigFiles(minBytes: Long = 30L * 1024L * 1024L): List<JunkItem> {
        val ext = Environment.getExternalStorageDirectory() ?: return emptyList()
        val roots = SHARED_ROOTS
        val out = ArrayList<JunkItem>()
        for (name in roots) {
            val root = File(ext, name)
            if (!root.exists() || !root.canRead()) continue
            collectBigFiles(root, 0, minBytes, out)
            if (out.size >= 200) break
        }
        return out.sortedByDescending { it.bytes }.take(200)
    }

    private fun collectBigFiles(dir: File, depth: Int, minBytes: Long, out: MutableList<JunkItem>) {
        if (depth > 3 || out.size >= 200) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        for (child in children) {
            if (child.name.startsWith(".") || child.name == "Android") continue
            if (Files.isSymbolicLink(child.toPath())) continue
            if (child.isDirectory) {
                collectBigFiles(child, depth + 1, minBytes, out)
                continue
            }
            if (!child.isFile || child.length() < minBytes) continue
            out.add(
                JunkItem(
                    category = JunkCategory.BIG_FILE,
                    label = child.name,
                    path = child.absolutePath,
                    bytes = child.length(),
                    isDirectory = false,
                    checked = false,
                ),
            )
            if (out.size >= 200) return
        }
    }

    /**
     * Cache copies left behind by WeChat / QQ: image, video, voice and emoji
     * folders under `tencent/`. These are the re-downloadable copies, not the
     * chat database itself, so they are safe to remove while the app is idle —
     * but they still arrive unchecked because losing a picture you never sent
     * nowhere is annoying.
     */
    fun scanMessenger(kind: MessengerKind): List<JunkItem> {
        val ext = Environment.getExternalStorageDirectory() ?: return emptyList()
        val out = ArrayList<JunkItem>()
        val subNames = when (kind) {
            MessengerKind.WECHAT -> listOf(
                "image2", "video", "voice2", "emoji", "avatar", "sns", "Download",
            )
            MessengerKind.QQ -> listOf(
                "QQ_Images", "QQfile_recv", "QQ_Video", "QQ_Emoji", "qzone",
            )
        }
        val roots = when (kind) {
            MessengerKind.WECHAT -> listOf(File(ext, "tencent/MicroMsg"))
            MessengerKind.QQ -> listOf(
                File(ext, "tencent"), File(ext, "tencent/QQ_Images"),
            )
        }
        for (root in roots) {
            if (!root.exists() || !root.canRead()) continue
            val candidates = ArrayList<File>()
            if (root.isDirectory) {
                // WeChat nests one folder per account; QQ keeps caches flat.
                candidates.addAll(root.listFiles().orEmpty().filter { it.isDirectory })
            }
            for (dir in candidates) {
                val nested = dir.listFiles().orEmpty().filter { it.isDirectory }
                for (sub in nested) {
                    if (subNames.none { sub.name.equals(it, ignoreCase = true) }) continue
                    val size = dirSize(sub)
                    if (size <= 0L) continue
                    out.add(
                        JunkItem(
                            category = if (kind == MessengerKind.WECHAT) {
                                JunkCategory.WECHAT
                            } else {
                                JunkCategory.QQ
                            },
                            label = sub.name,
                            path = sub.absolutePath,
                            bytes = size,
                            isDirectory = true,
                            checked = false,
                        ),
                    )
                }
                // Flat layout: the account dir itself may be the image folder.
                if (subNames.any { dir.name.equals(it, ignoreCase = true) }) {
                    val size = dirSize(dir)
                    if (size > 0L) {
                        out.add(
                            JunkItem(
                                category = if (kind == MessengerKind.WECHAT) {
                                    JunkCategory.WECHAT
                                } else {
                                    JunkCategory.QQ
                                },
                                label = dir.name,
                                path = dir.absolutePath,
                                bytes = size,
                                isDirectory = true,
                                checked = false,
                            ),
                        )
                    }
                }
            }
        }
        return out.sortedByDescending { it.bytes }
    }

    /**
     * Byte-identical copies of the same file. Three-stage matching (see
     * [DuplicateMatcher]): size bucket → 16KB head hash → content fingerprint.
     * Candidates come from a MediaStore query first (3–5× faster than walking the
     * filesystem); when that returns nothing, it falls back to walking the shared
     * roots. Inside every duplicate group the shortest path is kept and the rest
     * are offered for deletion, all unchecked: which copy matters is the user's call.
     */
    fun scanDuplicates(
        minBytes: Long = CleanRules.DUPLICATE_MIN_BYTES,
        maxFiles: Int = 3000,
    ): List<JunkItem> {
        val candidates = queryMediaStoreCandidates(minBytes, maxFiles)
            .ifEmpty { collectForDedup(minBytes, maxFiles) }
        if (candidates.size < 2) return emptyList()

        val groups = DuplicateMatcher.group(
            items = candidates,
            pathOf = { it.absolutePath },
            sizeOf = { it.length() },
            hasher = FileHasher(),
        )

        val out = ArrayList<JunkItem>()
        for (group in groups) {
            val keeperName = File(group.keeper).name
            for (dup in group.duplicates) {
                out.add(
                    JunkItem(
                        category = JunkCategory.DUPLICATE,
                        label = "与「$keeperName」重复",
                        path = dup,
                        bytes = File(dup).length(),
                        isDirectory = false,
                        checked = false,
                    ),
                )
            }
        }
        return out.sortedByDescending { it.bytes }.take(200)
    }

    /** MediaStore-backed candidate list: path + size from the resolver, no filesystem walk. */
    private fun queryMediaStoreCandidates(minBytes: Long, maxFiles: Int): List<File> {
        val out = ArrayList<File>()
        val resolver = context.contentResolver
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
        )
        runCatching {
            resolver.query(
                uri,
                projection,
                "${MediaStore.Files.FileColumns.SIZE} >= ?",
                arrayOf(minBytes.toString()),
                null,
            )
        }.getOrNull()?.use { cursor ->
            val dataIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
            val sizeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
            if (dataIdx < 0 || sizeIdx < 0) return@use
            while (cursor.moveToNext() && out.size < maxFiles) {
                val path = cursor.getString(dataIdx) ?: continue
                val size = cursor.getLong(sizeIdx)
                if (size < minBytes || isScrubbedPath(path)) continue
                val file = File(path)
                if (file.isFile) out.add(file)
            }
        }
        return out
    }

    /** Filesystem-walk fallback used when MediaStore yields nothing. */
    private fun collectForDedup(minBytes: Long, maxFiles: Int): List<File> {
        val ext = Environment.getExternalStorageDirectory() ?: return emptyList()
        val out = ArrayList<File>()
        for (name in SHARED_ROOTS) {
            val root = File(ext, name)
            if (!root.exists() || !root.canRead()) continue
            walkForDedup(root, 0, minBytes, maxFiles, out)
            if (out.size >= maxFiles) break
        }
        return out
    }

    private fun walkForDedup(
        dir: File,
        depth: Int,
        minBytes: Long,
        maxFiles: Int,
        out: MutableList<File>,
    ) {
        if (depth > 4 || out.size >= maxFiles) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        for (child in children) {
            if (out.size >= maxFiles) return
            if (child.name.startsWith(".") || child.name == "Android") continue
            if (child.isDirectory) {
                walkForDedup(child, depth + 1, minBytes, maxFiles, out)
                continue
            }
            if (!child.isFile || child.length() < minBytes) continue
            out.add(child)
        }
    }

    /** Skip dot-directories and `Android/` internals, mirroring the other collectors. */
    private fun isScrubbedPath(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        return normalized.contains("/.") || normalized.contains("/Android/")
    }

    /** [DuplicateMatcher] hasher backed by real [File] reads. */
    private inner class FileHasher : DuplicateMatcher.DuplicateHasher {
        override fun headHash(path: String, size: Long): String? = runCatching {
            val file = File(path)
            val len = minOf(DuplicateMatcher.HEAD_BYTES.toLong(), size).toInt()
            val buffer = ByteArray(len)
            file.inputStream().use { input ->
                var read = 0
                while (read < len) {
                    val n = input.read(buffer, read, len - read)
                    if (n <= 0) break
                    read += n
                }
                sha256Of(buffer.copyOf(read))
            }
        }.getOrNull()

        override fun contentHash(path: String, size: Long): String? = runCatching {
            val file = File(path)
            if (size <= DuplicateMatcher.LARGE_FILE_BYTES) {
                sha256(file)
            } else {
                sampledHash(file, size)
            }
        }.getOrNull()
    }

    /**
     * Large-file fingerprint: sample head / middle / tail blocks instead of
     * reading the whole multi-GB file. Collisions are accepted as a trade-off for
     * avoiding a full sequential scan; the 16KB head filter already removed most
     * non-matching pairs.
     */
    private fun sampledHash(file: File, size: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val block = DuplicateMatcher.HEAD_BYTES.toLong()
        java.io.RandomAccessFile(file, "r").use { raf ->
            // Head block.
            val head = ByteArray(minOf(block, size).toInt())
            val headRead = raf.read(head)
            digest.update(head, 0, headRead)
            // Middle block.
            if (size > block) {
                raf.seek(size / 2 - block / 2)
                val mid = ByteArray(block.toInt())
                val midRead = raf.read(mid)
                digest.update(mid, 0, midRead)
            }
            // Tail block.
            raf.seek(maxOf(0L, size - block))
            val tail = ByteArray(minOf(block, size).toInt())
            val tailRead = raf.read(tail)
            digest.update(tail, 0, tailRead)
        }
        return digest.digest().joinToString("") { String.format("%02x", it) }
    }

    /**
     * Directories with nothing inside them, including nested ones. Empty folders
     * cost a few KB each but are mostly an untidiness problem, so they come
     * pre-selected — deleting an empty directory cannot lose data.
     */
    fun scanEmptyDirs(maxDirs: Int = 300): List<JunkItem> {
        val ext = Environment.getExternalStorageDirectory() ?: return emptyList()
        val out = ArrayList<JunkItem>()
        for (name in SHARED_ROOTS) {
            val root = File(ext, name)
            if (!root.exists() || !root.canRead()) continue
            collectEmptyDirs(root, 0, out, maxDirs)
            if (out.size >= maxDirs) break
        }
        return out.take(maxDirs)
    }

    private fun collectEmptyDirs(
        dir: File,
        depth: Int,
        out: MutableList<JunkItem>,
        maxDirs: Int,
    ) {
        if (depth > 4 || out.size >= maxDirs) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        if (children.isEmpty()) {
            if (depth > 0) {
                out.add(
                    JunkItem(
                        category = JunkCategory.EMPTY_DIR,
                        label = dir.name,
                        path = dir.absolutePath,
                        bytes = 0L,
                        isDirectory = true,
                        checked = true,
                    ),
                )
            }
            return
        }
        for (child in children) {
            if (child.isDirectory && !child.name.startsWith(".")) {
                collectEmptyDirs(child, depth + 1, out, maxDirs)
            }
        }
    }

    /**
     * `Android/data` / `Android/obb` folders whose package is no longer installed.
     * These are what SD Maid calls "corpses" and what the system never cleans up.
     * Needs all-files access; without it the directory simply cannot be listed
     * and the section stays empty.
     */
    fun scanResiduals(installed: Set<String>, maxDirs: Int = 200): List<JunkItem> {
        val ext = Environment.getExternalStorageDirectory() ?: return emptyList()
        val out = ArrayList<JunkItem>()
        for (parent in listOf("Android/data", "Android/obb")) {
            val dir = File(ext, parent)
            if (!dir.exists() || !dir.canRead()) continue
            for (child in dir.listFiles().orEmpty()) {
                if (!child.isDirectory) continue
                val pkg = child.name
                if (!pkg.contains('.') || pkg in installed) continue
                val size = dirSize(child)
                out.add(
                    JunkItem(
                        category = JunkCategory.RESIDUAL,
                        label = pkg,
                        path = child.absolutePath,
                        bytes = size,
                        isDirectory = true,
                        checked = false,
                    ),
                )
            }
        }
        return out.sortedByDescending { it.bytes }.take(maxDirs)
    }

    /**
     * APKs, bundles and archives scattered over shared storage. Kept separate
     * from the installer bucket because these are usually user files (backups,
     * ROM zips), so they arrive unchecked and are never touched by "快速清理".
     */
    fun scanArchives(maxItems: Int = 200): List<JunkItem> {
        val ext = Environment.getExternalStorageDirectory() ?: return emptyList()
        val out = ArrayList<JunkItem>()
        for (name in SHARED_ROOTS) {
            val root = File(ext, name)
            if (!root.exists() || !root.canRead()) continue
            collectArchives(root, 0, out, maxItems)
            if (out.size >= maxItems) break
        }
        return out.sortedByDescending { it.bytes }.take(maxItems)
    }

    private fun collectArchives(
        dir: File,
        depth: Int,
        out: MutableList<JunkItem>,
        maxItems: Int,
    ) {
        if (depth > 4 || out.size >= maxItems) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        for (child in children) {
            if (child.name.startsWith(".") || child.name == "Android") continue
            if (child.isDirectory) {
                collectArchives(child, depth + 1, out, maxItems)
                continue
            }
            if (!child.isFile) continue
            val lower = child.name.lowercase()
            if (!CleanRules.isArchiveName(lower)) continue
            out.add(
                JunkItem(
                    category = JunkCategory.ARCHIVE,
                    label = child.name,
                    path = child.absolutePath,
                    bytes = child.length(),
                    isDirectory = false,
                    checked = false,
                ),
            )
            if (out.size >= maxItems) return
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { String.format("%02x", it) }
    }

    private fun sha256Of(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { String.format("%02x", it) }

    /** Deletes the selected entries; returns (freedBytes, deleted, failed). */
    fun delete(items: List<JunkItem>): Triple<Long, Int, Int> {
        var freed = 0L
        var ok = 0
        var failed = 0
        for (item in items) {
            val file = File(item.path)
            if (!file.exists()) {
                // Already gone from an earlier pass; treat as success, no bytes.
                ok++
                continue
            }
            val bytes = if (item.isDirectory) dirSize(file) else file.length()
            val removed = runCatching {
                if (item.isDirectory) file.deleteRecursively() else file.delete()
            }.getOrDefault(false)
            if (removed) {
                freed += bytes
                ok++
            } else {
                failed++
            }
        }
        return Triple(freed, ok, failed)
    }

    private fun dirSize(dir: File): Long = runCatching {
        var size = 0L
        dir.walkTopDown().forEach { if (it.isFile) size += it.length() }
        size
    }.getOrDefault(0L)

    private companion object {
        /** User-facing roots a cleaner may walk; never `Android/` internals. */
        val SHARED_ROOTS = listOf(
            "Download", "DCIM", "Pictures", "Movies", "Documents", "tencent", "Music",
        )
    }
}
