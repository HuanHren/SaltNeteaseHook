# beta.15-test.4 测试记录

测试包沿用 `local.salt.netease` 和原证书，版本码 24。两个变体覆盖安装，不可并排。未发布正式版本。复核时远端 main 仍为 `42791d1`。两个研究分支只移植读前缓存、预算和相关测试，未覆盖主线。

## 代码和复现

| 提交 | 改动与验证 |
| --- | --- |
| `921a2d3`、`1898aea`、`d4e5a3a` | 修复冷启动读取实验开关失败并把准备提前到首次组合之前。侧栏相关定向测试 24 项。 |
| `0c2de70` | 扩充真实 APK 的 DEX 路径校验，区分源句柄、效果句柄和播放器销毁。 |
| `1ac2be9` | 从 `04e6c9f`、`e1994c3` 选取核心逻辑。定向测试 43 项，覆盖并发抢占、断流重试、授权和预算。 |
| `7857252` | 精确解码器归属、续租及代次撤销。修复闲置适配器清除活动读前缓存、重复歌曲串用 FD 等问题。注册与恢复定向测试 29 项。 |
| `6b3cdd6`、`1af617d`、`dba3601` | 修复坏行丢整份歌词、账号代次、日推刷新和宿主并发取词。详见[曲库与缓存](library-metadata-cache-regression.md)。 |
| `bcd5059`、`f5f68ac` | 导航和安全区定向 25 项，修复轻触、横屏滚动、搜索日志及背景干扰。详见[导航检查](navigation-insets-and-feedback.md)。 |
| `4579c82`、`05b6c29` | 两种隔离测试组件与原生库检查脚本。 |
| `d897b4f` | 两项新用例在修复前失败。重叠窗口的请求由 13 次回到 9 次，断流时跳过部分页仍能读取已验证的后续块。修复后定向 40 项通过。 |

定向测试与两变体的全量测试重叠，不相加。可从仓库根目录运行下列任务。离线环境需预先准备 Gradle 插件、构建依赖和 Robolectric 对应 SDK。

```powershell
./gradlew.bat :app:testGlassDebugUnitTest :app:testLegacyDebugUnitTest :ncmapi:testDebugUnitTest :app:assembleGlassRelease :app:assembleLegacyRelease
py tools/verify_salt_1310_apk.py <椒盐原包路径>
py tools/verify_salt_sidebar_1310.py <椒盐原包路径>
py tools/verify_salt_fd_trace_1310.py <椒盐原包路径>
py tools/verify_apk_alignment.py <待检查测试包路径>
./tools/build-synthetic-probes.ps1
```

最后一条仅本地构建代理探针和未签名的测试 Instrumentation，不会自动安装或操作设备。探针使用固定字节和假传输层。宿主测试组件只处理合成身份和自建 60 秒 330 Hz 双声道 WAV，使用椒盐的正常交接入口。运行组件需要同签名及用户同意替换队列。断流开关只在测试进程内抛出网络异常。测试组件不会进入正式 APK。

## 证据与限制

