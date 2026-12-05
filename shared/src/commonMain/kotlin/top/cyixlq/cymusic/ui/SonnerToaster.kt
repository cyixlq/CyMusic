package top.cyixlq.cymusic.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.dokar.sonner.Toaster as SonnerToasterUi
import com.dokar.sonner.ToasterState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/**
 * 提示的进程级作用域。
 *
 * **不能**用 `rememberCoroutineScope()`：它随组合销毁而取消。虽然本批之后没有 ViewModel
 * 再持有 [Toaster]，但 `showRes` 的解析（`getString` 首次读 `.cvr` 要走 IO）是一次
 * 挂起调用，恰好在转屏 / 窗口重建的那一帧发起时，组合作用域会把它连解析一起取消，
 * 提示静默消失。进程级作用域没有这个问题。
 *
 * 顶层 `lazy` 保证整个进程只建一次；`SupervisorJob` 保证一次失败的解析
 * 不会连坐取消后续的提示。
 */
private val toasterScope: CoroutineScope by lazy {
    CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}

/**
 * 壳层持有的 Sonner 状态，给 [SonnerToasterSurface] 渲染用。
 *
 * 拆成「Provider / Surface」两半的原因见 [SonnerToasterProvider]。
 */
val LocalSonnerToasterState = staticCompositionLocalOf<ToasterState?> { null }

/**
 * 提示宿主的**提供者**：只铺 `LocalToaster` 与 `LocalSonnerToasterState`，不画任何东西。
 *
 * 必须包在 `AppNav` 的**根部**（`NavDisplay` 的祖先），否则页面里的
 * `LocalToaster.current` 读到的是 [NoopToaster]，提示全部静默——这正是 Task 4 的
 * review 指出的问题：观察方与 provider 必须处在同一条祖先链上。
 *
 * 渲染面**不在**这里（见 [SonnerToasterSurface]）：`NavigationSuiteScaffold` 会把内容区
 * 收缩到导航栏之上，provider 若直接画提示，提示会落在窗口底部、压住底部导航栏。
 * 所以提供与绘制必须分居两处：提供在根部，绘制在收缩后的内容区里。
 */
@Composable
fun SonnerToasterProvider(content: @Composable () -> Unit) {
    val state = remember { ToasterState(toasterScope) }
    val toaster = remember(state) { SonnerBackedToaster(state) }
    CompositionLocalProvider(
        LocalToaster provides toaster,
        LocalSonnerToasterState provides state,
    ) {
        content()
    }
}

/**
 * 提示的**渲染面**：画在 `NavigationSuiteScaffold` 的内容 `Box` 里，与全局播放卡片同层。
 *
 * 放在内容区而不是壳层外层，提示才不会盖住左侧导航 rail / 底部导航栏。
 * 调用点把它排在 `PlayerCard` **之后**，因此提示浮在卡片上方——卡片常驻、
 * 提示瞬时，瞬时元素压住常驻元素在视觉上更合理。
 *
 * 底部要由调用方留出卡片高度（`Modifier.padding(bottom = ...)`），否则提示会压在卡片上。
 */
@Composable
fun SonnerToasterSurface(modifier: Modifier = Modifier) {
    val state = LocalSonnerToasterState.current ?: return
    SonnerToasterUi(
        state = state,
        modifier = modifier,
        alignment = Alignment.BottomCenter,
    )
}

/**
 * 项目 [Toaster] 契约的 Sonner 实现。
 *
 * `com.dokar.sonner.Toaster` 是同名的 composable，本文件里必须用别名导入
 * （`SonnerToasterUi`）——否则匿名对象与 composable 调用会解析到错误的类型。
 */
private class SonnerBackedToaster(
    private val state: ToasterState,
) : Toaster {

    /**
     * Sonner 的 toast id。
     *
     * **必须显式传**：`state.show(message)` 的默认 id 是 `currentNanoTime()`，
     * 而 Sonner 对相同 id 的行为是**更新**而不是新增。两条文案相同的提示
     * （例如连点两次导入失败）若恰好拿到同一个时间戳，就只会显示一条。
     * 自增计数器从根上避免撞号，也保证了「N 条消息就是 N 条 toast」。
     */
    private var nextToastId = 0L

    override fun show(message: String) {
        state.show(message = message, id = ++nextToastId)
    }

    override fun showRes(res: StringResource, vararg args: Any) {
        // `getString` 是挂起函数，`Toaster` 是同步契约，所以先起协程解析再展示。
        // 作用域是进程级的：转屏不会把这次解析取消掉。
        toasterScope.launch { show(getString(res, *args)) }
    }
}
