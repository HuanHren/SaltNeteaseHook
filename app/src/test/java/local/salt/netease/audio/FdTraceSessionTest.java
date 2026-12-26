package local.salt.netease.audio;
import org.junit.Test;
import static org.junit.Assert.*;

public class FdTraceSessionTest {
    private static final String URI = "content://local.salt.netease.audio/audio/123/exhigh/-1/accountsecret/hmacsecret";
    @Test public void sharedEphemeralKeyMatchesUriButDoesNotExposeIt() {
        byte[] key = new byte[32]; key[0] = 1;
        FdTraceSession bridge = new FdTraceSession(key);
        FdTraceSession host = new FdTraceSession(key);
        String alias = bridge.alias(URI);
        assertNotNull(alias);
        assertTrue(alias.matches("src-[a-f0-9]{24}"));
        assertEquals(alias, host.alias(URI));
        assertNotEquals(alias, host.alias(URI.replace("123","124")));
        key[0] = 2;
        assertNotEquals(alias, new FdTraceSession(key).alias(URI));
        assertEquals(alias, bridge.alias(URI)); // defensive key clone
        assertFalse(alias.contains("secret"));
        assertEquals(bridge.bindingAlias("q","entry"), host.bindingAlias("q","entry"));
        assertNotEquals(bridge.bindingAlias("q","entry"), host.bindingAlias("q","entry2"));
        assertNotEquals(bridge.bindingAlias("q","entry"), host.bindingAlias("qentry",""));
        assertNull(bridge.bindingAlias(null,"entry"));
    }
    @Test public void rejectsForeignAndMalformedUris() {
        FdTraceSession trace = new FdTraceSession(new byte[32]);
        for (String source : new String[]{null, "https://example.invalid/song?secret=1",
                URI + "?redirect=secret", URI + "#secret", URI + "/extra",
                URI.replace("local.salt.netease.audio", "local.salt.netease.audio.example"),
                URI.replace("content://", "file://"), URI.replace("123", "x")}) {
            assertNull(trace.alias(source));
        }
    }

    @Test public void reportOnlyAllowsTypedTraceFields() {
        local.salt.netease.diagnostics.PlaybackDiagnostics.clearForTests();
        try {
            String alias = new FdTraceSession(new byte[32]).alias(URI);
            local.salt.netease.diagnostics.PlaybackDiagnostics.success(null, null,
                    local.salt.netease.diagnostics.PlaybackDiagnostics.Stage.FD_TRACE, 0,
                    "step=proxy_open source=" + alias + " fd=fd-12 monoMs=123456 raw=" + URI
                        + " source=accountsecret source=not-an-alias token=bad");
            String report = local.salt.netease.diagnostics.PlaybackDiagnostics.report();
            assertTrue(report.contains("step=proxy_open source=" + alias + " fd=fd-12 monoMs=123456"));
            assertFalse(report.contains("accountsecret"));
            assertFalse(report.contains("token=bad"));
            assertFalse(report.contains("content://"));
        } finally { local.salt.netease.diagnostics.PlaybackDiagnostics.clearForTests(); }
    }
}
