# 网易云协议审查（2026-12-25）

## 本轮已落地的协议修复

- 歌词：保留 `/weapi/song/lyric/v1` 优先读取 `yrc/lrc/tlyric/romalrc/ytlrc/yromalrc`，资源不存在或正文为空时回退 `/weapi/song/lyric`。真实歌曲 `293948` 的只读对比已证明旧 `/lyric/new` 返回 404，而 v1 与普通歌词均为 200。
- 封面：兼容 `al.picUrl`、`album.picUrl`、歌曲根 `picUrl/blurPicUrl/coverImgUrl` 和字符串专辑名；`http://` 升级为 `https://`，`//` 补为 `https:`。
- 私人 FM：继续使用已实现的 WEAPI `/weapi/v1/radio/get` 空业务参数，不与漫游混用。
- 私人漫游：新增 EAPI `/eapi/v1/radio/get`，上游签名路径为 `/api/v1/radio/get`。支持 `DEFAULT/FAMILIAR/EXPLORE`，以及带 `subMode` 的 `SCENE_RCMD`；每批限制 1–3 首、需要登录、禁用自动重放、按歌曲 ID 去重。UI 默认只请求 `DEFAULT`。
- 普通红心：保留 WEAPI `/weapi/radio/like`，未知时长使用参考实现的 `time=3`，真实时长仍按秒传递。

## 参考基线与证据边界

- [Binaryify/NeteaseCloudMusicApi](https://github.com/Binaryify/NeteaseCloudMusicApi) 已归档；本审查使用固定发布包 [4.34.1](https://www.npmjs.com/package/NeteaseCloudMusicApi/v/4.34.1)，而不是已清空的默认分支。
- [NeteaseCloudMusicApiEnhanced/api-enhanced](https://github.com/NeteaseCloudMusicApiEnhanced/api-enhanced) 已归档，npm 包标记 deprecated；[4.42.0 歌词模块](https://cdn.jsdelivr.net/npm/@neteasecloudmusicapienhanced/api@4.42.0/module/lyric_new.js) 仅用于固定语义对照，不作为长期运行依赖。
- [MFC-Creations/NeteaseCloudMusicApi 固定提交](https://github.com/MFC-Creations/NeteaseCloudMusicApi/tree/eca6c3f427c17b8841ba12b72e832ce7324d9af5) 用于核对 2026 年的 EAPI/XEAPI 参数。其 `personal_fm_mode` 与当前漫游路径一致。
- [NeriPlayer 的漫游实现](https://github.com/cwuom/NeriPlayer/blob/6e2c6beb894badc847213f36257875d3f949e5af/modules/platform/src/main/java/moe/ouom/neriplayer/platform/netease/recommend/NeteaseRecommendApi.kt) 证实经典 FM 与漫游共用 `/api/v1/radio/get`，带模式时走 EAPI。该项目为 GPL-3.0，本仓库只借鉴协议语义，没有复制其实现。
- [RainMusic](https://github.com/re-ovo/RainMusic) 可借鉴 Android 直连和 HTTPS 拦截器；[Mooic](https://github.com/kid-depress/Mooic) 可审查 Ktor 模型与路由，但其 GPL-3.0 源码不能直接并入当前 MIT 项目。
- [云途音乐固定实现](https://github.com/jiangpengcheng/yuntu-music/blob/36b8c5bcf20bff1d043fe0593ee3eeaa78b58f4b/android/src/io/github/yuntumusic/direct/NativeApi.java) 证实经典 FM 仍是 WEAPI 空参数并要求登录。

## 暂不盲目替换的现有能力

| 能力 | 当前结论 | 后续验证要求 |
|---|---|---|
| 二维码登录 | 新版参考实现常见 EAPI `type=3`；本项目 `type=1` 已有成功记录 | 先补 EAPI 的 800/801/802/803、NMTID 与 MUSIC_U 集成验证，再决定是否迁移 |
| 每日推荐 | WEAPI `/api/v3/discovery/recommend/songs` 仍匹配参考实现且真机有数据 | 可增加 `afresh` 参数区分后台读取和用户主动刷新；失败时再评估 XEAPI v1 |
| `/song/url/v1` | 新参考实现倾向 XEAPI，但 XEAPI 不是只换 URL | 单列会话密钥、公钥状态、响应解密、HTTP/1 回退与账号权益测试，不与歌词/漫游修复捆绑 |
| `song/like` 与 FM 喜欢 | 与普通 `/radio/like` 是不同操作 | 需要写权限的测试账号分别验证，不能互相替代或伪造成功 |

## 可继续增加的接口候选

1. 日推历史：先读取 `/api/discovery/recommend/songs/history/recent` 的日期，再按日期读取 `/api/discovery/recommend/songs/history/detail`；账号权限和会员限制以真实响应为准。
2. 漫游策略 UI：在 DEFAULT 稳定后开放 FAMILIAR/EXPLORE；SCENE_RCMD 只接受已核实的场景码，并保留每批最多 3 首和手动串行加载。
3. FM 反馈：单独研究 `fm_trash`、`radio_like_v1` 的响应歌曲与 `playlistId`，不复用普通红心模型。
4. 新音质 `vivid`：需要独立参数和权益映射，不能把服务端未返回的高音质伪装成可用。
5. 宿主元数据：封面需适配 Salt Player 13.0.0 的 `SongPicture`；同步歌词需确认宿主实际歌词读取与发布点。当前 `MetadataDelivery` 只有接口声明，不能算作已接通。

所有账号 Cookie 必须留在官方直连链路和加密本地存储中，不发送至第三方协议服务。第三方 unblock/音源替换不是歌词、封面、二维码或漫游故障的默认修复方案。
