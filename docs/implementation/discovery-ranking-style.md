# 排行、分类、曲风扩展

请求参数依据 MFC-Creations/NeteaseCloudMusicApi 提交 eca6c3f427c17b8841ba12b72e832ce7324d9af5 的模块 `toplist_detail`、`toplist_artist`、`playlist_catlist`、`top_playlist`、`top_playlist_highquality`、`style_list`、`style_preference`、`style_song`。响应形状参考对应的 hana-music-api 源项目文档（如 https://hana-music-api.netlify.app/api/style/style-preference、https://hana-music-api.netlify.app/api/style/style-song、https://hana-music-api.netlify.app/api/artist/toplist-artist、https://hana-music-api.netlify.app/api/playlist/top-playlist-highquality）。

曲风偏好仅显示服务返回的曲风标签及比例原文，用户选择标签探索曲风歌曲。每日风格推荐的真正设置、配置读取、每日分类推荐列表，在该上游均要求 XEAPI（`recommend_category_set`、`recommend_category_configs`、`recommend_category_songs`），当前客户端仅支持 WEAPI/EAPI，故未实现该三个接口，不把普通曲风浏览或曲风偏好伪装成每日风格推荐设置。

分类热榜用 offset，精品用服务返回 lasttime，曲风用 page.cursor；只在服务明确返回 more=true 且游标不重复时继续。VM 保留失败前的页、合并去重、限制重复游标与不产生新条目的情况。显示榜单更新频率、按地区歌手榜和排行顺序。未进行任何线上账号访问或真实歌曲内容访问；本轮测试只编写，等待集成端串行构建。

FM 垃圾桶补充：上游 radio_fm_trash.js 确认 WEAPI /api/radio/trash/add、songId/alg=RT/time；只对原生播放器已确认的当前 FM 条目（匹配 FM entry、requestId、queueId，正在播放、有可用正播放位置）启用。使用主机返回 playhead 秒数，不补造真实收听时长或使用默认 25 秒。提交需先确认，固定账号代次，禁自动重试；成功仅移出当前 UI 推荐候选，不替换原生播放队列。一般歌曲收藏仍走原有独立接口；FM 专用喜欢/不喜欢 /api/v1/radio/like 在上游只支持 XEAPI，未实现。
