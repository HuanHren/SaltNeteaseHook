package local.salt.netease;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import local.salt.netease.model.Song;
import local.salt.netease.net.NeteaseApi;
import local.salt.netease.playback.PlaybackRequest;
import local.salt.netease.playback.QueueEntry;

/** Debug-only local audio fixture. No Netease request or account data is used. */
final class LocalQueueProbe {
    private LocalQueueProbe() {
    }

    static boolean isEnabled() {
        return true;
    }

    static PlaybackRequest create(Context context, int kind) throws IOException {
        File root = new File("/storage/emulated/0/Music", "queue-probe");
        List<QueueEntry> entries = new ArrayList<>();
        int start;
        String prefix;
        if (kind == 1) {
            prefix = "repeat";
            add(entries, root, prefix, "A1", 1L, "本地 A");
            add(entries, root, prefix, "B", 2L, "本地 B");
            add(entries, root, prefix, "A2", 1L, "本地 A");
            add(entries, root, prefix, "C", 3L, "本地 C");
            start = 2;
        } else {
            prefix = kind == 3 ? "q2" : kind == 2 ? "q1" : "abc";
            if (kind == 3) {
                add(entries, root, prefix, "C", 3L, "本地 C");
                add(entries, root, prefix, "B", 2L, "本地 B");
                add(entries, root, prefix, "A", 1L, "本地 A");
            } else {
                add(entries, root, prefix, "A", 1L, "本地 A");
                add(entries, root, prefix, "B", 2L, "本地 B");
                add(entries, root, prefix, "C", 3L, "本地 C");
            }
            start = 1;
        }
        return new PlaybackRequest(UUID.randomUUID().toString(), UUID.randomUUID().toString(), 1L,
                NeteaseApi.get(context).getSessionEpoch(), "LOCAL_PROBE", entries, start);
    }

    private static void add(List<QueueEntry> entries, File root, String prefix, String label,
                            long songId, String title) throws IOException {
        String fileLabel = label.startsWith("A") ? "A" : label;
        File file = new File(root, fileLabel + ".wav");
        if (!file.isFile() || file.length() <= 0L) {
            throw new IOException("缺少本地测试音频：" + fileLabel + ".wav");
        }
        Song song = new Song(songId, title, "本地实验", "P1", "", 0L, 0, true);
        String entryId = "probe-" + prefix + "-" + label;
        entries.add(QueueEntry.resolved(entryId, song, Uri.fromFile(file).toString(), file.length(),
                null));
    }
}
