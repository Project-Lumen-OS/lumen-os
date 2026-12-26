#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""licences.py: which licence each file of a public Lumen repository carries, and the files that say so.

    licences.py check ROOT                     every problem below, exit 1 if any
    licences.py inventory ROOT [--counts]      path<TAB>licence<TAB>component for every file (or the counts)
    licences.py fix ROOT [PATH ...]            write the SPDX header of the own licence into own source files
                                               (all files of ROOT, or the given paths relative to ROOT)
    licences.py root DEST --kind lumen-os|lumen-installer [--from GSI]
                                               write LICENSE, NOTICE, THIRD_PARTY_NOTICES.md, TRADEMARKS.md,
                                               LICENSES/ and the licence section of README.md / README.ru.md;
                                               exit 1 when DEST carries a work whose licence is pending (below)
    licences.py pending ROOT [--from GSI]      the files of ROOT whose licence the source tree GSI still has in
                                               PENDING (docs/repo/licences/pending.tsv), exit 1 if any

Our own code is under OWN (below). Everything another author wrote keeps its licence: COMPONENTS names
each such part with its origin and licence, RULES and CONTENT_RULES find its files. A file that mixes upstream
code with our changes stays under the upstream licence. A contribution inside an own file keeps its licence as a
marked snippet (SNIPPETS). check reports:
  - an own source file (CODE_EXT) without 'SPDX-License-Identifier: <OWN>' in its first lines,
  - an own file whose header still names another licence (an SPDX id, 'Licensed under the Apache License'),
  - a third-party file that carries the own licence id,
  - a SNIPPETS file whose marked snippet is gone or names another licence,
  - a root file (LICENSE, NOTICE, THIRD_PARTY_NOTICES.md, TRADEMARKS.md, LICENSES/) missing or not for OWN.
