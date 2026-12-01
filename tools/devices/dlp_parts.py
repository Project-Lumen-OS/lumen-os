#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""dlp_parts.py: the DLP controller of each model, from the registry's dlp_controller keys (devices/*/device.conf and
their family files), as the table the About rows read (apps/core/lumen-about/src/org/lumen/about/DlpParts.java, one
plain class: the About page of Lumen OS and Lumen Installer on the XGIMI system take the same file).

The unit cannot name its controller: dlp.ini DlpType is the vendor's driver (EN_DLP_TI8445 = 13 runs the DLPC8455 of
the X50 Ultra and TITAN lines and the two DLPC8555 of the AURA 3), the DLP image names TI's DLPC84xx application, and
the vendor never sends TI's Read Controller ID (40h) or Read DMD ID (41h): no getter, property, node or log line names
the part on any family (stock libxgimi call sites, signal-dlpc-1130 the design notes). So the part is model data, the LAST
fallback, set only from a published fact (the maker's DMD, the chip maker's datasheet pairing); the firmware comes from
the chip itself (LightEngine.withChipVersions).

  dlp_parts.py [--root DIR] write    rewrite the table from the registry
  dlp_parts.py [--root DIR] check    exit 1 when the table differs from the registry (lumen-about test/run.sh)
"""
import os
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import devices  # noqa: E402

TABLE = "apps/core/lumen-about/src/org/lumen/about/DlpParts.java"


def parts(root):
    """{model code: controller} of every entry with a dlp_controller key (stock analysis entries too)."""
    out = {}
    for code, d in sorted(devices.load_all(root).items()):
        part = d.get("dlp_controller")
        if not part:
            continue
        for m in d["models"]:
            if out.get(m, part) != part:
                raise devices.RegistryError("%s: model %s has two DLP controllers" % (code, m))
            out[m] = part
    return out


def render(table):
    by_part = {}
    for m, part in sorted(table.items()):
        by_part.setdefault(part, []).append(m)
    cases = []
    for part in sorted(by_part):
        labels = " ".join('case "%s":' % m for m in by_part[part])
        cases.append("            %s return \"%s\";" % (labels, part))
    return """// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.about;

/**
 * The DLP controller of each model as its maker names it. Written by tools/devices/dlp_parts.py from the dlp_controller
 * keys of the registry (devices/<codename>/device.conf, with the published fact behind each one); edit the registry, never
 * this file. The unit itself cannot name it: dlp.ini DlpType is the vendor's driver, one value for several chips, and
 * the vendor never asks the chip for its ID; this table is the last fallback, the firmware comes from the chip.
 */
final class DlpParts {
    private DlpParts() {}

    /** the controller of model (TI DLPC8455), empty when no published fact names it */
    static String of(String model) {
        if (model == null) return "";
        switch (model) {
%s
            default: return "";
        }
    }
}
""" % "\n".join(cases)


def main(argv):
    root = devices.ROOT
    if len(argv) > 2 and argv[0] == "--root":
        root, argv = argv[1], argv[2:]
    if argv not in (["write"], ["check"]):
        print(__doc__.strip())
        return 2
    want = render(parts(root))
    path = os.path.join(root, TABLE)
    if argv[0] == "write":
        with open(path, "w", encoding="utf-8") as f:
            f.write(want)
        print("dlp_parts: wrote %s" % TABLE)
        return 0
    have = open(path, encoding="utf-8").read() if os.path.isfile(path) else ""
    if have != want:
        print("FAIL dlp_parts: %s differs from the registry's dlp_controller keys (run tools/devices/dlp_parts.py write)" % TABLE)
        return 1
    print("ok   dlp_parts: %s = the registry (%d models)" % (TABLE, len(parts(root))))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
