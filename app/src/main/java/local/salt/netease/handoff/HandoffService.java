package local.salt.netease.handoff;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageInfo;
import androidx.core.content.pm.PackageInfoCompat;
import local.salt.netease.host.SaltHostContract;
import android.net.Uri;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Log;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import local.salt.netease.playback.QueueEntry;
import local.salt.netease.audio.DecoderRegistry;
import local.salt.netease.metadata.HostMetadataBridge;
import local.salt.netease.playback.QueueSnapshot;

/** UID-checked, transactional IPC boundary between the module UI and injected host processes. */
public final class HandoffService extends Service {
    private static final String TAG = "SaltNeteaseHandoff";

    /** Optional optimization only for the exact host with a verified artwork ABI.
     * A visibility/version lookup failure never affects audio queue submission. */
    private boolean nativeArtworkSupported() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(HandoffContract.HOST_PACKAGE, 0);
            SaltHostContract contract = SaltHostContract.forVersion(PackageInfoCompat.getLongVersionCode(info));
            return contract != null && contract.hasNativeMetadataAbi();
        } catch (Exception unavailable) {
            return false;
        }
    }

    private final IHandoffService.Stub binder = new IHandoffService.Stub() {
        private IHostCommand host;
        private String activeManifest;
        private final Set<Uri> audioGrants = new HashSet<>();
        private IBinder.DeathRecipient hostDeathRecipient;

        @Override
        public synchronized void registerHost(IHostCommand command) throws RemoteException {
            requireHost();
            if (command == null) {
                throw new IllegalArgumentException("Host command is required");
            }
            final IBinder incomingBinder = command.asBinder();
            if (host != null && host.asBinder() == incomingBinder) return;
            final IBinder.DeathRecipient incomingDeath = () -> onHostDeath(incomingBinder);
            // Validate the replacement before altering the previous registration.
            incomingBinder.linkToDeath(incomingDeath, 0);
            IHostCommand previous = host;
            IBinder.DeathRecipient previousDeath = hostDeathRecipient;
            host = command;
            hostDeathRecipient = incomingDeath;
            if (previous != null) {
                try {
                    if (previousDeath != null) previous.asBinder().unlinkToDeath(previousDeath, 0);
                } catch (Exception ignored) {}
                try {
                    previous.close(); // The command owns its original adapter, not the new one.
                } catch (Exception ignored) {}
            }
            Log.i(TAG, "Host command registered");
        }

        @Override
        public synchronized void unregisterHost(IHostCommand command) throws RemoteException {
            requireHost();
            if (command != null && host != null && host.asBinder() == command.asBinder()) {
                unlinkHostDeath();
                host = null;
                releaseActive();
            }
        }

        @Override
        public synchronized int capabilities() throws RemoteException {
            requireModuleOrHost();
            return host == null ? 0 : host.capabilities();
        }

        @Override
        public synchronized void submit(String manifestUri, IHostCallback callback)
                throws RemoteException {
            requireModuleOrHost();
            Uri manifest = Uri.parse(manifestUri);
            if (host == null) {
                discardUnusedManifest(manifest);
                Log.w(TAG, "Queue rejected before manifest read: host is not registered");
                throw new IllegalStateException(HandoffContract.HOST_NOT_CONNECTED);
            }
            Set<Uri> grantedAudio = new HashSet<>();
            boolean manifestGranted = false;
            try {
                grantUriPermission(HandoffContract.HOST_PACKAGE, manifest,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
                manifestGranted = true;
                QueueSnapshot snapshot = grantAudioPermissions(manifest, grantedAudio);
                Log.i(TAG, "Manifest ready: entries=" + snapshot.getEntries().size()
                        + " audioGrants=" + grantedAudio.size());
                HostMetadataBridge.stage(snapshot, nativeArtworkSupported());
                DecoderRegistry.stage(snapshot);
                host.submit(manifestUri, callback);
                Log.i(TAG, "Host dispatch returned");
            } catch (Exception error) {
                boolean sameActive = activeManifest != null && activeManifest.equals(manifestUri);
                if (!sameActive) {
                    if (manifestGranted) {
                        revokeManifest(manifest);
                    }
                    grantedAudio.removeAll(audioGrants);
                    revokeAudio(grantedAudio);
                    QueueManifestProvider.remove(manifest.getLastPathSegment());
                }
                DecoderRegistry.stage(null);
                HostMetadataBridge.clear();
                Log.w(TAG, "Queue dispatch failed: " + error.getClass().getSimpleName());
                if (error instanceof RemoteException) {
                    throw (RemoteException) error;
                }
                throw new IllegalStateException("Unable to submit queue to host", error);
            }

            if (activeManifest != null && !activeManifest.equals(manifestUri)) {
                revokeManifest(Uri.parse(activeManifest));
                QueueManifestProvider.remove(Uri.parse(activeManifest).getLastPathSegment());
            }
            if (activeManifest != null && !activeManifest.equals(manifestUri)) {
                audioGrants.removeAll(grantedAudio);
                revokeAudio(audioGrants);
            }
            audioGrants.clear();
            audioGrants.addAll(grantedAudio);
            activeManifest = manifestUri;
        }

        @Override
        public synchronized void cancel(String requestId) throws RemoteException {
            requireModuleOrHost();
            try {
                if (host != null) {
                    host.cancel(requestId);
                }
            } finally {
                releaseActive();
            }
        }

        private QueueSnapshot grantAudioPermissions(Uri manifest, Set<Uri> granted) {
            try {
                QueueSnapshot snapshot = QueueManifestProvider.read(manifest);
                for (QueueEntry entry : snapshot.getEntries()) {
                    Uri uri = Uri.parse(entry.getAudioUri());
                    if ("content".equals(uri.getScheme())) {
                        grantUriPermission(HandoffContract.HOST_PACKAGE, uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        granted.add(uri);
                    }
                }
                return snapshot;
            } catch (Exception error) {
                throw new IllegalStateException("Unable to grant audio resources", error);
            }
        }

        @Override
        public synchronized void toggle() throws RemoteException {
            requireModuleOrHost();
            if (host != null) host.toggle();
        }

        @Override
        public synchronized void next() throws RemoteException {
            requireModuleOrHost();
            if (host != null) host.next();
        }

        @Override
        public synchronized void previous() throws RemoteException {
            requireModuleOrHost();
            if (host != null) host.previous();
        }

        @Override
        public synchronized void pause() throws RemoteException {
            requireModuleOrHost();
            if (host != null) host.pause();
        }

        @Override
        public synchronized void setQueueMode(int mode) throws RemoteException {
            requireModuleOrHost();
            if (host != null) host.setQueueMode(mode);
        }

        @Override
        public synchronized void close() throws RemoteException {
            requireModuleOrHost();
            try {
                if (host != null) host.close();
            } finally {
                releaseActive();
                if (host != null) {
                    unlinkHostDeath();
                    host = null;
                }
            }
        }

        private void unlinkHostDeath() {
            if (host != null && hostDeathRecipient != null) {
                try { host.asBinder().unlinkToDeath(hostDeathRecipient, 0); } catch (Exception ignored) {}
            }
            hostDeathRecipient = null;
        }

        private void onHostDeath(IBinder expected) {
            synchronized (this) {
                if (host == null || host.asBinder() != expected) return;
                host = null;
                hostDeathRecipient = null;
                Log.w(TAG, "Host command died; active grants released");
                releaseActive();
            }
        }

        private void discardUnusedManifest(Uri manifest) {
            String value = manifest.toString();
            if (activeManifest == null || !activeManifest.equals(value)) {
                QueueManifestProvider.remove(manifest.getLastPathSegment());
            }
        }

        private void releaseActive() {
            DecoderRegistry.stage(null);
            HostMetadataBridge.clear();
            if (activeManifest != null) {
                Uri manifest = Uri.parse(activeManifest);
                revokeManifest(manifest);
                QueueManifestProvider.remove(manifest.getLastPathSegment());
                activeManifest = null;
            }
            revokeAudio(audioGrants);
            audioGrants.clear();
        }

        private void revokeManifest(Uri manifest) {
            try {
                revokeUriPermission(manifest, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
                // Revocation is best-effort after the host has already accepted a newer queue.
            }
        }

        private void revokeAudio(Set<Uri> uris) {
            for (Uri uri : uris) {
                try {
                    revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {
                    // Revocation is best-effort during process/Binder teardown.
                }
            }
        }

        private void requireHost() {
            requirePackages(HandoffContract.HOST_PACKAGE);
        }

        private void requireModuleOrHost() {
            requirePackages(getPackageName(), HandoffContract.HOST_PACKAGE);
        }
    };

    private void requirePackages(String... allowed) {
        int uid = Binder.getCallingUid();
        String[] packages = getPackageManager().getPackagesForUid(uid);
        if (packages != null) {
            for (String candidate : allowed) {
                if (Arrays.asList(packages).contains(candidate)) {
                    return;
                }
            }
        }
        throw new SecurityException("Caller is not allowed to use HandoffService");
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }
}
