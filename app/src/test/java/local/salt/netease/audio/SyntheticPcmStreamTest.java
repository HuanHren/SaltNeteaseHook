package local.salt.netease.audio;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.net.SocketTimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** No real music/network: a three-second synthetic diagnostic tone exposes holes and early EOF. */
public class SyntheticPcmStreamTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void fragmentedPcmWithOneTransientFaultRemainsCompleteAndNonSilent() throws Exception {
        int rate = 8000;
        int samples = rate * 3;
        ByteBuffer wav = ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN);
        wav.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + samples * 2);
        wav.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16);
        wav.putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2);
        wav.putShort((short) 2).putShort((short) 16);
        wav.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(samples * 2);
        for (int i = 0; i < samples; i++) {
            wav.putShort((short) (12000 * Math.sin(2 * Math.PI * 440 * i / rate)));
        }
        byte[] source = wav.array();
        AtomicInteger requests = new AtomicInteger();
        HttpTransport transport = new AudioTestSupport.FakeTransport((request, token) -> {
            if (requests.incrementAndGet() == 12) throw new SocketTimeoutException("synthetic");
            long start = request.getRangeStart();
            long end = Math.min(request.getRangeEnd(), start + 776L);
            return AudioTestSupport.partial(source,
                    new HttpTransport.Request(request.getUrl(), request.getHeaders(), start, end));
        });
        AudioBlobStore store = new AudioBlobStore(temp.newFolder("pcm"));
        AudioDownloader downloader = new AudioDownloader(store, transport, Runnable::run);
        try (RangedAudioReader reader = new RangedAudioReader(AudioTestSupport.grant("fixture", 1, 1),
                store, transport, downloader, null, 4096, 4)) {
            assertEquals(source.length, reader.length(CancellationToken.NONE));
            byte[] assembled = new byte[source.length];
            int offset = 0;
            while (offset < assembled.length) {
                int n = reader.read(offset, assembled, offset, Math.min(997, assembled.length - offset),
                        CancellationToken.NONE);
                assertTrue("Unexpected playback EOF at byte " + offset, n > 0);
                offset += n;
            }
            assertArrayEquals(source, assembled);
            assertEquals(-1, reader.read(offset, new byte[1], 0, 1, CancellationToken.NONE));
            ByteBuffer pcm = ByteBuffer.wrap(assembled).order(ByteOrder.LITTLE_ENDIAN);
            for (int second = 0; second < 3; second++) {
                long energy = 0;
                for (int frame = 0; frame < rate; frame++) {
                    int value = pcm.getShort(44 + 2 * (second * rate + frame));
                    energy += (long) value * value;
                }
                assertTrue("Unexpected silent PCM interval at " + second, energy > 1_000_000L);
            }
        } finally { downloader.close(); }
    }
}
