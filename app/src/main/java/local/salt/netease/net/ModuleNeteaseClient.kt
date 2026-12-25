package local.salt.netease.net

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import local.salt.netease.ncmapi.NeteaseClient
import local.salt.netease.ncmapi.transport.NcmLogger

/** Provider, repository and queue handoff run in the same module process. Use exactly
 * one initialized credential/session owner; no independent cached account snapshots. */
object ModuleNeteaseClient {
    @Volatile private var instance: NeteaseClient? = null

    private val qrLogger = object : NcmLogger {
        private val status = Regex("""NCM (/weapi/login/qrcode/unikey/|/api/login/qrcode/client/login|/weapi/nuser/account/get/) attempt=\d+ http=\d+ code=-?\d+""")
        override fun debug(message: String) {
            if (status.matches(message)) Log.d("SaltNeteaseQr", message)
        }
        override fun warn(message: String) = Unit
    }

    @JvmStatic fun get(context: Context): NeteaseClient = instance ?: synchronized(this) {
        instance ?: NeteaseClient.create(context.applicationContext ?: context,
            logger = if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
                qrLogger else NcmLogger.None).also { instance = it }
    }
}
