package com.yunlu.kongjian.core

/**
 * 对外链接与仓库标识的单一来源。
 *
 * 站点、Issue 页、清单源等地址只在此处定义，其余模块通过引用取值，
 * 避免同一主机/仓库名以裸字符串散落在多个界面与数据层文件里。
 */
object AppLinks {
    /** 官网（GitHub Pages）。 */
    const val WEBSITE_URL = "https://180lisilence.github.io/yunlu-room"

    /** GitHub 仓库 `owner/name`。 */
    const val REPO_NAME = "180lisilence/yunlu-room"

    /** 新建 Issue 页。 */
    const val ISSUE_URL = "https://github.com/$REPO_NAME/issues/new"

    /** 自建主清单源目录。 */
    const val MANIFEST_PRIMARY_DIR = "https://lizyi.asia/yunlu/"

    /** 主清单 JSON 地址。 */
    const val MANIFEST_URL = MANIFEST_PRIMARY_DIR + "version.json"

    /** 官网展示用的免协议地址（去掉 `https://` 前缀）。 */
    val WEBSITE_HOST_PATH: String
        get() = WEBSITE_URL.removePrefix("https://")
}
