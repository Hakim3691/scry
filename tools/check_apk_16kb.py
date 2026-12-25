#!/usr/bin/env python3
"""Fail when a 64-bit native library in an APK is not 16 KB page-size compatible.

Android 15+ devices that use 16 KB memory pages reject an APK whose 64-bit
native libraries have PT_LOAD segments aligned to only 4 KB. See
https://developer.android.com/guide/practices/page-sizes.
"""

import struct
import sys
import zipfile


def elf_load_aligns(data: bytes) -> list[int]:
    if data[:4] != b"\x7fELF" or data[4] != 2:
        return []
    phoff = struct.unpack_from("<Q", data, 32)[0]
    phentsize = struct.unpack_from("<H", data, 54)[0]
    phnum = struct.unpack_from("<H", data, 56)[0]
    out = []
    for i in range(phnum):
        off = phoff + i * phentsize
        if struct.unpack_from("<I", data, off)[0] == 1:  # PT_LOAD
            out.append(struct.unpack_from("<Q", data, off + 48)[0])
    return out


def main(apks: list[str]) -> int:
    problems = []
    for apk in apks:
        with zipfile.ZipFile(apk) as archive:
            for name in archive.namelist():
                if not name.endswith(".so"):
                    continue
                if not name.startswith(("lib/arm64-v8a/", "lib/x86_64/")):
                    continue
                data = archive.open(name).read()
                for align in elf_load_aligns(data):
                    if align < 16384:
                        problems.append(
                            f"{apk}: {name} has PT_LOAD p_align={hex(align)} (< 0x4000)"
                        )
                        break
    if problems:
        print("\n".join(problems))
        return 1
    print("16 KB page alignment OK")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
