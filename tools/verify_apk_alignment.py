"""Check packaged native libraries for 16 KiB ELF and ZIP compatibility."""
import hashlib
from pathlib import Path
import struct
import sys
import zipfile

ABIS = {"arm64-v8a":183, "armeabi-v7a":40, "x86":3, "x86_64":62}
PAGE = 16384


def check(path):
    seen = set()
    count = 0
    with zipfile.ZipFile(path) as z, path.open("rb") as apk:
        for entry in z.infolist():
            if not entry.filename.startswith("lib/") or not entry.filename.endswith(".so"):
                continue
            name = entry.filename
            abi = name.split("/")[1]
            data = z.read(entry)
            if data[:4] != b"\x7fELF" or data[4] not in (1, 2) or data[5] != 1:
                raise ValueError(f"Invalid ELF {name}")
            if ABIS.get(abi) != struct.unpack_from("<H", data, 18)[0]:
                raise ValueError(f"Unexpected machine {name}")
            wide = data[4] == 2
            if wide != (abi in {"arm64-v8a", "x86_64"}):
                raise ValueError(f"Wrong ELF class {name}")
            offset = struct.unpack_from("<Q" if wide else "<I", data, 32 if wide else 28)[0]
            size, num = struct.unpack_from("<HH", data, 54 if wide else 42)
            loads = 0
            for i in range(num):
                header = offset + i * size
                if struct.unpack_from("<I", data, header)[0] != 1:
                    continue
                loads += 1
                fmt = "<Q" if wide else "<I"
                align = struct.unpack_from(fmt, data, header + (48 if wide else 28))[0]
                pos, vaddr = struct.unpack_from("<QQ" if wide else "<II", data, header + (8 if wide else 4))
                if align < PAGE or align & (align-1) or (pos - vaddr) % PAGE:
                    raise ValueError(f"Invalid PT_LOAD alignment {name} {align}")
            if not loads:
                raise ValueError(f"Missing PT_LOAD {name}")
            if entry.compress_type == zipfile.ZIP_STORED:
                apk.seek(entry.header_offset + 26)
                filename, extra = struct.unpack("<HH", apk.read(4))
                if (entry.header_offset + 30 + filename + extra) % PAGE:
                    raise ValueError(f"Unaligned ZIP payload {name}")
            count += 1
            seen.add(abi)
    if seen != set(ABIS):
        raise ValueError(f"Missing ABI {set(ABIS) - seen}")
    print(f"{path.name}: PASS {count} libraries, 4 ABIs, 16 KiB ELF and direct ZIP loads, "
          f"{path.stat().st_size} bytes, SHA-256 {hashlib.sha256(path.read_bytes()).hexdigest()}")


if __name__ == "__main__":
    for filename in sys.argv[1:]:
        check(Path(filename))
