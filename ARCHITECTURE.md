# 架构基线

## 执行环境

- 模块自有环境：SaltUI、账号、曲库、数据库、会话、音源、缓存和队列协调。
- 椒盐进程：轻量入口、13.0.0 私有适配、原生 Song 转换、队列交接与状态观察。
- 椒盐音乐：唯一队列、解码、音效、输出和系统播放控制。

## 代码边界

- `playback/`：不可变队列、entryId、请求/回执、协调状态机。
- `host/`：版本适配、能力开关、宿主恢复与真实状态读取。
- `ncmapi/`：独立 Ktor 网络模块，协议、DTO、API、会话和错误分类。
- `audio/`：授权音源、Range、Provider、缓存、过期与 single-flight。
- `metadata/`：封面身份、LRC/YRC/翻译/罗马音与资源投递状态。
- `ui/`：独立 Activity、Compose、SaltUI、ViewModel 和单向数据流。
- `handoff/`：UID 校验、AIDL、只读 Manifest Provider、URI 授权与宿主状态桥。
- `ui/data/PlaybackRecordTracker.kt`：只累计宿主回执中的有效播放位置增量，默认关闭上报。

## 证据分层

HTTP 成功、业务码成功、取得授权、完整资源、宿主接收、队列确认、实际播放分别建模，不得相互替代。

播放记录只有在用户主动开启后才会进入真实 clientlog 网关；暂停、缓冲、切歌、回退进度和零时长区间不会伪造上报。

## 版本与许可证

- SaltUI 3.1.0、Kotlin 2.4.20、Compose 1.13.0、JDK 21、AGP 9.5.1。
- 参考项目只借鉴架构与接口语义；Mooic GPL-3.0 源码不直接复制到当前 MIT 项目。