- 原版椒盐 `13.1.0 (2026122401)` SHA-256 为 `c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46`。设备包一致。三个静态脚本通过，包含 100 项宿主检查、Compose 分组与回调、FD 建立和销毁路径。
- 侧栏在修复前出现 `CONFIG_UNAVAILABLE:IllegalArgumentException` 和 `PARENT_OBSERVED_BEFORE_INSTALL_INSERTING`。开启实验后，测试版 21 两次冷启动验证插入。界面树的设置、网易云音乐、关于依次在 y=1770、1938、2106，浮动入口仍存在，点击原生行打开桥接页。测试版 23 冷启动记录到 `BEFORE_ACTIVITY_CREATE → OPT_IN_INSTALLED → PARENT_OBSERVED_AFTER_INSTALL_INSERTING → ROW_CALL_INSERTED → NATIVE_SEQUENCE_COMPLETE`。未识别 APK、ABI 不符、父组合已记忆、非插入状态、Activity 不可用或标题不符仍跳过插入。新安装默认关闭，未强制重建。
- 玻璃版 22 的发现标签与背后的榜单字样重叠，23 实机同位置复查已分离。拖动截图可见图标及文字一同放大，松开后路由变化。仅验证该机竖屏和当前字体。没有用截图推断持续帧率。
- 测试版 23 的同一合成源有 14 次代理打开，包含冷启动恢复。13 个代理已在采样结束前释放。仅 `fd-9` 经 `decoder_bound` 确认，22 秒后同一代理在偏移 4440064 返回 131072 字节。测试版 22 同一代理出现 3 次绑定，23 只出现 1 次。不能仅凭相同 URI、打开或读取成功判定解码归属，也不能把其余 13 次全部定性为元数据探测。
- 精确 APK 下核对平台 `AssetFileDescriptor` 和 `MediaPlayer.setDataSource` 实参的文件对象、已发布播放器、AppFuse 标识、活动队列和条目、播放器实际输出及授权。标识只在本地校验，不记录原始路径。BASS 还校验已发布源句柄，不接受替代解码器。BASS 仅静态检查。FD 日志默认关闭，与归属核对分离。
- 活跃租约 8 秒，失去授权、换队列、释放或内存危急时停止。连续正向读取且来源有强 ETag、长度和版本一致才预读。需求读取优先，跳读取消旧任务，保留同一授权读取器新窗口内的重叠块。宿主明确拖动、重置或释放会清除旧预读。256 KiB 一块，每批最多 1 MiB。当前读取器总块容量上限 16 MiB，低内存上限 2 MiB，预留一块给当前需求。预算取实际授权码率，未知时先用 1 MiB，不把代理读取速度当播放速率。目标 24 秒。诊断中 limited 表示预算达不到目标，estimatedMs 为容量估算。合成 WAV 为 1411200 bit/s，预读预算 4456448 字节，估算 25263 ms。
- 只让椒盐持有播放器和媒体前台服务。参照 [Android 后台播放说明](https://developer.android.com/media/media3/session/background-playback)，保留电池引导及已有输出保护。不新增静音保活、强绑定或模拟播放状态。网络错误有限等待，已缓存数据可继续读。403 仅允许按授权路径刷新，429 进入冷却。耗尽重试后会返回真实 I/O 错误，无法保证宿主永远不会切歌。

## 最终本地验收

本地使用 Gradle 9.9.1、JDK 21 和已缓存的依赖。五项任务同一次构建成功。按 JUnit XML 计数，包含两个变体的重复用例和 Gradle 判定为最新的接口库结果。

| 任务 | 测试执行 | 失败、错误、跳过 |
| --- | ---: | ---: |
| app:testGlassDebugUnitTest | 374 | 0 |
| app:testLegacyDebugUnitTest | 374 | 0 |
| ncmapi:testDebugUnitTest | 87 | 0 |
| 合计 | 835 | 0 |

`app:assembleGlassRelease` 与 `app:assembleLegacyRelease` 均通过。检查最终签名 APK 的包名、版本、签名、四 ABI、ELF PT_LOAD 和 ZIP 数据偏移，两个包均通过 `zipalign -c -P 16 4`。两者包含 arm64-v8a、armeabi-v7a、x86、x86_64。玻璃版共 12 个原生库，兼容版共 8 个。原证书 SHA-256 为 `4d174df0750f8bcb39bced27f2aac4270b1055b97db958c3cc70dde0808cff5d`。

| 测试包 | 字节 | APK SHA-256 |
| --- | ---: | --- |
| 玻璃版 | 6613050 | `37e88dde4f9e3e51d541ce66aa826755c55e40d4ae4a0fd3ec11226efe304fdb` |
| 兼容版 | 2778119 | `5f3441950bb2683f8b8f1615491930bec4630d33fc04da3bfd30a87eec9ccdfd` |

### 设备结果

- 小米 23127PN0CC，4 KiB 页。玻璃版 24 覆盖安装成功，设备 APK 散列一致，首次安装时间不变。未卸载主应用、清空数据、更改电池策略或修改热点。正式签名发布仍待确认。
- 版本 24 冷启动再次出现 `OPT_IN_INSTALLED → PARENT_OBSERVED_AFTER_INSTALL_INSERTING → ROW_CALL_INSERTED → NATIVE_SEQUENCE_COMPLETE`。对真实宿主的 42 秒合成测试中，退到桌面后仍看到同一椒盐进程的 MediaPlayer 为 started，服务为前台且类型为 0x2。在模拟中断期和恢复后均有观测。14 次代理打开中，采样结束前 13 个释放，唯一绑定为 fd-9。结束前未捕获这个解码 FD 的释放，独立探针另有释放断言。下面摘录脱敏事件，按事件次序排列。

```text
FD_TRACE step=proxy_open source=src-45328c9395b8ec3561ce6111 fd=fd-9 monoMs=203982064
receipt=QUEUE_CONFIRMED
receipt=PLAYING
FD_TRACE step=decoder_bound source=src-45328c9395b8ec3561ce6111 call=4 phase=matched monoMs=203982095 binding=bind-f5e572c50437d8249f123a94 fd=fd-9
fd=fd-9 budgetBytes=4456448 estimatedMs=25263 limited=false
second=5 offline=false demand=44 ahead=30 waits=0
second=11 offline=true demand=44 ahead=30 waits=0
fd=fd-9 phase=end onRead offset=4440064 requested=131072 count=131072 processImportance=125
second=25 offline=false demand=44 ahead=37 waits=0
second=42 offline=false demand=44 ahead=37 waits=0
```

- 23 和 24 单次测试的预读请求分别为 70 和 37。受内核读前行为与调度影响，不能推算线上节省比例。24 的第 6 到 12 秒只在假传输层模拟中断，期间未命中传输层，不能由此证明真实断网后耗尽和续播。单独在版本 24 源码构建的 AppFuse 探针中验证了并行打开不同代理、探测不预读、断流区间逐字节一致、超出缓存后出现真实传输异常、恢复再读、跳读与两个释放回调。未访问受保护音频。
- 临时包 `local.salt.netease.qa.synthetic` 已卸载，独立探针及临时目录已移除。复查播放文件诊断为关闭，原生侧栏实验和输出保护仍开启。原队列经许可被替换，未恢复。残留的合成条目已不能播放，需重新选择正常曲目。

## 待真机检查

1. 当前桥接应用已获系统电池优化豁免。需在默认策略下验证长时间锁屏、应用切换、系统回收、真实弱网和超出缓冲的中断，并实际听音核对进度、暂停和续播。保留热点时建议使用独立测试网络或另一台设备。
2. 检查 BASS 路径、连续切歌、不同码率和不带强 ETag 的服务响应、用户拖动、撤销和账号切换。缺乏证据时只允许按需读取。
3. 在旧系统测试兼容版，在 16 KiB 设备实跑。检查暗色、大字体、横屏挖孔、普通材质与减少动态效果、拖动取消和掉帧。
4. 使用有授权的测试账号核对双端封面和歌词、单曲与全队列、登录、搜索、日推、歌单、私人 FM，以及 Coil 清理和存储卷切换。本轮未清理用户缓存，未修改账号、收藏和歌单。