"""
import os
import re
import subprocess
import sys

# the licence of our own code: the whole repository, its earlier commits too, for every copy given out
# from RELICENSED on (decided 2026-11-26)
OWN = "LicenseRef-PolyForm-Noncommercial-1.0.0"

LICENCES = {
    "LicenseRef-PolyForm-Noncommercial-1.0.0": {
        "title": "PolyForm Noncommercial License 1.0.0",
        "url": "https://polyformproject.org/licenses/noncommercial/1.0.0",
        "text": "PolyForm-Noncommercial-1.0.0.md", "readme": "noncommercial"},
}
REQUIRED_NOTICE = "Required Notice: Copyright (c) 2026 Kamal Muradov (https://lumen-os.net)"
HOLDER = "Kamal Muradov"
# the day the repositories moved from the Apache License 2.0 to OWN. Copies obtained under Apache-2.0 before it keep
# the rights that licence gave (its grant cannot be withdrawn): the NOTICE and the README say so in one sentence
RELICENSED = "2026-11-26"

COMPONENTS = {  # key: (name, SPDX licence, copyright / authors, source, licence text in the repository, what it is)
    "aosp": ("Android Open Source Project and LineageOS", "Apache-2.0",
             "Copyright The Android Open Source Project; Copyright The LineageOS Project",
             "https://android.googlesource.com, https://github.com/LineageOS", "LICENSES/Apache-2.0.txt",
             "upstream files and our changed copies of them: the keyboard (LeanbackIME, apps/keyboard/LICENSE), "
             "the resource overlays of framework and system apps, key layouts, TvSettings sources and compile stubs "
             "of their APIs, avbtool, the published AOSP test keys, our patches to LineageOS"),
    "material": ("Material Symbols (google/material-design-icons)", "Apache-2.0", "Copyright Google LLC",
                 "https://github.com/google/material-design-icons", "LICENSES/Apache-2.0.txt",
                 "the Lumen icon set, vector drawables made from their SVG files"),
    "lucide": ("Lucide icons", "ISC",
               "Copyright (c) Lucide Icons and Contributors; icons derived from Feather: Copyright (c) 2013-present "
               "Cole Bemis (MIT)", "https://github.com/lucide-icons/lucide", "LICENSES/ISC-Lucide.txt",
               "icon drawables drawn from Lucide paths (problem report screens, quick menu, game menu)"),
    "gradle": ("Gradle Wrapper", "Apache-2.0", "Copyright 2015 the original author or authors",
               "https://github.com/gradle/gradle", "gradle/GRADLE-LICENSE.txt, gradle/GRADLE-NOTICE.txt",
               "the scripts and the small program that fetch the pinned Gradle distribution"),
    "inter": ("Inter typeface", "OFL-1.1", "Copyright (c) 2016 The Inter Project Authors",
              "https://github.com/rsms/inter", "apps/core/lumen-ui/assets/fonts/OFL-Inter.txt",
              "the font of the shared look"),
    "controllers": ("3D controller models", "CC-BY-4.0",
                    "\"PS5 Controller\" by Taohid Animation, \"Xbox One Controller Free\" by paxillop, "
                    "\"Nintendo Switch OLED\" by Wille Evensson",
                    "https://sketchfab.com/3d-models/ps5-controller-b7bb9c5102a04cb0b1966c6d02bad7d6, "
                    "https://sketchfab.com/3d-models/xbox-one-controller-free-97fb54c001f84a6896b6ce8eb7a1814d, "
                    "https://sketchfab.com/3d-models/nintendo-switch-oled-aa2c7d815a104accae7709eb39ac2184",
                    "https://creativecommons.org/licenses/by/4.0/",
                    "game menu pictures and meshes. Changed: logos, letters and markings removed, recoloured, "
                    "reduced and converted to a real-time model, rendered to images"),
    "blender": ("Blender open movies", "CC-BY-3.0 / CC-BY-4.0", "(c) Blender Foundation, https://www.blender.org",
                "Sintel, Cosmos Laundromat, Spring, Big Buck Bunny, Caminandes, Sprite Fright, Tears of Steel, "
                "Coffee Run", "https://creativecommons.org/licenses/by/3.0/, https://creativecommons.org/licenses/by/4.0/",
                "film stills inside screenshots and the home screen preview of Lumen Setup"),
    "airplay": ("Lumen AirPlay receiver", "GPL-3.0-only (some files GPL-3.0-or-later)",
                "android-airplay-server by jqssun; UxPlay; and the authors listed in apps/airplay/NOTICE",
                "https://github.com/jqssun/android-airplay-server, https://github.com/FDH2/UxPlay",
                "apps/airplay/LICENSE, apps/airplay/NOTICE, apps/airplay/assets/licenses/",
                "the whole app adapts GPL code, so all of it stays under the GPL"),
    "lumen-hdr-kernel": ("Lumen HDR kernel module", "GPL-2.0-only", "Copyright (c) 2026 Kamal Muradov",
                         "this repository, vendors/xgimi/modules/lumen-hdr-mt9681/kernel and its build tools "
                         "tools/kt/src/main/kotlin/org/lumen/kt/hdr",
                         "vendors/xgimi/modules/lumen-hdr-mt9681/kernel/LICENSE",
                         "Lumen's own HDR10 tone curve as a Linux kernel module (the Lumen HDR Store module loads it): "
                         "GPL-2.0 like the kernel it is loaded into; the rest of Lumen HDR is under the Lumen licence"),
    "lumen-kernel": ("Lumen kernel modules", "GPL-2.0-only", "Copyright (c) 2026 Kamal Muradov",
                     "this repository: platform/kernel, vendors/<vendor>/kernel and the hub's build tools "
                     "tools/kt/src/main/kotlin/org/lumen/kt/kmod/{Ko,Symvers}.kt",
                     "platform/kernel/lumen_port/LICENSE",
                     "the Lumen kernel hub lumen_port with its vendor bindings, lumen_kexec of the Play 6 line and "
                     "the scripts that build them: GPL-2.0 like the kernel they are loaded into; Linux code they carry "
                     "(relocate_kernel.S, libfdt) keeps its upstream licence"),
    "xgimi-data": ("Values read from XGIMI stock firmware", "NOASSERTION", "XGIMI",
                   "stock firmware of the projectors", "",
                   "facts the code must match to work with the hardware (feature tables, EDID, model files) "
                   "kept as test data. The Lumen licence does not cover them"),
}
# contributions under Apache-2.0 inside own files: path -> (what, author). The part sits between
# 'SPDX-SnippetBegin' and 'SPDX-SnippetEnd' with its own 'SPDX-License-Identifier: Apache-2.0' line
SNIPPETS = {
    "installer/lumen-install.sh": ("pt_reap, the wait for a finished adb or fastboot call that bash 3.2 cannot miss",
                                   "saandrevv (https://github.com/saandrevv)"),
}
SNIPPET = re.compile(rb"SPDX-SnippetBegin.*?SPDX-SnippetEnd", re.S)
CREDITED = tuple(a.split()[0].encode() for _, a in SNIPPETS.values())
# a licence an outside author has not confirmed in writing yet: docs/repo/licences/pending.tsv (KEY<TAB>what is pending).
# While a row names a component, licences.py root and pending refuse a tree with a file of it.
PENDING = "docs/repo/licences/pending.tsv"

# first match wins. Paths are repository paths; most are the same in the source tree.
RULES = [(re.compile(rx), key) for rx, key in [
    (r"^(?:gradlew(?:\.bat)?$|gradle/(?:wrapper/|GRADLE-))", "gradle"),
    (r"(^|/)res/drawable[^/]*/lumen_report_ic_[^/]+\.xml$", "lucide"),
    (r"(^|/)res/drawable[^/]*/lumen_qpd_ic_(?:memc|ai|black|dcontrast|ctemp|gamma|hdr|noise|sres|wb|cc|rbe|gamut)"
     r"\.xml$", "lucide"),
    (r"(^|/)res/drawable[^/]*/lumen_ic_[^/]+\.xml$", "material"),
    (r"^apps/airplay/", "airplay"),
    (r"^vendors/[^/]+/modules/lumen-hdr-mt9681/kernel/", "lumen-hdr-kernel"),
    # the scripts that control the module's build (tables header, Module.symvers, the load gate): GPL-2.0 with it
    (r"^tools/kt/src/main/kotlin/org/lumen/kt/hdr/", "lumen-hdr-kernel"),
    # the Lumen kernel modules (hub, bindings, lumen_kexec), their build scripts and kernel work folder tools
    (r"^(?:platform/kernel|vendors/[^/]+/kernel)/", "lumen-kernel"),
    (r"^tools/kt/src/main/kotlin/org/lumen/kt/kmod/(?:Ko|Symvers)\.kt$", "lumen-kernel"),
    (r"^apps/keyboard/(?:AndroidManifest\.xml|LICENSE|res/|src/com/android/)", "aosp"),
    (r"^apps/overlays/framework/res/", "aosp"),
    (r"^(?:devices|vendors/[^/]+/[^/]+)/[^/]+/overlays/[^/]+/(?:AndroidManifest\.xml$|res/)", "aosp"),
    (r"(^|/)keylayout/[^/]+\.kl$", "aosp"),
    (r"^tools/sign/third_party/", "aosp"),
    (r"^(?:tools/sign/testcerts|apps/sdk/testkeys)/", "aosp"),
    (r"^lineage/patches/.*\.patch$", "aosp"),
    (r"(^|/)assets/fonts/(?:Inter[^/]*\.ttf|OFL-Inter\.txt)$", "inter"),
    (r"^apps/core/lumen-gamemenu/assets/(?:gamemenu|gm3d)/", "controllers"),
    (r"(^|/)res/drawable[^/]*/setup_home_preview_[^/]+$", "blender"),
    (r"^docs/images/readme/[^/]+\.(?:webp|png|jpg)$", "blender"),
    (r"^vendors/xgimi/hal/[^/]+/test/features/feature_[^/]+\.xml$", "xgimi-data"),
    (r"^vendors/xgimi/modules/lumen-about/test/models/", "xgimi-data"),
    (r"^devices/[^/]+/research/(?!.*\.(?:py|sh)$)", "xgimi-data"),
    (r"^vendors/[^/]+/lines/[^/]+/research/(?!.*\.(?:py|sh)$)", "xgimi-data"),
    (r"^apps/core/lumen-menu/test/stock/", "xgimi-data"),
]]
# own files that carry a few Lucide outlines as data (they stay ISC inside the own file)
LUCIDE_INSIDE = ("apps/core/lumen-menu/src/org/lumen/projector/panel/PinRow.java",
                 "apps/core/lumen-menu/src/org/lumen/projector/panel/MenuLabels.java",
                 "apps/core/lumen-menu/src/org/lumen/projector/panel/MenuRowFrame.java")
# by content, for files no path rule names: upstream copyright headers and icon drawables that say where they come from
CONTENT_RULES = [
    (re.compile(r"(^|/)res/drawable[^/]*/[^/]+\.xml$"), re.compile(rb"Lucide"), "lucide"),
    (re.compile(r"(^|/)res/drawable[^/]*/[^/]+\.xml$"), re.compile(rb"Material Symbols"), "material"),
    (re.compile(r""), re.compile(rb"(?m)^[ \t#/*!<-]*(?:Copyright|SPDX-FileCopyrightText:)[^\n]{0,40}"
                                 rb"The (?:Android Open Source|LineageOS) Project"), "aosp"),
]
# the licence files themselves and repository plumbing: no licence of their own
META = re.compile(r"^(?:LICENSE|NOTICE|THIRD_PARTY_NOTICES\.md|TRADEMARKS\.md|LICENSES/.*|README(?:\.ru)?\.md|"
                  r"CHANGELOG\.md|\.git[^/]*|\.github/.*|\.githooks/.*|docs/repo/licences/.*)$")
CODE_EXT = {"java": "//", "kt": "//", "c": "//", "cc": "//", "cpp": "//", "h": "//", "js": "//", "mjs": "//",
            "swift": "//", "frag": "//", "vert": "//", "py": "#", "sh": "#", "rc": "#", "mk": "#", "ps1": "#"}
ID = rb"[A-Za-z0-9.+\-]*[A-Za-z0-9+\-]"   # a full stop after the id ends the sentence, it is not part of it
SPDX = re.compile(rb"SPDX-License-Identifier:[ \t]*(" + ID + rb"(?:[ \t]+(?:AND|OR|WITH)[ \t]+" + ID + rb")*)")
APACHE_PROSE = re.compile(rb"[ \t]*Licensed under the Apache License,? Version 2\.0\.?")
HEAD = 4096


def component(rel, data=None):
    """'own', a COMPONENTS key, or 'meta'."""
    if META.match(rel):
        return "meta"
    for rx, key in RULES:
        if rx.search(rel):
            return key
    if data is not None:
        head = data[:HEAD]
        for prx, crx, key in CONTENT_RULES:
            if prx.search(rel) and crx.search(head):
                return key
    return "own"


def licence_of(key):
    return OWN if key == "own" else ("" if key == "meta" else COMPONENTS[key][1])


def ext(rel):
    return rel.rsplit(".", 1)[-1].lower() if "." in os.path.basename(rel) else ""


def problems(rel, data):
    """The licence problems of one file."""
    key = component(rel, data)
    if key == "meta":
        return []
    head = SNIPPET.sub(b"", data)[:HEAD]
    ids = [m.group(1).decode() for m in SPDX.finditer(head)]
    out = []
    if rel in SNIPPETS:
        snip = SNIPPET.findall(data)
        if not snip or any(SPDX.search(x) is None or SPDX.search(x).group(1) != b"Apache-2.0" for x in snip):
            out.append(f"the Apache-2.0 snippet of {SNIPPETS[rel][1]} is gone or names another licence")
    if key == "own":
        if ext(rel) in CODE_EXT and OWN not in ids:
            out.append(f"own source without 'SPDX-License-Identifier: {OWN}' (run release/ota/licences.py fix)")
        if [i for i in ids if i != OWN]:
            out.append(f"own file names another licence: {', '.join(i for i in ids if i != OWN)}")
        if APACHE_PROSE.search(head):
            out.append("own file header still says 'Licensed under the Apache License'")
    elif any("PolyForm" in i for i in ids) or b"PolyForm" in head:
        out.append(f"third-party file ({COMPONENTS[key][0]}, {COMPONENTS[key][1]}) carries the Lumen licence")
    return out


def fixed(rel, data):
    """data with the own SPDX header (own files only; anything else comes back unchanged)."""
    if component(rel, data) != "own":
        return data
    head, tail = data[:HEAD], data[HEAD:]
    if SNIPPET.search(head):
        return data
    head = SPDX.sub(lambda m: m.group(0) if m.group(1) == OWN.encode() or not re.search(rb"Apache|PolyForm", m.group(1))
                    else b"SPDX-License-Identifier: " + OWN.encode(), head)
    head = APACHE_PROSE.sub(b"", head)
    data = head + tail
    c = CODE_EXT.get(ext(rel))
    if c is None or OWN.encode() in data[:HEAD]:
        return data
    lines = data.split(b"\n")
    at = 0
    while at < len(lines) and at < 2 and (lines[at].startswith(b"#!") or lines[at].startswith(b"#version")
                                          or re.match(rb"#.*coding[:=]", lines[at])):
        at += 1
    lines.insert(at, c.encode() + b" SPDX-License-Identifier: " + OWN.encode())
    return b"\n".join(lines)


def generated(rel, text):
    """The text a generator writes to rel (path from the tree root, str): its output with the own header as `fix`
    writes it. Generators write this and compare with current(), so the header has one source (OWN, CODE_EXT and
    fixed() here) and no generator or check carries a copy of it."""
    return fixed(rel, text.encode("utf-8")).decode("utf-8")


def unheaded(text):
    """text (str) without the own header line `fix` writes, for a generator that copies an own source into a file
    with its own first line: generated() puts the header of the copy on top."""
    m = re.search(r"(?m)^(?:%s) SPDX-License-Identifier: %s\n" % ("|".join(map(re.escape, sorted(set(CODE_EXT.values())))),
                                                             re.escape(OWN)), text[:HEAD])
    return text if m is None else text[:m.start()] + text[m.end():]


def current(rel, have, want):
    """True when the file text have (None: no file) is the generator output want, the own header aside: a file
    `fix` gave the header and one the header never reached are both current, any other difference is not."""
    return have is not None and generated(rel, have) == generated(rel, want)


# where the licensor's name is meant to be public (the Required Notice and the texts around it): check_publish.py
# reads these files without it, so its personal-data list keeps guarding every other file
NAMED = re.compile(r"^(?:NOTICE|TRADEMARKS\.md|THIRD_PARTY_NOTICES\.md|release/ota/licences\.py|docs/repo/licences/.*)$")
NAMED_BLOCK = re.compile(r"(?:^|/)(?:README(?:\.ru)?|ROOT_README)\.md$")


def without_licensor(rel, data):
    """data without the licensor's name where it belongs (NAMED files, the README licence block), and without the
    names of the credited contributors in NAMED files (NOTICE and THIRD_PARTY_NOTICES.md credit them)."""
    name = HOLDER.encode()
    if NAMED.match(rel):
        for who in CREDITED:
            data = data.replace(who, b"")
        return data.replace(name, b"")
    if NAMED_BLOCK.search(rel):
        a, b = data.find(BEGIN.encode()), data.find(END.encode())
        if 0 <= a < b:
            return data[:a] + data[a:b].replace(name, b"") + data[b:]
    return data


def files_of(root):
    try:
        out = subprocess.run(["git", "-C", root, "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
                             capture_output=True, check=True).stdout
        rels = [f for f in out.decode().split("\0") if f]
    except (subprocess.CalledProcessError, FileNotFoundError):
        rels = [os.path.relpath(os.path.join(dp, f), root) for dp, dns, fns in os.walk(root)
                for f in fns if ".git" not in dp.split(os.sep)]
    return [r for r in rels if os.path.isfile(os.path.join(root, r)) and not os.path.islink(os.path.join(root, r))]


def read(root, rel):
    with open(os.path.join(root, rel), "rb") as f:
        return f.read()


def applies(root):
    """True for a tree that carries this licence set (its NOTICE has the Required Notice line)."""
    try:
        return b"Required Notice:" in read(root, "NOTICE")
    except OSError:
        return False


def root_problems(root):
    out = []
    lic = LICENCES[OWN]
    try:
        if not read(root, "LICENSE").startswith(b"# " + lic["title"].encode()):
            out.append(("LICENSE", f"is not the {lic['title']} text"))
    except OSError:
        out.append(("LICENSE", "missing"))
    try:
        notice = read(root, "NOTICE").decode("utf-8", "replace").splitlines()
        if REQUIRED_NOTICE not in notice:
            out.append(("NOTICE", f"has no line '{REQUIRED_NOTICE}'"))
    except OSError:
        out.append(("NOTICE", "missing"))
    for f in ("THIRD_PARTY_NOTICES.md", "TRADEMARKS.md", "LICENSES/Apache-2.0.txt"):
        if not os.path.isfile(os.path.join(root, f)):
            out.append((f, "missing"))
    return out


def check(root, rels=None):
    bad = [(r, w) for r, w in root_problems(root)]
    for rel in rels if rels is not None else files_of(root):
        p = problems(rel, read(root, rel))
        if p:
            bad.append((rel, "; ".join(p)))
    return bad


def fix(root, rels=None):
    changed = []
    for rel in rels if rels is not None else files_of(root):
        data = read(root, rel)
        new = fixed(rel, data)
        if new != data:
            with open(os.path.join(root, rel), "wb") as f:
                f.write(new)
            changed.append(rel)
    return changed


def inventory(root):
    return [(rel, component(rel, read(root, rel))) for rel in sorted(files_of(root))]


def pending(gsi=None):
    """{component key: what is pending} of PENDING in the source tree gsi (default: the tree this file is in); {}
    without the file (a public tree never has it). An unknown key is an error, so a typo never lets a work through."""
    try:
        with open(os.path.join(_gsi(gsi), PENDING), encoding="utf-8") as f:
            rows = [ln.rstrip("\n").split("\t", 1) for ln in f if ln.strip() and not ln.startswith("#")]
    except OSError:
        return {}
    for r in rows:
        if r[0] not in COMPONENTS:
            raise ValueError(f"{PENDING}: {r[0]} is no component of release/ota/licences.py")
    return {r[0]: (r[1].strip() if len(r) > 1 else "") for r in rows}


def pending_problems(root, rels=None, gsi=None):
    """[(path, why)]: every file of the public tree root (or of rels) whose component's licence is still pending in
    the source tree gsi (PENDING)."""
    p = pending(gsi)
    if not p:
        return []
    out = []
    for rel in rels if rels is not None else files_of(root):
        if not os.path.isfile(os.path.join(root, rel)):
            continue
        key = component(rel, read(root, rel))
        if key in p:
            out.append((rel, f"licence not confirmed yet ({COMPONENTS[key][0]}, {PENDING}): {p[key]}"))
    return out


# ---- the root files --------------------------------------------------------------------------------------------
def _gsi(frm=None):
    return frm or os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))


def _tpl(gsi, name):
    with open(os.path.join(gsi, "docs/repo/licences", name), encoding="utf-8") as f:
        return f.read()


def _vars(kind, root=None):
    lic = LICENCES[OWN]
    repo = {"lumen-os": "Project-Lumen-OS/lumen-os", "lumen-installer": "Project-Lumen-OS/lumen-installer"}[kind]
    name = {"lumen-os": "Lumen OS", "lumen-installer": "Lumen Installer"}[kind]
    y, m, d = (int(x) for x in RELICENSED.split("-"))
    months_en = "January February March April May June July August September October November December".split()
    months_ru = "января февраля марта апреля мая июня июля августа сентября октября ноября декабря".split()
    tp = {"lumen-os": ("Apache 2.0, GPL 3.0 for the AirPlay receiver, ISC, OFL, CC BY",
                       "Apache 2.0, GPL 3.0 у приёмника AirPlay, ISC, OFL, CC BY"),
          "lumen-installer": ("Apache 2.0 for the Material Symbols icons", "Apache 2.0 у значков Material Symbols")}[kind]
    return {"title": lic["title"], "url": lic["url"], "spdx": OWN, "notice": REQUIRED_NOTICE,
            "since_en": f"{d} {months_en[m - 1]} {y}", "since_ru": f"{d} {months_ru[m - 1]} {y}",
            "contrib": contributions(kind, root),
            "repo": repo, "name": name, "holder": HOLDER, "tp_en": tp[0], "tp_ru": tp[1],
            "it_ru": {"lumen-os": "её", "lumen-installer": "его"}[kind]}


def contributions(kind, root=None):
    """the NOTICE lines that credit the Apache-2.0 contributions inside own files of this repository"""
    out = ""
    rows = [(p, w, a) for p, (w, a) in SNIPPETS.items() if kind == "lumen-os"]
    if rows:
        out = "\n".join(["", "Contributions under the Apache License, Version 2.0 (LICENSES/Apache-2.0.txt), marked in the",
                         "file between SPDX-SnippetBegin and SPDX-SnippetEnd:"]
                        + [f"  - {p}: {w}. Copyright 2026 {a}." for p, w, a in rows]) + "\n"
    return out


def third_party_md(root, kind):
    counts = {}
    for rel, key in inventory(root):
        if key not in ("own", "meta"):
            d = "/".join(os.path.dirname(rel).split("/")[:3]) or "."   # one line per app or module folder
            counts.setdefault(key, {}).setdefault(d, 0)
            counts[key][d] += 1
    v = _vars(kind)
    out = [f"# Third-party notices\n",
           f"{v['name']} is the work of {HOLDER}, licensed under the {v['title']} (LICENSE), except the parts below.",
           "They were written by other people and keep their own licences: nothing here relicenses them. A",
           "file that mixes upstream code with our changes stays under the upstream licence. release/ota/licences.py",
           "finds these files and checks that none of them carries the Lumen licence.\n"]
    for key, dirs in sorted(counts.items(), key=lambda kv: list(COMPONENTS).index(kv[0])):
        name, spdx, holder, src, text, what = COMPONENTS[key]
        out += [f"## {name}\n", f"- Licence: {spdx}" + (f" ({text})" if text else ""), f"- Copyright: {holder}",
                f"- Source: {src}", f"- What: {what}", f"- Files ({sum(dirs.values())}):"]
        out += [f"  - `{d}/` ({n})" for d, n in sorted(dirs.items())]
        out.append("")
    inside = [f for f in LUCIDE_INSIDE if os.path.isfile(os.path.join(root, f))]
    snips = [(f, w, a) for f, (w, a) in SNIPPETS.items() if os.path.isfile(os.path.join(root, f))]
    if inside or snips:
        out.append("## Inside own files\n")
    if inside:
        out.append("- Icon outlines from Lucide (ISC, LICENSES/ISC-Lucide.txt) are written out in these own files. The "
                   "outlines stay under ISC: " + ", ".join(f"`{f}`" for f in inside) + ".")
    for f, w, a in snips:
        out.append(f"- `{f}`: {w}, by {a}, Apache-2.0 (LICENSES/Apache-2.0.txt), the part between "
                   "SPDX-SnippetBegin and SPDX-SnippetEnd.")
    if inside or snips:
        out.append("")
    out += [f"## Not in this repository, shipped with the {'system image' if kind == 'lumen-os' else 'app'}\n"]
    if kind == "lumen-os":
        out += ["- Android Open Source Project and LineageOS 21: Apache-2.0 and the licences listed in the image's "
                "/system/etc/NOTICE.xml.gz.",
                "- Git submodules under apps/third_party, each with its own licence: UxPlay (GPL-3.0), "
                "android-airplay-server (GPL-3.0), libplist (LGPL-2.1), Apple ALAC (Apache-2.0), BoringSSL "
                "(Apache-2.0). LumenAirPlay is compiled from them, together with the C++ library of the Android NDK "
                "(Apache-2.0 WITH LLVM-exception). Their parts with a licence of their own are in apps/airplay/NOTICE.",
                "- Lumen Play (the prebuilt player of earlier images, its NOTICE.txt beside the APK): GPL-3.0 as a whole, with "
                "libVLC (LGPL-2.1), the Jellyfin Media3 FFmpeg decoder (GPL-3.0), TorrServer (GPL-3.0) and AndroidX "
                "Media3 (Apache-2.0).",
                "- Android Platform-Tools are downloaded from Google by the installer for a computer.",
                "- Not shipped at all: Google apps (MindTheGapps), XGIMI and MediaTek files (NOTICE)."]
    else:
        out += ["- The Onest font (SIL Open Font License 1.1), downloaded at build time."]
    return "\n".join(out) + "\n"


def readme_block(gsi, kind, lang):
    v = _vars(kind)
    return _tpl(gsi, f"readme.{LICENCES[OWN]['readme']}.{lang}.md").format(**v).rstrip("\n") + "\n"


BEGIN, END = "<!-- licence:begin -->", "<!-- licence:end -->"


def fill_readme(path, block):
    with open(path, encoding="utf-8") as f:
        t = f.read()
    a, b = t.find(BEGIN), t.find(END)
    if a < 0 or b < a:
        sys.exit(f"licences: {path} has no {BEGIN} ... {END} block")
    with open(path, "w", encoding="utf-8") as f:
        f.write(t[:a + len(BEGIN)] + "\n" + block + t[b:])


def write_root(dest, kind, gsi=None):
    """the licence files of one public repository; returns the paths written (relative to dest)."""
    gsi = _gsi(gsi)
    v = _vars(kind, dest)
    files = {"LICENSE": _tpl(gsi, LICENCES[OWN]["text"]),
             "NOTICE": _tpl(gsi, f"NOTICE.{kind}.in").format(**v),
             "TRADEMARKS.md": _tpl(gsi, "TRADEMARKS.md").format(**v),
             "LICENSES/Apache-2.0.txt": _tpl(gsi, "Apache-2.0.txt")}
    if kind == "lumen-os":
        files["LICENSES/ISC-Lucide.txt"] = _tpl(gsi, "ISC-Lucide.txt")
    for rel, text in files.items():
        os.makedirs(os.path.dirname(os.path.join(dest, rel)) or dest, exist_ok=True)
        with open(os.path.join(dest, rel), "w", encoding="utf-8") as f:
            f.write(text)
    for rel, lang in (("README.md", "en"), ("README.ru.md", "ru")):
        if os.path.isfile(os.path.join(dest, rel)):
            fill_readme(os.path.join(dest, rel), readme_block(gsi, kind, lang))
    with open(os.path.join(dest, "THIRD_PARTY_NOTICES.md"), "w", encoding="utf-8") as f:
        f.write(third_party_md(dest, kind))
    return sorted(files) + ["THIRD_PARTY_NOTICES.md"]


def main(argv):
    if len(argv) < 2 or argv[0] not in ("check", "inventory", "fix", "root", "pending"):
        sys.exit(__doc__)
    cmd, root = argv[0], os.path.abspath(argv[1])
    if cmd == "check":
        bad = check(root)
        for rel, why in bad:
            print(f"LICENCE {rel}: {why}")
        print(f"licences: {OWN}, {len(bad)} problems")
        return 1 if bad else 0
    if cmd == "inventory":
        inv = inventory(root)
        if "--counts" in argv:
            counts = {}
            for _, key in inv:
                counts[key] = counts.get(key, 0) + 1
            for key, n in sorted(counts.items(), key=lambda kv: -kv[1]):
                print(f"{n}\t{licence_of(key) or '-'}\t{key}")
        else:
            for rel, key in inv:
                print(f"{rel}\t{licence_of(key) or '-'}\t{key}")
        return 0
    if cmd == "fix":
        changed = fix(root, argv[2:] or None)
        print(f"licences fix: {len(changed)} files changed")
        return 0
    kind = argv[argv.index("--kind") + 1] if "--kind" in argv else "lumen-os"
    gsi = argv[argv.index("--from") + 1] if "--from" in argv else None
    if cmd == "pending":
        bad = pending_problems(root, gsi=gsi)
        for rel, why in bad:
            print(f"LICENCE PENDING {rel}: {why}")
        print(f"licences: {len(bad)} files whose licence is not confirmed yet")
        return 1 if bad else 0
    for rel in write_root(root, kind, gsi):
        print("wrote", rel)
    # the licence files are written, but a tree with a work whose licence is still pending may not be published
    bad = pending_problems(root, gsi=gsi)
    for rel, why in bad:
        print(f"LICENCE PENDING {rel}: {why}")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
