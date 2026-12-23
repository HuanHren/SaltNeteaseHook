# P1 原生完整队列 · 实现与验证记录

日期：2026-12-22（Asia/Shanghai）

## 1. 版本与恢复基线

- P0/P1 起始源码：SaltNeteaseHook v0.5.0 (5)。
- 基线提交：`ba798a084b846da6fe09419fc7efe02518ee710e`。
- 基线标签：`pre-p1-v0.5.0`。
- 当前实现：v0.6.0 (6)，包名 `local.salt.netease`。
- 目标宿主：Salt Player 13.0.0，versionCode `2026122201`，包名 `com.salt.music`。
- 基线只包含源码和非敏感配置；构建缓存、APK、签名材料、日志和本地密钥均排除。

## 2. 已实现内容

- `playback/`：独立 entryId、QueueSnapshot、PlaybackRequest/Receipt、QueueCoordinator、
  QueueAudioResolver、HostCapabilities 和完整交接状态。
- `host/`：Salt Player 13.0.0 私有适配、32 参数 Song 映射、真实队列与播放状态读取。
- 默认使用 `m13678(MusicController,List,index,0,0,16)` 显式提交完整候选队列和起播位置，
  不再通过 `singletonList` 或循环单曲模拟整单。
- 重复 songId 使用不同 entryId 和宿主 Song.id；过滤受限项后重新定位起播条目。
- 相同请求去重；旧请求、旧 revision、旧 sequence 和旧 accountEpoch 的结果被丢弃。
- 仅在未派发阶段允许取消；新请求、停止和切号使旧结果失效。
- 队列确认读取 `MusicController.f35803` 的原子快照；普通/随机队列分别读取对应列表和 index。
- 播放确认要求队列匹配、当前 entryId 匹配、宿主已发布 Song 匹配、控制器 playing 和输出 active。
- DIRECT 与缓存模式不再自动回退模块 MediaPlayer；显式旧模块模式仍保留用于回归对照。
- 大型歌单超过 50 个未解析条目时明确失败并等待 P2 按需交付，不整单预取或静默截断。
- `src/debug` 提供本地三曲实验；`src/release` 不显示实验入口。

## 3. 本地自动化验证

执行：

```powershell
$env:GRADLE_USER_HOME = 'D:\jianyingpojie\modules\SaltNeteaseHook\.gradle-home'
$env:GRADLE_RO_DEP_CACHE = 'D:\Dev\Gradle\caches'
$env:ANDROID_USER_HOME = 'D:\jianyingpojie\modules\SaltNeteaseHook\.android-home'
& 'D:\Dev\Gradle\wrapper\dists\gradle-9.9.1-bin\dol8b552jwt4yhd7ihm3iahwb\gradle-9.9.1\bin\gradle.bat' `
  :app:testDebugUnitTest :app:assembleRelease :app:assembleDebug `
  --offline --no-watch-fs -I '.gradle-home\local-repo.init.gradle' --stacktrace
```

结果：`BUILD SUCCESSFUL`，**32 项单元测试全部通过**。

覆盖：

- A/B/C 从 B 起播并一次提交三项。
- A/B/A/C 从第二个 A 起播，entryId 不重复。
- 快速 Q1/Q2、旧准备任务和旧回执不能覆盖 Q2。
- 空队列、单曲、非法起播位置、首曲不可用、全部不可用、重复点击、取消、账号代次变化。
- 队列确认前 Playing 被暂缓、乱序 sequence 被丢弃、Timeout 可恢复、宿主失败可见。
- 大队列不触发整单音源解析。
- 32 参数宿主 Song 映射、重复宿主身份和本地 URI。

这些结果属于 JVM/FakeHost 自动化验证，**不是椒盐真机播放验证**。

## 4. 构建与签名

两种 APK 均为 v0.6.0 (6)、包名 `local.salt.netease`，使用既有开发证书：

