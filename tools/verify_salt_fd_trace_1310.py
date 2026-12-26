#!/usr/bin/env python3
"""Read-only Salt 13.1.0 ABI and register-flow checks (androguard 4.1.4).

Offsets are DEX 16-bit code units. These checks identify host object boundaries.
They cannot prove runtime queue membership, FD duplication, or proxy consumption.
"""
import hashlib
import sys
import zipfile
from androguard.core.dex import DEX
from loguru import logger

logger.remove()
EXPECTED = "c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46"
ML = "Landroidx/media3/ml4;"
RK = "Landroidx/media3/rk4;"
MP = "Landroid/media/MediaPlayer;"
PFD = "Landroid/os/ParcelFileDescriptor;"
BASS = "Lcom/un4seen/bass/BASS;"
FX = "Lcom/un4seen/bass/BASS_FX;"
CURRENT = f"{ML}->\u0782 {RK}"
PLAYER = f"{ML}->\u0781 {MP}"
SOURCE = f"{RK}->\u037f I"
EFFECT = f"{RK}->\u0528 I"
URI = "Landroid/net/Uri;"
CTX = "Landroid/content/Context;"
CE = "Landroidx/media3/ce6;"
CL = "Landroidx/media3/cl2;"
CH = "Landroidx/media3/ch5;"
JE = "Landroidx/media3/je6;"
OPEN = f"({CTX}{URI}F{CE}{CL}){RK}"
WRAP = f"({ML}IF{CE}{URI}{CH}ZI){RK}"
INIT = f"(IIIF{JE}{CE}{URI}{CH}ZI)V"


def require(ok, message):
    if not ok:
        raise ValueError(message)


def field(owner, name, descriptor, flags):
    matches = [f for f in owner.get_fields() if f.get_name() == name]
    require(len(matches) == 1 and matches[0].get_descriptor() == descriptor
            and matches[0].get_access_flags() == flags,
            f"Unexpected field {owner.get_name()} {name!a}")


def verify(owner, name, descriptor, static, checkpoints, first_parameter=None):
    matches = [m for m in owner.get_methods() if m.get_name() == name
               and m.get_descriptor().replace(" ", "") == descriptor]
    label = f"{owner.get_name()} {name!a}"
    require(len(matches) == 1, f"Missing or ambiguous {label} {descriptor}")
    method = matches[0]
    flags = method.get_access_flags_string().split()
    require("public" in flags and ("static" in flags) == static, f"Access mismatch {label}")
    if first_parameter is not None:
        code = method.get_code()
        require(code.get_registers_size() - code.get_ins_size() == first_parameter,
                f"Parameter register mismatch {label}")
    actual = {}
    pos = 0
    for instr in method.get_instructions():
        actual[pos] = (instr.get_name() + " " + instr.get_output()).replace(" ", "")
        pos += instr.get_length() // 2
    for offset, expected in checkpoints.items():
        require(actual.get(offset) == expected.replace(" ", ""),
                f"{label} @{offset:04x} expected {expected!a}, found {actual.get(offset)!a}")
    print(f"PASS {label} {descriptor} ({len(checkpoints)} checkpoints)")


