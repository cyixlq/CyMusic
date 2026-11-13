package top.cyixlq.cymusic.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import top.cyixlq.cymusic.data.repository.PreferenceStringStore

/**
 * 状态栏歌词开关与外观的**进程内唯一状态源**。
 *
 * 背景：设置页（`SettingsScreen`）与「状态栏歌词」二级页（`DesktopLyricSettingsScreen`）
 * 各自持有一个 `SettingsViewModel`。之前两者都直接从偏好读一次作为初值，
 * 二级页改完开关返回上级页时，上级页的 ViewModel 还是旧快照，
 * 「已开启 / 已关闭」这句文案就不会更新（真机反馈的 bug）。
 *
 * 现在两边都订阅这里的 Flow：任何一处修改都会立刻推给所有观察者，
 * 上级页无需重新创建也能看到最新状态。
 */
object DesktopLyricSettings {

    private val store: SettingsStore by lazy { SettingsStore(PreferenceStringStore) }

    private val _enabled: MutableStateFlow<Boolean> by lazy {
        MutableStateFlow(store.desktopLyricEnabled())
    }
    private val _style: MutableStateFlow<DesktopLyricStyle> by lazy {
        MutableStateFlow(store.desktopLyricStyle())
    }

    val enabled: StateFlow<Boolean> get() = _enabled.asStateFlow()
    val style: StateFlow<DesktopLyricStyle> get() = _style.asStateFlow()

    fun setEnabled(value: Boolean) {
        store.putDesktopLyricEnabled(value)
        _enabled.value = value
    }

    fun setStyle(value: DesktopLyricStyle) {
        val constrained = DesktopLyricBounds.constrain(value)
        store.putDesktopLyricStyle(constrained)
        _style.value = constrained
    }
}
