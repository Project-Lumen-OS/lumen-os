#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""sign_order.py on a real module of a recorded base, with throwaway keys for the packages.

  LUMEN_APEX_TOOLS=<out/host/linux-x86 of the base build, or apex-tools of pack_signer.sh>  LUMEN_MODULE_KEYS=<the public AOSP keys of the modules>
  LUMEN_MODULE=<com.android.permission.capex of the base, or another module with a package that has the AOSP platform key>

The signed file system is compared with the original node by node: type, mode, owner, links, flags, all four times, label and capabilities, and the
content. The reader of this test does that from the bytes, so neither debugfs nor e2fsdroid is asked about its own work."""
import contextlib
import hashlib
import io
import json
import os
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
import apexlib  # noqa: E402
import key_files  # noqa: E402
import sign_order  # noqa: E402

os.environ.setdefault("BUILD_TOOLS", os.path.join(os.environ["ANDROID_HOME"], "build-tools/36.0.0"))
APEX_TOOLS, MODULE_KEYS, FILE = [os.path.abspath(os.path.expanduser(os.environ[v])) for v in ("LUMEN_APEX_TOOLS", "LUMEN_MODULE_KEYS", "LUMEN_MODULE")]
bad = 0


def check(name, good, seen=""):
    global bad
    print("%s %s%s" % ("ok  " if good else "FAIL", name, "" if good else ": %s" % (seen,)))
    bad += not good


def sha(data):
    return hashlib.sha256(data).hexdigest()


class Ext4:
    """A small reader of the file systems that mke2fs makes for a module: {path: (what the inode says, content)}"""

    def __init__(self, data):
        self.data, head = data, data[1024:2048]
        self.block = 1024 << struct.unpack_from("<I", head, 24)[0]
        self.per_group, self.inode_size = struct.unpack_from("<I", head, 40)[0], struct.unpack_from("<H", head, 88)[0]
        self.wide = struct.unpack_from("<H", head, 254)[0] if struct.unpack_from("<I", head, 96)[0] & 0x80 else 32
        self.nodes = {}
        self.walk("/", 2)

    def inode(self, n):
        group = (struct.unpack_from("<I", self.data, 1024 + 20)[0] + 1) * self.block + (n - 1) // self.per_group * self.wide
        table = struct.unpack_from("<I", self.data, group + 8)[0]
        at = table * self.block + (n - 1) % self.per_group * self.inode_size
        return self.data[at:at + self.inode_size]

    def extents(self, node):
        magic, count, _, depth = struct.unpack_from("<HHHH", node)
        assert magic == 0xF30A
        for i in range(count):
            first, a, b, c = struct.unpack_from("<IHHI", node, 12 + 12 * i)
            if depth:
                leaf = struct.unpack_from("<I", node, 12 + 12 * i + 4)[0]
                yield from self.extents(self.data[leaf * self.block:(leaf + 1) * self.block])
            else:
                yield first, a, b << 32 | c

    def content(self, inode):
        size, out = struct.unpack_from("<I", inode, 4)[0], {}
        for first, count, start in self.extents(inode[40:100]):
            out[first] = self.data[start * self.block:(start + count) * self.block]
        whole = bytearray(-(-size // self.block) * self.block)
        for first, part in out.items():
            whole[first * self.block:first * self.block + len(part)] = part
        return bytes(whole[:size])

    def attributes(self, inode):
        out, outside = {}, struct.unpack_from("<I", inode, 104)[0]
        inside = 128 + struct.unpack_from("<H", inode, 128)[0]
        places = [(inode, inside + 4, inside + 4)] if inode[inside:inside + 4] == b"\0\0\2\xea" else []
        if outside:
            whole = self.data[outside * self.block:(outside + 1) * self.block]
            places.append((whole, 32, 0))
        for data, at, values in places:
            while data[at:at + 4] != b"\0\0\0\0":
                name, index, value, _, size = struct.unpack_from("<BBHII", data, at)
                out[index, data[at + 16:at + 16 + name]] = data[values + value:values + value + size]
                at += 16 + -(-name // 4) * 4
        return out

    def walk(self, path, n):
        i = self.inode(n)
        mode, uid = struct.unpack_from("<HH", i)
        kind = mode & 0o170000
        flags = struct.unpack_from("<I", i, 32)[0]
        content = i[40:40 + struct.unpack_from("<I", i, 4)[0]] if kind == 0o120000 and not flags & 0x80000 else self.content(i)
        says = {"mode": oct(mode), "uid": uid, "gid": struct.unpack_from("<H", i, 24)[0], "high ids": i[120:124], "links": struct.unpack_from("<H", i, 26)[0], "flags": flags,
                "access": i[8:12] + i[140:144], "change": i[12:16] + i[132:136], "modification": i[16:20] + i[136:140], "creation": i[144:152], "attributes": self.attributes(i)}
        self.nodes[path] = says, None if kind == 0o040000 else content
        at = 0
        while kind == 0o040000 and at < len(content):
            child, step, size = struct.unpack_from("<IHB", content, at)
            name = content[at + 8:at + 8 + size].decode()
            if child and name not in (".", ".."):
                self.walk(path.rstrip("/") + "/" + name, child)
            at += step


def payload(data):
    img = apexlib.read_apex(data)["inner"].read(apexlib.PAYLOAD)
    with tempfile.NamedTemporaryFile() as f:
        f.write(img)
        f.flush()
        return Ext4(img[:apexlib.avb_info(f.name)["original_image_size"]]).nodes


def key(folder, name, bits, payload=False):
    os.makedirs(folder, mode=0o700, exist_ok=True)
    base = os.path.join(folder, name)
    subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:%d" % bits, "-nodes", "-keyout", base + ".tmp", "-out", base + ".x509.pem", "-days", "9000", "-subj", "/CN=throwaway " + name], check=True, capture_output=True)
    subprocess.run(["openssl", "pkcs8", "-topk8", "-nocrypt", "-in", base + ".tmp", "-outform", "DER", "-out", base + ".pk8"], check=True)
    os.remove(base + ".tmp")
    os.chmod(base + ".pk8", 0o600)
    if payload:
        subprocess.run(["openssl", "genrsa", "-out", base + ".pem", "4096"], check=True, capture_output=True)
        os.chmod(base + ".pem", 0o600)
        apexlib.run_avb(["extract_public_key", "--key", base + ".pem", "--output", base + ".avbpubkey"])
    return key_files.Key(folder, name).sha


def order(top, model, certificates, row, data):
    os.makedirs(top + "/objects")
    os.makedirs(top + "/" + model)
    with open(top + "/objects/" + sha(data), "wb") as f:
        f.write(data)
    facts = [("lumen-sign-order", "1"), ("model", model), ("version", "1.2.3-beta4"), ("buildId", "1"), ("commit", "a" * 40), ("baseSha256", "b" * 64), ("reviewSha256", "c" * 64)]
    path, kind, role, inner = row
    with open(top + "/%s/order.tsv" % model, "w") as f:
        f.writelines("\t".join(line) + "\n" for line in [*facts, *[("certificate", *c) for c in certificates], sign_order.COLUMNS, (path, kind, role, sha(data), str(len(data)), inner)])


with tempfile.TemporaryDirectory() as t:
    whole = sign_order.read(FILE)
    box = apexlib.read_apex(whole)
    plain, name = box["apex"], os.path.basename(FILE).rsplit(".", 1)[0]
    before = payload(plain)
    aosp = json.loads(key_files.read(sign_order.KEYMAP))["test_certs"]

    def role(content):
        found = [v[0] for v in sign_order.certificates(content).values()]
        return aosp[found[0]]["release"] if found[0] in aosp else "releasekey"

    packages = {p[1:]: role(c) for p, (_, c) in before.items() if p.endswith(".apk")}
    platform = [p for p, r in packages.items() if r == "platform"]
    check("the module has one package with the AOSP platform key", len(platform) == 1, packages)
    keys = t + "/keys"
    os.mkdir(keys, 0o700)
    new = key(keys + "/g0063", "platform", 2048)
    release = {r: key(keys, r, 2048) for r in set(packages.values())}
    own = key(keys + "/apex", name, 4096, True)
    count = 0

    def sign(row, model="g0063", certificates=None, data=plain, tools=APEX_TOOLS, modules=MODULE_KEYS):
        global count
        count += 1
        top, out = "%s/%d" % (t, count), io.StringIO()
        order(top, model, certificates or [("platform", new)], row, data)
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            try:
                code = sign_order.main([top, top + "-signed", "--keys", keys, "--finished", "%s/finished%d" % (t, count), "--apex-tools", tools, "--module-keys", modules])
            except SystemExit as e:
                code = e.code
        if code:
            return b"", out.getvalue()
        return sign_order.read(top + "-signed/objects/" + sign_order.read(top + "-signed/%s/signed.tsv" % model).decode().splitlines()[3].split("\t")[2]), out.getvalue()

    def compare(what, a, b, changed):
        check(what + ": the same paths", set(a) == set(b) and len(a) > 5, set(a) ^ set(b))
        wrong = ["%s: %s was %s and is %s" % (p, f, a[p][0][f], b[p][0][f]) for p in a for f in a[p][0] if a[p][0][f] != b[p][0][f]]
        check(what + ": mode, owner, links, flags, times, label and capabilities of all %d nodes" % len(a), not wrong, wrong[:3])
        check(what + ": every label is there", all((6, b"selinux") in b[p][0]["attributes"] for p in b))
        check(what + ": another content for %d packages and for nothing else" % len(changed), sorted(p[1:] for p in a if a[p][1] != b[p][1]) == sorted(changed), [p for p in a if a[p][1] != b[p][1]])
        for p in changed:
            check(what + ": %s has the same files" % os.path.basename(p), sign_order.entries(a["/" + p][1]) == sign_order.entries(b["/" + p][1]))

    # ---- the module keeps its AOSP keys
    path = "system/apex/%s.apex" % name
    signed, text = sign((path, "apex", "module", platform[0] + "=platform"))
    check("the module is signed", signed, text)
    if not signed:
        sys.exit(1)
    after = payload(signed)
    compare("AOSP keys", before, after, platform)
    check("the package has the new certificate alone", set(sum(sign_order.certificates(after["/" + platform[0]][1]).values(), [])) == {new})
    a, b = zipfile.ZipFile(io.BytesIO(plain)), zipfile.ZipFile(io.BytesIO(signed))
    check("the container has the certificate that it had", sign_order.certificates(signed) == sign_order.certificates(plain), sign_order.certificates(signed))
    check("and every file but the payload, the payload key too", [(i.filename, a.read(i)) for i in a.infolist() if "META-INF" not in i.filename and i.filename != apexlib.PAYLOAD]
          == [(i.filename, b.read(i)) for i in b.infolist() if "META-INF" not in i.filename and i.filename != apexlib.PAYLOAD])
    again, _ = sign((path, "apex", "module", platform[0] + "=platform"))
    check("signed again from nothing it has the same bytes", again == signed)

    # ---- all keys are new, and the module may be a compressed one
    kind = box["kind"]
    signed, text = sign(("system/apex/" + os.path.basename(FILE), kind, "release", ",".join("%s=%s" % p for p in sorted(packages.items()))), "g0082", sorted(release.items()), whole)
    check("a module with release keys (%s)" % kind, signed, text)
    if not signed:
        sys.exit(1)
    b = apexlib.read_apex(signed)
    after = payload(b["apex"])
    compare("release keys", before, after, list(packages))
    check("each package has the key of its role", all(sign_order.certificates(after["/" + p][1])[sign_order.V2] == [release[r]] for p, r in packages.items()))
    check("the containers have the certificate of the module", b["kind"] == kind and {c for x in (signed, b["apex"]) for v in sign_order.certificates(x).values() for c in v} == {own})
    public = sign_order.read(keys + "/apex/%s.avbpubkey" % name)
    check("and its payload key", b["inner"].read(apexlib.PUBKEY) == public and b["outer"].read(apexlib.PUBKEY) == public)

    def names(z):
        return [(i.filename, i.compress_type, i.date_time) for i in z.infolist() if "META-INF" not in i.filename]

    check("the containers have the files that they had, in their order", all(names(x[z]) == names(y[z]) for x, y in ((box, b),) for z in ("outer", "inner")))
    if kind == "capex":
        old, now = [x["outer"].read(apexlib.MANIFEST) for x in (box, b)]
        with open(t + "/payload.img", "wb") as f:
            f.write(b["inner"].read(apexlib.PAYLOAD))
        digests = [apexlib.manifest_facts(m)["capex_digest"].encode() for m in (old, now)]
        check("the compressed one names the payload in it, and nothing else changes there", digests[1].decode() == apexlib.avb_info(t + "/payload.img")["root_digest"] and old.replace(*digests) == now, digests)

    # ---- the module gets keys of its own name, and only the package with the platform key changes in it
    play6 = key(keys + "/play6", "platform", 2048)
    theirs = key(keys + "/play6/apex", name, 4096, True)
    signed, text = sign((path, "apex", "release", platform[0] + "=platform"), "g0058", [("platform", play6)], modules=t + "/nowhere")
    check("a module with keys of its own", signed, text)
    if not signed:
        sys.exit(1)
    after = payload(signed)
    compare("own keys", before, after, platform)
    check("the package has the certificate of the model alone", set(sum(sign_order.certificates(after["/" + platform[0]][1]).values(), [])) == {play6})
    check("the container has the certificate of the module", {c for v in sign_order.certificates(signed).values() for c in v} == {theirs})
    check("and the payload its key", apexlib.read_apex(signed)["inner"].read(apexlib.PUBKEY) == sign_order.read(keys + "/play6/apex/%s.avbpubkey" % name))

    # ---- what it refuses
    def refuse(what, want, *args, **more):
        signed, text = sign(*args, **more)
        check(what, not signed and want in text, text)

    refuse("an order that names no package that is there", "has no app/none.apk", (path, "apex", "module", "app/none.apk=platform"))
    others = [p for p in packages if p not in platform]
    if others:
        refuse("a package that keeps the AOSP platform key", "has an AOSP certificate that has to go, and the order does not name it", ("system/apex/" + os.path.basename(FILE), kind, "release", "%s=%s" % (others[0], packages[others[0]])),
               "g0082", [(packages[others[0]], release[packages[others[0]]])], whole)
        refuse("a package of another role", "which is not the one that platform replaces", (path, "apex", "module", "%s=platform,%s=platform" % tuple(sorted([platform[0], others[0]]))))
    refuse("another module under this name", "is the module " + name, ("system/apex/com.android.devicelock.apex" if "devicelock" not in name else "system/apex/com.android.permission.apex", "apex", "module", platform[0] + "=platform"))
    if kind == "capex":
        refuse("a compressed module as a plain one", "is a file of the kind capex", (path, "apex", "module", platform[0] + "=platform"), data=whole)
    shutil.copytree(MODULE_KEYS, t + "/wrong")
    key(t + "/wrong", name, 4096, True)
    refuse("other keys than the module has", "has other keys than", (path, "apex", "module", platform[0] + "=platform"), modules=t + "/wrong")
    shutil.copytree(APEX_TOOLS + "/bin", t + "/tools/bin", ignore=lambda _, names: set(names) - set(sign_order.AOSP_TOOLS), symlinks=True)
    shutil.copytree(APEX_TOOLS + "/lib64", t + "/tools/lib64", ignore=lambda _, names: set(names) - {"libc++.so"})
    os.rename(t + "/tools/bin/e2fsdroid", t + "/tools/bin/e2fsdroid.real")
    with open(t + "/tools/bin/e2fsdroid", "w") as f:
        f.write('#!/bin/bash\na=("$@")\nfor i in "${!a[@]}"; do [ "${a[$i]}" != -T ] || a[i+1]=1230768000; done\nexec "$0.real" "${a[@]}"\n')
    os.chmod(t + "/tools/bin/e2fsdroid", 0o755)
    refuse("tools that write other times", "do not make the payload that the base has", (path, "apex", "module", platform[0] + "=platform"), tools=t + "/tools")

print("sign_order_module_test: %s" % ("%d FAILED" % bad if bad else "all good"))
sys.exit(1 if bad else 0)
