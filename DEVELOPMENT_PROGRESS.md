# 开发进度

更新时间：2026-12-23（Asia/Shanghai）

| 阶段 | 状态 | 本地证据与剩余边界 |
|---|---|---|
| P0 总体与网络审查 | 已完成 | 审查报告、固定参考源码与现有接口盘点 |
| P1 原生队列与宿主恢复 | 已完成 | 队列、能力开关、FakeHost、恢复测试包含在 98 项应用测试中 |
| N1/N2 网络基础设施与迁移 | 已完成（本地） | `ncmapi/` 32 项 JVM 测试通过；未用真实账号写入 |
| P2/N3 音源与 Provider | 已完成（本地） | 授权回退、Range、缓存、single-flight、content URI 与 AIDL 编译通过 |
| P3A SaltUI 页面 | 已完成（本地） | 独立 Activity、四页导航、搜索/歌单/账号/歌手/专辑页面编译通过 |
| P3B 动画与玻璃 | 已完成（本地） | 拖动底栏、取消、共享封面、减少动效、主题/玻璃开关编译通过 |
| P4A/P4B 元数据与账号 | 已完成（本地） | 封面身份、LRC/YRC、歌单写 API、QR/Cookie、真实听歌记录开关 |
| P5/N6 本地验收 | 已完成 | 130 项 JVM 测试、双变体、Lint、签名与 zipalign 通过 |
| 最终构建与交付 | 已完成（本地） | `1.0.0-beta.1`；详见 `BETA_VERIFICATION.md`，不宣称真机验收 |

## 测试基线

- 应用 JVM：98 项通过，包含原生队列、宿主恢复、音源、元数据、Manifest 和 ViewModel 测试。
- 网络 JVM：32 项通过，包含既有网络测试与 11 项新增 MockEngine 测试。
- 合计：130 项通过，0 失败。
- Kotlin/AIDL/Java/Compose Debug 编译通过；Release 预览数据隔离由独立 source set 保证。
- 最终 Debug/Release APK、签名、zipalign 和 SHA-256 已记录在 `BETA_VERIFICATION.md`。

## 明确未验证

- 未连接手机、未执行 ADB、未安装 APK、未操作 LSPosed。
- 未执行真实账号写操作、未验证真实服务端听歌记录、未验证宿主输出/BASS/USB/蓝牙/锁屏。
- 真实账号风控、会员授权、服务端接口变更仍按运行时响应处理，不用静态数据代替。

## 构建环境记录

- JDK 21、AGP 9.5.1、Kotlin 2.4.20、SaltUI 3.1.0、Compose 1.13.0。
- 依赖使用 Google Maven/Maven Central 与本地只读缓存；不引入公共 Node API 运行后端。
