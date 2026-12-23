# 椒盐网易云桥播放诊断

状态：beta.2 调试中记录，2026-12-23。本文不替代最终验收结论。

## 1. 故障基线与安装对应关系

- 真机：Xiaomi 23127PN0CC，Android 17 / API 37 / arm64-v8a。
- 椒盐音乐：13.0.0 / 2026122201，安装包 SHA-256 `e76af7fe5c83c0386963a9f171628db015db0afa84ad3eeef6f3f2fa22e38d43`。
- 录屏故障对应模块：1.0.0-beta.1 / 7，安装包 SHA-256 `36ddc12f4955776ee44e52e1099f2effecba87d6903acd0d016bf0fde23b4aaa`，与 beta.1 Release 交付完全一致。
- 模块签名证书 SHA-256：`4d174df0750f8bcb39bced27f2aac4270b1055b97db958c3cc70dde0808cff5d`。
- 当前 beta.2 Debug 以同证书覆盖安装，未卸载、未清数据、未改变账号内容。

## 2. 原始错误的具体产生位置

“椒盐队列失败：椒盐 13.0.0 队列适配不可用”由 `PlayerController` 展示，底层由 `HostRecoveryController.dispatchWhenReady()` 在队列提交或显式起播索引能力为 false 时产生。

旧 `HostObservationRegistry.capabilities()` 将这两项都绑定到 `versionSupported && contractReady`。因此真实原因位于版本开关或 `RealHost.initializeContract()`，不是普通封面/歌词降级。

## 3. 已确认的根因

### 3.1 JADX 展示别名被误作 DEX 名称

旧实现反射 `m13678`、`m13703`、`m9120`、`m8163`、`f35803` 等名称。真实反编译声明均带有 `renamed from: <Unicode>`；这些 m/f 名称只是 JADX 展示别名，并不存在于 DEX。

结果：

- `initializeContract()` 找不到队列提交方法，触发笼统“队列适配不可用”。
- 队列、播放、媒体会话三个 Hook 全部安装失败。
- 旧代码只打印 `observer unavailable`，吞掉了底层 Throwable。

修复：新增 `Salt1300Contract`，按真实安装 APK 的 Unicode 标识符和完整签名调用，不再使用 JADX 别名。

### 3.2 相似 Unicode 字形不能用于确定字段名

首次修复仍把西里尔字母码点误写为亚美尼亚/其他西里尔码点，真机依次出现 `NoSuchFieldError`。随后通过脚本直接解析真实反编译注释，机器确认：

- 普通/随机队列字段：U+0528、U+0529、U+052A、U+052B。
- 输出单例：U+052D。
- Controller、队列流、当前歌曲、播放状态及其他方法均逐项核验并加入回归测试。

### 3.3 静态 Controller 非空不等于 MusicService 已就绪

宿主 `m13674` 只在初始化完成且请求代次匹配时执行。旧适配在 Activity `onStart` 时静态对象已存在便立即提交，可能被宿主静默丢弃。

修复：

- 独立跟踪 MusicService `onStartCommand/onDestroy`。
- 检查真实 Controller initialized 状态。
- 首次提交前显式请求服务 readiness。
- 使用 25 次、每次 200ms 的有界观察，禁止无限轮询。
- 多个存活 adapter 均接收宿主事件，避免最后一个覆盖前一个。

### 3.4 跨应用组件寻址错误

在宿主进程中使用 `new Intent(hostContext, ModuleClass.class)` 会构造 `com.salt.music/local.salt.netease...`，导致：

- `HandoffService` 系统报 `not found`。
- 新 `BridgeActivity` 也无法从宿主入口打开。

修复：服务、Activity 均使用显式 `setClassName("local.salt.netease", className)`。

### 3.5 在线 IPC 重连中断

E4 证据显示模块进程销毁后，宿主两次 `bind=false`。随后只有模块自身的一条连接，没有宿主重新注册、Manifest 读取或 Provider 调用，因此“提交 50 首”仅停留在模块 UI，媒体会话仍是本地三曲。

正在由独立工作包修复 `HostBridgeConnector`、`RemoteHostAdapter`、`HandoffService` 的重连、死亡处理和有界退避。该项不能由本地探针通过推断为已修复。

## 4. 诊断系统

新增 `PlaybackDiagnostics` 有界事件环，最多 192 条，记录：

- requestId、entryId、时间、阶段耗时、进程、线程和结果。
- MODULE_LOADED、HOST_VERSION_CHECKED、HOST_ADAPTER_INITIALIZED、CAPABILITIES_CHECKED、CONTROLLER_READY。
- PLAY_REQUEST_CREATED、AUDIO_RESOLVED、AUDIO_SOURCE_READY、HOST_SONG_CREATED。
- QUEUE_DISPATCHED、QUEUE_CONFIRMED、CURRENT_SONG_CONFIRMED、PLAYBACK_STARTED、AUDIO_OUTPUT_ACTIVE。

拒绝记录 Cookie、完整 URL、授权响应或音频内容。异常以类型和脱敏短信息保存。Release 不依赖高频诊断轮询。

## 5. 当前仍未解决的问题

- 在线标准/无损/Hi-Res 的授权音源、Manifest、URI 授权和 Provider 读取尚未完成端到端真机闭环。
- 正常顺序下第二 A→C 尚未确认；随机队列中的上一首/下一首动作已执行，但不能替代顺序验收。
- 私人 FM、日推、用户大歌单、后台/锁屏/通知控制、音效、蓝牙、USB 和长稳仍需验证。
- UI 底栏生产修复已完成源码调整，最终点击与拖动仍需最新 APK 真机复核。
- 歌手与专辑详情当前返回 404 空态，不能标记内容加载通过。
- 当前账号显示登录失效，需要用户重新登录后验证会员、私人 FM、日推和喜欢歌单。

## 6. 证据位置

原始日志、APK、签名、反编译资料、Unicode 核验脚本、媒体会话、音频输出和全部截图保存在：

`D:\jianyingpojie\playback-evidence\20261223-144844`

恢复点：`pre-playback-p0-beta1`，工作树恢复快照为同目录 `working-tree-recovery.zip`。
