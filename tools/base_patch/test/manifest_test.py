#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Host tests of the manifest additions of a base APK fix (axml.py, base_patch.py manifest pins) and of a row that
replaces several classes or adds new ones. The binary manifest is test/axml/manifest.bin: test/axml/AndroidManifest.xml
(the parts of TvSettings' manifest tvsettings_access edits) compiled by aapt2 link.
  python3 tools/base_patch/test/manifest_test.py"""
import copy
import difflib
import hashlib
import json
import os
import sys
import tempfile
import zipfile

T = os.path.dirname(os.path.abspath(__file__))
P = os.path.dirname(T)
sys.path.insert(0, P)
import axml  # noqa: E402
import base_patch as bp  # noqa: E402

FAILS = []
X = open(os.path.join(T, "axml", "manifest.bin"), "rb").read()
SPEC = json.load(open(os.path.join(P, "tvsettings_access", "manifest.json"), encoding="utf-8"))
NS = "com.android.tv.settings."


def check(name, ok):
    print(("PASS " if ok else "FAIL ") + name)
    if not ok:
        FAILS.append(name)


def refused(fn, mod=axml):
    try:
        fn()
    except mod.Stop:
        return True
    return False


def lines(xml):
    return axml.dump(xml).splitlines()


def element(xml, tag, name):
    """the dump lines of <tag android:name=name> and its children"""
    out, depth = [], None
    for ln in lines(xml):
        d = len(ln) - len(ln.lstrip(" "))
        if depth is not None:
            if d <= depth:
                break
            out.append(ln.strip())
        elif ln.strip().startswith(tag + " ") and (" name=%s " % name in ln + " "):
            depth = d
            out.append(ln.strip())
    return out


def main():
    # 1. the document reads and writes back byte for byte
    check("axml: the compiled manifest writes back byte for byte", axml.Doc(X).to_bytes() == X)
    out = axml.apply(SPEC, X)
    after = lines(out)
    before = lines(X)
    # 2. tvsettings_access: what the manifest.json asks for, nothing else
    ops = difflib.SequenceMatcher(None, before, after, autojunk=False).get_opcodes()
    inserted = [ln.strip() for tag, i1, i2, j1, j2 in ops if tag == "insert" for ln in after[j1:j2]]
    check("axml: every element of the base stays, in its order (the edit only inserts)",
          all(tag in ("equal", "insert") for tag, *_ in ops))
    check("access: three new elements and one filter, nothing more", inserted == [
        "activity theme=@0x01030055 name=%sdevice.apps.specialaccess.HighPowerActivity exported=false taskAffinity= "
        "excludeFromRecents=true" % NS,
        "intent-filter priority=0x1", "action name=android.settings.ACCESSIBILITY_DETAILS_SETTINGS",
        "category name=android.intent.category.DEFAULT",
        "activity-alias theme=@0x01030055 name=%ssystem.AccessibilityActivity exported=true excludeFromRecents=true "
        "configChanges=0x70 targetActivity=%soemlink.AccessibilitySettingsActivity" % (NS, NS)])
    alias = element(out, "activity-alias", NS + "system.AccessibilityActivity")
    check("access: the old TvSettings name is an alias of the Accessibility page",
          len(alias) == 1 and "targetActivity=%soemlink.AccessibilitySettingsActivity" % NS in alias[0]
          and "exported=true" in alias[0])
    check("access: the alias has no intent filter (apps open it by name)", len(alias) == 1)
    names = [ln.strip().split(" name=")[1].split(" ")[0] for ln in after if " name=" in ln and
             ln.strip().split(" ")[0] in ("activity", "activity-alias")]
    check("access: the alias comes right after its target (Android reads the manifest in order)",
          names.index(NS + "system.AccessibilityActivity") == names.index(NS + "oemlink.AccessibilitySettingsActivity") + 1)
    acc = element(out, "activity", NS + "oemlink.AccessibilitySettingsActivity")
    check("access: the Accessibility page answers ACCESSIBILITY_DETAILS_SETTINGS in a filter of its own",
          acc[-3:] == ["intent-filter priority=0x1", "action name=android.settings.ACCESSIBILITY_DETAILS_SETTINGS",
                       "category name=android.intent.category.DEFAULT"])
    check("access: its first filter keeps both actions",
          acc[1:5] == ["intent-filter priority=0x1", "action name=android.settings.ACCESSIBILITY_TV_OEM_LINK",
                       "action name=android.settings.ACCESSIBILITY_SETTINGS", "category name=android.intent.category.DEFAULT"])
    hp = element(out, "activity", NS + "device.apps.specialaccess.HighPowerActivity")
    check("access: HighPowerActivity is there, not exported, without filters",
          len(hp) == 1 and "exported=false" in hp[0] and "theme=@0x01030055" in hp[0])
    d = axml.Doc(out)
    starts = [n for n in d.nodes if isinstance(n, axml.Start)]
    a0 = [n for n in axml.Doc(X).nodes if isinstance(n, axml.Start)]
    check("axml: a copy keeps the attribute set of its source (aapt2's order and resource ids)",
          all(len(n.attrs) == len(m.attrs) for n in starts for m in a0 if d.tag(n) == axml.Doc(X).tag(m) and
              d.name_of(n) and axml.Doc(X).name_of(m) and d.name_of(n).endswith("Activity") and
              axml.Doc(X).name_of(m) == NS + ("oemlink.NetworkSettingsActivity" if d.tag(n) == "activity-alias"
                                               else "device.apps.specialaccess.AppUsageAccessActivity")
              and d.name_of(n) in (NS + "system.AccessibilityActivity",
                                   NS + "device.apps.specialaccess.HighPowerActivity")))
    check("axml: the resource map and the indices it covers stay", d.resmap == axml.Doc(X).resmap and
          d.strings[:d.mapped] == axml.Doc(X).strings[:d.mapped])
    check("axml: old strings keep their index", d.strings[:len(axml.Doc(X).strings)] == axml.Doc(X).strings)
    check("axml: the result reads again and applies the same way twice", axml.apply(SPEC, X) == out)
    # 3. refusals
    check("axml: the same edit twice is refused (the alias is there already)", refused(lambda: axml.apply(SPEC, out)))
    # each copy on its own: its new name is there already (the filter op above must not be what refuses)
    for k in (0, 2):
        s = {"ops": [SPEC["ops"][k]]}
        check("axml: a copy whose new name is there already is refused (%s)" % SPEC["ops"][k]["set"]["name"].split(".")[-1],
              refused(lambda: axml.apply(s, out)))
    s = copy.deepcopy(SPEC)
    s["ops"][0]["name"] = NS + "oemlink.NoSuchActivity"
    check("axml: a missing source element is refused", refused(lambda: axml.apply(s, X)))
    s = copy.deepcopy(SPEC)
    s["ops"][2]["set"]["exported"] = "false"
    check("axml: a string for a boolean attribute is refused", refused(lambda: axml.apply(s, X)))
    s = copy.deepcopy(SPEC)
    s["ops"][2]["set"]["permission"] = "x"
    check("axml: an attribute the element lacks is refused", refused(lambda: axml.apply(s, X)))
    s = copy.deepcopy(SPEC)
    s["ops"][0]["set"]["exported"] = "yes"
    check("axml: a string for exported is refused", refused(lambda: axml.apply(s, X)))
    s = {"ops": [{"op": "filter", "tag": "activity", "name": NS + "oemlink.AccessibilitySettingsActivity",
                  "action": "android.settings.ACCESSIBILITY_SETTINGS"}]}
    check("axml: a filter for an action the element already answers is refused", refused(lambda: axml.apply(s, X)))
    s = {"ops": [{"op": "filter", "tag": "activity", "name": NS + "connectivity.NetworkActivity", "action": "a.b"}]}
    check("axml: a filter on an element without one is refused", refused(lambda: axml.apply(s, X)))
    s = {"ops": [{"op": "rename"}]}
    check("axml: an unknown op is refused", refused(lambda: axml.apply(s, X)))
    check("axml: bytes that are no binary XML are refused", refused(lambda: axml.Doc(b"<manifest/>" * 10)))
    s = copy.deepcopy(SPEC)
    s["ops"][0]["after"] = {"tag": "activity", "name": NS + "oemlink.Gone"}
    check("axml: an alias after a missing target is refused", refused(lambda: axml.apply(s, X)))

    # 4. base_patch: the manifest of a fix is pinned on both sides and goes into the APK with the dex
    w = tempfile.mkdtemp(prefix="base-patch-manifest-")
    h = lambda b: hashlib.sha256(b).hexdigest()  # noqa: E731
    base_dex, new_dex = b"dex\n035\0" + b"A" * 3000, b"dex\n035\0" + b"C" * 3100
    apk = os.path.join(w, "TvSettingsTwoPanel.apk")
    with zipfile.ZipFile(apk, "w") as z:
        z.writestr(zipfile.ZipInfo("AndroidManifest.xml", (2008, 1, 1, 0, 0, 0)), X, zipfile.ZIP_DEFLATED)
        z.writestr(zipfile.ZipInfo("classes.dex", (2008, 1, 1, 0, 0, 0)), base_dex, zipfile.ZIP_STORED)
        z.writestr(zipfile.ZipInfo("resources.arsc", (2008, 1, 1, 0, 0, 0)), b"\x02\x00" * 300, zipfile.ZIP_STORED)
    fix_dir = os.path.join(w, "dex")
    os.makedirs(os.path.join(fix_dir, "fakeaccess"))
    open(os.path.join(fix_dir, "fakeaccess", "classes.dex"), "wb").write(new_dex)
    row = {"path": "system/app/X/X.apk", "id": "fakeaccess", "cls": "Lcom/x/A;", "base": h(base_dex), "out": h(new_dex)}
    spec = dict(SPEC, base=h(X), out=h(out))
    real_rows, real_spec, real_build = bp.rows, bp.manifest_spec, bp.build_dex
    bp.rows = lambda: [dict(row)]
    bp.manifest_spec = lambda r: dict(spec) if r["id"] == "fakeaccess" else None
    try:
        p = bp.patched_apk("system/app/X/X.apk", apk, w, fix_dir)
        with zipfile.ZipFile(p) as z:
            check("patched_apk: the fix's manifest goes in with its dex",
                  z.read("AndroidManifest.xml") == out and z.read("classes.dex") == new_dex)
            check("patched_apk: the other entries stay", z.read("resources.arsc") == b"\x02\x00" * 300 and
                  [i.filename for i in z.infolist()] == ["AndroidManifest.xml", "classes.dex", "resources.arsc"])
        check("patched_apk: no work file left beside the result", sorted(os.listdir(w)) == sorted(
            ["TvSettingsTwoPanel.apk", "dex", os.path.basename(p)]))
        bp.manifest_spec = lambda r: dict(spec, base="0" * 64)
        check("patched_apk: a manifest the fix is not written for is refused",
              refused(lambda: bp.patched_apk("system/app/X/X.apk", apk, w, fix_dir), bp))
        bp.manifest_spec = lambda r: dict(spec, out="0" * 64)
        check("patched_apk: a patched manifest off its pin is refused",
              refused(lambda: bp.patched_apk("system/app/X/X.apk", apk, w, fix_dir), bp))
        bp.manifest_spec = lambda r: dict(spec, out=bp.PENDING)
        p2 = bp.patched_apk("system/app/X/X.apk", apk, w, fix_dir)
        with zipfile.ZipFile(p2) as z:
            check("patched_apk: an unpinned manifest result still carries the edit (build prints its pin)",
                  z.read("AndroidManifest.xml") == out)
        bp.manifest_spec = lambda r: None
        p3 = bp.patched_apk("system/app/X/X.apk", apk, w, fix_dir)
        with zipfile.ZipFile(p3) as z:
            check("patched_apk: a fix without manifest.json keeps the manifest byte for byte",
                  z.read("AndroidManifest.xml") == X)
        # a later fix of the chain without manifest.json keeps the earlier fix's manifest
        two_dex = b"dex\n035\0" + b"D" * 3200
        os.makedirs(os.path.join(fix_dir, "faketwo"))
        open(os.path.join(fix_dir, "faketwo", "classes.dex"), "wb").write(two_dex)
        bp.rows = lambda: [dict(row), {"path": "system/app/X/X.apk", "id": "faketwo", "cls": "Lcom/x/B;",
                                       "base": h(new_dex), "out": h(two_dex)}]
        bp.manifest_spec = lambda r: dict(spec) if r["id"] == "fakeaccess" else None
        p4 = bp.patched_apk("system/app/X/X.apk", apk, w, fix_dir)
        with zipfile.ZipFile(p4) as z:
            check("chain: a later fix keeps the manifest of the one before",
                  z.read("AndroidManifest.xml") == out and z.read("classes.dex") == two_dex)
    finally:
        bp.rows, bp.manifest_spec, bp.build_dex = real_rows, real_spec, real_build
    check("manifest_spec: the real tvsettings_access row has a pinned manifest",
          bp.manifest_spec({"id": "tvsettings_access"}) is not None and
          bp.manifest_spec({"id": "tvsettings_access"})["out"] != bp.PENDING)
    check("manifest_spec: a fix without manifest.json has none", bp.manifest_spec({"id": "tvsettings_focus"}) is None)

    # 5. a row that replaces several classes and adds new ones
    cls = "Lcom/x/A;,Lcom/x/B;,+Lcom/x/New;"
    check("outers: every class of the row, without the + mark",
          bp.outers(cls) == ["Lcom/x/A;", "Lcom/x/B;", "Lcom/x/New;"])
    check("swapped: the nested classes of each one", bp.swapped(cls, "Lcom/x/B$1;") and bp.swapped(cls, "Lcom/x/New$Row;")
          and not bp.swapped(cls, "Lcom/x/Other;") and not bp.swapped(cls, "Lcom/x/AB;"))
    texts = {}

    def dump(classes):
        return "".join("Class #%d -\n  Class descriptor  : '%s'\n  Superclass        : 'Ljava/lang/Object;'\n"
                       "      insns         : 1\n" % (i, c) for i, c in enumerate(classes))
    texts["base"] = dump(["Lcom/x/A;", "Lcom/x/B;", "Lcom/x/C;"])
    texts["good"] = dump(["Lcom/x/A;", "Lcom/x/B;", "Lcom/x/C;", "Lcom/x/New;", "Lcom/x/New$1;"])
    texts["nonew"] = dump(["Lcom/x/A;", "Lcom/x/B;", "Lcom/x/C;"])
    texts["oldnew"] = dump(["Lcom/x/A;", "Lcom/x/B;", "Lcom/x/C;", "Lcom/x/New;"])
    real_run = bp.run
    bp.run = lambda c, **kw: texts[c[-1]]
    try:
        k, added = bp.compare("dexdump", "base", "good", cls)
        check("compare: a new class of the row is allowed", k == 1 and "Lcom/x/New;" in added and "Lcom/x/New$1;" in added)
        check("compare: a new class of the row missing in the result stops",
              refused(lambda: bp.compare("dexdump", "base", "nonew", cls), bp))
        texts["base2"] = texts["oldnew"]
        check("compare: a class marked new that the base has stops",
              refused(lambda: bp.compare("dexdump", "base2", "oldnew", cls), bp))
    finally:
        bp.run = real_run

    print("manifest tests: %d failed" % len(FAILS))
    return 1 if FAILS else 0


if __name__ == "__main__":
    sys.exit(main())
