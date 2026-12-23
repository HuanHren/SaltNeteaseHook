package local.salt.netease.ui.data

import local.salt.netease.ncmapi.error.NcmException
import java.io.IOException

object ErrorMapper {
    fun message(error: Throwable): String = when (error) {
        is NcmException -> when (error.kind) {
            NcmException.Kind.NETWORK, NcmException.Kind.TIMEOUT -> "网络连接失败，请检查后重试"
            NcmException.Kind.AUTHENTICATION, NcmException.Kind.STALE_ACCOUNT -> "登录已失效，请重新登录"
            NcmException.Kind.PERMISSION -> "当前账号无权使用此内容"
            NcmException.Kind.NOT_FOUND -> "内容不存在或已下架"
            NcmException.Kind.RATE_LIMITED -> "请求过于频繁，请稍后重试"
            NcmException.Kind.DECODE -> "服务返回格式已变化"
            NcmException.Kind.STORAGE -> "本地数据存储失败"
            NcmException.Kind.UNSUPPORTED -> "当前服务暂不支持此能力"
            else -> "操作失败，请稍后重试"
        }
        is IOException -> "网络连接失败，请检查后重试"
        else -> error.message?.take(120) ?: "操作失败，请稍后重试"
    }
}
