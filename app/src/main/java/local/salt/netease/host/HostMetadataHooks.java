package local.salt.netease.host;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.List;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import local.salt.netease.metadata.HostLyricZip;
import local.salt.netease.metadata.HostMetadataBridge;
import local.salt.netease.host.HostMetadataBindings.Binding;

/** Version-pinned hooks into native bitmap/lyrics readers. No host-side network clients. */
public final class HostMetadataHooks {
    private static final Uri BRIDGE = Uri.parse("content://local.salt.netease.audio");

    private HostMetadataHooks() {}

    public static void install(Context context, ClassLoader loader, SaltHostContract contract) {
        HostMetadataBindings.setInstalled(false);
        if (contract == null || !contract.hasNativeMetadataAbi()) return;
        final Context app = context.getApplicationContext();
        try {
            Class<?> songClass = Class.forName(contract.HOST_SONG_CLASS, false, loader);
            Class<?> controller = Class.forName(contract.CONTROLLER_CLASS, false, loader);
            Class<?> callback2 = Class.forName(contract.METADATA_COVER_CALLBACK_CLASS, false, loader);
            Class<?> continuation = Class.forName(contract.METADATA_COVER_CONTINUATION_CLASS, false, loader);
            Class<?> picture = Class.forName(contract.METADATA_COVER_CLASS, false, loader);
            Method decode = picture.getDeclaredMethod(contract.METADATA_COVER_DECODE, songClass,
                    int.class, callback2, continuation);
            if (decode.getReturnType() != Object.class) throw new NoSuchMethodException("cover return type");
            XposedBridge.hookMethod(decode, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (Looper.myLooper() == Looper.getMainLooper()) return;
                    Object song = param.args[0];
                    Binding binding = currentBinding(song, controller, contract);
                    if (binding == null) return;
                    Bitmap bitmap = null;
                    try {
                        byte[] bytes = read(app, binding, "art", HostMetadataBridge.MAX_ART_BYTES);
                        if (bytes == null || !stillCurrent(song, binding, controller, contract)) return;
                        bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        if (bitmap == null) return;
                        int edge = (int) param.args[1];
                        if (edge > 0 && Math.max(bitmap.getWidth(), bitmap.getHeight()) > edge) {
                            double ratio = (double) edge / Math.max(bitmap.getWidth(), bitmap.getHeight());
                            Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                                    Math.max(1, (int) (bitmap.getWidth() * ratio)),
                                    Math.max(1, (int) (bitmap.getHeight() * ratio)), true);
                            if (scaled != bitmap) bitmap.recycle();
                            bitmap = scaled;
                        }
                        if (stillCurrent(song, binding, controller, contract)) {
                            param.setResult(bitmap);
                            bitmap = null; // Host owns the returned bitmap.
                        }
                    } catch (Throwable ignored) {
                        // Optional metadata never stops native playback.
                    } finally {
                        if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
                    }
                }
            });
            HostMetadataBindings.setInstalled(true);
        } catch (Throwable error) {
            XposedBridge.log("SaltNeteaseHook: native artwork ABI unavailable");
        }
        try {
            Class<?> songClass = Class.forName(contract.HOST_SONG_CLASS, false, loader);
            Class<?> controller = Class.forName(contract.CONTROLLER_CLASS, false, loader);
            Class<?> helper = Class.forName(contract.METADATA_LYRIC_CLASS, false, loader);
            Class<?> callback = Class.forName(contract.METADATA_LYRIC_CALLBACK_CLASS, false, loader);
            Class<?> fallback = Class.forName(contract.METADATA_LYRIC_FALLBACK_CLASS, false, loader);
            Class<?> resultClass = Class.forName(contract.METADATA_LYRIC_RESULT_CLASS, false, loader);
            if (!callback.isAssignableFrom(fallback)) throw new NoSuchMethodException("lyric callback ABI");
            Method fileMethod = helper.getDeclaredMethod(contract.METADATA_LYRIC_FILE, songClass);
            Method parse = helper.getDeclaredMethod(contract.METADATA_LYRIC_PARSE, File.class,
                    songClass, callback, List.class, callback);
            Method read = helper.getDeclaredMethod(contract.METADATA_LYRIC_READ, songClass,
                    List.class, fallback, callback);
            if (fileMethod.getReturnType() != File.class || read.getReturnType() != resultClass
                    || parse.getReturnType() != resultClass) throw new NoSuchMethodException("lyric return type");
            parse.setAccessible(true);
            fileMethod.setAccessible(true);
            XposedBridge.hookMethod(read, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (Looper.myLooper() == Looper.getMainLooper()) return;
                    Object song = param.args[0];
                    Binding binding = currentBinding(song, controller, contract);
                    if (binding == null) return;
                    File temporary = null;
                    try {
                        // Existing user/host lyrics always win.
                        File nativeFile = (File) fileMethod.invoke(param.thisObject, song);
                        if (nativeFile != null && nativeFile.isFile()) return;
                        byte[] bytes = read(app, binding, "lyric", HostLyricZip.MAX_BYTES);
                        if (bytes == null || !stillCurrent(song, binding, controller, contract)) return;
                        temporary = File.createTempFile("bridge-lyric-", ".zip", app.getCacheDir());
                        try (FileOutputStream output = new FileOutputStream(temporary)) {
                            output.write(bytes);
                            output.getFD().sync();
                        }
                        // Exact order taken from native hz0.ԩ -> hz0.Ԩ call in the user APK.
                        Object result = parse.invoke(null, temporary, song, param.args[3],
                                param.args[1], param.args[2]);
                        if (!resultClass.isInstance(result)) return;
                        Object document = XposedHelpers.getObjectField(result, contract.METADATA_LYRIC_DOCUMENT_FIELD);
                        Object lines = document == null ? null :
                                XposedHelpers.getObjectField(document, contract.METADATA_LYRIC_LINES_FIELD);
                        if (lines instanceof List && !((List<?>) lines).isEmpty()
                                && stillCurrent(song, binding, controller, contract)) param.setResult(result);
                    } catch (Throwable ignored) {
                        // Missing lyrics preserve original native behavior.
                    } finally {
                        if (temporary != null) temporary.delete();
                    }
                }
            });
            HostMetadataBindings.setInstalled(true);
        } catch (Throwable error) {
            XposedBridge.log("SaltNeteaseHook: native lyrics ABI unavailable");
        }
    }

    private static Binding currentBinding(Object song, Class<?> controller, SaltHostContract contract) {
        Binding binding = HostMetadataBindings.owned(song);
        return binding != null && stillCurrent(song, binding, controller, contract) ? binding : null;
    }

    private static boolean stillCurrent(Object song, Binding binding, Class<?> controller, SaltHostContract contract) {
        if (HostMetadataBindings.owned(song) != binding) return false;
        try {
            Object flow = XposedHelpers.getStaticObjectField(controller, contract.CURRENT_SONG_FLOW);
            Object current = XposedHelpers.callMethod(flow, "getValue");
            return current == song
                    && HostSongSpec.hostId(binding.entry).equals(XposedHelpers.callMethod(song, "getId"))
                    && binding.entry.getAudioUri().equals(XposedHelpers.callMethod(song, "getPath"));
        } catch (Throwable ignored) { return false; }
    }

    private static byte[] read(Context context, Binding binding, String kind, int maximum) {
        Bundle extras = new Bundle();
        extras.putString("kind", kind);
        extras.putString("entryId", binding.entry.getEntryId());
        extras.putString("audioUri", binding.entry.getAudioUri());
        extras.putString("requestId", binding.snapshot.getRequestId());
        extras.putString("queueId", binding.snapshot.getQueueId());
        extras.putLong("epoch", binding.snapshot.getSessionEpoch());
        Bundle result = context.getContentResolver().call(BRIDGE, HostMetadataBridge.METHOD, null, extras);
        byte[] bytes = result == null ? null : result.getByteArray("bytes");
        return bytes != null && bytes.length > 0 && bytes.length <= maximum ? bytes : null;
    }

}
