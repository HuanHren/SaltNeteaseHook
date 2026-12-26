#!/usr/bin/env python3
"""Read-only ABI proof for the *exact supplied* Salt Player 13.1.0 APK.
Not a runtime Compose/UI verification. Requires androguard 4.1.4.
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

EXPECTED = 'c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46'

def require(value, message):
    if not value:
        raise ValueError(message)

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    ap = parser.parse_args().apk
    require(hashlib.sha256(ap.read_bytes()).hexdigest() == EXPECTED, 'Exact supplied APK only')
    apk = APK(str(ap))
    require((apk.get_package(), apk.get_androidversion_name(), apk.get_androidversion_code()) ==
            ('com.salt.music', '13.1.0', '2026122401'), 'Manifest mismatch')
    classes = {}
    with zipfile.ZipFile(ap) as ar:
        for name in ar.namelist():
            if re.fullmatch(r'classes\d*\.dex', name) and ar.getinfo(name).file_size > 112:
                dex = DEX(ar.read(name))
                classes.update((x.get_name(), x) for x in dex.get_classes())
    def cls(owner):
        return classes[owner if owner.startswith('Lcom/') else 'Landroidx/media3/' + owner + ';']
    def field(owner, name, descriptor, static=False):
        found = [f for f in cls(owner).get_fields() if f.get_name() == name and
                 f.get_descriptor() == descriptor]
        require(len(found) == 1, f'Field {owner} {name!r} mismatch')
        flags = found[0].get_access_flags_string().split()
        require('public' in flags and ('static' in flags) == static, f'Field access mismatch: {name!r}')
    def method(owner, name, descriptor, static=False, final=True):
        found = [m for m in cls(owner).get_methods() if m.get_name() == name and
                 m.get_descriptor().replace(' ', '') == descriptor]
        require(len(found) == 1, f'Method {owner} {name!r} mismatch')
        flags = found[0].get_access_flags_string().split()
        require('public' in flags and ('final' in flags) == final and ('static' in flags) == static,
                f'Method access mismatch: {name!r}')
        return found[0]
    def code(method):
        result, pos = {}, 0
        for instruction in method.get_instructions():
            result[pos // 2] = instruction.get_output()
            pos += instruction.get_length()
        return result
    def contains(code, offset, token):
        require(token in code.get(offset, ''), f'Expected {token!r} at {offset:04x}')
    # MainActivity delegates through two superclasses, then the virtual content
    # method dispatches back to MainActivity before onStart.
    require(apk.get_attribute_value('application', 'name') == 'com.salt.music.App', 'Application mismatch')
    method('Lcom/salt/music/App;', 'onCreate', '()V')
    activity = 'Lcom/salt/music/ui/MainActivity;'
    method(activity, 'onStart', '()V')
    on_create = '(Landroid/os/Bundle;)V'
    contains(code(method(activity, 'onCreate', on_create)), 0x16,
             'Landroidx/media3/\u0b36;->onCreate' + on_create)
    contains(code(method('\u0b36', 'onCreate', on_create, final=False)), 0,
             'Landroidx/media3/\u0a23;->onCreate' + on_create)
    contains(code(method('\u0a23', 'onCreate', on_create, final=False)), 0x2d,
             'Landroidx/media3/\u0a23;->\u078d()V')
    contains(code(method(activity, '\u078d', '()V')), 0x34, 'Landroidx/media3/\u080c;->\u037f(')
    helper = code(method('\u080c', '\u037f', '(Landroidx/media3/\u080b;Landroidx/media3/\u0c39;)V',
                         static=True, final=False))
    for call in (0x24, 0x31):
        contains(helper, call, 'Landroidx/compose/ui/platform/ComposeView;->setContent(')
    field('mc2', '\u0560', 'I')
    field('ct', '\u0560', 'I')
    field('uc0', '\u07a0', 'J')
    field('uc0', '\u079f', 'Z')
    field('uc0', '\u0783', 'Z')
    field('t96', '\u037f', 'Landroidx/media3/t96;', True)
    parent = code(method('mc2', '\u0528', '(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;'))
    native = 'Landroidx/media3/v23;->Ԭ('
    for call in (0x0104, 0x013d, 0x0174, 0x01ae, 0x025e):
        contains(parent, call, native)
    for offset, icon in [(0x00fd, 0x7f0802c1), (0x0136, 0x7f0802b9),
                         (0x016d, 0x7f0802b5), (0x01a7, 0x7f080292)]:
        contains(parent, offset, str(icon))
    contains(parent, 0x017f, str(0x7f1205c2))
    contains(parent, 0x0230, str(0x7f120020))
    contains(parent, 0x01b1, 'Landroidx/media3/uc0;->ޘ()')
    contains(parent, 0x0264, 'Landroidx/media3/uc0;->ޞ()')
    row = code(method('v23', '\u052c',
            '(Landroidx/media3/kb0;ILjava/lang/String;IJLandroidx/media3/uc0;II)V', True))
    contains(row, 0x0008, '511133465')
    contains(row, 0x000b, 'Landroidx/media3/uc0;->ޱ(I)')
    contains(row, 0x01dc, 'Landroidx/media3/uc0;->ރ()')
    contains(row, 0x01f0, 'Landroidx/media3/lc2;-><init>')
    restart = code(method('lc2', '\u052f', '(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;'))
    contains(restart, 0x001c, native)
    movable = code(method('uc0', '\u07a2', '(ILjava/lang/Object;)V'))
    contains(movable, 0x0002, 'Landroidx/media3/uc0;->ޟ(Ljava/lang/Object; I Ljava/lang/Object; I)V')
    method('uc0', '\u0781', '(Z)V')
    # A real host call site of the movable-group start/end pair, not just two descriptor matches.
    keyed = code(method('sy5', '\u0528', '([Ljava/lang/Object;Landroidx/media3/vb0;Landroidx/media3/uc0;I)V'))
    contains(keyed, 0x0031, 'Landroidx/media3/uc0;->ޢ(I Ljava/lang/Object;)V')
    contains(keyed, 0x003a, '0')
    contains(keyed, 0x0054, 'Landroidx/media3/uc0;->ށ(Z)V')
    callbacks = code(method('ct', 'invoke', '()Ljava/lang/Object;'))
    contains(callbacks, 0x0014, '"about"')
    contains(callbacks, 0x001d, '"settings"')
    print('PASS: exact APK hash, App and MainActivity lifecycle through ComposeView.setContent, parent row order/skip/remember boundary, row restart callback, movable-group implementation and host call-site pair, distinct native about/settings route callbacks. Static only.')

if __name__ == '__main__':
    main()