def main(apk):
    with open(apk, "rb") as stream:
        require(hashlib.file_digest(stream, "sha256").hexdigest() == EXPECTED, "Exact APK required")
        with zipfile.ZipFile(stream) as archive:
            dex = DEX(archive.read("classes.dex"))
    ml, rk = dex.get_class(ML), dex.get_class(RK)
    # DEX field flags 0x40 volatile, 0x10 final, 0x08 static, 0x01 public.
    field(ml, "\u0782", RK, 0x49)
    field(ml, "\u0781", MP, 0x09)
    for name, descriptor in (("\u037f", "I"), ("\u0528", "I"), ("\u052b", JE),
                             ("\u052d", URI), ("\u052e", CH)):
        field(rk, name, descriptor, 0x11)

    # The same PFD v9 can be tried more than once. A successful stream may
    # be freed before ch5 builds a different one. je6 bypasses the BASS wrapper.
    verify(ml, "\u0588", OPEN, False, {
        0x000e: "move-object/from16 v6, v23",
        0x0010: f"invoke-virtual v0, v6, v5, Landroid/content/ContentResolver;->openFileDescriptor({URI}Ljava/lang/String;){PFD}",
        0x0013: "move-result-object v0",
        0x0028: "move-object v9, v0",
        0x0029: f"check-cast v9, {PFD}",
        0x004d: f"new-instance v15, {JE}",
        0x0067: f"invoke-direct/range v10 ... v20, {RK}-><init>{INIT}",
        0x006a: "invoke-interface v9, Ljava/io/Closeable;->close()V",
        0x006d: "return-object v10",
        0x008c: f"invoke-static v9, v0, {ML}->\u079b({PFD}I)I",
        0x008f: "move-result v0",
        0x0095: "if-eqz v5, +0ceh",  # direct path to 0163
        0x0128: f"invoke-static v0, {BASS}->BASS_StreamFree(I)Z",
        0x0137: f"new-instance v6, {CH}",
        0x0140: f"invoke-virtual v6, v0, {CH}->\u0528(I)I",
        0x0143: "move-result v0",
        0x0150: "move v2, v0",
        0x0151: f"invoke-static/range v1 ... v8, {ML}->\u05ef{WRAP}",
        0x0155: "invoke-interface v9, Ljava/io/Closeable;->close()V",
        0x015e: f"invoke-static v9, v0, {ML}->\u079b({PFD}I)I",
        0x0161: "move-result v0",
        0x0163: "invoke-interface v9, Ljava/io/Closeable;->close()V",
        0x016c: "const/4 v6, 0",  # no ch5 on this path
        0x0172: "move-object/from16 v5, v23",
        0x0175: "move v2, v0",
        0x0176: f"invoke-static/range v1 ... v8, {ML}->\u05ef{WRAP}",
        0x0179: "move-result-object v0",
        0x017a: "return-object v0",
    }, first_parameter=21)
    verify(ml, "\u079b", f"({PFD}I)I", True, {
        0x0004: "move-object v0, v15",
        0x0007: f"invoke-static/range v0 ... v5, {BASS}->BASS_StreamCreateFile({PFD}JJI)I",
        0x000a: "move-result v1",
        0x0053: "move-object v0, v15",
        0x0054: f"invoke-static/range v0 ... v5, {BASS}->BASS_MusicLoad({PFD}JIII)I",
        0x0057: "move-result v15",
        0x0058: "return v15",
        0x00a6: f"invoke-static v1, {BASS}->BASS_StreamFree(I)Z",
        0x00a9: "return v15",  # replacement stream
        0x00aa: "return v1",
    }, first_parameter=15)

    # The wrapper receives the source in v13 and creates the effects channel in v4.
    verify(ml, "\u05ef", WRAP, True, {
        0x0014: "if-eqz v13, +092h",
        0x0029: f"invoke-static v13, v7, v4, {FX}->BASS_FX_ReverseCreate(IFI)I",
        0x002c: "move-result v4",
        0x002e: f"invoke-static v13, v4, {FX}->BASS_FX_TempoCreate(II)I",
        0x0031: "move-result v4",
        0x0095: "move-object v7, v2",  # reverse mode can omit the URI
        0x0097: "move-object/from16 v7, v16",
        0x009c: "move v1, v13",
        0x009d: "move v2, v4",
        0x00a2: f"invoke-direct/range v0 ... v10, {RK}-><init>{INIT}",
        0x00a5: "return-object v0",
    }, first_parameter=12)
    verify(rk, "<init>", INIT, False, {
        0x0022: f"iput v3, v2, {SOURCE}",
        0x0024: f"iput v4, v2, {EFFECT}",
        0x002a: f"iput-object v7, v2, {RK}->\u052b {JE}",
        0x002e: f"iput-object v9, v2, {RK}->\u052d {URI}",
        0x0030: f"iput-object v10, v2, {RK}->\u052e {CH}",
    }, first_parameter=2)

    # A returned rk4 is only a candidate until publication. A rejected one can close here.
    verify(ml, "\u0794", f"({CTX}{URI}F{CE}Ljava/lang/Integer;{CL})V", True, {
        0x001e: f"invoke-virtual/range v1 ... v6, {ML}->\u0588{OPEN}",
        0x0021: "move-result-object v8",
        0x0022: f"iget-object v9, v8, {RK}->\u052b {JE}",
        0x0026: f"invoke-virtual v1, v8, {ML}->\u037f({RK})V",
        0x00bf: f"invoke-virtual v1, v8, {ML}->\u037f({RK})V",
        0x00d6: f"sget-object v10, {CURRENT}",
        0x00d8: "if-eq v10, v8, +005h",
        0x00da: f"invoke-virtual v8, {RK}->\u037f()V",
    })
    verify(ml, "\u037f", f"({RK})V", False, {0: f"sput-object v4, {CURRENT}"}, first_parameter=3)
    verify(ml, "\u078b", "()I", True, {
        0: f"sget-object v0, {CURRENT}",
        4: f"iget v0, v0, {EFFECT}",
        6: "return v0",
    })
    verify(ml, "\u0861", "(J)V", False, {
        0x000d: f"sget-object v0, {CURRENT}",
        0x0011: f"iget-object v1, v0, {RK}->\u052b {JE}",
        0x0030: f"invoke-virtual v2, v13, v14, {JE}->\u037f(J)J",
    })
    verify(ml, "\u07a1", "()V", False, {
        0x0011: "const/4 v1, 0",
        0x00e5: f"iget v2, v0, {EFFECT}",
        0x00e7: f"invoke-static v2, {BASS}->BASS_ChannelStop(I)Z",
        0x00ea: f"iget v0, v0, {SOURCE}",
        0x00ec: f"invoke-static v0, {BASS}->BASS_ChannelStop(I)Z",
        0x015c: f"sget-object v11, {CURRENT}",
        0x015e: f"sput-object v1, {CURRENT}",
        0x0165: f"invoke-virtual v11, {RK}->\u037f()V",
    })
    verify(rk, "\u037f", "()V", False, {
        0x0068: f"iget v5, v5, {EFFECT}",
        0x006a: f"invoke-static v5, {BASS}->BASS_StreamFree(I)Z",
    })

    # The platform object is reusable. A successful outer call alone does
    # not prove that setDataSource ran, or identify the provider descriptor.
    verify(ml, "\u0793", f"({CTX}{URI}Ljava/lang/Integer;FJJLjava/lang/String;{CE}{CL})V", False, {
        0x005a: f"sget-object v0, {PLAYER}",
        0x0078: f"invoke-virtual v0, v12, v13, {MP}->setDataSource({CTX}{URI})V",
        0x0093: f"invoke-virtual v0, {MP}->prepareAsync()V",
        0x00d3: f"invoke-static/range v5 ... v10, {ML}->\u0794({CTX}{URI}F{CE}Ljava/lang/Integer;{CL})V",
        0x00e1: f"invoke-static/range v5 ... v10, {ML}->\u0794({CTX}{URI}F{CE}Ljava/lang/Integer;{CL})V",
    }, first_parameter=11)
    verify(ml, "\u0792", "()Z", False, {
        0x0043: f"sget-object v3, {PLAYER}",
        0x0045: f"invoke-virtual v3, {MP}->isPlaying()Z",
    })
    verify(ml, "\u0860", "(J)V", False, {
        0x001c: f"sget-object v5, {PLAYER}",
        0x0022: f"invoke-virtual v5, v3, {MP}->seekTo(I)V",
    })
    verify(ml, "\u078c", "(Landroidx/media3/hf2;ZIZ)Z", False, {
        0x0007: f"sget-object v0, {PLAYER}",
        0x0009: f"invoke-virtual v0, {MP}->reset()V",
        0x0015: f"sget-object v6, {PLAYER}",
        0x0017: f"invoke-virtual v6, {MP}->release()V",
        0x001a: f"new-instance v6, {MP}",
        0x001f: f"sput-object v6, {PLAYER}",
    })
    print("PASS exact APK, register flow, publication and teardown. No runtime FD ownership proof.")


if __name__ == "__main__":
    main(sys.argv[1])
