#!/usr/bin/env python3
"""Read-only host ABI check for the user-supplied Salt Player 13.1.0 APK.
Run: python -m pip install androguard==4.1.4; python tools/verify_salt_1310_apk.py /path/to/host.apk
No host APK or DEX is copied into the module or committed.
"""
import argparse
import hashlib
import re
import zipfile
from pathlib import Path

from loguru import logger
logger.remove()
from androguard.core.apk import APK
from androguard.core.dex import DEX

HOST = Path(__file__).resolve().parents[1] / 'app/src/main/java/local/salt/netease/host'

def require(condition, message):
    if not condition:
        raise ValueError(message)


def raw(literal):
    return literal.encode('ascii').decode('unicode_escape')


def profile():
    old = dict((name, raw(value)) for name, value in re.findall(
        r'public static final String (\w+) = "([^"\n]*)";',
        (HOST / 'Salt1300Contract.java').read_text()))
    source = (HOST / 'SaltHostContract.java').read_text()
    overrides = dict((name, raw(value)) for name, value in re.findall(
        r'(\w+) = newer \? "([^"\n]*)" : ', source))
    return {**old, **overrides}


def descriptor(name):
    return 'L' + name.replace('.', '/') + ';'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    args = parser.parse_args()
    expected_hash = 'c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46'
    require(hashlib.sha256(args.apk.read_bytes()).hexdigest() == expected_hash,
            'Wrong APK bytes; this verifier is scoped to the supplied 13.1.0 arm64 build')
    apk = APK(str(args.apk))
    require((apk.get_package(), apk.get_androidversion_name(), apk.get_androidversion_code()) ==
            ('com.salt.music', '13.1.0', '2026122401'), 'Wrong APK manifest')
    require('com.salt.music.service.MusicService' in apk.get_services(), 'Missing service')
    classes = {}
    with zipfile.ZipFile(args.apk) as archive:
        for name in archive.namelist():
            if re.fullmatch(r'classes\d*\.dex', name) and archive.getinfo(name).file_size > 112:
                dex = DEX(archive.read(name))
                classes.update((cls.get_name(), cls) for cls in dex.get_classes())
    p = profile()
    checks = 0

    def cls(name):
        nonlocal checks
        key = descriptor(p.get(name, name))
        require(key in classes, f'missing class {key}')
        checks += 1
        return classes[key]

    def method(owner, name, sig, static=False):
        nonlocal checks
        target = p.get(name, name)
        methods = [m for m in cls(owner).get_methods() if m.get_name() == target
                   and m.get_descriptor().replace(' ', '') == sig]
        require(len(methods) == 1, f'missing or ambiguous method: {owner}.{target}{sig}')
        require(('static' in methods[0].get_access_flags_string().split()) == static,
                f'wrong static flag: {owner}.{target}')
        checks += 1
        return methods[0]

    def field(owner, name, kind=None, static=False):
        nonlocal checks
        target = p.get(name, name)
        fields = [f for f in cls(owner).get_fields() if f.get_name() == target]
        require(len(fields) == 1, f'missing or ambiguous field: {owner}.{target}')
        f = fields[0]
        if kind is not None:
            require(f.get_descriptor() == kind, f'wrong field type: {owner}.{target}')
        require(('static' in f.get_access_flags_string().split()) == static,
                f'wrong static flag: {owner}.{target}')
        checks += 1
        return f.get_descriptor()

    for owner, name, sig in (
        ('com.salt.music.ui.MainActivity', 'onStart', '()V'),
        ('com.salt.music.ui.MainActivity', 'onDestroy', '()V'),
        ('com.salt.music.ui.MainActivity', 'onNewIntent', '(Landroid/content/Intent;)V'),
        ('com.salt.music.service.MusicService', 'onCreate', '()V'),
        ('com.salt.music.service.MusicService', 'onDestroy', '()V'),
        ('com.salt.music.service.MusicService', 'onStartCommand', '(Landroid/content/Intent;II)I'),
    ):
        method(owner, name, sig)
    ctl = descriptor(p['CONTROLLER_CLASS'])
    snapshot = descriptor(p['MEDIA_SNAPSHOT_CLASS'])
    method('CONTROLLER_CLASS', 'SUBMIT_QUEUE', '(' + ctl + 'Ljava/util/List;IJJI)V', True)
    method('CONTROLLER_CLASS', 'PAUSE', '()V', True)
    method('CONTROLLER_CLASS', 'CONTROLLER_READY', '()Z', True)
    method('CONTROLLER_CLASS', 'CHANGE_PLAYBACK_MODE', '(' + descriptor(p['PLAYBACK_MODE_CLASS']) + ')V', True)
    pub = method('CONTROLLER_CLASS', 'PLAYBACK_PUBLICATION', '(Z)V', True)
    method('CONTROLLER_CLASS', 'READ_MEDIA_SNAPSHOT', '(' + descriptor(p['SNAPSHOT_PARAMETER_CLASS']) + ')' + snapshot, True)
    queuepub = method('QUEUE_CLASS', 'QUEUE_PUBLICATION', '()V')
    method('MEDIA_SESSION_CLASS', 'MEDIA_SESSION_PUBLICATION', '(Landroid/support/v4/media/session/PlaybackStateCompat;)V')
    active = method('OUTPUT_CLASS', 'OUTPUT_ACTIVE', '()Z')
    direct_engine = method('OUTPUT_CLASS', '\u0787', '()Landroidx/media3/hf2;')
    direct_gain = method('OUTPUT_CLASS', '\u0789', '()F', True)
    field('OUTPUT_CLASS', '\u0781', 'Landroid/media/MediaPlayer;', True)
    for member in (direct_engine, direct_gain, next(f for f in cls('OUTPUT_CLASS').get_fields() if f.get_name() == '\u0781')):
        require('public' in member.get_access_flags_string().split(), 'Optional direct diagnostic member is not public')
        checks += 1
    method('HOST_SONG_CLASS', 'getId', '()Ljava/lang/String;')
    ctor = '(Ljava/lang/String;IIJLjava/lang/String;Ljava/lang/String;Ljava/lang/String;JJ' \
           'Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;IIJJIII' \
           'Ljava/lang/String;JJIZZZLjava/lang/String;Ljava/lang/String;Ljava/lang/String;' \
           'Ljava/lang/Integer;Ljava/lang/Double;)V'
    method('HOST_SONG_CLASS', '<init>', ctor)
    field('CONTROLLER_CLASS', 'CONTROLLER_INSTANCE', ctl, True)
    for name in ('QUEUE_FLOW', 'CURRENT_SONG_FLOW', 'PLAYING_FLOW'):
        flow = field('CONTROLLER_CLASS', name, static=True)
        method(flow[1:-1].replace('/', '.'), 'getValue', '()Ljava/lang/Object;')
    for name, kind in [('QUEUE_MODE', descriptor(p['QUEUE_MODE_CLASS'])), ('NORMAL_QUEUE', 'Ljava/util/List;'),
                       ('NORMAL_INDEX', 'I'), ('RANDOM_QUEUE', 'Ljava/util/List;'), ('RANDOM_INDEX', 'I')]:
        field('QUEUE_STATE_CLASS', name, kind)
    field('QUEUE_ITEM_CLASS', 'QUEUE_ITEM_SONG', 'Ljava/lang/Object;')
    field('QUEUE_MODE_CLASS', 'RANDOM_MODE', descriptor(p['QUEUE_MODE_CLASS']), True)
    field('OUTPUT_CLASS', 'OUTPUT_SINGLETON', descriptor(p['OUTPUT_CLASS']), True)
    field('MEDIA_ACTIVITY_CLASS', 'BUFFERING_ACTIVITY', descriptor(p['MEDIA_ACTIVITY_CLASS']), True)
    field('MEDIA_SNAPSHOT_CLASS', 'MEDIA_ACTIVITY', descriptor(p['MEDIA_ACTIVITY_CLASS']))
    field('MEDIA_SNAPSHOT_CLASS', 'MEDIA_POSITION', 'J')

    def instructions(m):
        return '\n'.join(ins.get_output() for ins in m.get_instructions())
    require(p['PLAYING_FLOW'] in instructions(pub), 'Playback publication does not reference playing state')
    require(descriptor(p['QUEUE_STATE_CLASS']) in instructions(queuepub), 'Queue publication does not construct queue state')
    require('BASS_ChannelIsActive' in instructions(active) and 'isPlaying()Z' in instructions(active), 'Output method no longer measures playback')
    require('Landroidx/media3/hf2;' in instructions(direct_engine), 'Missing verified output engine enum')
    require('\u052f()I' in instructions(direct_gain), 'Configured gain no longer reads host setting')
    engine_labels = instructions(method('androidx.media3.hf2', '<clinit>', '()V', True))
    require('"DIRECT"' in engine_labels, 'Direct output enum label missing')
    checks += 6
    service = instructions(method('com.salt.music.service.MusicService', 'onStartCommand',
                                  '(Landroid/content/Intent;II)I'))
    for action in ('com.salt.music.play_or_pause', 'com.salt.music.next',
                   'com.salt.music.previous', 'com.salt.music.play_by_uri', 'extra_uri'):
        require(f'"{action}"' in service, f'Missing native service action: {action}')
        checks += 1
    # Names used for Enum.name() must be actual constructor labels, not JADX aliases.
    enum_code = instructions(method('PLAYBACK_MODE_CLASS', '<clinit>', '()V', True))
    for name in ('"CIRCLE"', '"REPEAT_ONE"', '"RANDOM"'):
        require(name in enum_code, f'Playback mode label missing: {name}')
        checks += 1
    print(f'PASS: {checks} host class/member/semantic checks; APK manifest and SHA-256 verified. No runtime test.')

if __name__ == '__main__':
    main()
