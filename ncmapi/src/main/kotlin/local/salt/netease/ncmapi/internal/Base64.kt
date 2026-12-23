package local.salt.netease.ncmapi.internal

/** Small RFC 4648 codec so minSdk 24 does not depend on java.util.Base64 (API 26). */
internal object Base64 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val reverse = IntArray(256) { -1 }.also { table ->
        ALPHABET.forEachIndexed { index, char -> table[char.code] = index }
    }

    fun encode(bytes: ByteArray): String {
        val output = StringBuilder((bytes.size + 2) / 3 * 4)
        var index = 0
        while (index < bytes.size) {
            val a = bytes[index++].toInt() and 0xff
            val b = if (index < bytes.size) bytes[index++].toInt() and 0xff else -1
            val c = if (index < bytes.size) bytes[index++].toInt() and 0xff else -1
            output.append(ALPHABET[a ushr 2])
            output.append(ALPHABET[((a and 3) shl 4) or (if (b < 0) 0 else b ushr 4)])
            output.append(if (b < 0) '=' else ALPHABET[((b and 15) shl 2) or (if (c < 0) 0 else c ushr 6)])
            output.append(if (c < 0) '=' else ALPHABET[c and 63])
        }
        return output.toString()
    }

    fun decode(text: String): ByteArray {
        require(text.length % 4 == 0) { "Invalid base64 length" }
        val output = ArrayList<Byte>(text.length / 4 * 3)
        var index = 0
        while (index < text.length) {
            val last = index + 4 == text.length
            val a = value(text[index])
            val b = value(text[index + 1])
            val cChar = text[index + 2]
            val dChar = text[index + 3]
            require(cChar != '=' || last) { "Invalid base64 padding" }
            require(dChar != '=' || last) { "Invalid base64 padding" }
            val c = if (cChar == '=') 0 else value(cChar)
            val d = if (dChar == '=') 0 else value(dChar)
            require(cChar != '=' || dChar == '=') { "Invalid base64 padding" }
            output += ((a shl 2) or (b ushr 4)).toByte()
            if (cChar != '=') output += ((b shl 4) or (c ushr 2)).toByte()
            if (dChar != '=') output += ((c shl 6) or d).toByte()
            index += 4
        }
        return ByteArray(output.size, output::get)
    }

    private fun value(char: Char): Int {
        require(char.code < reverse.size && reverse[char.code] >= 0) { "Invalid base64 character" }
        return reverse[char.code]
    }
}
