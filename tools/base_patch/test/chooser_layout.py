#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The premise of the intentresolver_focus fix on a real base IntentResolver.apk: its share sheet page layout
(res/layout/chooser_list_per_profile_wrap.xml) blocks the focus of everything in it (android:descendantFocusability
= blocksDescendants on the root). Reads the compiled XML of the APK, standard library only.
Usage: chooser_layout.py IntentResolver.apk   (exit 0 and "block" when the premise holds)"""
import struct
import sys
import zipfile

LAYOUT = "res/layout/chooser_list_per_profile_wrap.xml"
DESCENDANT_FOCUSABILITY = 0x010100F1
NAMES = {0: "before", 1: "after", 2: "block"}


def root_focusability(data):
    """descendantFocusability of the first element of a compiled XML file, None when it does not set it"""
    _t, hsz, size = struct.unpack_from("<HHI", data, 0)
    pos, resmap = hsz, []
    while pos < size:
        ctype, chsz, csize = struct.unpack_from("<HHI", data, pos)
        if ctype == 0x0180:
            resmap = list(struct.unpack_from("<%dI" % ((csize - chsz) // 4), data, pos + chsz))
        elif ctype == 0x0102:
            ext = pos + chsz
            astart, asize, acount = struct.unpack_from("<HHH", data, ext + 8)
            for i in range(acount):
                a = ext + astart + i * asize
                name = struct.unpack_from("<I", data, a + 4)[0]
                if name < len(resmap) and resmap[name] == DESCENDANT_FOCUSABILITY:
                    return struct.unpack_from("<I", data, a + 16)[0]
            return None
        pos += csize
    return None


def main():
    with zipfile.ZipFile(sys.argv[1]) as z:
        v = root_focusability(z.read(LAYOUT))
    print("%s: descendantFocusability %s" % (LAYOUT, "not set" if v is None else NAMES.get(v, v)))
    return 0 if v == 2 else 1


if __name__ == "__main__":
    sys.exit(main())
