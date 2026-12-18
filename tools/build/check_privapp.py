#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""check_privapp.py: every priv-app of a composed system has its privapp-permissions entries, and the entries of this
tree's own priv-apps are made from their own manifests. Every variant of every image runs the check on its tree, its
mounted image or its tar (tools/build/build.py check refuses a plan without it; tools/devices/test/privapp_test.sh).

  check_privapp.py SYSTEM_DIR             check the tree mounted at /system (product/ and system_ext/ inside)
  check_privapp.py --tar TAR              check the members system/... of a system tar (the Z9X recipe)
  check_privapp.py gen SYSTEM_DIR STAGE_DIR OUT
                                          write OUT, the allow-list of this tree's own priv-apps: every APK in
                                          SYSTEM_DIR/priv-app/*/ whose bytes are an APK directly in STAGE_DIR (the
                                          staged Gradle apps) gets one <privapp-permissions> entry with every
                                          privileged permission its manifest requests (a deny-permission row of the
                                          system partition for that package is kept, never overruled)

Why: a vendor build.prop that sets ro.control_privapp_permissions=enforce (the Play 6, the JMGO KD11CN) is read after
the GSI's "disable". With enforce, a privileged permission that a priv-app requests and no allow-list grants stops the
boot in PackageManager ("Signature|privileged permissions not in privapp-permissions allowlist"; system_server in a
loop on the KD11CN 1.0.10-beta4: LumenProjector had no list, Lumen Home only the base's 1.0.9 one). The rule checked here
is the one of Android 14 PermissionManagerServiceImpl (checkPrivilegedPermissionAllowlist) and SystemConfig:
  - a permission counts when framework-res ("android", the only allow-list source package on a TV) defines it
    with the privileged flag (protectionLevel & 0x10, or the legacy signatureOrSystem 3);
  - a priv-app is every APK in priv-app/*/ of the system, product and system_ext partitions (APEX priv-apps
    have their own allow-lists inside the APEX and are not touched by compose);
  - its allow-list is the <privapp-permissions package=...> entries (permission or deny-permission) in
    etc/permissions/*.xml and etc/sysconfig/*.xml of the same partition only (SystemConfig keeps the
    partitions apart).
Every requested privileged permission (uses-permission, uses-permission-sdk-23) must be listed; the platform signature
does not help (the allow-list check comes first). On the KD11CN beta 4 stage the check names exactly the 23 rows of
the unit's crash (19 of org.lumen.projector, 4 of org.lumen.home); on the Play 6 t11 tree (booted with enforce) all 38
priv-apps are green.
apkinfo.py (tools/lumen, read only; compose stages it next to this script) parses the binary manifests.
Exit 0 = OK, 1 = a priv-app lacks entries (each listed) or gen found none of the stage's apps, 2 = usage or an
unreadable input.
"""
import glob
import hashlib
import io
import os
import re
import sys
import tarfile
import xml.etree.ElementTree as ET
import zipfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
for d in (HERE, os.path.join(os.path.dirname(HERE), "lumen")):
    if os.path.isfile(os.path.join(d, "apkinfo.py")):
        sys.path.insert(0, d)
        break
import apkinfo  # noqa: E402  (read only)

PARTITIONS = (("system", ""), ("product", "product"), ("system_ext", "system_ext"))
FLAG_PRIVILEGED = 0x10
SIGNATURE_OR_SYSTEM = 3
LIST_TAGS = ("permission", "deny-permission")
READ_ERRORS = (OSError, KeyError, ValueError, zipfile.BadZipFile)
OUT_HEAD = ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- Lumen OS: /system/etc/permissions/privapp-permissions-lumen.xml (0644, root:root, system_file), made\n'
            '     by tools/build/check_privapp.py gen: every privileged permission (framework-res) that the manifest of\n'
            '     this tree\'s own app in /system/priv-app requests. The image build writes it: do not edit. -->\n'
            '<permissions>\n')


class Dir:
    """A system tree on disk, paths relative to SYSTEM_DIR."""
    def __init__(self, root):
        self.root = os.path.abspath(root)

    def glob(self, pattern):
        return sorted(os.path.relpath(p, self.root) for p in glob.glob(os.path.join(self.root, pattern))
                      if os.path.isfile(p))

    def read(self, rel):
        with open(os.path.join(self.root, rel), "rb") as f:
            return f.read()


class Tar:
    """The members system/... of a system tar (a hard link is read through its target)."""
    def __init__(self, path):
        self.t = tarfile.open(path)
        self.m = {}
        for i in self.t.getmembers():
            n = i.name[2:] if i.name.startswith("./") else i.name
            if n.startswith("system/") and (i.isfile() or i.islnk()):
                self.m[n[len("system/"):]] = i

    def glob(self, pattern):
        rx = re.compile("".join("[^/]*" if c == "*" else re.escape(c) for c in pattern) + r"\Z")
        return sorted(n for n in self.m if rx.match(n))

    def read(self, rel):
        f = self.t.extractfile(self.m[rel])
        if f is None:
            raise KeyError(rel)
        return f.read()


def manifest(data):
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        return apkinfo.parse_axml(z.read("AndroidManifest.xml"))


def privileged_permissions(tree):
    out = set()
    for _, tag, a in manifest(tree.read(os.path.join("framework", "framework-res.apk"))):
        lvl = a.get("protectionLevel")
        if tag == "permission" and isinstance(lvl, int) and (lvl & FLAG_PRIVILEGED or lvl & 0xf == SIGNATURE_OR_SYSTEM):
            out.add(a.get("name"))
    return out


def allow_lists(tree, errors):
    """{partition: {package: {permission: 'permission' or 'deny-permission'}}}"""
    out = {}
    for part, root in PARTITIONS:
        m = out.setdefault(part, {})
        for sub in ("sysconfig", "permissions"):
            for rel in tree.glob(os.path.join(root, "etc", sub, "*.xml")):
                try:
                    r = ET.fromstring(tree.read(rel))
                except ET.ParseError as e:
                    errors.append("%s: XML: %s" % (rel, e))
                    continue
                for pp in r.iter("privapp-permissions"):
                    s = m.setdefault(pp.get("package"), {})
                    for p in pp:
                        if p.tag in LIST_TAGS and p.get("name"):
                            s.setdefault(p.get("name"), p.tag)
    return out


def priv_apps(tree, errors):
    """(partition, path, package, requested permissions) of every priv-app APK with a readable manifest"""
    out = []
    for part, root in PARTITIONS:
        for rel in tree.glob(os.path.join(root, "priv-app", "*", "*.apk")):
            try:
                els = manifest(tree.read(rel))
            except READ_ERRORS as e:
                errors.append("%s: cannot read the manifest: %s" % (rel, e))
                continue
            pkg = next((a.get("package") for _, tag, a in els if tag == "manifest"), None)
            if not pkg:
                errors.append("%s: no package name" % rel)
                continue
            want = {a.get("name") for _, tag, a in els if tag in ("uses-permission", "uses-permission-sdk-23")}
            out.append((part, rel, pkg, want))
    return out


def framework_privileged(tree):
    try:
        priv = privileged_permissions(tree)
    except READ_ERRORS as e:
        raise ValueError("cannot read framework/framework-res.apk: %s" % e)
    if not priv:
        raise ValueError("framework-res.apk defines no privileged permission (not a system tree?)")
    return priv


def findings(tree):
    """(errors, note) of the check over TREE (a Dir or a Tar); ValueError when framework-res is no use"""
    priv = framework_privileged(tree)
    errors = []
    allow = allow_lists(tree, errors)
    apps = priv_apps(tree, errors)
    for part, rel, pkg, want in apps:
        miss = sorted(p for p in want & priv if p not in allow[part].get(pkg, {}))
        if miss:
            errors.append("%s (%s, %s partition): %d privileged permission(s) in no %s privapp-permissions "
                          "entry: %s" % (rel, pkg, part, len(miss), part, ", ".join(miss)))
    return errors, "%d privileged permissions in framework-res, %d priv-app(s) checked" % (len(priv), len(apps))


def generate(tree, stage):
    """(errors, {package: permissions}) of gen: this tree's own priv-apps (bytes of an APK directly in STAGE)"""
    priv = framework_privileged(tree)
    own = set()
    for n in sorted(os.listdir(stage)):
        p = os.path.join(stage, n)
        if n.endswith(".apk") and os.path.isfile(p):
            with open(p, "rb") as f:
                own.add(hashlib.sha256(f.read()).hexdigest())
    errors = []
    allow = allow_lists(tree, errors)
    rows, found = {}, 0
    for part, rel, pkg, want in priv_apps(tree, errors):
        if hashlib.sha256(tree.read(rel)).hexdigest() not in own:
            continue
        found += 1
        if part != "system":
            errors.append("%s (%s): an app of the stage in the %s partition (gen writes the system partition's list)"
                          % (rel, pkg, part))
            continue
        denied = {p for p, tag in allow["system"].get(pkg, {}).items() if tag == "deny-permission"}
        if (want & priv) - denied:
            rows.setdefault(pkg, set()).update((want & priv) - denied)
    if not found and not errors:
        errors.append("no priv-app of the tree is an APK of %s" % stage)
    return errors, rows


def text_of(rows):
    out = OUT_HEAD
    for pkg in sorted(rows):
        out += '    <privapp-permissions package="%s">\n' % pkg
        out += "".join('        <permission name="%s"/>\n' % p for p in sorted(rows[pkg]))
        out += "    </privapp-permissions>\n"
    return out + "</permissions>\n"


def main(argv):
    try:
        if len(argv) == 4 and argv[0] == "gen" and os.path.isdir(argv[1]) and os.path.isdir(argv[2]):
            errors, rows = generate(Dir(argv[1]), argv[2])
            for e in errors:
                print("check_privapp: ERROR " + e)
            if errors:
                return 1
            with open(argv[3], "w", encoding="utf-8") as f:
                f.write(text_of(rows))
            print("check_privapp: gen %s: %s" % (argv[3], ", ".join("%s %d" % (p, len(rows[p])) for p in sorted(rows))))
            return 0
        if len(argv) == 2 and argv[0] == "--tar" and os.path.isfile(argv[1]):
            tree = Tar(argv[1])
        elif len(argv) == 1 and os.path.isdir(argv[0]):
            tree = Dir(argv[0])
        else:
            print(__doc__)
            return 2
        errors, note = findings(tree)
    except (ValueError, OSError, tarfile.TarError) as e:
        print("check_privapp: ERROR %s" % e)
        return 2
    print("check_privapp: " + note)
    for e in errors:
        print("check_privapp: ERROR " + e)
    if errors:
        print("check_privapp: FAILED (%d): with ro.control_privapp_permissions=enforce this image would not boot"
              % len(errors))
        return 1
    print("check_privapp: OK")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
