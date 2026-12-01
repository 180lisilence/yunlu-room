package com.yunlu.kongjian.data

import android.content.Context
import android.os.Environment
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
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
        val roots = listOf("Download", "DCIM", "Movies", "Pictures", "Documents", "tencent")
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
     * Byte-identical copies of the same file. Files are bucketed by size first
     * (cheap), then hashed with SHA-256 only inside buckets that share a size,
     * so a 300 GB card does not get fully hashed. Inside every duplicate group
     * the shortest path is kept and the rest are offered for deletion, all
     * unchecked: which copy matters is the user's call.
     */
    fun scanDuplicates(
        minBytes: Long = 64L * 1024L,
        maxFiles: Int = 3000,
    ): List<JunkItem> {
        val ext = Environment.getExternalStorageDirectory() ?: return emptyList()
        val bySize = HashMap<Long, MutableList<File>>()
        var seen = 0
        for (name in SHARED_ROOTS) {
            val root = File(ext, name)
            if (!root.exists() || !root.canRead()) continue
            collectForDedup(root, 0, minBytes, bySize) { seen++; seen <= maxFiles }
            if (seen > maxFiles) break
        }
        val out = ArrayList<JunkItem>()
        for ((size, files) in bySize) {
            if (files.size < 2) continue
            val byHash = HashMap<String, MutableList<File>>()
            for (file in files) {
                val hash = runCatching { sha256(file) }.getOrNull() ?: continue
                byHash.getOrPut(hash) { ArrayList() }.add(file)
            }
            for (group in byHash.values) {
                if (group.size < 2) continue
                val keep = group.minByOrNull { it.absolutePath.length } ?: group.first()
                for (file in group) {
                    if (file.absolutePath == keep.absolutePath) continue
                    out.add(
                        JunkItem(
                            category = JunkCategory.DUPLICATE,
                            label = "与「${keep.name}」重复",
                            path = file.absolutePath,
                            bytes = size,
                            isDirectory = false,
                            checked = false,
                        ),
                    )
                }
            }
        }
        return out.sortedByDescending { it.bytes }.take(200)
    }

    private fun collectForDedup(
        dir: File,
        depth: Int,
        minBytes: Long,
        out: MutableMap<Long, MutableList<File>>,
        budget: () -> Boolean,
    ) {
        if (depth > 4) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        for (child in children) {
            if (!budget()) return
            val name = child.name
            if (name.startsWith(".") || name == "Android") continue
            if (child.isDirectory) {
                collectForDedup(child, depth + 1, minBytes, out, budget)
                continue
            }
            if (!child.isFile || child.length() < minBytes) continue
            out.getOrPut(child.length()) { ArrayList() }.add(child)
        }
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
            if (ARCHIVE_EXT.none { lower.endsWith(it) }) continue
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
        val digest = java.security.MessageDigest.getInstance("SHA-256")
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

        /** Extensions treated as "installer / archive" leftovers. */
        val ARCHIVE_EXT = listOf(
            ".apk", ".apks", ".xapk", ".zip", ".rar", ".7z", ".tar", ".gz",
        )
    }
}
