## 1.0.0-beta.3 — 椒盐 13.1.0 兼容

- 支持精确版本 2026122201 和 2026122401；其他版本不复用混淆符号。
- 统一入口、队列适配、播放观察以及设置页兼容诊断；恢复新版悬浮入口的代码路径。
- 新版改用真实 DEX 队列、媒体会话及输出符号，保持账号授权与数据逻辑不变。
- 增加 APK ABI 静态核验与版本回归测试；真实设备仍需验收。

# 更新记录

## 1.0.0-beta.1

### Added

- 原生完整队列、指定起播、重复条目、请求/账号代次和真实宿主状态回执。
- 宿主恢复、能力开关、跨进程 AIDL 交接、队列 Manifest 与 URI 精确授权。
- Ktor/OkHttp/serialization 独立网络层：QR/Cookie、搜索、歌单、歌词、歌手、专辑和授权音源。
- 按需 AudioProvider、Range、缓存、single-flight、账号隔离与实际音质回显。
- SaltUI 独立 Activity：发现、搜索、音乐库、我的、详情、Sheet、玻璃底栏和共享封面转场。
- LRC/YRC/翻译/罗马音、封面身份缓存、歌单管理 API 与可选真实听歌记录。

### Changed

- 正式版只保留椒盐 DIRECT 与缓存增强，不再创建模块 MediaPlayer、独立音频焦点或播放服务。
- Release 不包含 Debug 演示歌曲/账号；预览数据仅存在 Debug source set。
- 旧模块播放代码保留在 Git 历史中，不再作为正式播放后备。

### Verification

- 应用 JVM：98 项通过。
- 网络 JVM：32 项通过。
- 合计 130 项通过；Debug/Release 构建、Lint、签名和 zipalign 已通过，详见 `BETA_VERIFICATION.md`。
- 真机、真实账号写入、BASS、USB、蓝牙、锁屏和宿主帧率验收尚未执行。
