#!/usr/bin/env python3
"""Verify exact APK + observed methods only; no inference of decoder FD ownership."""
import hashlib
import sys
import zipfile
from androguard.core.dex import DEX
from loguru import logger
logger.remove()
apk = sys.argv[1]
assert hashlib.file_digest(open(apk, "rb"), "sha256").hexdigest() ==     "c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46"
with zipfile.ZipFile(apk) as f:
    dex = DEX(f.read("classes.dex"))
ml4 = dex.get_class("Landroidx/media3/ml4;")
methods = {m.get_name(): m for m in ml4.get_methods()}
checks = {
    "\u0588": ("(Landroid/content/Context;Landroid/net/Uri;FLandroidx/media3/ce6;Landroidx/media3/cl2;)Landroidx/media3/rk4;", False,
                  ["ContentResolver;->openFileDescriptor", "ml4;->\u079b(", "Closeable;->close()"]),
    "\u0793": ("(Landroid/content/Context;Landroid/net/Uri;Ljava/lang/Integer;FJJLjava/lang/String;Landroidx/media3/ce6;Landroidx/media3/cl2;)V", False,
                  ["MediaPlayer;->setDataSource(Landroid/content/Context; Landroid/net/Uri;)", "MediaPlayer;->prepareAsync()", "ml4;->\u0794("]),
    "\u079b": ("(Landroid/os/ParcelFileDescriptor;I)I", True,
                  ["BASS;->BASS_StreamCreateFile(Landroid/os/ParcelFileDescriptor;", "BASS;->BASS_MusicLoad(Landroid/os/ParcelFileDescriptor;"]),
    "\u0860": ("(J)V", False, ["MediaPlayer;->seekTo(I)"]),
    "\u0861": ("(J)V", False, ["je6;->\u037f(J)J"]),
    "\u078c": ("(Landroidx/media3/hf2;ZIZ)Z", False,
                  ["MediaPlayer;->reset()", "MediaPlayer;->release()"]),
}
for name, (descriptor, static, expected) in checks.items():
    method = methods[name]
    # DEX includes spaces between parameter descriptors; normalize only the descriptor.
    assert method.get_descriptor().replace(" ", "") == descriptor, (repr(name), method.get_descriptor())
    flags = method.get_access_flags_string().split()
    assert "public" in flags and ("static" in flags) == static
    operations = [i.get_output() for i in method.get_instructions()]
    for operation in expected:
        assert any(operation in candidate for candidate in operations), (repr(name), operation)
    print("PASS exact descriptor", repr(name), descriptor, "verified", len(expected), "call evidence checkpoints")
print("PASS exact APK and six observer boundaries; no runtime ownership proof")
