# 构建与验证记录

验证日期：2026-12-22（Asia/Shanghai）

## 目标安装包

- Salt Player：`13.0.0 (2026122201)`
- 包名：`com.salt.music`
- 主 Activity：`com.salt.music.ui.MainActivity`
- 官方 APK SHA-256：
  `e76af7fe5c83c0386963a9f171628db015db0afa84ad3eeef6f3f2fa22e38d43`

## 当前发布产物：v0.4.0

- 模块包名：`local.salt.netease`
- 版本：`0.4.0 (4)`
- minSdk：24；targetSdk：35；compileSdk：35
- APK 大小：914,757 字节
- APK SHA-256：
  `dbe8bb54394f36d9865f32009d719494207e7129aa516c0f74d04f8d7bfcaa92`

### 本版实现

- 九档请求音质：standard、higher、exhigh、lossless、hires、sky、jymaster、jyeffect、dolby。
- 按资源/账号权限逐级降级，显示服务端实际 level、format、br；不把 MP3 冒充 FLAC。
- 缓存文件名包含歌曲 ID、请求音质和实际扩展名；非法扩展名回退 mp3。
- 每日推荐歌曲、推荐歌单及歌单详情入口。
- 通过椒盐 13.0.0 的 32 参数 `Song` 构造器注入真实歌名、歌手、专辑、时长；
  失败时回退 `play_by_uri`。
- 圆角按钮、二维码按需显示、可拖动悬浮入口、播放模式/音质/缓存控制栏。
- 当前音频缓存是服务端直接返回的 MP3/FLAC，不是 NCM 加密文件，因此没有添加无关的
  “缓存解密”步骤。

### 已通过

1. Gradle `:app:assembleRelease` 构建成功。
2. `zipalign -c -p 4` 对齐检查通过。
3. `apksigner verify --verbose --print-certs` 通过，v2/v3 签名有效；证书与旧版一致：
   `4d174df0750f8bcb39bced27f2aac4270b1055b97db958c3cc70dde0808cff5d`。
4. 二进制资源确认 `xposedscope=["com.salt.music"]`，APK 为 `versionCode=4`、
   `versionName=0.4.0`。
5. 所有 12 个 Java 源文件以 JDK 21、`--release 17`、Android API 35、`-Xlint:all`
   编译通过；仅 3 个预期弃用警告。
6. 离线模型测试通过：
   - Hi-Res、无损、杜比的逐级降级顺序。
   - 音质白名单和实际格式规范化。
   - `123-lossless.flac` 缓存命名、非法扩展名回退。
   - 椒盐 `Song` 构造器参数类型数量为 32。
7. 对成品 APK 单独反编译 `NeteaseApi`、`NativePlaybackBridge`、`HostUi` 成功，核对九档
   音质、推荐接口、原生元数据与界面代码均已打包。
8. 已通过 ADB 在连接的 `23127PN0CC` 设备上覆盖安装，安装结果为 `Success`；重新启动
   椒盐后截图确认悬浮入口及新版面板、四个功能页、音质/模式/缓存控件正常显示。
9. 用户此前截图已确认 v0.3.0 DIRECT 网络音频进入椒盐 MediaPlayer 信号路径；旧版模块
   播放器实际发声和扫码登录也已由用户确认。

### 仍需手动真机确认

- ADB 可以操作椒盐原生控件，但本次短/长点击没有触发注入面板里的按钮，因此九档选择器、
  推荐加载、真实元数据播放和高音质实际解码未全部自动验证。该现象不直接等同于手动
  触摸故障，交付后需手动点击确认。
- 无损、Hi-Res、母带、杜比等实际返回取决于歌曲与账号；降级是正常行为。
- 账号密码登录、私有歌单、BASS 各音效、USB 独占及通知栏歌词仍需逐项验证。
- Android Lint 自身依赖下载此前遇到仓库 403/TLS 问题，发布任务已与 Lint 分离。

## 历史发布

### v0.3.0

- 版本：`0.3.0 (3)`；APK 大小：906,565 字节。
- SHA-256：`7f1d5dc5fb51e465113c06198d061730a12713e5fc8e9aad4172b479c1b452b6`。
- 双模式原生 DIRECT、缓存增强及模块回退。

### v0.2.0

- 版本：`0.2.0 (2)`；APK 大小：902,469 字节。
- SHA-256：`cd35737d2bdd5ee173b7cd189c381b172b3fc9c69d926b907521f023694f353a`。
- 手机号/邮箱密码登录及错误处理。

### v0.1.0

- 版本：`0.1.0 (1)`；APK 大小：898,373 字节。
- SHA-256：`bb76670ef98ab67ec469d6f3759feb8ccac33c5462c1c1b0cea3bd1be8098df1`。
- 基础搜索、歌单、登录与模块播放。
