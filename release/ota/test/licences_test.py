#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Host test of release/ota/licences.py: python3 release/ota/test/licences_test.py (exit 0 green)."""
import os
import shutil
import sys
import tempfile

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
import licences as L  # noqa: E402

GSI = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
fails = []


def ok(what, cond):
    print(("ok   " if cond else "FAIL ") + what)
    if not cond:
        fails.append(what)


own_java = b"package org.lumen.x;\nclass A {}\n"
ok("own java without header is a problem", L.problems("apps/core/x/src/A.java", own_java))
ok("fix puts the header on line 1", L.fixed("apps/core/x/src/A.java", own_java).startswith(
    b"// SPDX-License-Identifier: " + L.OWN.encode() + b"\npackage"))
ok("fixed own java is clean", not L.problems("apps/core/x/src/A.java", L.fixed("apps/core/x/src/A.java", own_java)))
sh = b"#!/bin/sh\necho hi\n"
ok("shell header goes after the shebang", L.fixed("tools/x.sh", sh).split(b"\n")[:2] == [
    b"#!/bin/sh", b"# SPDX-License-Identifier: " + L.OWN.encode()])
apache = b"# SPDX-License-" + b"Identifier: Apache-2.0\nx=1\n"   # split: this file is own code too
ok("a full stop after the id is not part of it", L.problems("tools/x.json",
   b'{"_comment": "SPDX-License-' + b'Identifier: ' + L.OWN.encode() + b'. Lumen"}') == [])
ok("an own Apache header is rewritten in place", L.fixed("tools/x.py", apache) ==
   b"# SPDX-License-Identifier: " + L.OWN.encode() + b"\nx=1\n")
prose = b"/*\n * Copyright (C) 2026 Lumen OS. Licensed under the " + b"Apache License, Version 2.0.\n */\npackage a;\n"
ok("an own Apache sentence is a problem", any("Apache" in p for p in L.problems("apps/tvinput/src/A.java", prose)))
ok("fix drops the Apache sentence", b"Apache" not in L.fixed("apps/tvinput/src/A.java", prose))
aosp = b"/*\n * Copyright (C) 2019 The Android Open Source Project\n */\npackage com.android.x;\n"
ok("an AOSP file is third-party by content", L.component("apps/LumenX/src/B.java", aosp) == "aosp")
ok("fix never touches an AOSP file", L.fixed("apps/LumenX/src/B.java", aosp) == aosp)
ok("an AOSP file with the Lumen licence is a problem",
   L.problems("apps/LumenX/src/B.java", b"// SPDX-License-Identifier: " + L.OWN.encode() + b"\n" + aosp))
ok("keyboard upstream part is AOSP", L.component("apps/keyboard/src/com/android/inputmethod/leanback/K.java") == "aosp")
ok("keyboard own part is own", L.component("apps/keyboard/src/org/lumen/keyboard/K.java", b"") == "own")
ok("Material Symbols icon", L.component("apps/core/lumen-icons/res/drawable/lumen_ic_wifi.xml") == "material")
ok("Lucide icon", L.component("apps/core/lumen-report/res/drawable/lumen_report_ic_check.xml") == "lucide")
ok("AirPlay stays GPL", L.component("apps/airplay/src/org/lumen/airplay/A.java") == "airplay")
ok("the PC installer is own", L.component("installer/lumen-install.sh", b"") == "own")
ok("the installer profiles test is own", L.component("release/ota/test/installer_profiles.sh", b"") == "own")
shield = b"# SPDX-License-" + b"Identifier: LicenseRef-PolyForm-" + b"Shield-1.0.0\nx=1\n"
ok("an own header of another PolyForm licence is rewritten", L.fixed("tools/x.py", shield) ==
   b"# SPDX-License-Identifier: " + L.OWN.encode() + b"\nx=1\n")
snip = (b"#!/usr/bin/env bash\n# SPDX-License-Identifier: " + L.OWN.encode() + b"\na=1\n# SPDX-" + b"SnippetBegin\n"
        b"# SPDX-" + b"License-Identifier: Apache-2.0\nf() { :; }\n# SPDX-" + b"SnippetEnd\n")
ok("an own file with its marked Apache snippet is clean", L.problems("installer/lumen-install.sh", snip) == [])
ok("fix leaves the snippet as it is", L.fixed("installer/lumen-install.sh", snip) == snip)
ok("the snippet may not go", L.problems("installer/lumen-install.sh", snip.split(b"# SPDX-" + b"SnippetBegin")[0]))
ok("the snippet may not change its licence", L.problems("installer/lumen-install.sh",
                                                       snip.replace(b"Apache-2.0", L.OWN.encode())))
ok("an Apache id outside the snippet is a problem", L.problems("installer/lumen-install.sh",
                                                               snip.replace(L.OWN.encode(), b"Apache-2.0", 1)))
