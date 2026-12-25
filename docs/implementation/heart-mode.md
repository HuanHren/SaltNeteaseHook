# 心动模式接入依据与界限

- 请求依据：MFC-Creations/NeteaseCloudMusicApi `eca6c3f427c17b8841ba12b72e832ce7324d9af5` 的 `module/playmode_intelligence_list.js`，默认加密方式由其 `util/request.js` 与 `util/config.json` 确认是 EAPI。端点 `/api/playmode/intelligence/list`，字段 `songId`、`playlistId`、`startMusicId`、`type=fromPlayOne`、`count=1`。
- 返回形状参照文档 https://hana-music-api.netlify.app/api/recommend/playmode-intelligence-list ，以及独立公开的接口样例 https://s.apifox.cn/d1527336-205c-49ac-91a4-973c853109c6/api-99507439 。只解析 `data[].songInfo`（歌曲实体）及可选 `recommended`，拒绝无/错 ID、空标题，不推导权限；保留歌曲原有 privilege。
- 仅从真实正数 ID 的歌单、已载入的可播放种子歌曲手动获取。服务可能限制歌单类型（例如仅部分个人歌单），不支持时显示错误，不用私人 FM 假装成功。页面的合成喜欢列表不是实际歌单 ID，不直接用它调用；若实际喜欢歌单出现在正常创建歌单列表，可从该歌单进入。
- 获取结果只创建带账号/会话代次的预览，不改变当前队列。只有用户点“播放该批次（替换当前播放队列）”才交给现有椒盐原生队列。批次不追加、不自动循环。
- 仅合成 MockEngine 请求映射/返回及预览与播放分离测试；没有真实服务、账号、音频或真机验证。此次分支未执行 Gradle（集成端串行运行）。
