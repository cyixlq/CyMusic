package top.cyixlq.cymusic.test

/**
 * 四种形态的 Robolectric qualifiers（dp）。
 *
 * 来源：Compose 的 `Devices` 预设（`org.jetbrains.compose.ui.tooling.preview.Devices`），
 * 项目里 Roborazzi 由 Robolectric 驱动，所以把同一组尺寸落成 qualifiers 字符串。
 *
 * **为什么不用 skill 里的 `@Preview(device = Devices.TABLET)`**：
 * skill 推荐的是 Compose Preview Screenshot Testing 工具，本项目用 Roborazzi，
 * 两者是不同的截图框架，`@Preview` 注解在 Roborazzi 下不产生基线。
 * 这里保留 skill 的「四形态」意图，用本项目已有的工具实现。
 *
 * 关键分界（`calculatePaneScaffoldDirective`，material3-adaptive 源码）：
 * - Compact（<600dp）→ 1 窗格
 * - Medium（600–839dp）→ **仍是 1 窗格**（容易误以为 Medium 就分栏）
 * - Expanded（≥840dp）→ 2 窗格
 * 因此折叠屏展开（673dp）和平板竖屏都是单窗格，只有 ≥840dp 才双窗格。
 */
object FormFactors {
    /** 手机竖屏：Compact，单窗格 + 底部导航。 */
    const val PHONE = "w360dp-h780dp-160dpi"

    /** 折叠屏展开：673dp，Medium —— **单窗格**，但导航应从底部栏变侧栏。 */
    const val FOLDABLE = "w673dp-h841dp-160dpi"

    /** 平板横屏：1280dp，Expanded —— 双窗格。 */
    const val TABLET = "w1280dp-h800dp-160dpi"

    /** 桌面窗口：1440x900，Expanded —— 双窗格，且高度验证不溢出。 */
    const val DESKTOP = "w1440dp-h900dp-160dpi"
}
