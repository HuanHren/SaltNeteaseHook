# 椒盐网易云桥（Salt Netease Hook）

面向 **Salt Player / 椒盐音乐 Android 13.0.0 / 13.1.0** 的独立 LSPosed 模块。模块自有 SaltUI 界面负责账号、搜索、曲库和音源，椒盐负责唯一的原生队列、解码与播放核心。

这是非官方模块，不修改或重打包椒盐音乐 APK，也不隶属于椒盐音乐或网易云音乐。

## 适配基线

- 包名：`com.salt.music`
- 旧版：`13.0.0` / `2026122201`（保留原适配）
- 新版：`13.1.0` / `2026122401`（APK SHA-256 `c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46`）
- 新版已核对静态 DEX ABI，并在指定小米真机验证原生侧栏、合成音频、封面与歌词，以及真实音源切后台恢复。范围与局限见 [test.24](docs/reviews/test24-device.md)、[test.25](docs/reviews/test25-handoff.md) 和 [test.26](docs/reviews/test26-background-recovery.md)。
- 模块不限定 CPU 架构；参考宿主安装包为 `arm64-v8a`
- 当前开发版本：`1.0.0-beta.15` (27)，Beta 发行版。

## 功能

- SaltUI 独立 Activity：发现、搜索、音乐库、我的四个主导航。
- 每日推荐、推荐/热门歌单、完整歌单曲目分页，支持超过 1000 首的歌单。
- 歌曲、歌单、歌手、专辑搜索与详情；歌手热门歌曲、歌手专辑和专辑曲目来自真实接口。
- QR 登录、Cookie 登录、搜索历史/建议/热搜；Cookie 使用 Android Keystore 加密保存。
- 创建/删除/收藏/取消收藏歌单、添加/移除歌曲、红心失败回滚。
- 九档请求音质与真实 `level/format/bitrate/expi`；授权失败按档位回退，不伪造高音质。
- 按需 AudioProvider、Range、PFD、完整缓存、single-flight 和账号隔离。
- 精确适配 13.1.0 的真实解码描述符自适应预缓冲，目标 24 秒、最多 16 MiB，授权与当前播放状态不明时停止投机读取。
- 设置中提供原生侧栏入口（仅核验版本、默认优先；确认挂载才隐藏浮动入口）、输出保护（默认关闭、启用需确认）与限时匿名播放文件诊断。
- AIDL 宿主交接：UI 进程保存队列与音源，椒盐读取只读 Manifest 并回传真实状态。
- 共享封面转场、可拖动玻璃底栏、减少动效、主题和玻璃开关。
- LRC/YRC、翻译、罗马音和封面身份缓存。
- 可选真实听歌记录：默认关闭，仅累计宿主回执中的有效播放位置增量。

歌曲能否播放、可用音质和会员内容完全由网易云返回及当前账号权限决定；模块不绕过版权、付费或会员限制。

## 播放边界

正式版只提供两种椒盐原生路径：

1. **椒盐 DIRECT**：把完整候选队列和指定起播位置交给已适配版本的椒盐。HTTP 成功、宿主接收、队列确认与实际播放分别记录。
2. **椒盐增强·缓存**：完整下载并校验音频后交给椒盐原生服务。真实 Provider 在打开/读取时才解析授权，不提前下载整张歌单。

正式版不再创建模块 `MediaPlayer`、独立音频焦点、播放服务或第二套通知。旧实现可从 Git 历史恢复，不是当前 APK 的播放后备。

`play_by_uri` 只保留显式实验/回退入口；它不是完整队列提交成功的证据。

## 安装

以下为用户安装及覆盖更新步骤。Beta 测试包已在指定设备核验；其他设备和安装包可能不同。

1. 手机已 Root，且 LSPosed 正常运行。
2. 安装最终签名 Release APK。
3. 在 LSPosed 中启用 **椒盐网易云桥**，作用域选择 `com.salt.music`。
4. 按 LSPosed 提示重启，或强制停止椒盐音乐后重新打开。
5. 打开椒盐侧栏，核验的 13.1.0 官方安装包会优先使用设置与关于之间的网易云音乐入口；确认挂载后隐藏右下方浮动入口。首次冷配置若迟到，在合法桥接服务注册后尝试一次恢复；仅在尚未操作且无系统音乐输出的新鲜前台 Activity 上允许一次正常界面重建，否则保留浮动入口。若没有成功挂载，保留浮动入口；也可从独立 SaltUI 界面进入 我的 → 连接与诊断 → 原生侧栏入口，切换后重启椒盐。

