# 椒盐网易云桥（Salt Netease Hook）

面向 **Salt Player / 椒盐音乐 Android 13.0.0 / 13.1.0** 的独立 LSPosed 模块。模块自有 SaltUI 界面负责账号、搜索、曲库和音源，椒盐负责唯一的原生队列、解码与播放核心。

这是非官方模块，不修改或重打包椒盐音乐 APK，也不隶属于椒盐音乐或网易云音乐。

## 适配基线

- 包名：`com.salt.music`
- 旧版：`13.0.0` / `2026122201`（保留原适配）
- 新版：`13.1.0` / `2026122401`（APK SHA-256 `c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46`）
- 新版已完成静态 DEX ABI 核对，实际悬浮入口、播放、歌词和封面待真机验证。
- 模块不限定 CPU 架构；参考宿主安装包为 `arm64-v8a`
- 当前模块版本：`1.0.0-beta.4` (10)

## 功能

- SaltUI 独立 Activity：发现、搜索、音乐库、我的四个主导航。
- 每日推荐、推荐/热门歌单、完整歌单曲目分页，支持超过 1000 首的歌单。
- 歌曲、歌单、歌手、专辑搜索与详情；歌手热门歌曲、歌手专辑和专辑曲目来自真实接口。
- QR 登录、Cookie 登录、搜索历史/建议/热搜；Cookie 使用 Android Keystore 加密保存。
- 创建/删除/收藏/取消收藏歌单、添加/移除歌曲、红心失败回滚。
- 九档请求音质与真实 `level/format/bitrate/expi`；授权失败按档位回退，不伪造高音质。
- 按需 AudioProvider、Range、PFD、完整缓存、single-flight 和账号隔离。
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

以下步骤只描述交付物用途；本次开发没有执行设备操作。

1. 手机已 Root，且 LSPosed 正常运行。
2. 安装最终签名 Release APK。
3. 在 LSPosed 中启用 **椒盐网易云桥**，作用域选择 `com.salt.music`。
4. 按 LSPosed 提示重启，或强制停止椒盐音乐后重新打开。
5. 使用椒盐右下方入口或独立 SaltUI 界面。

覆盖升级必须沿用同一签名证书；不要混用其他构建的签名包。

## 当前未验证边界

- 未连接手机、未执行 ADB、未安装、未操作 LSPosed。
- 未验证真实账号写入、真实听歌记录、BASS、USB、蓝牙、锁屏、宿主封面/歌词显示和帧率。
- 在线歌曲不会自动写入椒盐本地曲库；缓存不是曲库导入。
- 网易云接口、风控、账号权限或资源下架可能导致运行时空态、错误或授权回退。

## 构建

环境：JDK 21、Android SDK 37.2、Build Tools、Gradle 9.9.1。

直接构建两个变体：

```powershell
$env:GRADLE_USER_HOME = "$PWD\.gradle-home"
$env:ANDROID_USER_HOME = "$PWD\.android-home"
.\gradlew.bat :app:assembleDebug :app:assembleRelease
```

签名、zipalign 和证书验证：

```powershell
pwsh -ExecutionPolicy Bypass -File .\build.ps1
```

脚本沿用 `D:\jianyingpojie\.keys\salt-netease.p12`，不会更换已有证书。

最终文件：

- Debug：`SaltNeteaseHook-1.0.0-beta.4-debug.apk`
- Release：`SaltNeteaseHook-1.0.0-beta.4.apk`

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

- 应用 JVM：98 项通过。
- 网络 JVM：32 项通过。
- 合计：130 项通过。
- 详细阶段见 [DEVELOPMENT_PROGRESS.md](DEVELOPMENT_PROGRESS.md)，交接见 [HANDOFF.md](HANDOFF.md)，真机待办见 [DEVICE_TEST_PLAN.md](DEVICE_TEST_PLAN.md)。
- 最终 APK、哈希、签名与本地验收结果见 [BETA_VERIFICATION.md](BETA_VERIFICATION.md)。

第三方说明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
