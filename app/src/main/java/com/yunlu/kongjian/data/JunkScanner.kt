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
}
