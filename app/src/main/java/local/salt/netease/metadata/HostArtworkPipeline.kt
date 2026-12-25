package local.salt.netease.metadata

import java.net.URI
import local.salt.netease.ncmapi.error.NcmException

/** The cover payload only; no arbitrary URLs or network implementation in this policy. */
internal enum class ArtworkOutcome {
    READY, MISSING_DETAIL, UNAPPROVED_URI, DETAIL_UNAVAILABLE, STALE, ACCESS_DENIED,
    HTTP_FAILURE, BAD_MIME, SOURCE_LIMIT, DECODE_FAILED, PAYLOAD_LIMIT, IO_FAILURE
}

internal data class ArtworkResult(val bytes: ByteArray?, val outcome: ArtworkOutcome) {
    companion object {
        fun failed(outcome: ArtworkOutcome) = ArtworkResult(null, outcome)
    }
}

/** Prefer service-supplied queue art and query exact song metadata only for sparse rows.
 * An unsuccessful CDN fetch never triggers a different URL or rights/access workaround. */
internal suspend fun resolveAuthorizedArtwork(
    raw: String?,
    stillCurrent: () -> Boolean,
    detail: suspend () -> String?,
    fetch: (URI) -> ArtworkResult,
): ArtworkResult {
    if (!stillCurrent()) return ArtworkResult.failed(ArtworkOutcome.STALE)
    val initial = raw?.takeIf { it.length <= 8192 }?.let(HostMetadataBridge::normalizedArtworkUri)
    val selected = if (initial != null) initial else {
        val candidate = try {
            detail()
        } catch (error: Exception) {
            val denied = (error as? NcmException)?.kind in setOf(
                NcmException.Kind.AUTHENTICATION, NcmException.Kind.PERMISSION, NcmException.Kind.RATE_LIMITED)
            return ArtworkResult.failed(if (denied) ArtworkOutcome.ACCESS_DENIED else ArtworkOutcome.DETAIL_UNAVAILABLE)
        }
        if (!stillCurrent()) return ArtworkResult.failed(ArtworkOutcome.STALE)
        if (candidate.isNullOrBlank()) return ArtworkResult.failed(ArtworkOutcome.MISSING_DETAIL)
        candidate.takeIf { it.length <= 8192 }?.let(HostMetadataBridge::normalizedArtworkUri)
            ?: return ArtworkResult.failed(ArtworkOutcome.UNAPPROVED_URI)
    }
    if (!stillCurrent()) return ArtworkResult.failed(ArtworkOutcome.STALE)
    return fetch(selected).takeIf { stillCurrent() } ?: ArtworkResult.failed(ArtworkOutcome.STALE)
}

/** Try full-size quality reductions first, then smaller raster dimensions.
 * The caller never expands an image or changes the safe Binder payload ceiling. */
internal fun fitArtworkPayload(
    initialEdge: Int,
    limit: Int,
    encode: (edge: Int, quality: Int) -> ByteArray?,
): ByteArray? {
    require(initialEdge > 0 && limit > 0)
    val edges = (listOf(initialEdge) + listOf(640, 512, 384, 256).filter { it < initialEdge }).distinct()
    for (edge in edges) {
        for (quality in listOf(80, 68, 56)) {
            val bytes = encode(edge, quality) ?: continue
            if (bytes.size in 1..limit) return bytes
        }
    }
    return null
}
