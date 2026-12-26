package local.salt.netease.ui

import local.salt.netease.ui.model.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BridgeLaunchDiagnosticsTest {
    @Test fun launchLogNeverCopiesSearchOrExternalIntentValues() {
        val diagnostic = bridgeLaunchDiagnostic(Destination.Search,
            "private-detail", "private user search text", "content://private/token")
        assertEquals("initial destination=Search hasDetail=true hasQuery=true hasSheet=true", diagnostic)
        assertFalse(diagnostic.contains("private"))
        assertFalse(diagnostic.contains("content://"))
    }

    @Test fun blankOrAbsentExtrasAreRecordedOnlyAsUnavailable() {
        assertEquals("initial destination=Discover hasDetail=false hasQuery=false hasSheet=false",
            bridgeLaunchDiagnostic(Destination.Discover, null, "  ", null))
    }
}