覆盖升级必须沿用同一签名证书；不要混用其他构建的签名包。

## 当前未验证边界

- 单一指定设备已验证 Beta 测试包的原签名覆盖、侧栏、合成数据原生封面/歌词与短时和五分钟后台场景；实际听感未报告明显断音，但仍观察到非零 AudioTrack 欠载，不代表任意网络、音质或机型完全稳定。
- 未全面验证真实账号写入、真实听歌记录、BASS 解码路径、USB、蓝牙、锁屏、多机型及帧率；各真实曲目的封面/歌词仍受服务和账号权限影响。
- 在线歌曲不会自动写入椒盐本地曲库；缓存不是曲库导入。
- 网易云接口、风控、账号权限或资源下架可能导致运行时空态、错误或授权回退。

## 构建

环境：JDK 21、Android SDK 37.2、Build Tools、Gradle 9.9.1。

### 导航材质：两个兼容产品

- `glass`（Android 12 / API 31+）是现代设备版本，使用 Glasmio 0.1.7 公开的低层渲染 API。Android 13 / API 33+ 启用真实 AGSL 折射及模糊，Android 12 仅可模糊。关闭玻璃开关、软件渲染或宽屏导航时不会加载活动折射层。减动画设置会停止选中动画，不撤销用户明确选择的材质。
- `legacy`（Android 7 / API 24+，版本名后缀 `-compat`）保留同样的图标布局、操作及数据，只使用清晰的不透明背景，完全不依赖 API31+ 的 Glasmio 类。它不是液态折射。
- 两个产品的 applicationId 相同，版本码均 27；不能并排安装，使用**同一原签名**后可覆盖更新并保留数据。主推荐现代设备安装 glass，旧设备安装 legacy。

直接构建与运行两者的测试：

```powershell
$env:GRADLE_USER_HOME = "$PWD\.gradle-home"
$env:ANDROID_USER_HOME = "$PWD\.android-home"
.\gradlew.bat :app:assembleGlassDebug :app:assembleGlassRelease :app:testGlassDebugUnitTest
.\gradlew.bat :app:assembleLegacyDebug :app:assembleLegacyRelease :app:testLegacyDebugUnitTest :ncmapi:testDebugUnitTest
```

分别生成 `app/build/outputs/apk/glass/release/app-glass-release-unsigned.apk`、
`app/build/outputs/apk/legacy/release/app-legacy-release-unsigned.apk`。二者原始 Release APK 均未签名，
不能直接覆盖安装。Paparazzi 随对应的 flavor unit test 运行，报告按 variant 分开。

正式签名、16KB zipalign 和证书验证（原签名缺失会失败，不会临时换密钥）：

```powershell
pwsh -ExecutionPolicy Bypass -File .\build.ps1 -Flavor glass
pwsh -ExecutionPolicy Bypass -File .\build.ps1 -Flavor legacy
```

签名脚本应沿用现有盐桥 keystore，最终文件名分别为
`SaltNeteaseHook-1.0.0-beta.15.apk` 与 `SaltNeteaseHook-1.0.0-beta.15-compat.apk`，
以及对应 `-debug.apk`；签名前仍须核对原证书。

## 源码结构

- `ncmapi/`：独立 Ktor/OkHttp 网络、协议、会话、账号与业务 API。
- `audio/`：授权、Range、Provider、缓存、过期与 single-flight。
- `playback/`：不可变队列、entryId、请求/回执与协调状态机。
- `handoff/`：UID 校验、AIDL、Manifest Provider、URI 授权与宿主桥。
- `host/`：椒盐 13.0.0 / 13.1.0 版本化适配、Song 映射与真实状态观察。
- `metadata/`：封面身份、LRC/YRC/翻译/罗马音与缓存。
- `ui/`：独立 Activity、SaltUI、ViewModel、Repository 和单向状态。
- `PlayerController.java`：原生 DIRECT/缓存协调，不含模块播放器。

## 验证

- 应用 JVM：玻璃版 393 项、兼容版 393 项通过。
- 网络 JVM：90 项通过。
- 合计：876 项通过，零失败。
- 详细阶段见 [DEVELOPMENT_PROGRESS.md](DEVELOPMENT_PROGRESS.md)，交接见 [HANDOFF.md](HANDOFF.md)，真机待办见 [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md)。
- 历史构建的验收记录见 [BETA_VERIFICATION.md](BETA_VERIFICATION.md)。

第三方说明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
