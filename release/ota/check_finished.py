#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""check_finished.py: may this finished, signed system image go out? The `scanner` of every [ota] table (ota_conf.py), so
make_ota.py, sign_payload.py, make_manifest.py and delta.py ask it, and tools/release/ota.sh asks it for a model without
that table and for a release of Lumen OS Live. Read only, some seconds, no key.

    check_finished.py --model CODENAME IMAGE [--dump DUMP_EROFS]     exit 0 and FINISHED_OK, or 1 and every reason

The receipt. The build leaves summary.tsv beside the image that it has packed (image-plan/README.md), and only an image with
its receipt is looked at: the receipt is what ties the finished file to the reviewed tree and to the order that was signed.
  receipt      the image has the size and the sha256 of the receipt, the receipt is about this model and about a release
  signed       it says signed: the digest of the signed table (signed), the certificates (signed-by) and the files that
               changed (signed-file), no row `unsigned`. Every such file is in the image as its row has it behind the
               signature, and the platform certificate is the one of the model
  signers      every package has a signature, those of Lumen and the framework have that of the model, none has the platform
               certificate of the AOSP tests, that of another model, or (a model that signs everything itself) any of the
               test certificates. plat_mac_permissions.xml says the same. What lies inside of an APEX is proved by the build
The points that hurt somebody before, each of them on the bytes of this image:
  adb          no property file turns off the question for the key, the last one that counts turns it on, USB debugging is
               off after the first start, no key of a computer is in the image, and no property or init file of the image
               opens adb to the network. The Z9X HB alone may name the port, because its stock system does
  version      ro.lumen.version is that of the receipt, and its code is the one of the version, never 0 (the Store hides every
               entry from 0). The commit and the models are the ones of the receipt
  film key     assets/tmdb_key is in Lumen Home and in no other package (without it Home has no posters)
  empty_dir    /system/etc/empty_dir is there when an init file binds it (without it the image goes back to the old slot)
  gate         a model with updates: the init file of the boot gate, its script, its data and its services
  live         a version that tools/release/wave.tsv gives out as Lumen OS Live alone does not offer the install for good: that installer
               copies the running system into the projector and needs no channel file for it. Such an image may lack the gate and the
               update certificates
  privileged   every privileged package has a word about each privileged permission that it asks for, in the list of its own
               partition (a vendor that enforces the lists restarts for ever without)
  certificates otacerts.zip of a model with updates has its two certificates and no other
  vendor       no file of the manufacturer or of its chip maker, by its sha256 and by its path (tools/sign/check_image.py)
  bare         none of the apps that Lumen Store delivers (devices/_image/bare_apps.tsv)
