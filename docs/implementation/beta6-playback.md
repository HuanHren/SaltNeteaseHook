# beta.6 播放中途故障：源码证据与验证边界

用户反馈：中途自动下一首、突然无声但播放进度仍走，硬件音量键无改善。未接触用户设备、音源、账号，不将下列修复称为已验证真机根因。

## 已复现的缺陷

- RangedAudioReader 原先把服务器合法短 HTTP206 当作固定完整块缓存；合成测试请求 70 字节只得到 2 字节，之后返回提前 EOF。修复为分段拼满（或真实 EOF），有界片段数量与严格 Content-Range；对单次暂态 Socket/EOF/408/500/502/503/504 只重试一次当前未提交片段，不重试限流，不把拒绝/异常当作 EOF。
- Android ProxyFileDescriptorCallback 要返回实际字节数，只有真正文件末尾才可短读（https://developer.android.com/reference/android/os/ProxyFileDescriptorCallback#onRead(long,int,byte[])）。-1 是内部 AudioReadSession 的 EOF 表示，不是 Android 字节计数。桥层改为 0；IO 失败仍为 EIO，取消仍为 ECANCELED，不在异常原因暴露 URL。
- 同一打开文件描述符必须保持实际格式/清晰度/试播边界/版本/长度。刷新签名 URL 时保持 cacheKey、已知长度与 validator；已知版本可容许服务省略 ETag，不替换音源或伪造字节。缺少版本且此前已读、又无强 validator 时，续签不能安全证实同一文件，明确失败而不跨版本拼接。已知到期前更新 grant，不使用失效权限。完整磁盘文件 FileChannel 也循环短读并检测不进展或截断。
- 宿主 controllerPlaying=true、outputActive=false、buffering=false 时旧观察器不发布新状态。现发布独立 OUTPUT_UNCONFIRMED（枚举尾部新增，原整数 IPC 值不移动），显示真实观察原因。实际 buffering 仍区分，不调用 next/重置/重新提交；正常结束所触发的椒盐原生队列推进不变。有限后续观测仅读取宿主状态，不调用控制/音量/焦点。

## 诊断

Provider/模块进程 PlaybackDiagnostics 新增 AUDIO_RANGE_READ、AUDIO_GRANT_RENEWAL 记录读取偏移、请求字节数、异常类型与 HTTP 状态；不记录签名 URL、Cookie、Token 或响应体。Host 进程独立 HOST_OUTPUT_OBSERVED 记录 controllerPlaying/outputActive/buffering/playhead/系统 musicActive、音乐音量/静音、连接输出设备类型（不是设备名称或有效路由）。系统活跃或宿主输出 flag 不等于用户能听到 PCM；未观察解码器/物理音频路由。

## 尚未确认

输出仍活跃而真实扬声器无声的原因可能在宿主解码、数字音量、音轨/输出设备、焦点或编码，不可只用进度条推断。需用户真机日志对照出现时刻。没有主动禁用正常自动下一首，也没有第二播放器。独立账号风险：AudioProviderRuntime 首次创建自有 NcmAudioSourceResolver/NeteaseClient，而 UI repo 有另一 AccountSession；initialize 仅加载一次，切换账号后续签可能使用旧会话且 resolver 未校验 URI accountId。由集成负责人独立修复，不在本工作树扩大账号生命周期或缓存改动。

本轮合成测试不访问互联网音乐；ECJ/JUnit 独立执行 RangedAudioReader 和 HostRecoveryController/QueueSnapshot，不占共享 Gradle，Android 回调的 Robolectric 测试交由统一构建运行。
