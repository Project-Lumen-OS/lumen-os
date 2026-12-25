#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""finished_fixture.py: a small signed image of a model for the tests of check_finished.py and of the programs behind it.

The image is a folder, and a script in the place of dump.erofs, or of debugfs for a model with ext4, reads it. Its packages are made here: a manifest, and a signing block that
holds a public certificate of the tree and no signature, for nothing asks for one but the packing build. No key is used."""
import hashlib
import io
import os
import struct
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
sys.path[:0] = [os.path.join(G, "release", "ota"), os.path.join(G, "tools", "lumen"), os.path.join(G, "tools", "devices")]
import apkinfo  # noqa: E402
import image_plan  # noqa: E402
import ota_conf  # noqa: E402

COMMIT = "0123456789abcdef0123456789abcdef01234567"
PRIVILEGED = "android.permission.WRITE_SECURE_SETTINGS"
DUMP = '''#!/usr/bin/env python3
import os, sys
a, root = sys.argv[1:], os.environ["FIXTURE_ROOT"]
if a == ["--version"]:
    print("dump.erofs (erofs-utils) 1.9")
    sys.exit(0)
paths = [""] + sorted(os.path.relpath(os.path.join(d, n), root) for d, ds, fs in os.walk(root) for n in ds + fs)
opt = dict(x[2:].split("=", 1) for x in a if x.startswith("--") and "=" in x)
p = paths[int(opt["nid"])] if "nid" in opt else opt["path"].strip("/")
f = os.path.join(root, p)
if "--ls" in a:
    print("Path : /" + p + "\\n\\n       NID TYPE  FILENAME")
    for n in sorted(os.listdir(f)):
        q = os.path.relpath(os.path.join(f, n), root)
        print("%10d    %d  %s" % (paths.index(q), 2 if os.path.isdir(os.path.join(f, n)) else 1, n))
elif "--cat" in a:
    if os.path.isfile(f):
        sys.stdout.buffer.write(open(f, "rb").read())
elif not os.path.lexists(f):
    print("<E> erofs: read inode failed @ /" + p)
else:
    print("Path : /" + p)
    print("Size: 1  On-disk size: 1  " + ("directory" if os.path.isdir(f) else "regular file"))
    print("NID: 7   Links: 1   Layout: 0   Compression ratio: 100.00%")
    print("Inode size: 32   Xattr size: 16")
    print("Uid: 0   Gid: 0  Access: 0644/rw-r--r--")
    print("Timestamp: 2026-12-18 23:38:00.000000000")
'''
DEBUGFS = '''#!/usr/bin/env python3
import os, re, sys
root = os.environ["FIXTURE_ROOT"]
paths = [""] + sorted(os.path.relpath(os.path.join(d, n), root) for d, ds, fs in os.walk(root) for n in ds + fs)
print("debugfs 1.47.2 (1-Jan-2025)", file=sys.stderr)
if sys.argv[1:3] == ["-f", "-"]:
    for command in sys.stdin.read().splitlines():
        print("debugfs: " + command)
        here = os.path.join(root, paths[int(re.fullmatch("ls -p <([0-9]+)>", command).group(1)) - 2])
        for name in [".", ".."] + sorted(os.listdir(here)):
            f = os.path.join(here, name)
            s = os.lstat(f)
            number = 2 if name in (".", "..") else 2 + paths.index(os.path.relpath(f, root))
            print("/%d/%06o/0/0/%s/%s/" % (number, s.st_mode, name, "" if os.path.isdir(f) else s.st_size))
else:
    with open(os.path.join(root, paths[int(re.fullmatch("cat <([0-9]+)>", sys.argv[2]).group(1)) - 2]), "rb") as f:
        sys.stdout.buffer.write(f.read())
'''


def axml(rows):
    """a binary manifest: rows are (tag, {attribute: text or number}), the first one holds all the others"""
    words = []

    def at(w):
        if w not in words:
            words.append(w)
        return words.index(w)
    body = b""
    for tag, attrs in rows:
        cells = b"".join(struct.pack("<IIIHBBI", 0xffffffff, at(k), 0xffffffff, 8, 0, 3 if isinstance(v, str) else 0x10, at(v) if isinstance(v, str) else v)
                         for k, v in attrs.items())
        body += struct.pack("<HHIIIIIHHHHHH", 0x0102, 16, 36 + len(cells), 1, 0xffffffff, 0xffffffff, at(tag), 20, 20, len(attrs), 0, 0, 0) + cells
        if tag != rows[0][0]:
            body += struct.pack("<HHIIIII", 0x0103, 16, 24, 1, 0xffffffff, 0xffffffff, at(tag))
    body += struct.pack("<HHIIIII", 0x0103, 16, 24, 1, 0xffffffff, 0xffffffff, at(rows[0][0]))
    texts = [bytes((len(w), len(w))) + w.encode() + b"\0" for w in words]
    offsets = b"".join(struct.pack("<I", sum(map(len, texts[:i]))) for i in range(len(texts)))
    data = b"".join(texts)
    data += b"\0" * (-len(data) % 4)
    pool = struct.pack("<HHIIIIII", 1, 28, 28 + len(offsets) + len(data), len(words), 0, 0x100, 28 + len(offsets), 0) + offsets + data
    return struct.pack("<HHI", 3, 8, 8 + len(pool) + len(body)) + pool + body


def lp(b):
    return struct.pack("<I", len(b)) + b


def apk(package, cert=None, asks=(), declares=None, files=()):
    """a package; cert: the certificate in its signing block, None: no signature; declares: {permission: protection level}"""
    rows = [("manifest", {"package": package, "versionCode": 1})]
    rows += [("permission", {"name": n, "protectionLevel": level}) for n, level in (declares or {}).items()]
    rows += [("uses-permission", {"name": n}) for n in asks]
    b = io.BytesIO()
    with zipfile.ZipFile(b, "w") as z:
        z.writestr("AndroidManifest.xml", axml(rows))
        for n in files:
            z.writestr(n, b"x")
    raw = b.getvalue()
    if cert is None:
        return raw
    end = raw.rindex(b"PK\x05\x06")
    cd = struct.unpack_from("<I", raw, end + 16)[0]
    v2 = lp(lp(lp(lp(b"") + lp(lp(cert)))))
    pairs = struct.pack("<QI", 4 + len(v2), apkinfo.V2) + v2
    size = struct.pack("<Q", len(pairs) + 24)
    block = size + pairs + size + b"APK Sig Block 42"
    return raw[:cd] + block + raw[cd:end + 16] + struct.pack("<I", cd + len(block)) + raw[end + 20:]


def der(rel):
    with open(os.path.join(G, rel)) as f:
        return apkinfo.pem_to_der(f.read())


def tree(rel):
    with open(os.path.join(G, rel), "rb") as f:
        return f.read()


class Fixture:
    """An image of CODENAME below DIR. Change .files, .folders or .rows and write() again."""

    def __init__(self, folder, codename, version, name="system.img"):
        self.dir, self.codename, self.version = folder, codename, version
        self.root, self.image = os.path.join(folder, "root"), os.path.join(folder, name)
        self.dev = ota_conf.devices.get(G, codename)
        certs = self.dev.get("certs") or "devices/%s/certs" % codename
        if not os.path.isdir(os.path.join(G, certs)):
            certs = "keys/public"
        self.platform = der(certs + "/platform.x509.pem")
        self.foreign = der("tools/sign/testcerts/testkey.x509.pem") if certs != "keys/public" else der("keys/public/releasekey.x509.pem")
        self.signed = {}
        recipe = image_plan.plan(codename, G).words["recipe"]
        props = {"ro.lumen.version": version, "ro.lumen.version_code": str(ota_conf.version_code(version)), "ro.lumen.build_id": "lumen-test-%s-202612250000" % version,
                 "ro.lumen.models": " ".join(self.dev["models"]), "ro.lumen.source_commit": COMMIT, "ro.lumen.base_build_id": "lineage-21-test",
                 "ro.lineage.display.version": version + " (kmuradoff)", "ro.adb.secure": "1",
                 "persist.sys.usb.config": "mtp" if recipe == "rs30" else "none"}
        if recipe == "play6":   # its numbers do not know the mark behind a version
            props["ro.lumen.version_code"] = "%d%02d%02d" % tuple(int(x) for x in version.split("-")[0].split("."))
        self.files = {
            "system/build.prop": b"ro.adb.secure=1\nro.build.date.utc=1793000000\n",
            "system/system_ext/etc/build.prop": b"ro.adb.secure=1\n",
            "system/framework/framework-res.apk": apk("android", self.platform, declares={PRIVILEGED: 0x12, "android.permission.INTERNET": 0}),
            "system/priv-app/LumenHome/LumenHome.apk": apk("org.lumen.home", self.platform, [PRIVILEGED, "android.permission.INTERNET"], files=["assets/tmdb_key"]),
            "system/system_ext/priv-app/Settings/Settings.apk": apk("com.android.tv.settings", self.platform, [PRIVILEGED]),
            "system/app/Viewer/Viewer.apk": apk("com.android.htmlviewer", self.foreign),
            "system/etc/permissions/privapp-lumen.xml": self.words("org.lumen.home", PRIVILEGED),
            "system/system_ext/etc/permissions/privapp-ext.xml": self.words("com.android.tv.settings", PRIVILEGED),
            "system/etc/selinux/plat_mac_permissions.xml": b'<policy><signer signature="%s"/></policy>' % self.platform.hex().encode(),
            "system/etc/init/lumen_compat.rc": tree("release/ota/image/lumen_compat.rc"),
            "system/etc/init/lumen_adb_net.rc": tree("devices/g0082/image/v1/lumen_adb_net.rc"),
        }
        self.folders = {"system/etc/empty_dir"}
        if self.dev["ota_engine"] == "update_engine":
            props.update({"ro.lumen.ota.gate": "1", "ro.lumen.ota.device": self.dev["ota_wire_id"]})
            b = io.BytesIO()
            with zipfile.ZipFile(b, "w") as z:
                for n in ("ota", "ota_next"):
                    z.writestr(n + ".x509.pem", tree("%s/%s.x509.pem" % (certs, n)))
            self.files.update({
                "system/etc/security/otacerts.zip": b.getvalue(),
                "system/etc/init/lumen_ota.rc": tree("release/ota/image/lumen_ota.rc"),
                "system/etc/lumen/lumen_ota.sh": tree("release/ota/image/lumen_ota.sh"),
                "system/etc/lumen/ota_gate.conf": tree("devices/g0111/image/ota_gate.conf"),
                "system/etc/init/lumen_escape.rc": tree("release/ota/image/lumen_escape.rc"),
                "system/etc/lumen/lumen_escape.sh": tree("release/ota/image/lumen_escape.sh")})
        self.props = props
        self.signed = [n for n in self.files if n.endswith(".apk") and "Viewer" not in n]
        self.extra = []
        self.without = set()

    @staticmethod
    def words(package, *permissions):
        return ('<permissions><!-- <privapp-permissions package="x"> --><privapp-permissions package="%s">%s</privapp-permissions></permissions>'
                % (package, "".join('<permission name="%s"/>' % p for p in permissions))).encode()

    def write(self, size=1 << 20):
        """-> the environment in which the programs read this image"""
        import shutil
        shutil.rmtree(self.root, ignore_errors=True)
        files = dict(self.files)
        files["system/product/etc/build.prop"] = "".join("%s=%s\n" % kv for kv in self.props.items()).encode()
        for f in self.folders:
            os.makedirs(os.path.join(self.root, f))
        for n, data in files.items():
            os.makedirs(os.path.dirname(os.path.join(self.root, n)), exist_ok=True)
            with open(os.path.join(self.root, n), "wb") as f:
                f.write(data)
        body = hashlib.sha256(repr(sorted(files.items())).encode()).digest() * (size // 32)
        # the magic number of the file system, by which the programs know who can read it
        ext4 = self.dev["image_fs"] == "ext4"
        at, magic = (1080, b"\x53\xef") if ext4 else (1024, b"\xe2\xe1\xf5\xe0")
        body = body[:at] + magic + body[at + len(magic):]
        with open(self.image, "wb") as f:
            f.write(body)
        sha = hashlib.sha256
        rows = [["image-summary", "1"], ["pair", "%s-%s" % (self.codename, self.dev["vendor_firmware"][0])], ["base", "b" * 64],
                ["image", sha(body).hexdigest(), str(len(body))], ["layer-version", self.version, "202612250000"], ["layer-source-commit", COMMIT],
                ["epoch", "1230768000"], ["uuid", "8b0c3a52-5d0e-4c5e-9a3a-000000000001"],
                ["signed", "d" * 64, "e" * 64], ["signed-by", "platform", sha(self.platform).hexdigest()]]
        rows += [["signed-file", n, "a" * 64, sha(files.get(n, b"")).hexdigest()] for n in self.signed]
        rows += [["release-candidate", "a decision"], ["authorization", "NOT_GRANTED"]]
        with open(os.path.join(self.dir, "summary.tsv"), "w") as f:
            f.write("".join("\t".join(r) + "\n" for r in rows + self.extra if r[0] not in self.without))
        reader = os.path.join(self.dir, "debugfs" if ext4 else "dump.erofs")
        with open(reader, "w") as f:
            f.write(DEBUGFS if ext4 else DUMP)
        os.chmod(reader, 0o755)
        return {"FIXTURE_ROOT": self.root, "DEBUGFS" if ext4 else "DUMP_EROFS": reader}
