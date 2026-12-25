package local.salt.netease.metadata

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HostArtworkFixtureTest {
    @Test fun syntheticArtworkCanBecomeBoundedHostBitmap() {
        val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.RED)
        val original = ByteArrayOutputStream()
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, original))
        bitmap.recycle()
        val payload = requireNotNull(HostMetadataBridge.encodeArtworkForHost(original.toByteArray()))
        assertTrue(payload.size in 1..HostMetadataBridge.MAX_ART_BYTES)
        val decoded = BitmapFactory.decodeByteArray(payload, 0, payload.size)
        assertNotNull(decoded)
        decoded?.recycle()
    }

    @Test fun emptyAndOversizedImagesAreRejectedBeforeDecoding() {
        assertNull(HostMetadataBridge.encodeArtworkForHost(byteArrayOf()))
        assertNull(HostMetadataBridge.encodeArtworkForHost(ByteArray(HostMetadataBridge.MAX_ART_SOURCE_BYTES + 1)))
    }
}
