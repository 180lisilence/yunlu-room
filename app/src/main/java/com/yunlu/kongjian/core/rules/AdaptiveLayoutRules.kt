package com.yunlu.kongjian.core.rules

/** Material 3 宽度断点档位（按窗口宽度 dp）。 */
enum class Breakpoint {
    /** 手机竖屏：单栏，列表点击后跳转详情。 */
    COMPACT,

    /** 平板 / 折叠屏半展开：双栏列表-详情。 */
    MEDIUM,

    /** 大屏 / 折叠屏完全展开：双栏并放宽详情。 */
    EXPANDED,
}

/**
 * 自适应布局判定规则：把窗口宽度映射到断点与双栏方案。
 * 纯函数，不依赖 Compose / Android，便于单测；Compose 层只负责读宽度后调用。
 */
object AdaptiveLayoutRules {

    /** 进入双栏（medium）的最小宽度，dp。 */
    const val WIDE_SCREEN_DP: Float = 600f

    /** 进入大屏（expanded）的最小宽度，dp。 */
    const val TABLET_SCREEN_DP: Float = 840f

    /** 宽度档位判定。 */
    fun breakpoint(widthDp: Float): Breakpoint = when {
        widthDp < WIDE_SCREEN_DP -> Breakpoint.COMPACT
        widthDp < TABLET_SCREEN_DP -> Breakpoint.MEDIUM
        else -> Breakpoint.EXPANDED
    }

    /** 宽屏（medium 及以上）使用列表-详情双栏；compact 保持跳转式单栏。 */
    fun shouldUseTwoPane(widthDp: Float): Boolean = widthDp >= WIDE_SCREEN_DP

    /** 双栏权重：左侧列表、右侧详情；权重和为 1。 */
    fun twoPaneWeights(): Pair<Float, Float> = 0.38f to 0.62f
}
