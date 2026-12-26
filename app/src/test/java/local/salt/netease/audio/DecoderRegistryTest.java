package local.salt.netease.audio;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import local.salt.netease.playback.PlaybackRequest;
import local.salt.netease.playback.QueueSnapshot;
import local.salt.netease.playback.QueueSnapshotTest;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class DecoderRegistryTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private final AtomicLong now = new AtomicLong(500);
    private final AtomicBoolean authorized = new AtomicBoolean(true);
    private final DecoderRegistry registry = new DecoderRegistry(now::get);
    private QueueSnapshot queue;
    private DecoderRegistry.Open probe, decoder;
    private String entry;
    private final byte[] bytes = AudioTestSupport.bytes(65536, 18);
    private final AudioTestSupport.FakeTransport transport = new AudioTestSupport.FakeTransport(
            (req, token) -> AudioTestSupport.partial(bytes, req));

    @Before public void setUp() throws Exception {
        PlaybackRequest req = PlaybackRequest.create(Arrays.asList(
                QueueSnapshotTest.song(8,true), QueueSnapshotTest.song(9,true)), 0,1,"fixture");
        queue = QueueSnapshot.prepare(req, Arrays.asList(
                req.getEntries().get(0).withAudio("content://fixture/a",bytes.length,null),
                req.getEntries().get(1).withAudio("content://fixture/b",bytes.length,null)));
        entry = queue.getStartEntryId();
        registry.replace(queue);
        probe = open("fd-1"); decoder = open("fd-2");
        registry.register("3000_7/2",probe);
        registry.register("3000_7/3",decoder);
    }

    private DecoderRegistry.Open open(String id) throws Exception {
        AudioBlobStore store = new AudioBlobStore(tmp.newFolder());
        RangedAudioReader reader = new RangedAudioReader(AudioTestSupport.grant("fixture",8,1), store,
                transport, new AudioDownloader(store,transport,Runnable::run), null, 1024,16,now::get);
        return new DecoderRegistry.Open("content://fixture/a",id,reader,authorized::get);
    }

    @After public void close() throws Exception {
        registry.replace(null);
        if (probe != null) probe.reader.close();
        if (decoder != null) decoder.reader.close();
    }

    private String confirm(long seq) {
        return registry.observe(queue.getRequestId(),queue.getQueueId(),entry,"3000_7/3",seq,false);
    }

    @Test public void simultaneousProbeAndDecoderCannotBeSelectedByIdenticalUri() throws Exception {
        assertNull(registry.observe(queue.getRequestId(),queue.getQueueId(),entry,null,1,false));
        assertNull(registry.observe("obsolete",queue.getQueueId(),entry,"3000_7/3",3,false));
        assertEquals("fd-2",confirm(2));
        assertNull(probe.scheduler);
        assertNotNull(decoder.scheduler);
        registry.completed(probe,0,512);
        registry.completed(probe,512,512);
        assertEquals(0,transport.requestCount());
        registry.release(probe);
        assertNotNull(decoder.scheduler);
        registry.release(decoder);
        assertNull(decoder.scheduler);
        assertNull(confirm(3));
    }

    @Test public void revokedAccountCannotStartAnotherRangeRequest() throws Exception {
        decoder.reader.requireAccount(authorized::get);
        decoder.reader.length(CancellationToken.NONE);
        authorized.set(false);
        assertThrows(java.io.IOException.class, () ->
                decoder.reader.read(1024,new byte[512],0,512,CancellationToken.NONE));
        assertEquals(1,transport.requestCount());
    }

    @Test public void mismatchedTrackOrRetiredQueueCannotResumeLateWork() {
        assertEquals("fd-2",confirm(1));
        assertNull(registry.observe(queue.getRequestId(),queue.getQueueId(),
                queue.getEntries().get(1).getEntryId(),"3000_7/3",3,false));
        assertNull(confirm(2));
        assertNull(decoder.scheduler);
        assertEquals("fd-2",confirm(4));
        registry.replace(null);
        assertNull(decoder.scheduler);
        assertNull(confirm(5));
    }

    @Test public void expiredHeartbeatRebuildsSchedulerEvenBeforeWatchdogTicks() {
        assertEquals("fd-2",confirm(1));
        CurrentDescriptorReadAhead first = decoder.scheduler;
        now.addAndGet(8001);
        registry.completed(decoder,0,512);
        assertEquals("fd-2",confirm(2));
        assertNotSame(first,decoder.scheduler);
    }

    @Test public void backgroundLeaseExpiresAfterProcessSuspensionAndRevocationStopsRenewal() {
        assertEquals("fd-2",confirm(1));
        now.addAndGet(7200);
        assertEquals("fd-2",confirm(2));
        now.addAndGet(1500);
        registry.checkAccount();
        assertNotNull(decoder.scheduler);
        now.addAndGet(7000);
        registry.checkAccount();
        assertNull(decoder.scheduler);
        assertEquals("fd-2",confirm(3));
        authorized.set(false);
        registry.checkAccount();
        assertNull(decoder.scheduler);
        assertNull(confirm(4));
    }

    @Test public void duplicateSongsCannotReuseAnOldEntriesDescriptor() throws Exception {
        PlaybackRequest req = PlaybackRequest.create(Arrays.asList(
                QueueSnapshotTest.song(8,true),QueueSnapshotTest.song(8,true)),0,1,"duplicate");
        queue = QueueSnapshot.prepare(req, Arrays.asList(
                req.getEntries().get(0).withAudio("content://fixture/a",bytes.length,null),
                req.getEntries().get(1).withAudio("content://fixture/a",bytes.length,null)));
        entry = queue.getStartEntryId();
        registry.replace(queue);
        registry.register("3000_7/3",decoder);
        assertEquals("fd-2",confirm(1));
        entry = queue.getEntries().get(1).getEntryId();
        assertNull(confirm(2));
        assertNull(decoder.scheduler);
    }

    @Test public void criticalPressureAndAmbiguousKeyFailClosed() {
        assertEquals("fd-2",confirm(1));
        registry.pressure(AdaptiveBufferBudget.Pressure.CRITICAL);
        assertNull(decoder.scheduler);
        assertNull(confirm(2));
        registry.pressure(AdaptiveBufferBudget.Pressure.LOW);
        assertEquals("fd-2",confirm(3));
        registry.register("3000_7/3",probe);
        assertNull(decoder.scheduler);
        assertNull(confirm(4));
    }

    @Test public void callbackIdentityIsMountSpecificAndRejectsNonProxyPaths() {
        assertEquals("2000_264/2", ProxyIdentity.parse("/mnt/appfuse/2000_264/2"));
        assertNotEquals(ProxyIdentity.parse("/mnt/appfuse/2000_264/2"),
                ProxyIdentity.parse("/mnt/appfuse/2000_265/2"));
        assertNull(ProxyIdentity.parse("/storage/emulated/0/2"));
        assertNull(ProxyIdentity.parse("/mnt/appfuse/2000_264/2/../3"));
        assertNull(ProxyIdentity.parse(null));
    }
}
