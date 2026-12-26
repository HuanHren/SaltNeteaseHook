# Beta.15 原生侧栏冷启动验收（进行中）

## 第一轮候选包（不得发布）

- Glass/Legacy/API JVM 388 + 388 + 90 = 866，零失败；两种 Release 构建成功，精确宿主 APK 的侧栏 ABI 静态校验通过。
- 用户授权原签名覆盖安装；versionCode 27、versionName 1.0.0-beta.15、firstInstallTime 保持 2026-12-22 11:18:36。原证书 SHA-256 一致。
- 第一次（覆盖安装后冷启动）：PREPARE_STARTED → CONFIG_RETRY → BEFORE_ACTIVITY_CREATE → PARENT_OBSERVED_BEFORE_INSTALL_INSERTING → NATIVE_ROWS_OBSERVED_BEFORE_INSTALL → OPT_IN_INSTALLED。原生入口未完成挂载，浮动入口保留。未达到固定入口验收标准。
- 随后三次冷启动：分别 377 / 406 / 383 ms。各自均有 OPT_IN_INSTALLED → PARENT_OBSERVED_AFTER_INSTALL_INSERTING → ROW_CALL_INSERTED → NATIVE_SEQUENCE_COMPLETE → FLOATING_HIDDEN_CONFIRMED。仅证明对应进程成功插入和隐藏；仍须复验侧栏实际可点、重开和首次冷配置。
- 不修改用户缓存、账户或音乐，不启动受保护音乐。尚未发布。

## 核心播放下一阶段候选（建议，不在稳定版中仓促改动）

1. 观测真实连续水位而非仅目标预算：同一已验证解码描述符代际的连续可读 ahead 字节/估算时长、Range 等待 P95、需求抢占、首次欠载时间。
2. 合成暂时传输异常测试：CurrentDescriptorReadAhead 遇到非取消异常会关闭当前预读；先验证这种退出是否与首轨欠载相关。仅在明确临时传输错误时考虑有限次数和有上限退避重探；权限失效、拒绝和版本变化继续禁止预读。
3. 保持实际需求绝对优先，保持当前描述符身份、队列和授权验证。不得把累计欠载当作断音时长，也不得以 122 个正常 HOST_STATE 样本宣称不存在采样间隙。用户五分钟实听未听出明确断音，尚无证据证明以上是根因。

## 第二轮回归

- 第一轮实机首次冷启动复现后，新增进程内最多一次 800ms 等待已运行验证线程的逻辑。验证结束、不支持或失败均唤醒；超时进入原有安全浮动回退，不在主线程执行 Binder 或磁盘读取。随后解码与网络逻辑保持不变。
- 原生入口打开失败后，同一 Activity 重新组合不能再自动隐藏浮动入口；新 Activity 必须重新确认。
- JVM：玻璃 392、兼容 392、接口 90，共 874，零失败零跳过。正式包编译和第二轮真机验证尚在进行。

- 第二轮两版 Release 成功，原签名覆盖安装数据保持。刚升级首次冷启动 1412ms，但仍未通过：PREPARE_STARTED 23:07:10.165、BEFORE_ACTIVITY_CREATE 10.222、800ms deadline fallback 11.023、原生父体先创建 11.110、CONFIG_RETRY 11.180、OPT_IN_INSTALLED 11.408（准备到完成约 1.24s）。原生未挂载；保留浮动入口。第二轮候选隔离，不发布。
- 第三轮只将一次性等待的硬上限调整为 1600ms，根据实测首轮准备时间留出余量；保持原有超时/失败回退。不改播放核心，不增加网络重试。需再次验证普通启动耗时和冷配置。

## 第三轮（当前候选，未发布）

- 874/874 JVM（392 Glass/392 Legacy/90 API），无失败或跳过；两种 Release 构建完成，原签名、16KB ZIP 对齐、四 ABI、versionCode 27 均验证。
- 原签名覆盖安装，安装时间保持。首启 1707ms：仍在初次冷启动阶段 CONFIG_UNAVAILABLE:IllegalArgumentException。Provider 未能正常返回配置，宿主未插入原生行，安全保留浮动入口。这不同于单纯超时；不应继续盲目延长前台等待。
- 紧随其后三次全冷启动，421 / 401 / 449 ms，每次独立进程均观测到 OPT_IN_INSTALLED、PARENT_OBSERVED_AFTER_INSTALL_INSERTING、ROW_CALL_INSERTED、NATIVE_SEQUENCE_COMPLETE、FLOATING_HIDDEN_CONFIRMED。当前实际主界面层级无浮动入口。标准 ADB 点击未能展开侧栏，实际菜单打开与点击仍需复核。
- Glass SHA-256 E63BFB823E8BCAA86B014C293836D8461975C90862D62D9E1A349EB39DE9B871，6,629,434 bytes；Legacy SHA-256 5E9E152DF0F52F1CBD1EDA1E60C860BE99C29FB6217236517A624312C66590F6，2,778,119 bytes。签名证书与原机一致。
- 下一步：不要扩大主线程等待或绕过配置访问权限。需要研究不依赖首次 ContentProvider 可用的现代 LSPosed Remote Preferences（旧 XSharedPreferences 已计划移除，迁移需独立验证）；或保留明确的首次升级回退，先打开桥接再冷启椒盐。未经用户认可此限制，不发布为“每次都固定”。
