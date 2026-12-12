---
id: runtime-source-plugin
title: QuickJS 音源插件运行时
category: runtime
tags: [quickjs, lx-music, source-engine, javascript]
sources:
  - AGENTS.md#音源插件注意事项
updated: 2026-12-12
status: current
---

# QuickJS 音源插件运行时

## 引擎与线程模型

引擎为 `io.github.dokar3:quickjs-kt`（KMP，自带 Android/Windows/macOS/Linux 原生库）。
`evaluate` 是 suspend 函数，而调用方（`MusicPlayerService` / `DownloadWorker`）是阻塞式；
`SourceEngine` 内部用专用单线程调度器承载全部 JS 操作，阻塞式入口靠 `CountDownLatch` /
`Future.get` 做**有界等待**，对外仍暴露阻塞式接口。

**不要改回 `runBlocking(jsDispatcher)`**：`ExecutorCoroutineDispatcher` 的 `isDispatchNeeded`
恒为 true，在 JS 线程上会把自己投递回同一队列再阻塞等待，造成死锁。

## JS ↔ Kotlin 边界

**JS 函数对象不能转成 Kotlin 类型**（`evaluate<JsFunction>` 会抛 `No such type converter`）。
Java 调 JS 必须先挂到 `globalThis`，再 `evaluate` 调用。

## 插件加载

插件 `app/src/main/res/raw/lx_music_source_fish.js` 由 `SourceEngine` 经 `R.raw` 静态引用加载
（M0 探针 `LxSourceProbeTest` 仍用 `getIdentifier` 动态查找）。`res/raw/keep.xml` 的
`tools:keep` 声明是必需的，删掉会导致 release 包缺插件。

`app/build.gradle.kts` 中的 `verifyReleasePlugin` 任务会在 `assembleRelease` 后检查 APK 内插件字节
与源文件一致，缺失则构建失败。

quickjs-kt 不自带 `console`（旧 wrapper 用 `js.setConsole`），须由 `SourceEngine.registerNatives`
用 `define` DSL 补上；预加载脚本结尾（位于 `lx_setup` 函数体内）会调 `console.log('Preload finished.')`，
缺了它整段 `lx_setup` 抛 `ReferenceError`，永远收不到 `init` 回调。另外必须先执行预加载脚本
再执行插件源码，顺序同样不能反。

## 六个原生函数

`__lx_native_call__` 加 `utils_str2b64`、`utils_b642buf`、`utils_str2md5`、`utils_aes_encrypt`、
`utils_rsa_encrypt`、`set_timeout`，**一个都不能少**。
预加载脚本开头会遍历并 `delete` 这些名字，缺任一个都会在 `lx_setup` 阶段抛
`undefined is not a function`，表现为插件永远不 `init`、`musicUrl` 一直超时
（曾因此被误判成服务端 `block ip`）。

- `utils_str2md5` 必须**先做 URL 解码**再求 MD5；`utils_b642buf` 返回 Java **有符号** byte（-128..127）。

## 回包与异常

- 插件脚本求值异常时要回调 `__run_error__` 并把状态置为已初始化，否则后续 `request` 会永久等待。
- 插件请求带自己的 `Accept-Encoding: gzip` 时 OkHttp 不会透明解压，`SourceHttp` 会补解压。
- 插件回包的 `result.data` 可能是 URL 字符串，也可能是 `{url: ...}` 对象，`LxResponse` 两种都支持。

---

相关条目：[模块划分](../architecture/overview.md) · [播放链路](../architecture/playback.md)

约束见 [`AGENTS.md#音源插件注意事项`](../../../AGENTS.md#音源插件注意事项)。
