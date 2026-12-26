package local.salt.netease.metadata;

import static org.junit.Assert.*;
import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class HostLyricZipTest {
    @Test public void emptyTimedRowsAreNotAUsableHostTrack() throws Exception {
        assertNull(HostLyricZip.build(90, "fixture", "[00:00.000]  ", null, null));
    }

    @Test public void yrcOnlyUsesSuppliedLineTimeWithoutWordMarkup() throws Exception {
        byte[] bytes = HostLyricZip.buildWithYrc(90, "fixture", "[00:01] ", null, null,
                "{metadata}\n[bad]\n[61507,900](61507,400,0)Test (61907,500,0)row");
        assertNotNull(bytes);
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            assertEquals("track.lrc", zip.getNextEntry().getName());
            assertEquals("[01:01.507]Test row\n", new String(zip.readAllBytes(), StandardCharsets.UTF_8));
        }
        assertNull(HostLyricZip.buildWithYrc(90, "fixture", null, null, null, "[broken]"));
    }

    @Test public void badTimeOnOneLineDoesNotHideOtherTimedLines() throws Exception {
        String raw = "[00:01.50]fixture A\r\n[00:99.00]invalid\r\n[00:03.00]fixture B";
        byte[] bytes = HostLyricZip.build(90, "fixture", raw, null, null);
        assertNotNull(bytes);
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            assertEquals("track.lrc", zip.getNextEntry().getName());
            assertEquals("[00:01.50]fixture A\n[00:03.00]fixture B",
                    new String(zip.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test public void overflowingTimestampCannotSuppressValidOriginalOrBecomeAnotherTime() throws Exception {
        String raw = "[9223372036854775807:00.00]invalid\n[00:03.00]fixture";
        byte[] bytes = HostLyricZip.build(90, "fixture", raw, null, null);
        assertNotNull(bytes);
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            assertEquals("track.lrc", zip.getNextEntry().getName());
            assertEquals("[00:03.00]fixture", new String(zip.readAllBytes(), StandardCharsets.UTF_8));
        }
        assertNull(HostLyricZip.build(90, "fixture", "[00:99.00]invalid", null, null));
    }

    @Test public void nativeTrackEntriesContainOnlySuppliedSyntheticText() throws Exception {
        byte[] bytes = HostLyricZip.build(90, "fixture", "[00:01.50]synthetic line",
                "[00:01.50]synthetic translation", "[00:01.50]synthetic spelling");
        assertNotNull(bytes);
        Map<String, String> files = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[128];
                int size;
                while ((size = zip.read(buffer)) != -1) output.write(buffer, 0, size);
                files.put(entry.getName(), new String(output.toByteArray(), StandardCharsets.UTF_8));
            }
        }
        assertEquals(3, files.size());
        assertEquals("[00:01.50]synthetic line", files.get("track.lrc"));
        assertEquals("[00:01.50]synthetic translation", files.get("track_trans.lrc"));
        assertEquals("[00:01.50]synthetic spelling", files.get("track_pron.lrc"));
    }

    @Test public void malformedOptionalTranslationDoesNotHideValidOriginal() throws Exception {
        byte[] bytes = HostLyricZip.build(90, "fixture", "[00:01.50]synthetic line",
                "[00:99.50]invalid time", "[00:01.50]synthetic spelling");
        assertNotNull(bytes);
        java.util.Set<String> names = new java.util.HashSet<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) names.add(entry.getName());
        }
        assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("track.lrc", "track_pron.lrc")), names);
    }

    @Test public void noOriginalTimedLyricsDoesNotFabricateNativePackage() throws Exception {
        assertNull(HostLyricZip.build(90, "fixture", "", "[00:01]translation only", null));
        assertNull(HostLyricZip.build(90, "fixture", "instrumental text", null, null));
        assertNull(HostLyricZip.build(90, "fixture", "[00:01]" + new String(new char[HostLyricZip.MAX_BYTES]), null, null));
    }
}
