package com.yunlu.kongjian.core.rules

/**
 * 重复文件匹配的纯决策层，三层过滤：
 * 1. 按文件大小分桶，大小不同直接排除；
 * 2. 同大小先算头部 [HEAD_BYTES] 哈希预筛，头部不同不再读内容；
 * 3. 头部相同的再用内容指纹确认（小文件全量哈希，大文件抽样多块哈希，
 *    具体读取由 [DuplicateHasher] 实现）。
 *
 * 这里不触碰任何 Android 类型，哈希读取经接口注入，整组规则可脱离设备跑单测。
 */
object DuplicateMatcher {

    /** 头部预筛读取字节数：16KB。 */
    const val HEAD_BYTES = 16 * 1024

    /** 超过该大小视为大文件，内容哈希改为抽样多块，不再全量读取。 */
    const val LARGE_FILE_BYTES = 4L * 1024 * 1024 * 1024

    data class DuplicateGroup(
        val keeper: String,
        val duplicates: List<String>,
    )

    /** 哈希读取抽象：实现方负责读字节并算指纹，失败返回 null。 */
    interface DuplicateHasher {
        /** 头部 16KB 哈希；读取失败返回 null。 */
        fun headHash(path: String, size: Long): String?

        /** 内容指纹：小文件全量、大文件抽样；读取失败返回 null。 */
        fun contentHash(path: String, size: Long): String?
    }

    /**
     * 对 [items] 跑三层过滤，返回确认重复的分组。每组第一条为保留项，
     * 其余为可删项；保留哪一份沿用 [CleanRules.pickKeeperIndex]（最短路径优先）。
     */
    fun <T> group(
        items: List<T>,
        pathOf: (T) -> String,
        sizeOf: (T) -> Long,
        hasher: DuplicateHasher,
    ): List<DuplicateGroup> {
        // 第一层：按大小分桶，单文件桶直接丢弃。
        val bySize = HashMap<Long, MutableList<T>>()
        for (item in items) {
            bySize.getOrPut(sizeOf(item)) { ArrayList() }.add(item)
        }

        val groups = ArrayList<DuplicateGroup>()
        for (bucket in bySize.values) {
            if (bucket.size < 2) continue

            // 第二层：头部哈希预筛。
            val byHead = HashMap<String, MutableList<T>>()
            for (item in bucket) {
                val path = pathOf(item)
                val head = hasher.headHash(path, sizeOf(item)) ?: continue
                byHead.getOrPut(head) { ArrayList() }.add(item)
            }

            for (headBucket in byHead.values) {
                if (headBucket.size < 2) continue

                // 第三层：内容指纹确认。
                val byContent = HashMap<String, MutableList<T>>()
                for (item in headBucket) {
                    val path = pathOf(item)
                    val content = hasher.contentHash(path, sizeOf(item)) ?: continue
                    byContent.getOrPut(content) { ArrayList() }.add(item)
                }

                for (contentBucket in byContent.values) {
                    if (contentBucket.size < 2) continue
                    val paths = contentBucket.map { pathOf(it) }
                    val keep = CleanRules.pickKeeperIndex(paths)
                    groups.add(
                        DuplicateGroup(
                            keeper = paths[keep],
                            duplicates = paths.filterIndexed { index, _ -> index != keep },
                        ),
                    )
                }
            }
        }
        return groups
    }
}
