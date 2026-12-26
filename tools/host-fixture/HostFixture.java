package local.salt.netease.qa.synthetic;

import android.app.Instrumentation;
import android.content.ContentProviderClient;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import java.util.concurrent.atomic.*;
import local.salt.netease.audio.*;
import local.salt.netease.diagnostics.PlaybackDiagnostics;
import local.salt.netease.handoff.RemoteHostAdapter;
import local.salt.netease.model.Song;
import local.salt.netease.metadata.HostLyricZip;
import local.salt.netease.playback.*;

/** Test APK only. Use a synthetic transport with user consent to replace Salt's queue.
 * Never package in the bridge, never consult the user's account or request real media. */
public final class HostFixture extends Instrumentation {
    static final String TAG = "SaltFixture";
    static final String ACCOUNT = "qa-offline-synthetic";
    static final long TRACK = 900000000000121L;
    final AtomicBoolean offline = new AtomicBoolean();
    final AtomicInteger ahead = new AtomicInteger(), demand = new AtomicInteger(), waits = new AtomicInteger();
    final AtomicReference<PlaybackState> last = new AtomicReference<>(PlaybackState.IDLE);
    private int duration;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        duration = "long".equals(args.getString("test")) ? 42 : 16;
        start();
    }
    static byte[] wave() {
        int rate=44100, size=rate*4*60;
        ByteBuffer b=ByteBuffer.allocate(44+size).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46464952).putInt(size+36).putInt(0x45564157).putInt(0x20746d66)
            .putInt(16).putShort((short)1).putShort((short)2).putInt(rate).putInt(rate*4)
            .putShort((short)4).putShort((short)16).putInt(0x61746164).putInt(size);
        // Quiet fixed-frequency metering signal with one gentle pulse per second.
        for (int i=0;i<size/4;i++) {
            double t=(i%rate)/(double)rate;
            short value=(short)((190+250*Math.exp(-t*10))*Math.sin(2*Math.PI*330*t));
            b.putShort(value).putShort(value);
        }
        return b.array();
    }
    // Preload only the signed synthetic queue, using an isolated in-memory client.
    // This is a host renderer test, independent of any service or login.
    @SuppressWarnings("unchecked")
    private Closeable seed(QueueSnapshot queue) throws Exception {
        Class<?> api = Class.forName("local.salt.netease.ncmapi.NeteaseClient");
        Class<?> bridge = Class.forName("local.salt.netease.metadata.HostMetadataBridge");
        Closeable memory = (Closeable)api.getMethod("create").invoke(null);
        bridge.getMethod("initialize", api).invoke(null, memory);
        bridge.getMethod("stage", QueueSnapshot.class, boolean.class).invoke(null, queue, false);
        Field active = bridge.getDeclaredField("active");
        active.setAccessible(true);
        Object state = Objects.requireNonNull(active.get(null));
        Field cache = state.getClass().getDeclaredField("cache");
        cache.setAccessible(true);
        Map<String,byte[]> items = (Map<String,byte[]>) cache.get(state);
        android.graphics.Bitmap cover = android.graphics.Bitmap.createBitmap(384,384,
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(cover);
        canvas.drawColor(0xff0a6759);
        android.graphics.Paint ink = new android.graphics.Paint(1);
        ink.setColor(0xffffba24);
        canvas.drawCircle(192,192,132,ink);
        ink.setColor(0xff152451);
        ink.setTextSize(76);
        ink.setTextAlign(android.graphics.Paint.Align.CENTER);
        canvas.drawText("QA",192,215,ink);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        cover.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
        cover.recycle();
        StringBuilder lrc = new StringBuilder();
        for (int i=0;i<60;i+=3)
            lrc.append(String.format(Locale.ROOT,"[00:%02d.00]Salt QA line %02d\n",i,i/3+1));
        items.put("art",out.toByteArray());
        items.put("lyric", Objects.requireNonNull(HostLyricZip.build(TRACK,queue.getStartEntryId(),
                lrc.toString(),null,null)));
        Log.i(TAG,"METADATA_SEEDED");
        return () -> {
            try { bridge.getMethod("clear").invoke(null); }
            catch (ReflectiveOperationException e) { throw new IOException(e); }
            finally { memory.close(); }
        };
    }

    @Override public void onStart() {
        Context app = getTargetContext();
        boolean initialTrace = FdTracePreferences.requested(app);
        Bundle result = new Bundle();
        int status = 0;
        try (ContentProviderClient client = app.getContentResolver().acquireContentProviderClient("local.salt.netease.audio")) {
            Object provider = client.getLocalContentProvider();
            Field runtime = provider.getClass().getDeclaredField("runtime");
            runtime.setAccessible(true);
            Object original = runtime.get(provider);
            byte[] bytes = wave();
            AudioSourceResolver resolver = new AudioSourceResolver() {
                @Override public void requireCurrentAccount(String key) {
                    if (!ACCOUNT.equals(key)) throw new IllegalArgumentException("not a fixture");
                }
                @Override public AudioGrant resolve(String id,long song,AudioSourceInfo.Level level,CancellationToken token) {
                    requireCurrentAccount(id);
                    if(song!=TRACK) throw new IllegalArgumentException("not a fixture");
                    return new AudioGrant(id,song,AudioSourceInfo.of(level,"lossless","wav",1411200,600,1),
                            "https://fixture.invalid/qa",Collections.emptyMap(), System.currentTimeMillis());
                }
            };
            try (AudioProviderRuntime fixture = new AudioProviderRuntime(app,resolver)) {
                Field transport = AudioProviderRuntime.class.getDeclaredField("transport");
                transport.setAccessible(true);
                transport.set(fixture,(HttpTransport)(request,token) -> {
                    token.throwIfCancelled();
                    if(offline.get()){waits.incrementAndGet();throw new java.net.UnknownHostException("fixture");}
                    int start=(int)request.getRangeStart(),end=Math.min(bytes.length-1,(int)request.getRangeEnd());
                    if(Thread.currentThread().getName().equals("SaltReadAhead")) ahead.incrementAndGet();
                    else demand.incrementAndGet();
                    Map<String,String> h=new HashMap<>();
                    h.put("Content-Range","bytes "+start+"-"+end+"/"+bytes.length);
                    h.put("ETag","\"qa-wav-v1\"");
                    return new HttpTransport.Response(206,h,end-start+1,new ByteArrayInputStream(bytes,start,end-start+1));
                });
                FdTracePreferences.setRequested(app,true);
                runtime.set(provider,fixture);
                RemoteHostAdapter adapter=new RemoteHostAdapter(app);
                String uri=fixture.uriFor(new AudioRequest(ACCOUNT,TRACK,AudioSourceInfo.Level.LOSSLESS,1)).toString();
                PlaybackRequest r=PlaybackRequest.create(Collections.singletonList(
                        new Song(TRACK,"Salt QA · 330 Hz","Synthetic","Offline","",60000,0,true)),0,0,"fixture");
                QueueSnapshot q=QueueSnapshot.prepare(r,Collections.singletonList(
                        r.getEntries().get(0).withAudio(uri,bytes.length,null)));
                try {
                    Log.i(TAG,"READY");
                    for(int i=0;i<100 && !adapter.getCapabilities().hasQueueSubmission();i++) SystemClock.sleep(200);
                    if(!adapter.getCapabilities().hasQueueSubmission()) throw new IllegalStateException("no host");
                    SystemClock.sleep(1500);
                    try (Closeable meta = seed(q)) {
                    adapter.submit(q,receipt -> {
                        PlaybackState state=receipt.getState();
                        if(last.getAndSet(state)!=state) Log.i(TAG,"receipt="+state);
                    });
                    for(int t=0;t<duration;t++) {
                        if(t==6) offline.set(true);
                        if(t==12) offline.set(false);
                        SystemClock.sleep(1000);
                        Log.i(TAG,"second="+(t+1)+" offline="+offline.get()+" demand="+demand+" ahead="+ahead+" waits="+waits);
                    }
                    status=last.get()==PlaybackState.PLAYING && ahead.get()>0 ? -1:0;
                    }
                } finally {
                    adapter.cancel(q.getRequestId());
                    SystemClock.sleep(450);
                    adapter.close();
                    runtime.set(provider,original);
                }
            }
        } catch(Throwable e) {
            Log.e(TAG,"failure="+e.getClass().getSimpleName()+" at="+e.getStackTrace()[0]);
        } finally {
            FdTracePreferences.setRequested(app,initialTrace);
            for(String line:PlaybackDiagnostics.report().split("\n")) {
                if (line.contains("FD_TRACE") || line.contains("AUDIO_RANGE_READ") || line.contains("PROVIDER_READY"))
                    Log.i(TAG,line);
            }
            result.putInt("ahead",ahead.get());
            result.putInt("demand",demand.get());
            finish(status,result);
        }
    }
}