"""
import argparse
import concurrent.futures as cf
import hashlib
import io
import os
import re
import subprocess
import sys
import zipfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(HERE))
for _d in (HERE, os.path.join(G, "tools", "lumen"), os.path.join(G, "tools", "sign"), os.path.join(G, "tools", "devices"),
           os.path.join(G, "tools", "release")):
    sys.path.insert(0, _d)
import apkinfo  # noqa: E402
import check_image as ci  # noqa: E402
import naming  # noqa: E402
import ota_conf  # noqa: E402
from erofs_ls import erofs_files  # noqa: E402

devices = ota_conf.devices
HEX = re.compile(r"[0-9a-f]{64}")
LUMEN = ("org.lumen.", "org.z9x.")
INSTALLER = "org.lumen.dsuinstall"   # apps/live-installer, offered by apps/setup unless ro.lumen.dsu_install=0
PORT = re.compile(r"^\s*(?:persist|service)\.adb\.tcp\.port\s*=")
SET_PORT = re.compile(r"^\s*setprop\s+(?:persist|service)\.adb\.tcp\.port\s+(?!-1\b)\S")
# the one line whose stock system opens the port by itself (its registry family)
STOCK_PORT = ("goat_elegant",)
PRIVILEGED = 0x10   # android.R.attr.protectionLevel, the flag privileged
# the rows of the receipt about the signature, each by either of two names
TABLE, SIGNED_BY = ("signed", "signed-order"), ("signed-by", "certificate")
EMPTY = hashlib.sha256(b"").hexdigest()


class Image:
    """The files of an erofs image, read with dump.erofs. Paths have no leading slash."""

    def __init__(self, path, dump):
        self.path, self.dump = path, dump
        self.nids = dict(erofs_files(path, dump))

    def read(self, name):
        r = subprocess.run([self.dump, "--cat", "--nid=%d" % self.nids[name], self.path], capture_output=True)
        if r.returncode:
            raise RuntimeError("dump.erofs cannot read /%s" % name)
        return r.stdout

    def text(self, name):
        return self.read(name).decode("utf-8", "replace") if name in self.nids else None

    def under(self, *parts):
        """the files below any folder of these names in /system and the partitions that lie in it"""
        roots = tuple("system/%s%s/" % (p, part) for p in ("", "product/", "system_ext/") for part in parts)
        return sorted(n for n in self.nids if n.startswith(roots))


class Receipt:
    """summary.tsv. The rows about the signature are read by their words and digests, not by the place of a column."""

    def __init__(self, path):
        with open(path, encoding="utf-8") as f:
            self.rows = [line.rstrip("\n").split("\t") for line in f if line.strip()]

    def all(self, *words):
        return [r[1:] for r in self.rows if r[0] in words]

    def one(self, word, at=0):
        rows = self.all(word)
        return rows[0][at] if len(rows) == 1 and len(rows[0]) > at else None

    @staticmethod
    def digests(row):
        return [c for c in row if HEX.fullmatch(c)]


def receipt_of(img):
    p = os.path.join(os.path.dirname(os.path.abspath(img)), "summary.tsv")
    return Receipt(p) if os.path.isfile(p) else None


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


# ------------------------------------------------------------------ the certificates of the tree
def der(path):
    with open(path, encoding="ascii") as f:
        return apkinfo.pem_to_der(f.read())


def pems(folder):
    out = {}
    if os.path.isdir(folder):
        for n in sorted(os.listdir(folder)):
            if n.endswith(".x509.pem"):
                out[n[:-len(".x509.pem")]] = apkinfo.der_sha256_of_pem(os.path.join(folder, n))
    return out


class Keys:
    """Which certificate may be on what in the image of one model."""

    def __init__(self, root, dev, reg):
        own = os.path.join(root, dev.get("certs") or "devices/%s/certs" % dev["codename"])
        release = os.path.join(root, "keys", "public")
        # the model whose keys are those of the directory itself signs everything with release keys and has no folder of its own
        self.everything = not os.path.isdir(own)
        mine = pems(release if self.everything else own)
        self.platform = mine.get("platform")
        self.platform_der = der(os.path.join(release if self.everything else own, "platform.x509.pem"))
        self.ota = {mine.get("ota"), mine.get("ota_next")}
        tests = pems(os.path.join(root, "tools", "sign", "testcerts"))
        self.test_platform = {tests["platform"]} | set(pems(os.path.join(root, "apps", "sdk", "testkeys")).values())
        self.test_platform_der = der(os.path.join(root, "tools", "sign", "testcerts", "platform.x509.pem"))
        self.tests = set(tests.values()) | self.test_platform
        self.foreign = {}
        folders = [release, os.path.join(root, "tools", "play6", "certs")] + [os.path.join(root, "devices", c, "certs") for c in sorted(reg)]
        for f in folders:
            for name, sha in pems(f).items():
                if sha not in mine.values() and sha not in self.tests:
                    self.foreign.setdefault(sha, "%s of %s" % (name, os.path.relpath(f, root)))


# ------------------------------------------------------------------ the questions
def ask_receipt(img, rec, dev, errs):
    """the receipt is about these bytes, this model and a release"""
    pair = rec.one("pair") or ""
    if pair.rsplit("-", 1)[0] != dev["codename"]:
        errs.append("receipt: it is about %s, not about %s" % (pair or "no pair", dev["codename"]))
    sha, size = rec.one("image"), rec.one("image", 1)
    if not sha or size != str(os.path.getsize(img)) or sha != sha256_file(img):
        errs.append("receipt: the image is not the one that it was written for")
    if not rec.one("release-candidate"):
        errs.append("receipt: a checking build (no release-candidate)")


def ask_signed(rec, files, keys, errs):
    """-> the paths of the receipt that were signed"""
    if rec.all("unsigned"):
        errs.append("signed: the receipt says unsigned (%s)" % rec.all("unsigned")[0][0][:100])
    if not any(Receipt.digests(r) for r in rec.all(*TABLE)):
        errs.append("signed: the receipt names no signed table (%s)" % TABLE[0])
    platform = [d for r in rec.all(*SIGNED_BY) if "platform" in r for d in Receipt.digests(r)]
    if platform != [keys.platform]:
        errs.append("signed: the platform certificate of the receipt is %s, that of the model is %s" % (platform or "missing", keys.platform))
    if not rec.all("signed-file"):
        errs.append("signed: the receipt names no signed file")
    for row in rec.all("signed-file"):
        names = [c.lstrip("/") for c in row if "/" in c]
        found = [n for c in names for n in (c, "system/" + c) if n in files]
        if not found:
            errs.append("signed: %s of the receipt is not in the image" % (names or row)[0])
        elif files[found[0]] not in Receipt.digests(row)[-1:]:   # before the signature, then behind it
            errs.append("signed: /%s is not the file that was signed" % found[0])


def ask_signers(apks, files, image, keys, errs):
    for name, a in sorted(apks.items()):
        if a["signer"] is None:
            errs.append("signers: /%s has no signature" % name)
        elif a["signer"] in keys.test_platform or (keys.everything and a["signer"] in keys.tests):
            errs.append("signers: /%s has a certificate of the AOSP tests" % name)
        elif a["signer"] in keys.foreign:
            errs.append("signers: /%s has the certificate %s" % (name, keys.foreign[a["signer"]]))
        elif a["signer"] != keys.platform and ((a["package"] or "").startswith(LUMEN) or a["package"] == "android"):
            errs.append("signers: /%s (%s) is not signed with the platform key of the model" % (name, a["package"]))
    mac = "system/etc/selinux/plat_mac_permissions.xml"
    said = (image.text(mac) or "").lower()
    if keys.platform_der.hex() not in said:
        errs.append("signers: /%s does not name the platform certificate of the model" % mac)
    if keys.test_platform_der.hex() in said:
        errs.append("signers: /%s names the platform certificate of the AOSP tests" % mac)


def ask_adb(image, dev, errs):
    last = {}
    for name in (p.lstrip("/") for p in ota_conf.PROP_FILES):
        props = ota_conf.props_text(image.read(name)) if name in image.nids else {}
        last.update(props)
        if props.get("ro.adb.secure", "1") != "1":
            errs.append("adb: /%s says ro.adb.secure=%s" % (name, props["ro.adb.secure"]))
    product = ota_conf.props_text(image.read("system/product/etc/build.prop")) if "system/product/etc/build.prop" in image.nids else {}
    if product.get("ro.adb.secure") != "1":
        errs.append("adb: the product build.prop, which is read last, has no ro.adb.secure=1")
    if "adb" in last.get("persist.sys.usb.config", "adb").split(","):
        errs.append("adb: persist.sys.usb.config=%s, so USB debugging is on after the first start" % last.get("persist.sys.usb.config", ""))
    for name in sorted(image.nids):
        base = name.rsplit("/", 1)[-1]
        if base == "adb_keys":
            errs.append("adb: /%s lets a computer in without a question" % name)
        elif dev.get("family") in STOCK_PORT:
            continue
        elif name.endswith(".prop") and any(PORT.match(x) for x in image.text(name).splitlines()):
            errs.append("adb: /%s opens adb to the network" % name)
        elif name.endswith(".rc") and "/etc/init/" in name and opens_port(image.text(name)):
            errs.append("adb: /%s opens adb to the network by itself" % name)


def opens_port(rc):
    """An init file sets the port by itself. One under a trigger of a property of Lumen OS restores what the user has switched on."""
    trigger = ""
    for line in rc.splitlines():
        if re.match(r"\s*(on|service)\s", line):
            trigger = line
        elif SET_PORT.match(line) and "property:sys.lumen.adb_net_boot=1" not in trigger:
            return True
    return False


def ask_version(image, rec, dev, errs):
    p = {}
    for name in (x.lstrip("/") for x in ota_conf.PROP_FILES):
        if name in image.nids:
            p.update(ota_conf.props_text(image.read(name)))
    v = p.get("ro.lumen.version", "")
    try:
        code = str(ota_conf.version_code(v))
    except ota_conf.OtaError as e:
        errs.append("version: %s" % e)
        code = None
    if code is not None and p.get("ro.lumen.version_code") != code:
        errs.append("version: ro.lumen.version_code=%s, %s has the code %s" % (p.get("ro.lumen.version_code"), v, code))
    if v != rec.one("layer-version"):
        errs.append("version: the image says %s, the receipt %s" % (v, rec.one("layer-version")))
    commit = rec.one("layer-source-commit")
    if not commit or p.get("ro.lumen.source_commit") != commit:
        errs.append("version: ro.lumen.source_commit=%s, the receipt says %s" % (p.get("ro.lumen.source_commit"), commit))
    if set(re.split(r"[ ,]+", p.get("ro.lumen.models", ""))) != set(dev["models"]):
        errs.append("version: ro.lumen.models=%s, the registry says %s" % (p.get("ro.lumen.models"), " ".join(dev["models"])))
    return p


def ask_film_key(apks, errs):
    homes = [n for n in apks if n.endswith("/LumenHome.apk")]
    if len(homes) != 1 or not apks[homes[0]]["film"]:
        errs.append("film key: Lumen Home has no assets/tmdb_key, so it shows no posters")
    for n, a in sorted(apks.items()):
        if a["film"] and n not in homes:
            errs.append("film key: /%s has assets/tmdb_key, which belongs to Lumen Home alone" % n)


def ask_empty_dir(image, inits, errs):
    users = [n for n, t in inits.items() if re.search(r"^[^#\n]*/system/etc/empty_dir\b", t, re.M)]
    if users and ota_conf.kind(image.path, "/system/etc/empty_dir", image.dump) != "dir":
        errs.append("empty_dir: /%s binds /system/etc/empty_dir, and the image has no such folder" % users[0])


def updates(dev, props):
    """the image takes updates: that of a model with them, unless it goes out as Lumen OS Live alone and says nothing about a gate"""
    return dev["ota_engine"] == "update_engine" and not (live(dev, props) and "ro.lumen.ota.gate" not in props)


def live(dev, props):
    return naming.live_version(dev["codename"], props.get("ro.lumen.version", ""))


def ask_live(apks, props, dev, errs):
    if live(dev, props) and props.get("ro.lumen.dsu_install") != "0":
        for name, a in sorted(apks.items()):
            if a["package"] == INSTALLER:
                errs.append("live: /%s offers the install for good, and wave.tsv gives %s out as Lumen OS Live alone. An image of it has no such app, "
                            "or ro.lumen.dsu_install=0" % (name, props.get("ro.lumen.version")))


def ask_gate(image, inits, props, dev, errs):
    """The boot gate of an image that takes updates. Which init service is asked for its health is said by the data of the gate. A service
    of the vendor cannot be seen here, so it is only named."""
    if not updates(dev, props):
        return []
    if props.get("ro.lumen.ota.gate") != "1":
        errs.append("gate: ro.lumen.ota.gate=%s, not 1" % props.get("ro.lumen.ota.gate"))
    rcs = [n for n in inits if re.fullmatch(r"system/etc/init/lumen_ota(_v\d+)?\.rc", n)]
    if len(rcs) != 1:
        errs.append("gate: %s" % ("two init files: /" + ", /".join(rcs) if rcs else "no /system/etc/init/lumen_ota.rc"))
        return []
    rc, vendor = inits[rcs[0]], []
    for service in ("lumen_ota_watch", "lumen_ota_health", "lumen_ota_mark"):
        if not re.search(r"^service %s\s" % service, rc, re.M):
            errs.append("gate: /%s has no service %s" % (rcs[0], service))
    if not re.search(r"^on post-fs-data", rc, re.M) or not re.search(r"^on property:sys\.boot_completed=1 && property:sys\.lumen\.ota=pending", rc, re.M):
        errs.append("gate: /%s does not count the starts or does not wait for the end of the start" % rcs[0])
    scripts = sorted(set(re.findall(r"/(system/etc/lumen/lumen_ota\w*\.sh)", rc)))
    for name in scripts or ["system/etc/lumen/lumen_ota.sh"]:
        script = image.text(name)
        if script is None:
            errs.append("gate: no /%s" % name)
            continue
        if not re.search(r"mark-boot-successful|mark_ok", script) or "reboot,lumen-ota-rollback" not in script:
            errs.append("gate: /%s does not keep a good start or does not go back from a bad one" % name)
        if "ota_gate.conf" in script:
            conf = image.text("system/etc/lumen/ota_gate.conf")
            health = re.search(r"^health=(.+)$", conf or "", re.M)
            if not health:
                errs.append("gate: no /system/etc/lumen/ota_gate.conf with its health= services")
            else:
                known = "\n".join(inits.values())
                vendor = [s for s in re.split(r"[ ,]+", health.group(1).strip()) if not re.search(r"^\s*service %s\s" % re.escape(s), known, re.M)]
    return vendor


def allowed(image):
    """{(partition, package): permissions} of the lists of the privileged packages. Android reads for a package only the lists of its own
    partition, and a permission that is denied there is an answer too."""
    out = {}
    for part, folder in (("system", "system/etc/"), ("product", "system/product/etc/"), ("system_ext", "system/system_ext/etc/")):
        for name in image.nids:
            if name.startswith((folder + "permissions/", folder + "sysconfig/")) and name.endswith(".xml"):
                for package, body in re.findall(r"<privapp-permissions\s[^>]*?package=\"([^\"]+)\"[^>]*>(.*?)</privapp-permissions>",
                                                re.sub(r"<!--.*?-->", "", image.text(name), flags=re.S), re.S):
                    out.setdefault((part, package), set()).update(re.findall(r"<(?:deny-)?permission\s[^>]*?name=\"([^\"]+)\"", body))
    return out


def privileged_permissions(framework):
    """the permissions of the framework that only a privileged package gets by its place"""
    with zipfile.ZipFile(io.BytesIO(framework)) as z:
        rows = apkinfo.parse_axml(z.read("AndroidManifest.xml"))
    return {a.get("name") for _, tag, a in rows if tag == "permission" and isinstance(a.get("protectionLevel"), int) and a["protectionLevel"] & PRIVILEGED}


def ask_privileged(image, apks, errs):
    levels = privileged_permissions(image.read("system/framework/framework-res.apk"))
    if not levels:
        errs.append("privileged: the framework names no privileged permission")
    lists = allowed(image)
    for name, a in sorted(apks.items()):
        m = re.fullmatch(r"system/(?:(product|system_ext)/)?priv-app/.*", name)
        if not m or a["package"] in (None, "android"):
            continue
        lacks = sorted(set(a["permissions"]) & levels - lists.get((m.group(1) or "system", a["package"]), set()))
        if lacks:
            errs.append("privileged: /%s (%s): the list of its partition has no word about %s" % (name, a["package"], " ".join(lacks)))


def ask_otacerts(image, keys, props, dev, errs):
    if not updates(dev, props):
        return
    name = "system/etc/security/otacerts.zip"
    if name not in image.nids:
        errs.append("certificates: no /%s" % name)
        return
    with zipfile.ZipFile(io.BytesIO(image.read(name))) as z:
        got = [hashlib.sha256(apkinfo.pem_to_der(z.read(n).decode())).hexdigest() for n in z.namelist()]
    if set(got) != keys.ota or len(got) != 2:
        errs.append("certificates: /%s has not exactly the two update certificates of the model" % name)


def ask_vendor(files, errs):
    for name, sha in sorted(files.items()):
        if sha in ci.MTK_SHA or any(re.match(rx, name) for rx in ci.NEVER_PUBLIC):
            errs.append("vendor: /%s is a file of the manufacturer" % name)
        elif name in ci.BLOB_PATHS and sha != EMPTY:
            errs.append("vendor: /%s has a content, a public image has an empty file there" % name)


def ask_bare(root, apks, errs):
    with open(os.path.join(root, "devices", "_image", "bare_apps.tsv"), encoding="utf-8") as f:
        gone = {r[1] for r in (x.rstrip("\n").split("\t") for x in f if x.strip() and not x.startswith("#"))}
    for name, a in sorted(apks.items()):
        if a["package"] in gone:
            errs.append("bare: /%s (%s) comes from Lumen Store and is in no image" % (name, a["package"]))


# ------------------------------------------------------------------ one image
def look(image):
    """-> ({path: sha256} of every file, {path: facts} of every package). Each file is read once."""
    def one(name):
        data = image.read(name)
        facts = None
        if name.endswith(".apk"):
            m = apkinfo.manifest_bytes(data)
            with zipfile.ZipFile(io.BytesIO(data)) as z:
                film = "assets/tmdb_key" in z.namelist()
            try:
                signer = apkinfo.signer_sha256(data)
            except ValueError:
                signer = None
            facts = {"package": m["package"], "permissions": [p for p in m["permissions"] if p], "film": film, "signer": signer}
        return hashlib.sha256(data).hexdigest(), facts
    names = sorted(image.nids)
    with cf.ThreadPoolExecutor(8) as ex:
        found = dict(zip(names, ex.map(one, names)))
    return {n: f[0] for n, f in found.items()}, {n: f[1] for n, f in found.items() if f[1]}


def check(root, codename, img, dump):
    """-> (reasons against it, notes)"""
    reg = devices.load(root)
    codename = devices.layered.resolve(root, codename)
    if codename not in reg:
        return ["unknown model %s" % codename], []
    dev, errs = reg[codename], []
    rec = receipt_of(img)
    if rec is None:
        return ["receipt: no summary.tsv beside the image. The build writes both, and only together they go out"], []
    ask_receipt(img, rec, dev, errs)
    if errs:   # another image than the receipt says: every further answer would be about something else
        return errs, []
    keys = Keys(root, dev, reg)
    image = Image(img, dump)
    files, apks = look(image)
    inits = {n: image.text(n) for n in image.under("etc/init") if n.endswith(".rc")}
    ask_signed(rec, files, keys, errs)
    ask_signers(apks, files, image, keys, errs)
    ask_adb(image, dev, errs)
    props = ask_version(image, rec, dev, errs)
    ask_film_key(apks, errs)
    ask_empty_dir(image, inits, errs)
    vendor = ask_gate(image, inits, props, dev, errs)
    ask_privileged(image, apks, errs)
    ask_otacerts(image, keys, props, dev, errs)
    ask_live(apks, props, dev, errs)
    ask_vendor(files, errs)
    ask_bare(root, apks, errs)
    notes = ["%d files, %d packages" % (len(files), len(apks))]
    if vendor:
        notes.append("health services of the vendor, which no image shows: " + " ".join(vendor))
    return errs, notes


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--model", required=True)
    ap.add_argument("image")
    ap.add_argument("--dump", help="dump.erofs (default: $DUMP_EROFS, PATH)")
    ap.add_argument("--root", default=G, help="the tree whose registry and certificates are read (tests: a scratch copy)")
    a = ap.parse_args(argv)
    try:
        errs, notes = check(os.path.abspath(a.root), a.model, a.image, a.dump or ota_conf.tool("dump.erofs"))
    except (OSError, RuntimeError, ValueError, KeyError, zipfile.BadZipFile, ota_conf.OtaError, devices.RegistryError) as e:
        errs, notes = ["cannot be read: %s: %s" % (type(e).__name__, e)], []
    for n in notes:
        print("note  " + n)
    for e in errs:
        print("RED   " + e)
    print("FINISHED_%s %s %s" % ("RED" if errs else "OK", a.model, os.path.basename(a.image)))
    return 1 if errs else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
