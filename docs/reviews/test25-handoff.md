# beta.15-test.5 接续验收（2026-12-26）

本轮接续 57bfc7c 与未提交的 10 个文件。保持原工作区和主线历史，未推送远端；用户随后明确批准在原签名一致的前提下覆盖安装，结果见下方。版本 1.0.0-beta.15-test.5 / versionCode 25，模块包名 local.salt.netease。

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

## 覆盖安装验收

用户明确批准覆盖安装。在已授权连接的小米 23127PN0CC 上，拉取已安装的 test.4 base APK，仅核对证书；与 test.5 签名 SHA-256 完全一致。执行 adb install -r 成功，由 versionCode 24 更新至 25；首次安装时间不变，安装后的 APK SHA-256 与上表玻璃版一致。未卸载、未清除数据、未替换播放队列，尚未执行 test.5 合成探针或重启宿主。

## 仍待真机测试（不能以构建通过代替）

- 在用户同意实际播放测试后，对 test.5 验证实际播放、合成封面和歌词原生渲染、快捷切歌、队列替换、后台预缓冲以及退出探针后的清理。
- 仅凭后台日志中的进度、AudioTrack 前台标志及 underruns=0 不能认定实际无声中断已经完全解决。
- 合成探针会替换当前椒盐播放队列；须单独获得用户同意。测试完应清理临时探针，不触碰账号、用户收藏/歌单和私有数据。
- test.4 历史真机证明见 test24-device.md；test.5 新增歌词 fallback 不应使用受保护音乐进行开发端获取测试。

## 合成探针尝试

用户已批准重启宿主和运行合成队列。独立探针签名验证通过，但手机返回 INSTALL_FAILED_USER_RESTRICTED: Install canceled by user。安装步骤未成功，后续重启宿主、提交合成队列未执行；不绕过手机限制，不把探针编译或安装尝试计作真机通过。正式 test.5 模块仍为已核实安装的版本。后续可由用户使用其合法音源正常播放，采集必要的脱敏状态日志。

## 后续真机结果（同一天）

用户重新授权并在手机端同意临时探针安装。42 秒合成音频测试 INSTRUMENTATION_CODE -1，15 次需求读取、29 次预读，模拟断网第 7–12 秒期间 waits=0；确认 fd-2，与 4,456,448 字节预算（约 25,263 ms）对应。椒盐原生 hook 日志确认 artwork outcome=bitmap_supplied、lyric outcome=document_supplied，侧栏 ROW_CALL_INSERTED / NATIVE_SEQUENCE_COMPLETE；实际截图显示合成 QA 封面和 Salt QA line 14。探针已卸载。未将合成测试当作实际网络稳定性或听感验证。用户随后自行播放正常曲目，并明确授权切换其他应用测试，见 test26-background-recovery.md。
