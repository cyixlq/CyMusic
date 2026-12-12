package top.cyixlq.cymusic.desktop.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 托盘菜单「点外面关闭」的第二层兜底 —— 系统级按键状态轮询。
 *
 * [OutsideClickDismiss] 只收得到**派发进本 JVM** 的鼠标事件，点桌面或别的程序时
 * 根本不进本进程，那一层是空的。真正兜住这种情况的是 [GlobalMouseClickWatcher]，
 * 而它完全依赖 [NativeMouseState] 在当前平台上能不能拿到「有没有键被按住」。
 *
 * 所以这里的断言不是在测按键本身（没人按着键跑测试），而是在测：
 *
 * 1. 平台支持位与实际实现一致 —— 否则 [GlobalMouseClickWatcher.start] 会静默 return，
 *    表现为「macOS 上点空白处菜单不关」，且日志里一个字都没有。
 * 2. 原生调用真的通 —— 符号解析失败、返回类型对不上（C `bool` 只有 1 字节）都会
 *    在这里抛出来，而不是等到用户点菜单时才炸。
 */
class NativeMouseStateTest {

    @Test
    fun platformSupportMatchesImplementation() {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val shouldSupport = os.contains("win") || os.contains("mac")
        if (!shouldSupport) {
            // Linux 没有免权限的等价接口，按设计退化为 false。
            assertFalse(
                "非 Windows/macOS 平台不该声称支持原生按键状态",
                NativeMouseState.supported,
            )
            return
        }
        assertTrue(
            "当前平台（${System.getProperty("os.name")}）必须支持，否则托盘菜单点外面关不掉",
            NativeMouseState.supported,
        )
    }

    @Test
    fun anyButtonDownDoesNotThrow() {
        assumeTrue(
            "本平台没有原生实现，调用只会拿到恒 false，测不到东西",
            NativeMouseState.supported,
        )
        // 空闲状态下没人按着键，恒 false 是正常值；关键是不抛异常 ——
        // 符号缺失、JNA 返回类型与 C 签名不符都会在这里暴露。
        assertFalse("没有按键被按下时应返回 false", NativeMouseState.anyButtonDown())
    }
}
