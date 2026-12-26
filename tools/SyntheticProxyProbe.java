package local.salt.netease.audio;

import android.content.Context;
import android.os.*;
import android.os.storage.StorageManager;
import android.system.Os;
import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.*;
import local.salt.netease.model.Song;
import local.salt.netease.playback.*;

/** Standalone adb shell fixture. No playback, installation, external network or account access. */
public final class SyntheticProxyProbe {
    static final int BLOCK = 256 * 1024;
    static final String URI = "content://fixture/synthetic";
    static final byte[] PCM = AudioTestSupport.bytes(20 * BLOCK, 3);
    static final CacheAccessGate gate = new CacheAccessGate();
    static final AtomicBoolean offline = new AtomicBoolean();
    static final AtomicInteger network = new AtomicInteger();
    static final AtomicInteger ahead = new AtomicInteger();
    static final AtomicInteger errors = new AtomicInteger();

    static ParcelFileDescriptor open(StorageManager storage, Handler handler, File dir) throws Exception {
        HttpTransport transport = (request, token) -> {
            if (offline.get()) {
                errors.incrementAndGet();
                throw new java.net.UnknownHostException("fixture offline");
            }
            network.incrementAndGet();
            System.out.println("synthetic HTTP block=" + request.getRangeStart()/BLOCK
                    + " thread=" + Thread.currentThread().getName());
            if (Thread.currentThread().getName().equals("SaltReadAhead")) ahead.incrementAndGet();
            return AudioTestSupport.partial(PCM, request);
        };
        AudioBlobStore store = new AudioBlobStore(dir);
        RangedAudioReader reader = new RangedAudioReader(AudioTestSupport.grant("fixture",1,2),
                store, transport, new AudioDownloader(store,transport,Runnable::run), null,BLOCK,16,() -> 1000L);
        AuthorizedProxyFileDescriptorCallback cb = new AuthorizedProxyFileDescriptorCallback(
                new LeasedAudioReadSession(reader,gate.open()));
        ParcelFileDescriptor file = storage.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY,cb,handler);
        cb.register(ProxyIdentity.of(file),URI);
        return file;
    }

    static void read(ParcelFileDescriptor file, int start, int length) throws Exception {
        byte[] out = new byte[length];
        for (int pos=0; pos<length;) {
            int n = Os.pread(file.getFileDescriptor(),out,pos,length-pos,start+pos);
            if (n<=0) throw new AssertionError("early EOF");
            pos+=n;
        }
        if (!Arrays.equals(out,Arrays.copyOfRange(PCM,start,start+length))) throw new AssertionError("bytes");
    }

    public static void main(String[] args) throws Exception {
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            System.err.println("FAIL " + e.getClass().getSimpleName() + " " + e.getMessage());
            System.exit(1);
        });
        Looper.prepareMainLooper();
        Class<?> at = Class.forName("android.app.ActivityThread");
        Object thread = at.getMethod("systemMain").invoke(null);
        Context context = (Context)at.getMethod("getSystemContext").invoke(thread);
        HandlerThread lane = new HandlerThread("FixtureProxy");
        lane.start();
        Handler handler = new Handler(lane.getLooper());
        StorageManager storage = context.getSystemService(StorageManager.class);
        PlaybackRequest request = PlaybackRequest.create(Collections.singletonList(
                new Song(1,"fixture","fixture","","",120000,0,true)),0,1,"test");
        QueueSnapshot queue = QueueSnapshot.prepare(request,Collections.singletonList(
                request.getEntries().get(0).withAudio(URI,PCM.length,null)));
        DecoderRegistry.stage(queue);
        File dir = new File(args[0]);
        try (ParcelFileDescriptor probe = open(storage,handler,dir);
             ParcelFileDescriptor current = open(storage,handler,dir)) {
            String key = ProxyIdentity.of(current);
            if (key == null || key.equals(ProxyIdentity.of(probe))) throw new AssertionError("ambiguous");
            read(probe,0,BLOCK);
            if (ahead.get()!=0) throw new AssertionError("probe prefetched");
            String fd = DecoderRegistry.INSTANCE.observe(queue.getRequestId(),queue.getQueueId(),
                    queue.getStartEntryId(),key,1,true);
            if (!"fd-2".equals(fd)) throw new AssertionError("wrong owner");
            read(current,0,BLOCK);
            for (int i=0; i<100 && ahead.get()<4; i++) Thread.sleep(25);
            Thread.sleep(100);
            // Kernel read-ahead may advance FUSE beyond the user-space pread.
            if (ahead.get()<4) throw new AssertionError("ahead="+ahead.get());
            offline.set(true);
            int requests=network.get();
            read(current,BLOCK,3*BLOCK);
            if (requests!=network.get()) throw new AssertionError("cache miss");
            Thread restore = new Thread(() -> {
                for (int i=0; i<200 && errors.get()==0; i++) SystemClock.sleep(10);
                SystemClock.sleep(200);
                offline.set(false);
            });
            restore.start();
            read(current,8*BLOCK,65536);
            restore.join();
            if (errors.get()==0) throw new AssertionError("missing outage");
            read(current,12*BLOCK,4096);
            DecoderRegistry.stage(null);
            System.out.println("PASS distinct AppFuse descriptors, metadata isolation, at least 4 speculative requests, exact offline and resumed reads, seek");
        }
        for (int i=0; i<100 && gate.isActive(); i++) Thread.sleep(25);
        if (gate.isActive()) throw new AssertionError("lease");
        System.out.println("PASS both release callbacks");
        lane.quitSafely();
        System.exit(0);
    }
}
