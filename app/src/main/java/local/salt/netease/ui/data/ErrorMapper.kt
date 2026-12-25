package local.salt.netease.ui.data

import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.metadata.LyricParseException
import java.io.IOException

object ErrorMapper {
    fun accountLoginMessage(error: Throwable): String = when (error) {
        is NcmException, is IOException -> message(error)
        else -> "无法验证网易云登录状态，请重试或使用扫码登录"
    }

    fun qrMessage(error: Throwable): String {
        if (error is NcmException) {
            val code = error.businessCode ?: error.httpStatus
            return when (code) {
                8821 -> "网易云未批准本次登录（8821）。请检查网易云音乐 App 的安全提示，或改用其他登录方式。"
                null -> message(error)
                else -> "扫码登录未完成（$code）。" + message(error)
            }
        }
        // A client exception can contain the full polling URL, including the QR key.
        return if (error is IOException) message(error) else "扫码登录失败，请刷新二维码"
    }

    /** A list request identifies a service operation, not an individual removed song. */
    fun discoveryListMessage(error: Throwable): String = when (error) {
        is NcmException -> if (error.kind == NcmException.Kind.NOT_FOUND) {
            "服务接口暂不可用（404）"
        } else {
            message(error)
        }
        is IOException -> message(error)
        else -> "暂时无法获取列表，请稍后重试"
    }

    fun message(error: Throwable): String = when (error) {
        is LyricParseException -> "歌词格式暂不支持"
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
