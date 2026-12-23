package local.salt.netease.handoff;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import local.salt.netease.model.AudioSource;
import local.salt.netease.model.Song;
import local.salt.netease.playback.PlaybackRequest;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;

/** Bounded, streamable manifest format. Credentials and full URLs are never logged. */
public final class QueueManifestCodec {
    private QueueManifestCodec() {
    }

    public static String write(QueueSnapshot snapshot) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("protocol", 1);
        root.put("requestId", snapshot.getRequestId());
        root.put("queueId", snapshot.getQueueId());
        root.put("revision", snapshot.getRevision());
        root.put("sessionEpoch", snapshot.getSessionEpoch());
        root.put("startIndex", snapshot.getStartIndex());
        root.put("skippedCount", snapshot.getSkippedCount());
        JSONArray entries = new JSONArray();
        for (QueueEntry entry : snapshot.getEntries()) {
            Song song = entry.getSong();
            JSONObject item = new JSONObject();
            item.put("entryId", entry.getEntryId());
            item.put("songId", song.getId());
            item.put("title", song.getName());
            item.put("artists", song.getArtists());
            item.put("album", song.getAlbum());
            item.put("cover", song.getPicUrl());
            item.put("durationMs", song.getDurationMs());
            item.put("fee", song.getFee());
            item.put("playable", song.isPlayable());
            item.put("reason", song.getRecommendReason());
            item.put("audioUri", entry.getAudioUri());
            item.put("size", entry.getSize());
            AudioSource source = entry.getAudioSource();
            if (source != null) {
                item.put("requestedLevel", source.getRequestedLevel());
                item.put("actualLevel", source.getLevel());
                item.put("format", source.getFormat());
                item.put("bitrate", source.getBitrate());
            }
            entries.put(item);
        }
        root.put("entries", entries);
        return root.toString();
    }

    public static QueueSnapshot read(String value)
            throws JSONException, QueueSnapshot.PreparationException {
        JSONObject root = new JSONObject(value);
        if (root.optInt("protocol") != 1) {
            throw new JSONException("Unsupported queue manifest protocol");
        }
        String requestId = root.getString("requestId");
        String queueId = root.getString("queueId");
        long revision = root.getLong("revision");
        long epoch = root.optLong("sessionEpoch", 0L);
        int start = root.getInt("startIndex");
        JSONArray array = root.getJSONArray("entries");
        List<QueueEntry> entries = new ArrayList<>(array.length());
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            Song song = new Song(item.getLong("songId"), item.getString("title"),
                    item.optString("artists"), item.optString("album"), item.optString("cover"),
                    item.optLong("durationMs"), item.optInt("fee"),
                    item.optBoolean("playable", true), item.optString("reason"));
            AudioSource source = item.has("requestedLevel")
                    ? new AudioSource(item.getString("audioUri"), item.getString("requestedLevel"),
                    item.optString("actualLevel"), item.optString("format", "unknown"),
                    item.optLong("bitrate")) : null;
            entries.add(QueueEntry.resolved(item.getString("entryId"), song,
                    item.getString("audioUri"), item.optLong("size"), source));
        }
        PlaybackRequest request = new PlaybackRequest(requestId, queueId, revision, epoch,
                "MANIFEST", entries, start);
        return QueueSnapshot.prepare(request, entries).withSkippedCount(root.optInt("skippedCount"));
    }
}
