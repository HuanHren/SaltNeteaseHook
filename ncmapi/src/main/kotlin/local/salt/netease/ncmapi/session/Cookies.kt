package local.salt.netease.ncmapi.session

import java.util.Locale

internal object Cookies {
    private const val MAX_COOKIES = 128
    private const val MAX_VALUE_LENGTH = 16 * 1024

    fun parseCookieHeader(raw: String, allowBareMusicU: Boolean = false): Map<String, String> {
        var value = raw.trim()
        if (value.startsWith("Cookie:", ignoreCase = true)) value = value.substring(7).trim()
        if (allowBareMusicU && !value.contains('=') && !value.contains(';') && validValue(value)) {
            return if (value.isEmpty()) emptyMap() else mapOf("MUSIC_U" to value)
        }
        val result = linkedMapOf<String, String>()
        value.split(';').forEach { part ->
            val pair = parsePair(part) ?: return@forEach
            if (!isAttribute(pair.first) && result.size < MAX_COOKIES) result[pair.first] = pair.second
        }
        return result
    }

    fun parseSetCookie(headers: List<String>): Map<String, String?> {
        val result = linkedMapOf<String, String?>()
        headers.forEach { header ->
            val pair = parsePair(header.substringBefore(';')) ?: return@forEach
            val expired = pair.second.isEmpty() || header.split(';').drop(1).any { attribute ->
                val maxAge = attribute.substringAfter('=', "").trim()
                attribute.startsWith("max-age=", ignoreCase = true) &&
                    (maxAge.toLongOrNull()?.let { it <= 0 } == true)
            }
            result[pair.first] = if (expired) null else pair.second
        }
        return result
    }

    fun merge(target: MutableMap<String, String>, changes: Map<String, String?>) {
        changes.forEach { (name, value) ->
            if (value == null) target.remove(name)
            else if (target.size < MAX_COOKIES || target.containsKey(name)) target[name] = value
        }
    }

    fun header(cookies: Map<String, String>): String = buildString {
        appendCookie("os", "pc")
        appendCookie("appver", "2.10.12.201849")
        cookies.forEach { (name, value) ->
            if (!name.equals("os", true) && !name.equals("appver", true)) appendCookie(name, value)
        }
    }

    fun requireLogin(cookies: Map<String, String>) {
        require(!cookies["MUSIC_U"].isNullOrBlank()) { "MUSIC_U is required" }
    }

    private fun StringBuilder.appendCookie(name: String, value: String) {
        if (isNotEmpty()) append("; ")
        append(name).append('=').append(value)
    }

    private fun parsePair(raw: String): Pair<String, String>? {
        val equals = raw.indexOf('=')
        if (equals <= 0) return null
        val name = raw.substring(0, equals).trim()
        var value = raw.substring(equals + 1).trim()
        if (value.length >= 2 && value.startsWith('"') && value.endsWith('"')) {
            value = value.substring(1, value.lastIndex)
        }
        if (!validName(name) || !validValue(value)) return null
        return name to value
    }

    private fun validName(name: String): Boolean =
        name.isNotEmpty() && name.length <= 128 && name.all { char ->
            char.isLetterOrDigit() || char in "!#$%&'*+-.^_`|~"
        }

    private fun validValue(value: String): Boolean =
        value.length <= MAX_VALUE_LENGTH && value.all { it >= ' ' && it != '\u007f' && it != ';' }

    private fun isAttribute(name: String): Boolean = when (name.lowercase(Locale.ROOT)) {
        "expires", "max-age", "domain", "path", "secure", "httponly", "samesite",
        "version", "priority", "partitioned" -> true
        else -> false
    }
}
