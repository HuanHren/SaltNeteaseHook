package local.salt.netease.host;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XposedHelpers;

/** Reads the selected Salt Player ABI state without mutating or blocking host playback threads. */
final class Salt1300HostStateReader {
    private final ClassLoader classLoader;
    private final SaltHostContract contract;

    Salt1300HostStateReader(ClassLoader classLoader, SaltHostContract contract) {
        this.classLoader = classLoader;
        this.contract = contract;
    }

    /** Check queue/readiness ABI without reading static field values or initializing host classes. */
    void validateQueueContract(Class<?> controller) throws ReflectiveOperationException {
        Field singleton = controller.getDeclaredField(contract.CONTROLLER_INSTANCE);
        Field queueFlow = controller.getDeclaredField(contract.QUEUE_FLOW);
        Method ready = controller.getMethod(contract.CONTROLLER_READY);
        if (!Modifier.isStatic(singleton.getModifiers()) || singleton.getType() != controller
                || !Modifier.isStatic(queueFlow.getModifiers())
                || queueFlow.getType().getMethod("getValue").getReturnType() != Object.class
                || !Modifier.isStatic(ready.getModifiers()) || ready.getReturnType() != boolean.class) {
            throw new NoSuchMethodException("Invalid host controller readiness/queue flow ABI");
        }
        Class<?> queue = Class.forName(contract.QUEUE_STATE_CLASS, false, classLoader);
        Class<?> item = Class.forName(contract.QUEUE_ITEM_CLASS, false, classLoader);
        Class<?> song = Class.forName(contract.HOST_SONG_CLASS, false, classLoader);
        Field normal = queue.getDeclaredField(contract.NORMAL_QUEUE);
        Field songField = item.getDeclaredField(contract.QUEUE_ITEM_SONG);
        if (!List.class.isAssignableFrom(normal.getType()) || Modifier.isStatic(normal.getModifiers())
                || Modifier.isStatic(songField.getModifiers())
                || !songField.getType().isAssignableFrom(song)
                || song.getMethod("getId").getReturnType() != String.class) {
            throw new NoSuchFieldException("Invalid host queue snapshot ABI");
        }
    }

    HostStateSnapshot read() throws ReflectiveOperationException {
        Class<?> controller = XposedHelpers.findClass(contract.CONTROLLER_CLASS,
                classLoader);
        Object queueFlow = XposedHelpers.getStaticObjectField(
                controller, contract.QUEUE_FLOW);
        Object queue = XposedHelpers.callMethod(queueFlow, "getValue");
        Object normalItems = XposedHelpers.getObjectField(queue, contract.NORMAL_QUEUE);
        List<String> normalIds = songIds(normalItems);

        try {
            Object randomMode = XposedHelpers.getStaticObjectField(
                    XposedHelpers.findClass(contract.QUEUE_MODE_CLASS, classLoader),
                    contract.RANDOM_MODE);
            boolean random = XposedHelpers.getObjectField(
                    queue, contract.QUEUE_MODE) == randomMode;
            Object activeItems = XposedHelpers.getObjectField(queue,
                    random ? contract.RANDOM_QUEUE : contract.NORMAL_QUEUE);
            int activeIndex = XposedHelpers.getIntField(queue,
                    random ? contract.RANDOM_INDEX : contract.NORMAL_INDEX);
            String activeId = songIdAt(activeItems, activeIndex);

            Object currentFlow = XposedHelpers.getStaticObjectField(
                    controller, contract.CURRENT_SONG_FLOW);
            Object currentSong = XposedHelpers.callMethod(currentFlow, "getValue");
            String publishedId = currentSong == null ? null
                    : (String) XposedHelpers.callMethod(currentSong, "getId");
            Object playingFlow = XposedHelpers.getStaticObjectField(
                    controller, contract.PLAYING_FLOW);
            boolean playing = (Boolean) XposedHelpers.callMethod(playingFlow, "getValue");

            Object output = XposedHelpers.getStaticObjectField(
                    XposedHelpers.findClass(contract.OUTPUT_CLASS, classLoader),
                    contract.OUTPUT_SINGLETON);
            boolean outputActive = (Boolean) XposedHelpers.callMethod(
                    output, contract.OUTPUT_ACTIVE);

            Class<?> snapshotParameter = XposedHelpers.findClass(
                    contract.SNAPSHOT_PARAMETER_CLASS, classLoader);
            Object media = controller.getMethod(contract.READ_MEDIA_SNAPSHOT,
                    snapshotParameter)
                    .invoke(null, (Object) null);
            Object bufferingValue = XposedHelpers.getStaticObjectField(
                    XposedHelpers.findClass(contract.MEDIA_ACTIVITY_CLASS, classLoader),
                    contract.BUFFERING_ACTIVITY);
            boolean buffering = XposedHelpers.getObjectField(
                    media, contract.MEDIA_ACTIVITY) == bufferingValue;
            long position = XposedHelpers.getLongField(media, contract.MEDIA_POSITION);
            return new HostStateSnapshot(normalIds, activeId, publishedId, playing, outputActive,
                    buffering, position);
        } catch (Throwable playbackUnavailable) {
            // Queue observations remain useful when a playback-only field/method has changed.
            return new HostStateSnapshot(normalIds, null, null,
                    false, false, false, 0L, false);
        }
    }

    private List<String> songIds(Object items) {
        List<?> list = (List<?>) items;
        List<String> result = new ArrayList<>(list.size());
        for (Object item : list) {
            Object song = XposedHelpers.getObjectField(item, contract.QUEUE_ITEM_SONG);
            result.add((String) XposedHelpers.callMethod(song, "getId"));
        }
        return result;
    }

    private String songIdAt(Object items, int index) {
        List<?> list = (List<?>) items;
        if (index < 0 || index >= list.size()) {
            return null;
        }
        Object song = XposedHelpers.getObjectField(
                list.get(index), contract.QUEUE_ITEM_SONG);
        return (String) XposedHelpers.callMethod(song, "getId");
    }
}
