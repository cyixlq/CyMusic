package top.cyixlq.cymusic.platform

import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.platform.kg.KgPlatformApi
import top.cyixlq.cymusic.platform.kw.KwPlatformApi
import top.cyixlq.cymusic.platform.mg.MgPlatformApi
import top.cyixlq.cymusic.platform.tx.TxPlatformApi
import top.cyixlq.cymusic.platform.wy.WyPlatformApi

/**
 * 平台注册表（M1–M12：五个平台全部接入）。
 *
 * 新增平台只需实现 [PlatformApi] 并在此注册，页面代码不需要改动（R2 验收 4）。
 * 各实现在构造时都不建立连接，因此可以直接创建。
 */
object PlatformRegistry {

    private val apis: Map<Platform, PlatformApi> = mapOf(
        Platform.KW to KwPlatformApi(),
        Platform.KG to KgPlatformApi(),
        Platform.TX to TxPlatformApi(),
        Platform.WY to WyPlatformApi(),
        Platform.MG to MgPlatformApi(),
    )

    fun find(platform: Platform): PlatformApi? = apis[platform]

    /** 当前已实现的全部平台，供能力矩阵与数据层使用。 */
    fun available(): List<Platform> = Platform.entries.filter { it in apis }

    /**
     * 可在设置页切换的音源（Q5）。
     *
     * 五个平台的数据层（歌单/榜单/搜索/歌词/评论）与 `musicUrl` 均可用：
     * 内置插件 fish_music v1.9.0 直连各平台，`wy` / `mg` 不再像旧「独家音源 v7」
     * 私有后端那样稳定返回 `get music url failed`（2026-11-16 真机实测可起播）。
     * 若某平台日后再次无法解析地址，把它从本列表移除即可，`playableOrFallback`
     * 会把历史设置回退到酷我。
     */
    val playable: List<Platform> = listOf(Platform.KW, Platform.KG, Platform.TX, Platform.WY, Platform.MG)

    /** 把任意来源的平台值收敛到可播放集合；不可播放时回退到酷我。 */
    fun playableOrFallback(platform: Platform?): Platform =
        platform?.takeIf { it in playable } ?: Platform.KW
}
