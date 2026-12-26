# beta.15-test.5 接续验收（2026-12-26）

本轮接续 57bfc7c 与未提交的 10 个文件。保持原工作区和主线历史，未推送远端，未安装或修改手机。版本 1.0.0-beta.15-test.5 / versionCode 25，模块包名 local.salt.netease。

## 已验证

- 现有 Gradle JUnit XML：glass 383/383，legacy 383/383，ncmapi 90/90，合计 856 次执行，0 失败、错误或跳过；最新输出分别在 21:42:40、21:44:56、21:42:56。没有把旧 test.4 验收算入。
- 玻璃及兼容 Release unsigned APK 已由原任务生成（21:45:07、21:46:30）；本轮核对 package、版本、minSdk 31/24、四种 ABI，16 KiB ZIP 对齐均通过。
- 原 beta.5 已签名 APK 与两个 test.5 新签名 APK 的签名证书 SHA-256 完全一致：4d174df0750f8bcb39bced27f2aac4270b1055b97db958c3cc70dde0808cff5d。两份新签名 APK 通过 apksigner verify、zipalign -c -P 16 4。不生成替代密钥。
- tools/build-synthetic-probes.ps1 编译通过；本轮只生成未签名合成探针，未安装、未启动音频或访问任何外部曲库。构建结果位于 artifacts/qa/4aba9cbf450643539489ea94d36bcd0a。
- git diff --check 通过。

| APK | 字节数 | SHA-256 |
|---|---:|---|
| glass | 6629434 | 32be6a9285ba27a502eecb804ee7a767b6f7fe41c4e99269df779950b2b00926 |
| legacy | 2778119 | 82dc6d5edc07ee56009251cfccd63831499c8edfe8134d8b3fc7be40a2fad4b1 |

## 仍待真机测试（不能以构建通过代替）

- 在原签名一致、用户明确同意覆盖安装且手机可用时，对 test.5 验证实际播放、合成封面和歌词原生渲染、快捷切歌、队列替换、后台预缓冲以及退出探针后的清理。
- 仅凭后台日志中的进度、AudioTrack 前台标志及 underruns=0 不能认定实际无声中断已经完全解决。
- 合成探针会替换当前椒盐播放队列；须单独获得用户同意。测试完应清理临时探针，不触碰账号、用户收藏/歌单和私有数据。
- test.4 历史真机证明见 test24-device.md；test.5 新增歌词 fallback 不应使用受保护音乐进行开发端获取测试。
