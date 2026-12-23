package local.salt.netease.host;

import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XposedHelpers;

/** Reads Salt Player 13.0.0 state without mutating or blocking host playback threads. */
final class Salt1300HostStateReader {
    private final ClassLoader classLoader;

    Salt1300HostStateReader(ClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    HostStateSnapshot read() throws ReflectiveOperationException {
        Class<?> controller = XposedHelpers.findClass(Salt1300Contract.CONTROLLER_CLASS,
                classLoader);
        Object queueFlow = XposedHelpers.getStaticObjectField(
                controller, Salt1300Contract.QUEUE_FLOW);
        Object queue = XposedHelpers.callMethod(queueFlow, "getValue");
        Object normalItems = XposedHelpers.getObjectField(queue, Salt1300Contract.NORMAL_QUEUE);
        List<String> normalIds = songIds(normalItems);

        try {
            Object randomMode = XposedHelpers.getStaticObjectField(
                    XposedHelpers.findClass(Salt1300Contract.QUEUE_MODE_CLASS, classLoader),
                    Salt1300Contract.RANDOM_MODE);
            boolean random = XposedHelpers.getObjectField(
                    queue, Salt1300Contract.QUEUE_MODE) == randomMode;
            Object activeItems = XposedHelpers.getObjectField(queue,
                    random ? Salt1300Contract.RANDOM_QUEUE : Salt1300Contract.NORMAL_QUEUE);
            int activeIndex = XposedHelpers.getIntField(queue,
                    random ? Salt1300Contract.RANDOM_INDEX : Salt1300Contract.NORMAL_INDEX);
            String activeId = songIdAt(activeItems, activeIndex);

            Object currentFlow = XposedHelpers.getStaticObjectField(
                    controller, Salt1300Contract.CURRENT_SONG_FLOW);
            Object currentSong = XposedHelpers.callMethod(currentFlow, "getValue");
            String publishedId = currentSong == null ? null
                    : (String) XposedHelpers.callMethod(currentSong, "getId");
            Object playingFlow = XposedHelpers.getStaticObjectField(
                    controller, Salt1300Contract.PLAYING_FLOW);
            boolean playing = (Boolean) XposedHelpers.callMethod(playingFlow, "getValue");

            Object output = XposedHelpers.getStaticObjectField(
                    XposedHelpers.findClass(Salt1300Contract.OUTPUT_CLASS, classLoader),
                    Salt1300Contract.OUTPUT_SINGLETON);
            boolean outputActive = (Boolean) XposedHelpers.callMethod(
                    output, Salt1300Contract.OUTPUT_ACTIVE);

            Class<?> snapshotParameter = XposedHelpers.findClass(
                    Salt1300Contract.SNAPSHOT_PARAMETER_CLASS, classLoader);
            Object media = controller.getMethod(Salt1300Contract.READ_MEDIA_SNAPSHOT,
                    snapshotParameter)
                    .invoke(null, (Object) null);
            Object bufferingValue = XposedHelpers.getStaticObjectField(
                    XposedHelpers.findClass(Salt1300Contract.MEDIA_ACTIVITY_CLASS, classLoader),
                    Salt1300Contract.BUFFERING_ACTIVITY);
            boolean buffering = XposedHelpers.getObjectField(
                    media, Salt1300Contract.MEDIA_ACTIVITY) == bufferingValue;
            long position = XposedHelpers.getLongField(media, Salt1300Contract.MEDIA_POSITION);
            return new HostStateSnapshot(normalIds, activeId, publishedId, playing, outputActive,
                    buffering, position);
        } catch (Throwable playbackUnavailable) {
            // Queue observations remain useful when a playback-only field/method has changed.
            return new HostStateSnapshot(normalIds, null, null,
                    false, false, false, 0L, false);
        }
    }

    private static List<String> songIds(Object items) {
        List<?> list = (List<?>) items;
        List<String> result = new ArrayList<>(list.size());
        for (Object item : list) {
            Object song = XposedHelpers.getObjectField(item, Salt1300Contract.QUEUE_ITEM_SONG);
            result.add((String) XposedHelpers.callMethod(song, "getId"));
        }
        return result;
    }

    private static String songIdAt(Object items, int index) {
        List<?> list = (List<?>) items;
        if (index < 0 || index >= list.size()) {
            return null;
        }
        Object song = XposedHelpers.getObjectField(
                list.get(index), Salt1300Contract.QUEUE_ITEM_SONG);
        return (String) XposedHelpers.callMethod(song, "getId");
    }
}
