package top.cyixlq.cymusic.desktop.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.update.FALLBACK_GROUP_URL

/**
 * 桌面端 「打开更新链接」的兜底行为。
 *
 * 契约（见 `AppNavPlatformHooks`）：**不抛异常**，返回 `false` 表示没送走。
 * 桌面端最容易出问题的是无桌面环境（CI / 远程 shell / 部分 Linux）：那里
 * `Desktop.isDesktopSupported()` 与 `Desktop.getDesktop()` 本身就可能抛
 * `HeadlessException`，不能让它冒到调用方（更新弹框的回调里）。
 *
 * 这里不真的启动浏览器——只断言「无论环境如何都不会抛」。
 * 实际跳转需要真机手动验证（见 `desktopHooksOpenFailureIsSilent` 的说明）。
 */
class DesktopAppNavPlatformHooksTest {

    /**
     * 关键事实：**不能用「`browse` 有没有抛异常」判断是否真的打开了**。
     *
     * `Desktop.browse` 把 URI 交给系统 shell 就返回；Windows 上即使没有注册的
     * 处理程序也不会抛异常（实测 `cymusic-invalid-scheme://never` 返回 true）。
     * 因此 [DesktopAppNavPlatformHooks.openUpdateUrl] 的语义只能是
     * 「是否成功交给系统」，而不是「用户是否真的看到了页面」。
     *
     * 这条测试锁住该语义：不抛、有确定返回值。真正的跳转需要真机手动验证。
     */
    @Test
    fun handoffToSystemDoesNotThrow() {
        val hooks = DesktopAppNavPlatformHooks()
        // 只要不抛异常即满足契约；返回值取决于系统是否接受这次 handoff。
        hooks.openUpdateUrl("cymusic-invalid-scheme://never")
    }

    @Test
    fun invalidUrlDoesNotCrash() {
        val hooks = DesktopAppNavPlatformHooks()
        // 非法 URI 会让 URI() 构造抛异常，必须被吞掉返回 false。
        assertFalse(
            "非法 URI 应返回 false 而不是抛异常",
            hooks.openUpdateUrl("http://例子 .com/空格 路径"),
        )
    }

    @Test
    fun fallbackUrlIsTheSharedQqGroupLink() {
        // 各端必须用同一个兜底链接——它是共享常量，桌面端不应另写一份。
        assertTrue(
            "兜底链接应指向 QQ 加群页",
            FALLBACK_GROUP_URL.startsWith("https://qm.qq.com/"),
        )
        assertTrue(
            "兜底链接应与共享常量一致（群 key 不变）",
            FALLBACK_GROUP_URL.contains("Z4uCKJfvWYo1wACu66KXL3Ephw3fI-sI"),
        )
    }
}
