# 1.0.0-beta.2 独立审查与功能矩阵

基线：`c1d59903d39d0833e157595169e7641460c9f657` / `v1.0.0-beta.1`。

分类：A=完整且有自动化证据；B=已实现但缺真机验证；C=部分实现；D=仅界面/模型；E=仅 Mock/占位；F=未实现；G=外部能力未确认。

> 本文件先记录 beta.1 的真实审查结论。beta.2 修复完成后将补充最终状态、测试与交付证据，不把当前状态提前写成已完成。

## 功能审查（beta.1）

| 功能 | beta.1 分类 | 真实调用链与缺口 |
|---|---|---|
| QR 登录/刷新 | B | MineViewModel→AccountApi→二维码状态完整；缺真机扫码确认 |
| Cookie 登录 | B | 输入→验证→失败回滚有测试；未做真实账号验证 |
| 登录恢复 | B | Keystore/DataStore 恢复存在；失效后的 UI 清理不完整 |
| 头像 | D | AccountUi 有 avatarUrl，MineScreen 未展示 |
| 昵称/会员 | B | 已显示昵称和会员文本；缺真实账号验证 |
| 登录失效 | C | 错误可见，但旧账号状态未统一清理/刷新 |
| 退出登录 | C | 清理会话；未统一暂停旧队列、关闭上报及清理旧账号运行时 |
| 账号隔离 | B | Session、搜索历史、最近选择和音频缓存分账号；共享 Runtime 需进一步核查 |
| 每日推荐/全部播放 | B | 真实 API→状态→交接完整；未真机播放 |
| 推荐/热门歌单 | B | 真实 API 与详情页存在；未真机验证 |
| 私人 FM | D | `personalFm()` API 存在，未接 ViewModel/UI |
| 私人漫游 | G | 明确 Unsupported，无可靠接口；不得伪造 |
| 排行榜 | F | 无排行榜 API 与页面 |
| 最近播放 | D | 只有本地“最近选择”，未接服务端 playRecord |
| 搜索建议/历史/热搜 | B | 已接 API 与本地历史；未真机验证 |
| 四类搜索/分页 | B | 已接搜索 API；分页合并遗漏歌手/专辑 |
| 防抖/旧请求取消 | A | 有 ViewModel 测试；仍有多余未取消任务可优化 |
| 我喜欢/喜欢列表 | F | 有 like/likelist API，未形成列表和全局 liked 状态 |
| 我的/收藏歌单 | B | 已接分页 API；未真机验证 |
| 创建/删除/收藏/增删歌曲 | B | 已接真实写 API，未做真实账号写操作 |
| 批量操作/歌单排序/搜索 | F | 未实现 |
| 超过 1000 首分页 | A | 1001 首完整加载与当前页只下载测试通过 |
| 单曲/整单/指定位置/重复歌曲 | B | FakeHost/状态机有测试；真实宿主未验证 |
| 快速切歌/超过 50 首 | A/B | 自动化覆盖；真实宿主性能未验证 |
| 大型歌单按需音源 | B | content URI 本地生成，打开时才解析；共享 Runtime 可能绕过新解析器 |
| 宿主重启/回执 | B | 有恢复逻辑与 FakeHost；Binder/Service 失败清理不完整 |
| 直链过期/Range | A/B | 刷新、Range 和缓存测试存在；真机弱网未验证 |
| 跨进程读取 | B | AIDL/Provider 存在；失败授权回滚和死亡处理需修复 |
| 歌曲/多歌手/专辑/时长 | B | Manifest 与 UI 字段存在；未验证宿主展示 |
| 高清封面 | B | Coil 展示与身份缓存存在；缺尺寸/内存和视觉验证 |
| 格式/实际码率/九档音质 | B | 真实授权字段与回退存在；未验证特殊音效输出 |
| LRC/YRC/翻译/罗马音 | B | Parser 测试与原始歌词预览存在；未形成同步歌词展示 |
| 红心/取消喜欢 | C | 真实 API 存在；连续点击旧回滚可能覆盖新状态 |
| 喜欢列表同步 | F | 未接 UI |
| 歌单编辑同步 | B | 成功后刷新；缺操作幂等、批量和完整错误状态 |
| 最近播放同步 | F | playRecord API 未接 UI |
| 真实听歌记录 | C | 默认关闭且只按位置增量；宿主是否提供足够位置回执待真机确认 |

## beta.1 已确认的代码问题

1. `AudioContentProvider` 与 `HandoffController` 可创建两套 `AudioProviderRuntime`，导致解析器、缓存和执行器不一致。
2. `HandoffService.submit` 在宿主提交失败时未回滚新 URI 授权；`close` 不释放活动授权；多个控制方法缺 UID 校验。
3. `RemoteHostAdapter` 断线后不自动重绑，待提交回调可能被覆盖；缺少 `onBindingDied/onNullBinding` 处理。
4. `HandoffService` 未监听宿主 Binder 死亡；新宿主注册也未清理旧 Binder。
5. `AudioBlobStore.findValid` 每次命中均重算整文件 SHA-256，缓存播放成本过高。
6. `DiscoverViewModel` 与 `LibraryViewModel` 的普通 `async` 子任务会相互取消，部分内容可能整页失败。
7. 搜索分页合并只保留 songs/playlists/titles，丢失 artists/albums；搜索历史读取异常可破坏 loading 状态。
8. 红心操作无 per-song 代次，快速连点时旧失败回滚可覆盖新结果。
9. `SearchViewModel` 的 type 未在请求开始时快照；loadMore 不取消旧 searchJob。
10. `NcmBridgeRepository` 每次 Activity 创建都会产生新 NeteaseClient，存在资源浪费。
11. `HandoffUiState` 没有歌曲名、歌手、封面、时长和进度，无法形成正确持久播放栏。
12. `MineViewModel` 的连接能力只在初始化读取一次，Service 后连接不会刷新 UI。
13. `QueueManifestProvider` 清单数量无上限；Service 失败时还可能残留清单。
14. `RecentSelectionStore` 只记录选择，不是最近播放；服务端 playRecord 未接。
15. 排行榜、私人 FM 页面、喜欢列表、批量操作、排序和歌单搜索未实现。
16. UI 主要是组件堆叠：Unicode 图标不统一、账号无头像、无大屏导航、无持久播放控制、详情返回播放栏为空动作。
17. 底栏拖动 Release 未消费，可能与栏项点击形成双提交；没有跟手形变。
18. Artwork 未指定 Crop/加载淡入，详情与搜索的歌单展示形态不统一。
19. `HandoffController` 未在账号代次变化时统一暂停旧队列、关闭上报和失效旧账号缓存。
20. `LyricPreviewSheet` 仅显示原始 LRC/YRC 文本，没有使用已实现的同步歌词 Parser。

## 后续验收约束

- 保留 beta.1 标签和签名。
- 不执行 ADB、安装、真实账号写入或远端发布。
- 真机播放、宿主显示、真实帧率、真实账号服务端写入继续标记待验证。
