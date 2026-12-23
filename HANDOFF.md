# SaltNeteaseHook 开发交接

更新时间：2026-12-23（Asia/Shanghai）

## 当前版本与恢复点

- 工作目录：`D:\jianyingpojie\modules\SaltNeteaseHook`
- 当前源码版本：`1.0.0-beta.1` (7)
- 最终恢复标签：`v1.0.0-beta.1`（提交哈希以 `git log -1` 为准）
- 历史基线标签：`pre-p1-v0.5.0`、`p1-v0.6.0`、`p1-complete-v0.6.0`
- 本版本已完成最终提交；后续工作从恢复标签继续。

## 当前进度

- 已完成（本地）：P1、N1/N2、P2/N3、P3A/P3B、P4A/P4B 的源码与本地验证。
- 130 项 JVM 测试通过：应用 98 项，网络 32 项。
- Kotlin/AIDL/Java/Compose 编译通过；Beta Debug/Release APK、Lint、签名、zipalign 与文档已完成。
- 不得将编译成功或 Mock 回执描述为真机、真实账号或宿主输出成功。

## 不可变产品约束

- 一个 APK、模块与椒盐双环境；椒盐是唯一播放核心。
- 正式版不得保留模块 MediaPlayer、独立音频焦点、播放服务或第二套通知。
- SaltUI 3.1.0 是唯一主要 UI 框架；独立 Activity，不把 Compose 注入宿主页面。
- Ktor + OkHttp + kotlinx.serialization + coroutines/StateFlow 直连授权服务，不依赖公共 Node API。
- 不伪造宿主回执、接口能力、播放时长、测试结果或真机结果。

## 并发与恢复策略

- 最多同时运行 1 个子智能体，主代理与子代理合计不超过 2 个并发请求。
- HTTP 429 采用递增等待后单项恢复，禁止批量重试。
- 每轮先检查 `git status` 和本文档，再从未完成项继续；禁止重复开发或清理未提交成果。

## 下一步

1. 后续新工作从 `v1.0.0-beta.1` 恢复并单独记录。
2. 仅在有明确用户授权时进行后续真机验收；当前会话不执行设备操作。

## 最终交付

- Release：`D:\jianyingpojie\SaltNeteaseHook-1.0.0-beta.1.apk`
  - SHA-256：`36ddc12f4955776ee44e52e1099f2effecba87d6903acd0d016bf0fde23b4aaa`
- Debug：`D:\jianyingpojie\SaltNeteaseHook-1.0.0-beta.1-debug.apk`
  - SHA-256：`597e3f3715d132a2fc8470aa9f8fe9f673b5a618bd661398249670a7cabfb86f`
- 验证报告：`BETA_VERIFICATION.md`

## 真机统一延期事项

- 不连接手机、不执行 ADB、不安装、不操作 LSPosed 或真实账号。
- 真实队列/播放、DIRECT、Provider、BASS、USB、锁屏、蓝牙、SaltUI 帧率与宿主封面歌词显示均留待最终统一验收。

详细阶段状态见 `DEVELOPMENT_PROGRESS.md`，构建命令见 `README.md`，真机步骤见 `DEVICE_TEST_PLAN.md`。

## 主要参考项目

- SaltUI、Mei、AndroidLiquidGlass、Android compose-samples：组件、布局、玻璃、手势和转场。
- Mooic、RainMusic：Android 直连、Ktor/Retrofit、Repository、Flow 与账号业务。
- api-enhanced、NeteaseCloudMusicApi：固定历史提交的接口语义，不作运行后端。
- SPW Netease Plugin、ColorOS Live Lyrics Providers：回调隔离、session/generation、歌词身份与最终发布点。
- LocalMusicHelper、SaltPlayerConverter：歌单分页、匹配边界与未匹配解释。
