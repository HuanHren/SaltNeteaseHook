# 椒盐音乐 13.1.0 兼容修复

## 基线

- 目标分支：`fix/lyrics-artwork-ui`，起点 `239c33b3600430d5319590e1716ac9de4bb0298b`。
- 用户提供的 13.1.0 官方 arm64 APK，Manifest `com.salt.music` / `2026122401`，SHA-256 `c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46`。
- 原版模块 13.0.0 (`2026122201`) 版本门禁拒绝新版，引起悬浮入口整个初始化被跳过。主 Activity 的三个生命周期方法、MusicService 的生命周期方法、Song 的 32 参数构造顺序，以及队列提交入口在新版仍存在。

## 新版 ABI 依据

| 作用 | 13.0.0 | 13.1.0 |
| --- | --- | --- |
| 队列管理器 | `uk3` | `ao3` |
| 队列状态 | `gl3` | `mo3` |
| 队列项 | `xk3` | `do3` |
| 队列模式枚举 | `ck3` | `in3` |
| 媒体会话 | `sf2` | `ri2` |
| 音频输出 | `vh4` | `ml4` |
| 媒体状态枚举 | `yf2` | `xi2` |
| 播放模式枚举 | `xs2` | `zv2` |
| 播放发布（布尔参数） | U+088E | U+088D |
| 媒体会话发布 | U+079E | U+0863 |
| 输出实际活动状态 | U+0793 | U+0792 |
| 媒体快照参数类 | U+0D32 | U+0A8F |

`ao3` 的 `U+058F()` 构造并发布 `mo3` 状态；`MusicController.U+088D(boolean)` 更新 `U+0870` playing flow；`ri2.U+0863(PlaybackStateCompat)` 转发真实会话状态；`ml4.U+0792()` 检查 MediaPlayer/BASS 等输出状态。由 DEX 指令和类型确认，不依赖 JADX 显示别名。`Song` 构造参数和 `getId/getPath/getTitle/getArtist/getAlbum/getDuration/getSize/getBitrate` 的字段含义未改变。同时新 APK 的 MusicService 仍包含 play_or_pause、next、previous、play_by_uri 和 extra_uri 字符串。模式枚举按真实 `Enum.name()` 取值而不是混淆字段名。

## 验收

- `python -m pip install androguard==4.1.4`（独立测试环境即可）。
- `python tools/verify_salt_1310_apk.py /path/to/13.1.0.apk`（85 项宿主静态检查，APK 指纹单独校验；不执行宿主代码、不获取网络歌曲）。
- `./gradlew :app:testDebugUnitTest :ncmapi:testDebugUnitTest :app:assembleDebug :app:assembleRelease`。
- 真机使用原签名 Release 覆盖模块自身，保持旧数据；LSPosed 中仅使用已授权的作用域 `com.salt.music`，强制停止再启动椒盐。确认入口出现、打开模块界面，设置页显示 13.1.0。用自己拥有的普通本地测试音频验证队列（指定首项/中间起播、下一首、上一首、暂停、随机、循环、重进页面；核对真实回执）。再验证合法账号可播放歌曲的歌词/封面；网络失败不伪造播放成功。未完成真机前不能声明完整运行兼容。13.0.0 保留原签名与 profile，仍需回归；未知版本必须拒绝使用混淆 ABI。