ok("own research script is own", L.component("devices/g0130/research/gen/regen.sh", b"") == "own")
# the Sound info files derived from Skrin (MIT) and the truehd crate (Apache-2.0), whole files: each is a derived component
# and starts with ONE canonical header, byte for byte (derived_header: the SPDX id, then a copyright line per holder);
# any other layout is red
SI = "apps/modules/soundinfo/src/org/lumen/module/soundinfo/"
for name, key in (("Room", "skrin"), ("Window", "skrin"), ("Eac3", "skrin"), ("Emdf", "skrin-truehd"),
                  ("TrueHd", "skrin-truehd"), ("Oamd", "truehd")):
    rel = SI + name + ".java"
    path = os.path.join(GSI, rel)
    if not os.path.isfile(path):
        continue
    src = open(path, "rb").read()
    hdr = L.derived_header(key, "java")
    body = src[len(hdr):]
    ok(name + ": the whole file is the component " + key, L.component(rel, src) == key)
    ok(name + ": it starts with the canonical header", src.startswith(hdr))
    ok(name + ": canonical passes", L.problems(rel, src) == [])
    ok(name + ": no snippet range", b"SPDX-Snippet" not in src)

    def red(what, data):
        ok(name + ": " + what + " is red", any("does not start with its header" in x for x in L.problems(rel, data)))
    red("a /* */ block before it", b"/*\n * Skrin-derived, see NOTICE\n */\n" + src)
    red("a blank line before it", b"\n" + src)
    pk = body.index(b"package ")
    nl = body.index(b"\n", pk) + 1
    red("a banner, the package, then the header", b"// banner\n" + body[pk:nl] + hdr + body[nl:])
    red("the header after the package and imports", body[pk:] + b"\n" + hdr)
    red("the header in the class body", body.replace(b"{\n", b"{\n" + hdr, 1))
    red("no header", body)
    first = hdr.split(b"\n")[0]
    red("the Lumen licence id", src.replace(first, b"// SPDX-License-Identifier: " + L.OWN.encode(), 1))
    red("a wrong id", src.replace(first, b"// SPDX-License-Identifier: Zlib", 1))
    red("the id after the copyright", b"\n".join(hdr.split(b"\n")[1:-1] + [first]) + b"\n" + body)
    for ln in hdr.split(b"\n")[1:-1]:
        red("a missing copyright line (" + ln.decode()[3:20] + ")", src.replace(ln + b"\n", b"", 1))
        red("a changed copyright line (" + ln.decode()[3:20] + ")", src.replace(ln, ln + b" and others", 1))
        red("a copyright line with another year (" + ln.decode()[3:20] + ")", src.replace(ln, ln.replace(b"2026", b"2025"), 1))
    red("CRLF line ends", src.replace(b"\n", b"\r\n", 3))

    def red_one(what, data):
        ok(name + ": " + what + " is red", any("exactly one is allowed" in x for x in L.problems(rel, data)))
    ok(name + ": the canonical file has exactly one SPDX-License-Identifier", src.count(b"SPDX-License-Identifier") == 1)
    for label, line in (("the same id", b"SPDX-License-Identifier: " + hdr.split(b"SPDX-License-Identifier: ")[1].split(b"\n")[0]),
                        ("another id", b"SPDX-License-Identifier: Zlib"),
                        ("the Lumen id", b"SPDX-License-Identifier: " + L.OWN.encode()),
                        ("no id after the token", b"SPDX-License-Identifier:")):
        red_one("a second line after the header, " + label, hdr + b"// " + line + b"\n" + body)
        red_one("a second line at the end, " + label, src + b"// " + line + b"\n")
        red_one("a second line at the end without a newline, " + label, src.rstrip(b"\n") + b"\n// " + line)
        red_one("a second line in a /* */ comment, " + label, src + b"/* " + line + b" */\n")
        red_one("a second line in a # comment style, " + label, src + b"# " + line + b"\n")
        red_one("a second one in a string of the body, " + label,
                hdr + body.replace(b"{\n", b"{\n    String s = \"" + line + b"\";\n", 1))
        red_one("a second one in a comment of the body, " + label, hdr + body.replace(b"{\n", b"{\n    // " + line + b"\n", 1))
        red_one("a second one on the header line itself, " + label, src.replace(b"\n", b" " + line + b"\n", 1))
    red_one("the token twice in the body", hdr + body.replace(b"{\n", b"{\n    // SPDX-License-Identifier SPDX-License-Identifier\n", 1))
    ok(name + ": a path rule lost makes it an own file with another licence",
       any("own file names another licence" in x for x in L.problems("apps/x/src/" + name + ".java", src)))
