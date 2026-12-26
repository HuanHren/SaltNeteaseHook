package local.salt.netease.ncmapi.internal

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import local.salt.netease.ncmapi.model.Album
import local.salt.netease.ncmapi.model.Artist
import local.salt.netease.ncmapi.model.PlaylistBrief
import local.salt.netease.ncmapi.model.Song
import local.salt.netease.ncmapi.model.SongPrivilege
import local.salt.netease.ncmapi.model.UserProfile

internal val NcmJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
    encodeDefaults = true
}

internal fun JsonObject.obj(name: String): JsonObject? = this[name] as? JsonObject
internal fun JsonObject.array(name: String): JsonArray? = this[name] as? JsonArray
internal fun JsonObject.primitive(name: String): JsonPrimitive? = this[name] as? JsonPrimitive
internal fun JsonObject.string(name: String): String? = primitive(name)?.contentOrNull
internal fun JsonObject.long(name: String): Long? =
    primitive(name)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }

internal fun JsonObject.int(name: String): Int? =
    primitive(name)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

internal fun JsonObject.bool(name: String): Boolean? =
    primitive(name)?.let { it.booleanOrNull ?: it.contentOrNull?.toBooleanStrictOrNull() }

internal fun JsonObject.objects(name: String): List<JsonObject> =
    array(name)?.mapNotNull { it as? JsonObject }.orEmpty()

internal fun JsonElement?.asObject(): JsonObject? = this as? JsonObject

private fun JsonObject.artwork(vararg fields: String): String? {
    val value = fields.firstNotNullOfOrNull { string(it)?.trim()?.takeIf { value -> value.isNotEmpty() && !value.equals("null", true) } }
        ?: return null
    return when {
        value.startsWith("http://", ignoreCase = true) -> "https://" + value.substring(7)
        value.startsWith("//") -> "https:$value"
        else -> value
    }
}

internal fun artistFrom(json: JsonObject): Artist = Artist(
    id = json.long("id") ?: 0,
    name = json.string("name").orEmpty(),
    aliases = (json.array("alias") ?: json.array("alia")).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
    pictureUrl = json.artwork("picUrl", "img1v1Url", "avatarUrl"),
    albumSize = json.int("albumSize"),
    musicSize = json.int("musicSize"),
)

internal fun artistsFrom(json: JsonObject): List<Artist> {
    val artists = json.objects("ar").ifEmpty { json.objects("artists") }
    if (artists.isNotEmpty()) return artists.map(::artistFrom)
    return json.obj("artist")?.let { listOf(artistFrom(it)) }.orEmpty()
}

internal fun albumFrom(json: JsonObject): Album = Album(
    id = json.long("id") ?: 0,
    name = json.string("name").orEmpty(),
    artists = artistsFrom(json),
    pictureUrl = json.artwork("picUrl", "blurPicUrl", "coverImgUrl"),
    size = json.int("size"),
    publishTimeEpochMs = json.long("publishTime"),
)

internal fun privilegeFrom(json: JsonObject): SongPrivilege = SongPrivilege(
    id = json.long("id") ?: 0,
    fee = json.int("fee"),
    payed = json.int("payed"),
    maxBitrate = json.long("maxBr") ?: json.long("maxbr"),
    playMaxBitrate = json.long("playMaxBr") ?: json.long("playMaxbr"),
    downloadMaxBitrate = json.long("downloadMaxBr") ?: json.long("downloadMaxbr"),
    flag = json.int("flag"),
    st = json.int("st"),
)

internal fun songFrom(
    json: JsonObject,
    privileges: Map<Long, SongPrivilege> = emptyMap(),
    recommendReason: String? = null,
): Song {
    val id = json.long("id") ?: 0
    val privilege = privileges[id]
        ?: json.obj("privilege")?.let(::privilegeFrom)
        ?: json.obj("privileges")?.let(::privilegeFrom)
    // Some recommendation/search responses put picUrl on the song and use a string album.
    // Keep that cover as a fallback instead of requiring a nested al/album object.
    val rootPicture = json.artwork("picUrl", "blurPicUrl", "coverImgUrl")
    val albumJson = json.obj("al") ?: json.obj("album")
    val parsedAlbum = albumJson?.let(::albumFrom)
    val albumName = parsedAlbum?.name?.takeIf { it.isNotBlank() }
        ?: json.string("album").orEmpty()
    val fallbackPicture = rootPicture ?: json.obj("album")?.takeIf {
        val id = parsedAlbum?.id ?: 0L
        id <= 0 || it.long("id") == id
    }?.artwork("picUrl", "blurPicUrl", "coverImgUrl")
    val album = when {
        parsedAlbum != null && parsedAlbum.pictureUrl == null && fallbackPicture != null ->
            parsedAlbum.copy(pictureUrl = fallbackPicture)
        parsedAlbum != null -> parsedAlbum
        albumName.isNotBlank() || rootPicture != null -> Album(
            id = 0,
            name = albumName,
            pictureUrl = rootPicture,
        )
        else -> null
    }
    return Song(
        id = id,
        name = json.string("name").orEmpty(),
        artists = artistsFrom(json),
        album = album,
        durationMs = json.long("dt") ?: json.long("duration") ?: 0,
        fee = json.int("fee") ?: privilege?.fee,
        playable = privilege?.st?.let { it >= 0 } ?: true,
        recommendReason = recommendReason ?: json.string("recommendReason") ?: json.string("reason"),
        privilege = privilege,
    )
}

internal fun playlistFrom(json: JsonObject): PlaylistBrief = PlaylistBrief(
    id = json.long("id") ?: 0,
    name = json.string("name").orEmpty(),
    coverUrl = json.artwork("coverImgUrl", "picUrl"),
    trackCount = json.int("trackCount") ?: json.int("count") ?: 0,
    playCount = json.long("playCount") ?: json.long("playcount") ?: 0,
    creatorId = json.obj("creator")?.long("userId") ?: json.long("userId"),
    creatorName = json.obj("creator")?.string("nickname"),
    subscribed = json.bool("subscribed") ?: false,
    description = json.string("description"),
    tags = json.array("tags").orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
)

internal fun profileFrom(json: JsonObject, account: JsonObject? = null): UserProfile {
    val id = json.long("userId") ?: account?.long("id") ?: account?.long("userId") ?: 0
    return UserProfile(
        accountId = id,
        nickname = json.string("nickname") ?: account?.string("userName").orEmpty(),
        avatarUrl = json.artwork("avatarUrl"),
        signature = json.string("signature"),
        gender = json.int("gender"),
        follows = json.int("follows"),
        followers = json.int("followeds"),
        vipType = json.int("vipType") ?: account?.int("vipType"),
    )
}

internal fun idsJson(ids: List<Long>): String = JsonArray(ids.map { JsonPrimitive(it) }).toString()

internal fun idObjectsJson(ids: List<Long>): String = JsonArray(
    ids.map { id -> JsonObject(mapOf("id" to JsonPrimitive(id))) },
).toString()

internal fun JsonObject.isNullAt(name: String): Boolean = this[name] == null || this[name] == JsonNull