- 证书 SHA-256：`4d174df0750f8bcb39bced27f2aac4270b1055b97db958c3cc70dde0808cff5d`
- v2/v3 签名验证通过，zipalign 检查通过。

| 产物 | 大小 | SHA-256 |
|---|---:|---|
| `D:\jianyingpojie\SaltNeteaseHook-0.6.0-p1.apk` | 935,237 B | `77801c837439bf3bbda76c397cf73122c5fa89acec8eb7371e7dc68f9b569e92` |
| `D:\jianyingpojie\SaltNeteaseHook-0.6.0-p1-debug.apk` | 1,263,180 B | `b0fc3321bc8d7f7662b0a670928f75f886f232893d51a617d035beb98c80c4be` |

Debug 包含本地实验按钮；Release 不显示实验按钮。没有执行安装、卸载、发布或远端推送。

## 5. 静态宿主事实与未确认项

已由 13.0.0 反编译资料确认：

- `m13671` 在 `keep_current_queue=true` 分支不使用传入的完整列表；false 分支经 `m13678` 使用列表。
- `m13678` 的 index 是 normalQueue 的零基位置，最后参数是 Kotlin 默认参数位掩码；`16` 不强制随机。
- `gl3` 包含 normalQueue/normalIndex 和 randomQueue/randomIndex；队列项通过 `xk3.f25739` 关联 Song。
- `m13678` 返回只是调度；`uk3.m9120` 之后才发布新的队列快照。

仍未真机确认：

- 本适配器调用 `m13678` 的全部副作用、两种 keep-current-queue 设置和随机模式行为。
- 三曲和重复曲是否真实出声、原生上下首、暂停恢复、指定歌曲、循环和拖动。
- DIRECT、完整缓存、BASS、音效、USB 独占、锁屏和蓝牙耳机。
- 本地原生统一的 buffering/completed 语义；当前不会仅凭 isPlaying=false 推断完成。

## 6. 最少真机验证步骤

1. 备份个人数据，由用户自行覆盖安装 `SaltNeteaseHook-0.6.0-p1-debug.apk`，确认 LSPosed 作用域后重启椒盐。
2. 将三首有权使用的本地音频放到：
   `/storage/emulated/0/Android/data/com.salt.music/files/queue-probe/`，文件名固定为 `A.mp3`、`B.mp3`、`C.mp3`。
3. 打开网易云面板，点击 **E1 三曲**：
   - 原生队列应为 A/B/C，从 B 起播。
   - 下一首到 C；上一首回 B；再上一首到 A。
   - 关闭选歌面板后，椒盐仍能暂停、恢复、切歌和拖动。
4. 点击 **E1 重复**：
   - 队列应为 A/B/A/C，从第二个 A 起播。
   - 下一首为 C，上一首为 B，不得跳回第一个 A。
5. 点击 **E1 快切**：
   - 最终队列必须为 Q2 的 C/B/A，从 B 起播。
   - 快速重复操作，Q1 曲名或回执不得重新覆盖 Q2。
6. 分别切换普通、列表循环、单曲循环和随机，核对当前 entryId 与原生列表，不只核对标题。
7. 本地路径通过后，再对不超过 50 首的日推、搜索或歌单分别测试 DIRECT 和缓存模式。
8. 保存原生列表、当前条目和交接状态截图；日志只记录 requestId、queueId、entryId、sequence 和状态，不记录 Cookie 或完整 URL。

## 7. 已知限制与下一阶段条件

- 超过 50 个未解析条目需要 P2 Provider/按需音源；当前会明确失败，不是整单成功。
- DIRECT 地址过期、账号缓存隔离、Range、401/403 合并刷新仍属于 P2。
- N1 可开始：队列模型、sessionEpoch 和现有功能恢复基线已建立，32 项本地测试通过。
- N2 可开始：现有扫码、搜索、日推、歌单和音质代码仍保留，迁移时必须继续做等价回归。
- P2 进入条件：先由真机证明至少一条本地原生队列路径和当前/下一首行为；然后实现按需音源、Provider、过期刷新和有界缓存。
