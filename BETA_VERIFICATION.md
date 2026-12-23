# 1.0.0-beta.1 本地验收报告

日期：2026-12-23（Asia/Shanghai）

## 本地验证结果

| 项目 | 结果 |
|---|---|
| 应用 JVM 测试 | 98 项通过 |
| 网络 JVM 测试 | 32 项通过 |
| 合计 | **130 项通过，0 失败** |
| Kotlin / Java / AIDL / Compose | Debug 与 Release 编译成功 |
| Debug / Release Lint | 任务成功，无阻断错误；旧 View 仍有国际化/弃用建议，不宣称零警告 |
| 大歌单分页 | 1001 首完整加载与当前页只下载测试通过 |
| 预览隔离 | Debug Preview source set；Release 不含演示歌曲/账号 |
| 设备操作 | 未执行 ADB、安装、LSPosed、真实账号写入或真机测试 |

最终验收任务：

```text
:ncmapi:testDebugUnitTest
:app:testDebugUnitTest
:app:assembleDebug
:app:assembleRelease
:app:lintDebug
:app:lintRelease
```

## 最终 APK

两包包名均为 `local.salt.netease`，versionName `1.0.0-beta.1`，versionCode `7`。

### Release

- 文件：`D:\jianyingpojie\SaltNeteaseHook-1.0.0-beta.1.apk`
- 大小：17,518,891 字节
- SHA-256：`36ddc12f4955776ee44e52e1099f2effecba87d6903acd0d016bf0fde23b4aaa`
- 签名：v2/v3 通过；证书 SHA-256 `4d174df0750f8bcb39bced27f2aac4270b1055b97db958c3cc70dde0808cff5d`
- zipalign：通过

### Debug

- 文件：`D:\jianyingpojie\SaltNeteaseHook-1.0.0-beta.1-debug.apk`
- SHA-256：`597e3f3715d132a2fc8470aa9f8fe9f673b5a618bd661398249670a7cabfb86f`
- 签名：Android Debug v2 通过
- zipalign：通过

签名脚本沿用既有 `D:\jianyingpojie\.keys\salt-netease.p12`，没有更换 Release 证书。

## 环境提示

构建日志出现 Kotlin daemon 临时文件权限与 Gradle 文件监视线程警告，但最终 Gradle 任务、测试、APK、签名和对齐检查均成功；这些环境警告不被描述为功能失败，也不被隐藏为“无日志异常”。

## 尚未验证

真实宿主队列/播放、DIRECT、Provider、BASS、USB、蓝牙、锁屏、宿主封面歌词显示、帧率、真实账号写入与真实听歌记录均留待用户明确授权后的统一真机验收。