ok("licences.py itself is own", L.component("release/ota/licences.py", open(L.__file__, "rb").read()) == "own")
# generated files: one header rule for every generator (generated, current, unheaded)
hd = "// SPDX-License-Identifier: " + L.OWN + "\n"
gen = "// Generated by tools/x.py: do not edit.\npackage a;\n"
ok("a generator writes the header on top", L.generated("apps/core/x/src/G.java", gen) == hd + gen)
ok("a generated script keeps its shebang first", L.generated("tools/x/g.py", "#!/usr/bin/env python3\nx = 1\n") ==
   "#!/usr/bin/env python3\n# SPDX-License-Identifier: " + L.OWN + "\nx = 1\n")
ok("generated adds no second header", L.generated("apps/core/x/src/G.java", hd + gen) == hd + gen)
ok("a generated table gets none", L.generated("devices/x/hal/codes.tsv", "a\tb\n") == "a\tb\n")
ok("a generated third-party file gets none", L.generated("apps/airplay/src/org/lumen/airplay/G.java", gen) == gen)
ok("a file with the header is current", L.current("apps/core/x/src/G.java", hd + gen, gen))
ok("a file the header never reached is current", L.current("apps/core/x/src/G.java", gen, gen))
ok("a changed row is not current", not L.current("apps/core/x/src/G.java", hd + gen.replace("a;", "b;"), gen))
ok("a header in the wrong place is not current", not L.current("apps/core/x/src/G.java", gen + hd, gen))
ok("no file is not current", not L.current("apps/core/x/src/G.java", None, gen))
ok("unheaded drops the own header", L.unheaded(hd + "package a;\n") == "package a;\n")
ok("unheaded keeps a shebang and the rest", L.unheaded("#!/bin/sh\n# SPDX-License-Identifier: " + L.OWN + "\nx\n") ==
   "#!/bin/sh\nx\n")
ok("unheaded leaves a file without it", L.unheaded("package a;\n") == "package a;\n")
ok("unheaded leaves another licence", L.unheaded("// SPDX-License-" + "Identifier: Apache-2.0\nx\n") ==
   "// SPDX-License-" + "Identifier: Apache-2.0\nx\n")
who = L.HOLDER.encode()
ok("the licensor's name is allowed in NOTICE", who not in L.without_licensor("NOTICE", who))
ok("and nowhere else", L.without_licensor("docs/x.md", who) == who)
for c in L.CREDITED:
    ok("a credited contributor's name is allowed in NOTICE", c not in L.without_licensor("NOTICE", c))
    ok("and nowhere else", L.without_licensor("installer/lumen-install.sh", c) == c)

d = tempfile.mkdtemp()
if not os.path.isdir(os.path.join(GSI, "docs/repo/licences")):   # the public repository: no templates
    print("skip root files (docs/repo/licences is in the source tree only)")
try:
    if not os.path.isdir(os.path.join(GSI, "docs/repo/licences")):
        raise SystemExit(1 if fails else 0)
    for name in ("README.md", "README.ru.md"):
        with open(os.path.join(d, name), "w", encoding="utf-8") as f:
            f.write(f"# x\n\n## Licence\n\n{L.BEGIN}\nOLDTEXT\n{L.END}\n\nend\n")
    os.makedirs(os.path.join(d, "src"))
    with open(os.path.join(d, "src", "A.java"), "wb") as f:
        f.write(L.fixed("src/A.java", own_java))
    L.write_root(d, "lumen-os", GSI)
    ok("root files written and clean", L.check(d) == [])
    lic = open(os.path.join(d, "LICENSE"), encoding="utf-8").read()
    ok("LICENSE is the text OWN names", lic.startswith("# " + L.LICENCES[L.OWN]["title"]))
    notice = open(os.path.join(d, "NOTICE"), encoding="utf-8").read().splitlines()
    ok("NOTICE has the Required Notice", L.REQUIRED_NOTICE in notice)
    ok("NOTICE credits the contributions", all(any(c.decode() in x for x in notice) for c in L.CREDITED))
    ok("NOTICE has no template field left", not any("{" in x for x in notice))
    ok("NOTICE keeps the earlier Apache rights in one sentence",
       sum("keep the rights that licence gave" in x for x in notice) == 1)
    ok("README block filled", "OLDTEXT" not in open(os.path.join(d, "README.md"), encoding="utf-8").read())
    for other in L.LICENCES:   # the switch: every prepared licence renders
        L.OWN, keep = other, L.OWN
        L.write_root(d, "lumen-installer", GSI)
        ok(f"{other}: LICENSE and README render",
           open(os.path.join(d, "LICENSE"), encoding="utf-8").read().startswith("# " + L.LICENCES[other]["title"]))
        L.OWN = keep
finally:
    shutil.rmtree(d)
print(f"licences_test: {len(fails)} failed")
sys.exit(1 if fails else 0)
