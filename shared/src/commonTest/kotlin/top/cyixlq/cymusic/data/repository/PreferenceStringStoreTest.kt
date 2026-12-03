package top.cyixlq.cymusic.data.repository

import kotlin.test.Test
import kotlin.test.assertEquals
import top.cyixlq.cymusic.playback.PlaybackSnapshot
import top.cyixlq.cymusic.playback.PlaybackSnapshotStore

/**
 * `PreferenceStringStore` 是纯装饰器，每个方法都必须手动转发给 delegate。
 *
 * 这里守的是**静默退化**：漏一个方法的转发不会编译失败，也不会让常规测试变红——
 * 它会掉回 `StringStore` 的接口默认实现。`putStringSync` 默认就退化成异步的 `putString`，
 * 于是「服务销毁时同步落盘」这条语义在 Android 上失效，而所有单测照绿
 * （实测发生过：`SharedPreferencesStringStore` 里的 `commit()` 成了死代码）。
 *
 * 用计数的 fake 区分「走了哪个方法」，而不是只断言值写进去了——两种路径值都会写进去。
 */
private class SyncCountingStore : StringStore {
    val map = HashMap<String, String>()
    var syncWrites = 0
        private set
    var asyncWrites = 0
        private set

    override fun getString(key: String): String? = map[key]

    override fun putString(key: String, value: String) {
        asyncWrites++
        map[key] = value
    }

    override fun putStringSync(key: String, value: String) {
        syncWrites++
        map[key] = value
    }
}

class PreferenceStringStoreTest {

    @Test
    fun putStringSyncForwardsToDelegateSyncWrite() {
        val delegate = SyncCountingStore()
        PreferenceStringStore.install(delegate)

        PreferenceStringStore.putStringSync("playback_snapshot_v2", "{}")

        assertEquals(1, delegate.syncWrites, "必须走 delegate 的同步写，不能退化成 putString")
        assertEquals(0, delegate.asyncWrites, "同步写不能落到异步路径上")
        assertEquals("{}", delegate.map["playback_snapshot_v2"])
    }

    @Test
    fun putStringStillForwardsToAsyncWrite() {
        val delegate = SyncCountingStore()
        PreferenceStringStore.install(delegate)

        PreferenceStringStore.putString("list_cache", "{}")

        assertEquals(1, delegate.asyncWrites, "常规偏好仍走异步写")
        assertEquals(0, delegate.syncWrites)
    }

    /**
     * `PlaybackSnapshotStore.write` 必须经同步路径。
     *
     * 单独断言这一层：即便 `PreferenceStringStore` 转发对了，store 里调错方法一样会退化成异步。
     */
    @Test
    fun snapshotStoreWritesSynchronously() {
        val delegate = SyncCountingStore()
        PreferenceStringStore.install(delegate)
        val snapshots = PlaybackSnapshotStore(PreferenceStringStore)

        snapshots.write(PlaybackSnapshot(currentIndex = 1))

        assertEquals(1, delegate.syncWrites, "快照写盘必须同步")
        assertEquals(0, delegate.asyncWrites)
    }
}
