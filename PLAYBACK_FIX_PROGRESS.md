# 播放专项修复进度

更新时间：2026-12-23 18:49（Asia/Shanghai）

## 当前阶段

- 18:12 暂停播放专项。后续按用户要求仅恢复登录排查、修复、构建与真机安装。18:37 扫码登录成功，18:49 双入口 Debug 版覆盖安装后会话保留，详见 DEVICE_VERIFICATION.md。
- 已完成真实 DEX 名称、跨应用组件寻址、Unicode 码点、MusicService readiness、IPC重连、底栏布局/点击/拖动、搜索类型映射的首轮修复。
- 官方网页账号登录尚待用户完成验证。在线授权音源、Release 最终构建和完整验收仍未完成。
- Paparazzi、ByteBuddy、SaltColors、其他非核心动画工作继续暂停。
- 团队协作任务 task-1/task-2/task-3 已完成；后续恢复仍需限制主代理+两个子智能体并发，真机操作串行。

## 已确认事实

- Git 基线：`c1d59903d39d0833e157595169e7641460c9f657` / `v1.0.0-beta.1`；工作区原本已有大量 beta.2 未提交修改，未回滚、未覆盖。
- 恢复标签：`pre-playback-p0-beta1` 指向上述 beta.1 提交；工作树恢复快照与 tracked diff 已保存到 `D:\jianyingpojie\playback-evidence\20261223-144844`。
- 设备：Xiaomi 23127PN0CC，Android 17 / API 37 / arm64-v8a，ADB 序列号 `a7e54c92`，已授权。
- 宿主：`com.salt.music` 13.0.0 / 2026122201。
- 真机模块：`local.salt.netease` 1.0.0-beta.1 / 7，安装包 SHA-256 `36ddc12f4955776ee44e52e1099f2effecba87d6903acd0d016bf0fde23b4aaa`，与 beta.1 Release 交付完全一致。
- 当前源码已标为 1.0.0-beta.2 / 8，但尚未构建安装，不能将其行为与录屏故障混同。
- 原始 Logcat 已在任何清空前保存（约 19 MB）。
- `HostRecoveryController.dispatchWhenReady()` 在 queue submission 或 explicit start index 任一能力为 false 时产生笼统错误“椒盐 13.0.0 队列适配不可用”，并丢弃具体 `contractError`。
- `SaltPlayer1300Adapter.RealHost.initializeContract()` 永久缓存第一次反射失败；目前只检查 Controller、Song 和 `m13678`，错误细节未进入播放回执。
- 原始 Logcat 同时发现 beta.1 独立 UI 多次因 Compose `sharedBounds$default` 的 `NoSuchMethodError` 崩溃；这与宿主队列错误分开记录。
- 普通 ADB 无权限读取 `/data/adb/lspd/log`；root 仅用于只读复制 LSPosed 日志，用途是获取 XposedBridge 原始异常。

## 已排除原因

- 不是“手机运行了未知/更新模块”：录屏故障版本已精确匹配 beta.1 Release。
- 不是宿主版本号不匹配：真机确为适配目标 13.0.0 / 2026122201。
- 不把 130 项 JVM 测试通过视为真实播放成功。

## 当前故障

- 原“椒盐 13.0.0 队列适配不可用”已修复：beta.1 将 JADX 展示别名误作真实 DEX 名称，导致队列提交契约及三个观察 Hook 全部失败。
- 首轮真机又确认并修复：跨应用组件寻址、Unicode 码点、MusicService 未就绪时过早提交三个独立阻断。
- 当前继续 E2/E3/E10：验证上下首、重复 entryId、快切、宿主重启和网易云授权音源；真实听感仍需用户最终确认。

## 已修改文件

- 新增 `PLAYBACK_FIX_PROGRESS.md`、`host/Salt1300Contract.java` 及对应测试。
- 播放专项修改：`SaltNeteaseHook.java`、`HostUi.java`、`HostRecoveryController.java`、`HostObservationRegistry.java`、`SaltPlayer1300Adapter.java`、`Salt1300HostStateReader.java`、`HostBridgeConnector.java`、`HandoffContract.java`、Debug `LocalQueueProbe.java`、`build.ps1`。
- 工作区其他既有修改详见恢复快照和 `git-status.txt`，不是本专项新增。

## 最近一次真机测试结果

- 【真机已验证通过】beta.2 Debug 原签名覆盖安装成功，versionCode 8；模块 UI 可启动，宿主 HandoffService `bind requested=true`。
- 【真机已验证通过】真实服务 readiness 从 `service=false initialized=false` 转为 `true/true` 后提交，宿主队列 `count=3 matches=true`，收到 `DISPATCHED`、`HOST_ACCEPTED`、`QUEUE_CONFIRMED`、`PLAYING`。
- 【真机已验证通过】媒体会话：本地 B / 本地实验 / P1，queue size=3，state=PLAYING；AudioPlaybackConfiguration 为 `com.salt.music` MediaPlayer `state:started`，22050 Hz，证明原生输出活跃。
- 【需要人工确认】用户实际听感、蓝牙/USB 与音效主观结果。
- 尚未安装最终 Release；网易云在线授权音源尚未验收。
- 全量 JVM：114 项中 109 通过，5 个失败全部来自暂停的 Paparazzi；host/playback/ncmapi 专项回归退出码 0。

## 下一步工作

1. 保存 LSPosed modules/verbose 日志并反查 XposedBridge 异常。
2. 启动 beta.1 宿主，通过推荐→私人 FM 点击歌曲，保存带时间戳的 UI、Logcat 和宿主状态。
3. 根据具体失败分支拆分能力诊断、补充异常原因并修复。
4. 先验证本地单曲/三曲，再验证网易云授权音源。

## 当前 Git 提交

- HEAD：`c1d59903d39d0833e157595169e7641460c9f657`（工作树含既有未提交修改）。
- 本专项尚未创建新提交。
