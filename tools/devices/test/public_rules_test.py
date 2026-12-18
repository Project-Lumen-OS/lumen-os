#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""public_rules_test.py: every model that takes updates has public-image rules, and the rules hold.

    python3 -B tools/devices/test/public_rules_test.py

The OTA tools refuse a model's image before a payload or a manifest is made unless its scanner
(build-logic/image/check_public.py, devices/<code>/model.toml [ota] scanner) finds the model's rules file
(image/public.tsv in the model's folder or in the nearest family folder of its device.conf). A model without that file
cannot be released at all, so:

  1. every supported model with ota_conf=yes resolves a rules file, and its [ota] scanner is the one check_public.py;
  2. every rules file such a model resolves is well formed: every row names an op the scanner has, with the right number
     of arguments, if/elif/else/end are balanced, and every repo file a row compares an image file with or reads a
     table from exists;
  3. the rules of the images with the install for good and the update client (every RS model), and every rules file
     that checks the APK signers (the X50 family's too), pass for every model that resolves them, on a made-up image
     (an in-memory file tree, no erofs tool) that holds exactly what the rows ask for, at every path the public plans
     of its recipe place the bytes those plans put there (check_public.plan_expect: staged tree files, after the
     plan's own apply scripts, and built APKs), the props the model's own OTA data and its recipe give, APKs signed
     (APK Signature Scheme v2, throwaway RSA keys of this run made with openssl) on the certificate the rules want, an
     APEX whose payload avbtool signed on a key of this run and a compiled file (odex) of the base, read with bound
     lists the scanner itself makes in a folder of this run
     (check_public.py --make-base of a base image and --make-stock of a FULL OTA zip per row of the family's stock
     table, both made in this run: ext4 and erofs images, a CrAU payload of full operations; the tables of this run
     have the real rows' models, versions and file systems, the base pin is this run's base image); every file the
     public plans of each model place is bound to known bytes;
  4. and each rule fires: for the first model of every rules file, one change at a time (adb on, an adb key or a link
     named so, a remembered Network debugging switch in any prop file, the test keys, an updater of another projector,
     an APK that is no APK, unsigned, on another key, changed after signing or on the AOSP test platform certificate,
     the wrong wire id, another channel, a gate file that differs, a test certificate, a filled placeholder ...) makes
     the scanner refuse the image with the reason the rule gives. The rules files without the install for good (the
     X50 family's) take the changes every public image shares (adb, keys, signers, allowlist, lists, the recipe's
     bytes: a placed init file or script with one more line, a file the plan edits left unedited, USB adb or adb
     without the key in any prop file);
  5. the stock scan blocks stock bytes the base does not hold, in the tree mode and in the image mode alike: a stock
     file at a new path or over a base file, a stock app entry as a file, inside a new APK, JAR or zip, inside a
     compressed APEX's original_apex, a stock file under 64 bytes (a 35-byte config) the base does not carry, as a
     file and inside a new zip, while a short stock file the base carries (at another path too) passes (made-up trees
     of a base and an image, the stock files in a partition of the first source's FULL OTA zip);
  6. deny by default, the bound lists: a missing, empty, short, longer, cut or changed (one hash, same count) stock
     list, one of another family's source given by name or alone, one of a stale version (another head than its table
     row), an old unbound cache, a base list of another base, a changed base list or none refuse the image; --make-stock
     refuses an unregistered zip, a zip whose file systems are not its row's, an operation whose data is not its
     sha256, a delta operation, an image that is not its new_partition_info, a zip without payload.bin, a row binding
     another list, and takes no STOCK_FS or BASE_ROOT any more; a stock table row of a model of another family, of a
     version its model does not list, of a model the registry lacks, without a needed file system is refused, and so is
     a table that leaves a vendor_firmware of a model with updates without a source; every real stock table is bound
     to the registry and covers every (model, version) of its models with updates, and every real base key table binds
     a base list to its rules' base pin;
  7. deny by default, the allowlist of Lumen files: the reviewer's old gate files (etc/init/lumen_ota_v1.rc,
     etc/lumen/lumen_ota_v1.sh), every old name of an apk, file and merge row of tools/rename/names.tsv (generated, not
     picked), an unknown file in etc/lumen, are refused; an APK the recipe places (LumenProjector) missing is refused;
     deny by default, the compiled files: an odex, a vdex or an app image (.art) next to a placed APK (no base bytes
     at its path) and a base odex with one bit changed are refused (by sha256, no structural acceptance);
  8. deny by default, the signers: a Lumen package of every prefix of tools/devices/check_device_signers.py rule S1
     (org.z9x.review) on a foreign certificate, an unknown APK on a random certificate, a base APK on another key than
     its base key table row, an extra APEX (org.example.extra.apex), a base APEX on another container key or payload
     key, an unsigned APEX, an APEX whose payload is text, re-signed on another key or changed after signing, a
     compressed APEX whose original_apex is on another key are refused; the base's own bytes and the base key table's
     rows pass; bound to the path: a base APK or APEX path holding another base APK's or APEX's bytes, the model's
     copy of another package where the base signing re-signs, the model's copy of a base app it does not re-sign and
     a base app on its own key row's certificate where no step places it are refused;
  8a. owners and deletions: the base list carries every path's mode, owner and capability; setuid, setgid or a file
     capability the base does not have at that path (chmod 4755 toybox), another owner, group or mode of a base path,
     the base's capability dropped or changed, a new path not root's or writable by group or others, a placed file
     without the mode the recipe declares, a base file, folder or link no step takes out missing (mke2fs.conf), and
     a path the recipe removes back in the image (Updater, DynamicSystemInstallationService: the base's bytes, the
     model's key, an empty folder) are refused; the erofs inode reader reads what the tree it was made of has;
  9. the compose-time public check (every public_verify.tsv, build-logic/image/verify.py) passes a made-up public image
     tree and refuses an adb key link, the remembered Network debugging switch (and its older name), an adb port in
     another prop file, adb without the key last, the update client or installer without flag ota, another model's
     identity, and a missing current updater or a retired updater alongside it;
 10. every model of the rules with the update client runs verify.py in its release plan, and a plan of its recipe
     without flag ota (the derive rule taken out in memory) resolves, hands verify.py flags without ota, and the rows
     of those image checks that name the update client run under flag ota only;
 11. deny by default, the base's files: one made-up base per real base pin (the base list carries its prop and
     mac_permissions bytes and its link targets), whose build.prop files hold every key the plans' props.py edits set
     (the RS30 base's system_ext keeps the GSI adb rows its props.py write recipe replaces); the made-up image holds
     the plans' edits replayed over them. Refused: an init file of the base with one more line or as a link, a base
     link to another target or as a file, the base's policy changed before the appended rules, the appended rules
     changed or missing, a build.prop with one more line, the base signing's mac_permissions left on the test
     certificate or naming another signer, a placed init file as a link or missing, ro.debuggable other than the
     base's, and a plan giving USB adb, adb without the key, adb as root or a debuggable build even when the image
     holds that plan's value; a base list whose carried bytes are not their file's or missing, a bytes row away from
     its file, a link row without a target, or a list of the older format.
 12. deny by default, every inode type: every reader (tree, erofs, the base list of an image) names a file, a folder,
     a link and a fifo as such; refused: a base file, link or folder as another type (a folder with a file in it too),
     a placed file as a folder, a link where a step makes a folder, every new link whatever its name (.apk, .apex,
     .capex, .odex, .jar, one in /system/apex), a new fifo, a new empty folder, a base app's bytes at a new path; a new
     regular APK on the model's key in a new folder, a base folder emptied and an empty folder a step makes pass; a base
     list without a folder row, with two rows of one path or a row of the root is refused.
Standard library, openssl, mke2fs, mkfs.erofs, fsck.erofs, dump.erofs and debugfs only. Never reads or writes anything
outside the tree and its temp folder.
"""
import base64
import bz2
import contextlib
import functools
import hashlib
import inspect
import io
import lzma
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

sys.dont_write_bytecode = True
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
for sub in ("tools/devices", "build-logic/image", "release/ota"):
    sys.path.insert(0, os.path.join(ROOT, sub))
import check_public as cp  # noqa: E402
import devices  # noqa: E402
import layered  # noqa: E402
import ota_conf as oc  # noqa: E402

EROFS = cp.Erofs   # the real erofs reader (scan() puts the made-up one in its place)

FAILS = []
VERSION = "1.0.10-beta7"
BUILD_ID = "lumen-test-%s-202612160000" % VERSION   # its UTC minute is the made-up images' build id
# the rules of the images with the install for good and the update client (every RS model) name this prop: only those
# rows are run on a made-up image and mutated in full; a rules file that checks the signers (SIGNERS) is run on a
# made-up image and takes the shared changes; the other families' rules (pins, applets, ext4 reads) are checked for form
DEEP = "ro.lumen.dsu_install"
SIGNERS = "apk-allow"
# the memory of the Network debugging switch (lumen_adb_net.rc opens TCP 5555 at every boot with it on)
ADB_NET = "persist.lumen.adb_net"
# the rows of a recipe's image check that belong to the update client and the install for good: only flag ota runs them
OTA_WORDS = ("ro.lumen.ota.gate=1", "ro.lumen.dsu_install=1", "update_client_prop.txt", "{otadev}", "{otach}",
             "lumen_ota.sh", "ota_gate.conf")
FLOW = ("if", "elif", "else", "end")
TMP = tempfile.mkdtemp(prefix="public_rules.", dir=os.environ.get("TMPDIR"))
STOCKS = {}     # rules file -> the folder of its bound lists of this run
REAL = {}       # the scanner's own functions this run wraps (stock_rows, pin_of, base_row, read_list)
FIXTABLE = {}   # a real stock table (absolute path) -> the table of this run's sources the scanner reads instead
FIXROWS = {}    # rules file -> (rows of this run's table, their FULL OTA zips, the model, the real table)
# the base's own files of the made-up base lists (and of every made-up image): an AOSP app on its own key, a compressed
# APEX, a library, a link; an app and an APEX of the base that the image carries re-signed on the key the base key table
# names (the table's rows of this run: BASE_KEYS)
BASE_APK, BASE_APEX = "/system/app/BaseApp/BaseApp.apk", "/system/apex/com.android.adbd.capex"
KEYED_APK, KEYED_APEX = "/system/app/BaseTwo/BaseTwo.apk", "/system/apex/com.android.tzdata.apex"
# an app of the base on the AOSP test platform certificate (a resign row of the base key table: the recipe's base
# signing moves it to the model's key at its own path) and a second APEX of the base on its own AOSP module key
RESIGN_APK, OTHER_APEX = "/system/app/BasePlat/BasePlat.apk", "/system/apex/com.android.btservices.apex"
# the owners and modes of the made-up base that are not 0644 / 0755 root's: a binary and its folder of the shell group,
# a binary with a file capability (run-as: CAP_SETUID, CAP_SETGID), a setuid binary of the base
CAP = bytes.fromhex("01000002c0000000000000000000000000000000")
TOYBOX, RUNAS, SUID = "/system/bin/toybox", "/system/bin/run-as", "/system/bin/base_suid"
BASE_META = {"/system/bin": (0o751, 0, 2000, None), TOYBOX: (0o755, 0, 2000, None), RUNAS: (0o750, 0, 2000, CAP),
             SUID: (0o4750, 0, 2000, None)}
# base paths the recipes take out (platform/image/arm64_debloat.txt, the RS30 base's debloat.txt) and a base file no
# step names (the review's /system/etc/mke2fs.conf)
UPDATER, DSIS = ("/system/system_ext/priv-app/Updater/Updater.apk",
                 "/system/priv-app/DynamicSystemInstallationService/DynamicSystemInstallationService.apk")
MKE2FS = "/system/etc/mke2fs.conf"
INSTALLER = "/system/priv-app/LumenDsuInstall/LumenDsuInstall.apk"
INSTALLER_LIB, JNI = "/system/priv-app/LumenDsuInstall/lib/arm64/libjni.so", b"\x7fELF a native library" * 8
OAT = "/system/priv-app/LumenDsuInstall/oat/arm64/LumenDsuInstall.%s"
# a compiled file of the base (its dexpreopt output): the image carries it as the base's own bytes
BASE_ODEX = "/system/app/BaseApp/oat/arm64/BaseApp.odex"
# a trivial stock file under 64 bytes the base carries too (public bytes), and a short vendor config the base does not
# hold (the review's 35-byte dolby_iris.ini copy)
SMALL, SHORT_VENDOR = b"x" * 20, b"[iris]\nmode=dolby\ngain=3\nlevel=17\n\n"
# the base's own files a recipe leaves alone or edits in place: an init file, the SELinux policy the recipe appends its
# rules to, a link; the prop and mac_permissions files the base list carries the bytes of (base_props)
BASE_RC, BASE_CIL = "/system/etc/init/base_service.rc", "/system/product/etc/selinux/product_sepolicy.cil"
BASE_LINK, SYSEXT_PROP = "/system/bin/sh", "/system/system_ext/etc/build.prop"
PLAT_MAC = "/system/etc/selinux/plat_mac_permissions.xml"
FIXBASES = {}   # the real base pin of a model -> this run's base of that pin: image, sha (the pin of this run), keys
#                 (its key table), list, pin
# a folder (empty or not) and a fifo in a made-up image (Fake): every other value is a file or a link target
DIR, FIFO = object(), object()
HEX = re.compile(r"[0-9a-f]{64}")


def check(ok, what):
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        FAILS.append(what)


def rules_file(code):
    conf = os.path.join(ROOT, "devices", code, "device.conf")
    return layered.find(conf, cp.RULES) if layered.exists(conf) else None


class Dir:
    """a folder of a made-up image with its owner and mode (DIR: 0755, root's)"""

    def __init__(self, mode=0o755, uid=0, gid=0):
        self.m = (mode, uid, gid, None)


class Fake:
    """The reader of check_public.py (Erofs) over a dict path -> (bytes, uid, mode[, gid[, capability]]); a value that
    is a str is a symbolic link to that target, DIR or a Dir a folder (empty or not), FIFO a fifo; every folder above a
    path is a folder (0755, root's)."""

    def __init__(self, files):
        self.f = {k: v for k, v in files.items() if isinstance(v, tuple)}
        self.l = {k: v for k, v in files.items() if isinstance(v, str)}
        self.d = {k for k, v in files.items() if v is DIR or isinstance(v, Dir)}
        self.dm = {k: v.m for k, v in files.items() if isinstance(v, Dir)}
        self.o = {k for k, v in files.items() if v is FIFO}

    def meta(self):
        out = {}
        for p, k in self.kinds().items():
            if k == "file":
                v = self.f[p]
                out[p] = (int(v[2], 8), v[1], v[3] if len(v) > 3 else 0, (v[4] or None) if len(v) > 4 else None)
            else:
                out[p] = self.dm.get(p) or ((0o755 if k == "dir" else 0o777 if k == "link" else 0o644), 0, 0, None)
        return out

    def tool(self):
        return True

    def open(self, stop):
        pass

    def close(self):
        pass

    def info(self, path):
        k = self.kinds().get(path)
        if k == "file":
            return "file", self.f[path][1], self.f[path][2]
        return None if k is None else ("dir" if k == "dir" else "other", 0, "0755" if k == "dir" else "0777")

    def link(self, path):
        return self.l.get(path)

    def files(self):
        return sorted(self.f)

    def names(self):
        return sorted(list(self.f) + list(self.l) + list(self.o))

    def kinds(self):
        out = {p: "file" for p in self.f}
        out.update({p: "link" for p in self.l})
        out.update({p: "other" for p in self.o})
        out.update({p: "dir" for p in self.d})
        for p in list(out):
            while p.count("/") > 1:
                p = p.rsplit("/", 1)[0]
                out[p] = "dir"
        return out

    def entries(self):
        return sorted(self.kinds())

    def bytes(self, path):
        return self.f[path][0] if path in self.f else None

    def digest(self, path):
        b = self.bytes(path)
        return None if b is None else (hashlib.sha256(b).hexdigest(), len(b))

    def isfile(self, path):
        return path in self.f

    def exists(self, path):
        return self.info(path) is not None

    def has_mode(self, path, mode):
        i = self.info(path)
        return bool(i) and i[2] == mode

    def lines(self, path):
        b = self.bytes(path)
        return None if b is None else b.decode("utf-8", "replace").splitlines(True)

    def local(self, path):
        return None


# ---- APKs: a binary manifest naming the package, signed with APK Signature Scheme v2 by a key of this run
def openssl(*args, data=None):
    r = subprocess.run(["openssl"] + list(args), input=data, capture_output=True)
    if r.returncode:
        raise SystemExit("public_rules_test: openssl %s: %s" % (args[0], r.stderr.decode(errors="replace")[-300:]))
    return r.stdout


@functools.lru_cache(maxsize=None)
def key(name):
    """(private key PEM path, certificate DER, SubjectPublicKeyInfo DER) of a throwaway RSA key of this run"""
    k, c = os.path.join(TMP, name + ".key"), os.path.join(TMP, name + ".pem")
    openssl("req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", k, "-out", c, "-subj", "/CN=" + name, "-days", "2")
    cert = openssl("x509", "-in", c, "-outform", "DER")
    spki = openssl("pkey", "-pubin", "-outform", "DER", data=openssl("x509", "-in", c, "-pubkey", "-noout"))
    return k, cert, spki


def cert_sha(name):
    return hashlib.sha256(key(name)[1]).hexdigest()


def axml(package):
    """a binary AndroidManifest.xml: <manifest package=PACKAGE/>"""
    strings = ["manifest", "package", package]
    data = b"".join(struct.pack("<H", len(s)) + s.encode("utf-16-le") + b"\0\0" for s in strings)
    offs, o = [], 0
    for s in strings:
        offs.append(o)
        o += 2 + 2 * len(s) + 2
    data += b"\0" * (-len(data) % 4)
    pool_hdr = 28 + 4 * len(strings)
    pool = struct.pack("<HHIIIIII", 0x0001, 28, pool_hdr + len(data), len(strings), 0, 0, pool_hdr, 0)
    pool += struct.pack("<%dI" % len(strings), *offs) + data
    attr = struct.pack("<IIIHBBI", 0xFFFFFFFF, 1, 2, 8, 0, 0x03, 2)
    start = struct.pack("<HHIII", 0x0102, 16, 16 + 20 + len(attr), 1, 0xFFFFFFFF)
    start += struct.pack("<IIHHHHHH", 0xFFFFFFFF, 0, 20, 20, 1, 0, 0, 0) + attr
    end = struct.pack("<HHIIIII", 0x0103, 16, 24, 1, 0xFFFFFFFF, 0xFFFFFFFF, 0)
    body = pool + start + end
    return struct.pack("<HHI", 0x0003, 8, 8 + len(body)) + body


def lp(b):
    return struct.pack("<I", len(b)) + b


def content_digest(zb, cd, e):
    """the APK Signature Scheme v2 SHA-256 digest of an unsigned zip ZB (central directory at CD, end record at E):
    1 MiB chunks of the entries, the central directory and the end record, whose directory offset already names CD,
    where the signing block goes (an implementation of the scheme of its own, not the scanner's)"""
    chunks = []
    for part in (zb[:cd], zb[cd:e], zb[e:]):
        for i in range(0, len(part), 1 << 20):
            c = part[i:i + (1 << 20)]
            chunks.append(hashlib.sha256(b"\xa5" + struct.pack("<I", len(c)) + c).digest())
    return hashlib.sha256(b"\x5a" + struct.pack("<I", len(chunks)) + b"".join(chunks)).digest()


def apk_bytes(package="org.lumen.test", signer="model", cert_of=None, sign=True, entries=None):
    """an APK of PACKAGE (with ENTRIES: an APEX); signed (scheme v2, RSA PKCS#1 v1.5 SHA-256) by the key SIGNER of this
    run, naming the certificate CERT_OF (DER bytes, default the key's own: another one makes a signature that cannot
    verify)"""
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w") as z:
        z.writestr("AndroidManifest.xml", axml(package))
        z.writestr("classes.dex", b"dex\n035\0made up")
        for n, b in (entries or {}).items():
            z.writestr(n, b)
    zb = out.getvalue()
    if not sign:
        return zb
    k, cert, spki = key(signer)
    e = zb.rfind(b"PK\x05\x06")
    cd = struct.unpack_from("<I", zb, e + 16)[0]
    digest = content_digest(zb, cd, e)
    signed = lp(lp(struct.pack("<I", 0x0103) + lp(digest))) + lp(lp(cert_of or cert)) + lp(b"")
    with open(os.path.join(TMP, "sd"), "wb") as f:
        f.write(signed)
    sig = openssl("dgst", "-sha256", "-sign", k, os.path.join(TMP, "sd"))
    signer_b = lp(signed) + lp(lp(struct.pack("<I", 0x0103) + lp(sig))) + lp(spki)
    value = lp(lp(signer_b))
    pair = struct.pack("<QI", 4 + len(value), 0x7109871A) + value
    size = len(pair) + 8 + 16
    block = struct.pack("<Q", size) + pair + struct.pack("<Q", size) + b"APK Sig Block 42"
    end = bytearray(zb[e:])
    struct.pack_into("<I", end, 16, cd + len(block))
    return zb[:cd] + block + zb[cd:e] + bytes(end)


def avbtool(*args):
    """the tree's pinned avbtool (tools/sign/apexlib.py), the one the scanner verifies with"""
    return cp._apexlib(ROOT).run_avb(list(args))


@functools.lru_cache(maxsize=None)
def avb_key(name):
    """(private key PEM path, AVB public key bytes: what apex_pubkey holds) of a throwaway RSA 2048 key of this run"""
    k, pub = os.path.join(TMP, name + ".avb.pem"), os.path.join(TMP, name + ".avbpubkey")
    openssl("genrsa", "-out", k, "2048")
    avbtool("extract_public_key", "--key", k, "--output", pub)
    with open(pub, "rb") as f:
        return k, f.read()


@functools.lru_cache(maxsize=None)
def avb_payload(key_name="payload", data=None):
    """an APEX payload: 64 KiB of bytes with an AVB hashtree footer avbtool signed (SHA256_RSA2048) on the key
    KEY_NAME of this run"""
    p = os.path.join(TMP, "payload.img")
    with open(p, "wb") as f:
        f.write(data or blob("apex payload", 65536))
    avbtool("add_hashtree_footer", "--image", p, "--partition_size", str(256 * 1024), "--key", avb_key(key_name)[0],
            "--algorithm", "SHA256_RSA2048", "--hash_algorithm", "sha256", "--do_not_generate_fec")
    with open(p, "rb") as f:
        return f.read()


def apex_bytes(signer="apexkey", payload_key=None, sign=True, payload=None, name="com.android.tzdata"):
    """an APEX: apex_pubkey (default the AVB key payload of this run) and a payload (default one avbtool signed on
    that key), signed like an APK"""
    return apk_bytes(name, signer=signer, sign=sign, entries={
        "apex_pubkey": payload_key or avb_key("payload")[1],
        "apex_payload.img": avb_payload() if payload is None else payload})


def capex_bytes(inner_signer="apexkey", signer="apexkey"):
    """a compressed APEX: original_apex (an APEX signed on INNER_SIGNER) and its apex_pubkey, signed on SIGNER"""
    return apk_bytes("com.android.tzdata", signer=signer, entries={
        "apex_pubkey": avb_key("payload")[1], "original_apex": apex_bytes(signer=inner_signer)})


def package_of(path):
    return "org.lumen." + os.path.basename(path)[:-4].lower()


def scan_row(text, mode):
    """the stock-scan row of a rules file's tree mode ('tree') or image mode ('image'): [op, table, prebuilt, file,
    entry, bad]"""
    rows = [ln.split("\t") for ln in text.split("\n") if ln.startswith("stock-scan\t")]
    return rows[0] if mode == "tree" else rows[-1]


def validate(path):
    """Findings about a rules file as a list of texts (empty: well formed)."""
    errs, depth = [], 0
    rel = os.path.relpath(path, ROOT)
    with open(path, encoding="utf-8") as f:
        rows = [(n, l.rstrip("\n").split("\t")) for n, l in enumerate(f, 1) if l.strip() and not l.startswith("#")]
    for n, row in rows:
        op, args = row[0], row[1:]
        where = "%s:%d: %s" % (rel, n, op)
        if op in FLOW:
            depth += {"if": 1, "end": -1}.get(op, 0)
            if depth < 0:
                errs.append(where + ": end without if")
            if op in ("if", "elif") and len(args) != 1:
                errs.append(where + ": needs one condition")
            continue
        fn = getattr(cp.Run, "op_" + op.replace("-", "_"), None)
        if fn is None:
            errs.append(where + ": no such op")
            continue
        try:
            inspect.signature(fn).bind(None, *args)
        except TypeError as e:
            errs.append("%s: %s" % (where, e))
            continue
        if op == "same" and "{" not in args[2] and not os.path.isfile(os.path.join(ROOT, args[2])):
            errs.append("%s: %s is not in the tree" % (where, args[2]))
        tab = {"table-py": 1, "stock-scan": 0, "apk-allow": 3, "apex-allow": 1, "recipe-files": 1}.get(op)
        if tab is not None and not os.path.isfile(os.path.join(ROOT, args[tab])):
            errs.append("%s: %s is not in the tree" % (where, args[tab]))
    if depth != 0:
        errs.append(rel + ": if without end")
    return errs


# ---- the bound lists of this run: a base list of the recipe's real base pin, a stock list per real table row
def blob(tag, n=256):
    return (hashlib.sha256(tag.encode()).digest() * (n // 32 + 1))[:n]


def zip_of(entries):
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w") as z:
        for n, b in entries.items():
            z.writestr(n, b)
    return out.getvalue()


def write_tree(top, files):
    for rel, b in files.items():
        p = os.path.join(top, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        if isinstance(b, str):
            os.symlink(b, p)
        else:
            with open(p, "wb") as f:
                f.write(b)


def tree_cases(sub):
    """(the base tree, the stock dump, [(name, the finding wanted: (file or entry, its path) or None, the image tree)]):
    a stock dump whose folder SUB holds an AOSP library the base has too, a vendor library, trivial short files the
    base carries too, a short vendor config and a one-byte vendor file the base does not hold, an app and APEXes with
    entries (a compressed one too)"""
    aosp, xg, entry, payload, small = blob("aosp"), blob("vendor lib"), blob("entry"), blob("payload"), SMALL
    key_, nested, other, one = blob("an AOSP module key"), blob("nested"), b"1\n", b"Q"
    base = {"system/lib/libaosp.so": aosp, "system/etc/small.cfg": small, "system/etc/one.txt": other,
            "system/apex/com.k.capex": zip_of({"apex_pubkey": key_, "original_apex": zip_of({"apex_pubkey": key_})})}
    stock = {sub + "/lib/libaosp.so": aosp, sub + "/lib/libvnd.so": xg, sub + "/etc/small.cfg": small,
             sub + "/etc/dolby_iris.ini": SHORT_VENDOR, sub + "/etc/flag": other, sub + "/etc/one_byte": one,
             sub + "/app/Stock/Stock.apk": zip_of({"res/raw/data.bin": entry, "AndroidManifest.xml": blob("m")}),
             sub + "/apex/com.stock.apex": zip_of({"apex_payload.img": payload}),
             sub + "/apex/com.k.apex": zip_of({"apex_pubkey": key_}),
             sub + "/apex/com.s.capex": zip_of({"original_apex": zip_of({"n.bin": nested})})}
    clean = {"system/lib/libaosp.so": aosp, "system/lib64/libaosp.so": aosp, "system/lib/liblumen_tool.so": blob("lumen"),
             "system/etc/small.cfg": small, "system/media/clean.zip": zip_of({"classes.dex": blob("dex")}),
             # short stock files at new paths whose bytes the base carries (at another path too): public bytes
             "system/etc/lumen_small.cfg": small, "system/etc/lumen_flag": other,
             # the base's compressed APEX, decompressed and re-signed: its AOSP key is stock bytes the base holds too
             "system/apex/com.k.apex": zip_of({"apex_pubkey": key_, "apex_payload.img": blob("lumen payload")})}

    def m(more):
        d = dict(clean)
        d.update(more)
        return d

    return base, stock, [
        ("a clean image (bytes the base has, short stock files the base carries)", None, clean),
        ("a stock file at a new path", ("file", "system/lib/libvendor.so"), m({"system/lib/libvendor.so": xg})),
        ("a stock file over a base file", ("file", "system/lib/libaosp.so"), m({"system/lib/libaosp.so": xg})),
        ("a stock app entry as a file", ("file", "system/etc/data.bin"), m({"system/etc/data.bin": entry})),
        ("a short stock config (35 bytes) the base does not hold", ("file", "system/etc/dolby_iris.ini"),
         m({"system/etc/dolby_iris.ini": SHORT_VENDOR})),
        ("a one-byte stock file the base does not hold", ("file", "system/etc/q"), m({"system/etc/q": one})),
        ("a short stock config inside a new zip", ("entry", "system/media/s.zip"),
         m({"system/media/s.zip": zip_of({"iris.ini": SHORT_VENDOR})})),
        ("a stock app entry inside a new APK", ("entry", "system/app/New/New.apk"),
         m({"system/app/New/New.apk": zip_of({"assets/d.bin": entry})})),
        ("a stock APEX payload inside a new JAR", ("entry", "system/framework/x.jar"),
         m({"system/framework/x.jar": zip_of({"p.img": payload})})),
        ("a stock file inside a zip", ("entry", "system/media/a.zip"), m({"system/media/a.zip": zip_of({"l.so": xg})})),
        ("a stock file inside a compressed APEX's original_apex", ("entry", "system/apex/com.y.capex"),
         m({"system/apex/com.y.capex": zip_of({"original_apex": zip_of({"lib/l.so": xg})})})),
        ("a file of a stock compressed APEX's original_apex", ("file", "system/etc/n.bin"),
         m({"system/etc/n.bin": nested})),
    ]


def filler(n, tag):
    """N made-up stock hashes"""
    return [(hashlib.sha256(("%s %d" % (tag, i)).encode()).hexdigest(), "filler/%d" % i) for i in range(n)]


def stock_table(path):
    """the real stock source rows of a rules file (its stock-scan row's table), sorted, and the findings about it"""
    with open(path, encoding="utf-8") as f:
        row = scan_row(f.read(), "image")
    rows, why = REAL["stock_rows"](ROOT, os.path.join(ROOT, row[1]), [c for c in OTA if rules_file(c) == path][0])
    return [rows[k] for k in sorted(rows)], why


def write_stock(folder, row, name=None, version=None, body=None):
    """a stock list of the table ROW with its head as --make-stock writes it and BODY (default the body of its own list
    in the rules file's folder of this run): the made-up wrong lists of the list cases"""
    head = [("source", "%s\t%s\tsource" % (row["sha"], row["kind"])), ("models", ",".join(row["models"])),
            ("version", version or row["version"]), ("dirs", ",".join(row["dirs"]))]
    out = os.path.join(folder, (name or row["sha"][:12]) + ".stock")
    cp.write_list(out, cp.STOCK_HEAD, head, filler(3, row["sha"]) if body is None else body)
    return out


def write_base(folder, sha, files, name="base"):
    """a base list of base SHA: FILES {/path: bytes or a link target} (the rows check_public.base_body writes, a
    folder row for every folder above a path)"""
    body, rows = [], {}
    for p in files:
        q = os.path.dirname(p)
        while q != "/":
            rows[q] = [(cp.DIR_ROW, q)]
            q = os.path.dirname(q)
    for p, v in files.items():
        if isinstance(v, str):
            rows[p] = [("@" + v.encode().hex(), p)]
            continue
        rows[p] = [(hashlib.sha256(v).hexdigest(), p)]
        if cp.CARRY.fullmatch(os.path.basename(p)):
            rows[p].append(("=" + base64.b64encode(v).decode(), p))
        if p.endswith(cp.ZIPS):
            rows[p] += [(h, p + "!" + n) for n, h, _ in cp.zip_entries(v, cp.LEAST)]
    for p in sorted(rows):
        body += rows[p]
    out = os.path.join(folder, name + ".base")
    cp.write_list(out, cp.BASE_HEAD, [("base", sha + "\tsystem.img")], body)
    return out


@functools.lru_cache(maxsize=None)
def real_pin(code):
    """the base pin file the real recipe of CODE names (this run's base of that pin stands in for it), None without"""
    try:
        return (REAL.get("pin_of") or cp.pin_of)(ROOT, code)[1]
    except cp.Stop:
        return None


def raw_plans(code):
    """the public plans of CODE's recipe at VERSION, planned without a base list (no base file replayed)"""
    r = cp.Run(code)
    r.props = {"ro.lumen.version": VERSION}
    return r.recipe_plans()["plans"]


def prop_steps(code):
    """[(op, args, staged names, {in})] of the props.py apply and write steps of CODE's public plans"""
    out = []
    for names, indir, steps in raw_plans(code):
        for _, op, a in steps:
            if op in ("run", "run_root") and a and os.path.basename(a[0]) == "props.py" and a[1:2] in (["apply"],
                                                                                                    ["write"]):
                out.append((a[1], a[2:], names, indir))
    return out


@functools.lru_cache(maxsize=None)
def base_props(pin):
    """{path: bytes} of the made-up base's prop and mac_permissions files (the base list carries their bytes) for the
    models of the base pin PIN: every key their public plans' props.py edit files set or drop is there once and no key
    they add (nor a model or vendor row) is, so the plans' edits replay over them; the system_ext file keeps the GSI's
    adb rows where a props.py write recipe of the plans sets the release values over them (the RS30 base), else it
    holds none; the platform mac_permissions names the AOSP test platform certificate the base signing replaces"""
    sys.path.insert(0, os.path.join(ROOT, "devices", "_image", "checks"))
    import about_version  # noqa: E402  # pyright: ignore[reportMissingImports]
    have = {"system": {about_version.KEY}, "product": set()}
    lack = {"system": set(), "product": set()}
    gsi = False
    for code in sorted(c for c in OTA if real_pin(c) == pin):
        for verb, args, names, indir in prop_steps(code):
            def tree(x):
                return os.path.join(ROOT, names[os.path.basename(x)])
            if verb == "write":
                gsi = True
                continue
            files = [(args[0], True)] + [(v, False) for k, _, v in (w.partition("=") for w in args[6:])
                                         if k == "MORE" for v in v.split(",")]
            for f, _ in files:
                sec = None
                for ln in open(tree(f), encoding="utf-8"):
                    s = ln.rstrip("\n")
                    if not s.strip() or s.lstrip().startswith("#"):
                        continue
                    if s in ("[system]", "[product]"):
                        sec = s[1:-1]
                        continue
                    k = s.lstrip("+-").split("=", 1)[0]
                    (lack if s[0] == "+" else have)[sec].add(k)
            for ln in open(tree(args[1]), encoding="utf-8"):
                if ln.strip() and not ln.startswith("#"):
                    lack["product"].add(ln.split("=", 1)[0])
            for w in args[6:]:
                if w.startswith("VENDOR="):
                    for ln in open(tree(w[7:]), encoding="utf-8"):
                        if ln.strip() and not ln.lstrip().startswith("#"):
                            lack["product"].add(ln.split("=", 1)[0])
    for sec in have:
        check(not have[sec] & lack[sec], "the made-up base's %s build.prop serves every edit of the plans of %s (keys "
              "both set and added: %s)" % (sec, pin, sorted(have[sec] & lack[sec])[:3] or "none"))
    with open(os.path.join(ROOT, cp.TEST_PLATFORM), "rb") as f:
        test = cp.der(f.read()).hex()
    usb = set()
    for code in sorted(c for c in OTA if real_pin(c) == pin):
        for names, indir, steps in raw_plans(code):
            usb |= cp.plan_prop_values(ROOT, names, indir, steps, "persist.sys.usb.config")
    check(len(usb) == 1, "the public plans of the models of %s give persist.sys.usb.config one value (%s)" % (
        pin, ", ".join(sorted(usb))))
    system = ["ro.build.type=userdebug", "ro.debuggable=1", "ro.secure=1"] + ["%s=base" % k for k in sorted(
        have["system"]) if k not in ("ro.debuggable", "ro.secure", "ro.build.type")]
    return {"/system/build.prop": ("\n".join(system) + "\n").encode(),
            "/system/product/etc/build.prop": "".join("%s=base\n" % k for k in sorted(have["product"])).encode(),
            # one more prop file of the base, which repeats the release values
            "/system/etc/prop.default": ("ro.debuggable=1\npersist.sys.usb.config=%s\n" % min(usb)).encode(),
            SYSEXT_PROP: (b"# GSI always disables adb authentication\nro.adb.secure=0\npersist.sys.usb.config=adb\n"
                          if gsi else b"ro.system_ext.build.type=userdebug\n"),
            PLAT_MAC: ('<?xml version="1.0" encoding="utf-8"?>\n<policy>\n  <signer signature="%s">\n    <seinfo '
                       'value="platform" />\n  </signer>\n</policy>\n' % test).encode(),
            "/system/product/etc/selinux/product_mac_permissions.xml": b"<policy>\n</policy>\n"}


@functools.lru_cache(maxsize=None)
def base_files(pin=None):
    """{/path: bytes or link} of the made-up base of the base pin PIN (None: the prop files left out): the base's own
    files and the stock cases' base"""
    out = {BASE_APK: apk_bytes("com.android.baseapp", signer="base"),
           BASE_APEX: zip_of({"apex_pubkey": blob("adbd key"), "original_apex": zip_of({"apex_pubkey": blob("adbd key")})}),
           KEYED_APK: apk_bytes("com.android.basetwo", signer="base2", entries={"assets/base": b"base bytes"}),
           KEYED_APEX: apex_bytes(signer="aospmodule"),
           RESIGN_APK: apk_bytes("com.android.baseplat", signer="platformtest"),
           OTHER_APEX: apex_bytes(signer="aospmodule2", name="com.android.btservices"),
           UPDATER: apk_bytes("org.lineageos.updater", signer="platformtest"),
           DSIS: apk_bytes("com.android.dynsystem", signer="platformtest"),
           MKE2FS: b"[defaults]\n\tbase_features = sparse_super,large_file\n",
           BASE_ODEX: b"\x7fELF" + blob("the base's own dexpreopt output", 4096),
           BASE_RC: b"service base_service /system/bin/base_service\n    class main\n    user system\n",
           BASE_CIL: b"(allow base_app base_service (binder (call transfer)))\n",
           BASE_LINK: "toybox", TOYBOX: blob("toybox"), RUNAS: blob("run-as"), SUID: blob("a setuid tool")}
    base, _, _ = tree_cases("system")
    out.update({"/" + k: v for k, v in base.items()})
    if pin is not None:
        out.update(base_props(pin))
    return out


# ---- the sources of this run: file system images (mke2fs -d, mkfs.erofs), a CrAU payload of full operations over
# them in a FULL OTA zip, a base image; the scanner makes every bound list of them itself
def mkfs(kind, files, out, meta=None):
    """an ext4 or erofs image OUT of FILES {rel: bytes or a link target}; with META ({/path: (mode, uid, gid,
    capability)}) every path of an ext4 image is root's (0644 files, 0755 folders, 0777 links) but those META names,
    set by debugfs -w over the image mke2fs made of the user's files"""
    with tempfile.TemporaryDirectory(dir=TMP) as t:
        write_tree(t, files)
        if kind == "ext4":
            size = 8 + 3 * sum(len(v) for v in files.values() if not isinstance(v, str)) // (1 << 20)
            tool = "/usr/sbin/mke2fs" if os.access("/usr/sbin/mke2fs", os.X_OK) else "mke2fs"
            cmd = [tool, "-q", "-F", "-t", "ext4", "-O", "^has_journal", "-d", t, out, "%dM" % size]
        else:
            cmd = ["mkfs.erofs", out, t]
        r = subprocess.run(cmd, capture_output=True, text=True)
        if r.returncode:
            raise SystemExit("public_rules_test: %s: %s" % (" ".join(cmd[:2]), (r.stdout + r.stderr)[-300:]))
        if kind == "ext4" and meta is not None:
            rows = []
            for d, dirs, fs in os.walk(t):
                for n in dirs + fs:
                    p = os.path.join(d, n)
                    rel = "/" + os.path.relpath(p, t)
                    k = cp.lkind(p)
                    ftype = {"file": 0o100000, "dir": 0o040000, "link": 0o120000}[k]
                    mode, uid, gid, cap = meta.get(rel) or ({"file": 0o644, "dir": 0o755, "link": 0o777}[k], 0, 0, None)
                    rows += ['sif "%s" mode 0%o' % (rel, ftype | mode), 'sif "%s" uid %d' % (rel, uid),
                             'sif "%s" gid %d' % (rel, gid)]
                    if cap:
                        c = os.path.join(TMP, "cap%d.bin" % len(rows))
                        with open(c, "wb") as f:
                            f.write(cap)
                        rows.append('ea_set -f %s "%s" security.capability' % (c, rel))
            with open(os.path.join(TMP, "meta.debugfs"), "w") as f:
                f.write("\n".join(rows) + "\n")
            r = subprocess.run(["debugfs", "-w", "-f", os.path.join(TMP, "meta.debugfs"), out], capture_output=True,
                               text=True)
            err = [ln for ln in r.stderr.splitlines() if ln.strip() and not ln.startswith("debugfs ")]
            if r.returncode or err:
                raise SystemExit("public_rules_test: debugfs -w %s: %s" % (out, err[:3]))
    with open(out, "rb") as f:
        return f.read()


def pb(num, val):
    """one protobuf field: an int (varint) or bytes (length-delimited)"""
    def varint(v):
        out = b""
        while True:
            out += bytes([(v & 0x7F) | (0x80 if v > 0x7F else 0)])
            v >>= 7
            if not v:
                return out
    if isinstance(val, int):
        return varint(num << 3) + varint(val)
    return varint(num << 3 | 2) + varint(len(val)) + val


def payload_bin(parts, bad=None):
    """a CrAU v2 payload of PARTS [(name, image bytes)]: 64 KiB operations REPLACE_XZ, REPLACE_BZ, REPLACE in turn, ZERO
    for zero blocks, each with its data sha256, every partition with its new_partition_info; BAD makes it wrong in one
    way: 'data' (an operation whose data is not its sha256), 'delta' (a SOURCE_COPY operation), 'image' (a
    new_partition_info sha256 that is not the image's)"""
    bs, chunk, blobs, out = 4096, 65536, b"", b""
    for name, img in parts:
        img += b"\0" * (-len(img) % bs)
        ops = []
        for i, off in enumerate(range(0, len(img), chunk)):
            data = img[off:off + chunk]
            ext = pb(6, pb(1, off // bs) + pb(2, len(data) // bs))
            if not data.strip(b"\0"):
                ops.append(pb(1, 6) + ext)
                continue
            t = (8, 1, 0)[i % 3]
            comp = lzma.compress(data) if t == 8 else bz2.compress(data) if t == 1 else data
            sha = hashlib.sha256(comp if bad != "data" else comp + b"x").digest()
            ops.append(pb(1, t) + pb(2, len(blobs)) + pb(3, len(comp)) + ext + pb(8, sha))
            blobs += comp
        if bad == "delta":
            ops.append(pb(1, 4) + pb(4, pb(1, 0) + pb(2, 1)) + pb(6, pb(1, 0) + pb(2, 1)))
        want = hashlib.sha256(img if bad != "image" else img + b"x").digest()
        out += pb(13, pb(1, name.encode()) + pb(7, pb(1, len(img)) + pb(2, want)) + b"".join(pb(8, o) for o in ops))
    manifest = pb(3, bs) + out
    return b"CrAU" + struct.pack(">QQI", 2, len(manifest), 0) + manifest + blobs


def ota_zip(path, parts, bad=None, payload=True):
    """a FULL OTA zip at PATH: payload.bin (stored) of PARTS, payload_properties.txt; -> its sha256"""
    with zipfile.ZipFile(path, "w") as z:
        if payload:
            z.writestr("payload.bin", payload_bin(parts, bad))
        z.writestr("payload_properties.txt", "FILE_HASH=made up\n")
    return sha_of(path)


def sha_of(path):
    with open(path, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def source_parts(row, files=None, tag=""):
    """the partitions of a source of the table ROW: an image of each of its file systems (ext4 and erofs in turn; the
    first one holds FILES), a tag file making each source its own, and a boot partition that is no file system"""
    parts = [("boot", blob("boot " + tag, 8192))]
    for i, d in enumerate(row["dirs"]):
        f = {"etc/source.txt": ("%s %s %s\n" % (tag, row["version"], d)).encode(), "etc/" + d + ".bin": blob(d + tag)}
        if i == 0 and files:
            f.update(files)
        parts.append((d, mkfs(("ext4", "erofs")[i % 2], f, os.path.join(TMP, "part.img"))))
    return parts


def table_text(path, rows):
    """a stock table of this run: the real table's need row, then ROWS (dicts as stock_rows gives them)"""
    with open(path, encoding="utf-8") as f:
        need = [ln for ln in f if ln.startswith("need\t")]
    out = "".join(need)
    for r in rows:
        out += "\t".join([r["sha"], r["kind"], ",".join(r["models"]), r["version"], ",".join(r["dirs"]),
                          str(r["count"]) if r["count"] else "-", r["list"] or "-", r["what"]]) + "\n"
    return out


@contextlib.contextmanager
def table_as(real, text):
    """the scanner reads TEXT where it reads the real stock table REAL (absolute path), for the time of the block"""
    p = os.path.join(tempfile.mkdtemp(dir=TMP), "stock.tsv")
    with open(p, "w") as f:
        f.write(text)
    old = FIXTABLE.get(real)
    FIXTABLE[real] = p
    try:
        yield p
    finally:
        FIXTABLE[real] = old


def fixture_base(code):
    """this run's base image of the base pin CODE's recipe names (ext4 of base_files of that pin), its key table and
    base list, made by the scanner (--make-keys, --make-base): image, sha, keys, list"""
    pin = real_pin(code)
    if pin in FIXBASES:
        return FIXBASES[pin]
    n = len(FIXBASES)
    img = os.path.join(TMP, "base%d.img" % n)
    mkfs("ext4", {k.lstrip("/"): v for k, v in base_files(pin).items()}, img, BASE_META)
    fb = FIXBASES[pin] = dict(image=img, sha=sha_of(img), keys=os.path.join(TMP, "base_keys%d.tsv" % n),
                              list=os.path.join(TMP, "b%d.base" % n), pin=pin)
    out = io.StringIO()
    with contextlib.redirect_stdout(out):
        cp.make_keys(code, fb["keys"], img)
        cp.make_base(code, fb["list"], img)
    return fb


def stock_folder(path):
    """the folder of the bound lists of a rules file: the base list of this run's base image (--make-base) and a stock
    list per row of its table (--make-stock of a FULL OTA zip of this run per real row, the first one holding the stock
    cases' files); the rules file's real table then reads as the table of those sources, bound to their lists"""
    if path in STOCKS:
        return STOCKS[path]
    d = tempfile.mkdtemp(prefix="stock.", dir=TMP)
    code = [c for c in OTA if rules_file(c) == path][0]
    shutil.copy(fixture_base(code)["list"], os.path.join(d, "base.base"))
    rows, why = stock_table(path)
    real = os.path.abspath(os.path.join(ROOT, scan_row(open(path).read(), "image")[1]))
    srcs, fix = [], []
    for i, row in enumerate(rows):
        files = None
        if i == 0:
            _, stock, _ = tree_cases(row["dirs"][0])
            files = {k.split("/", 1)[1]: v for k, v in stock.items()}
        z = os.path.join(d, "src%d.zip" % i)
        sha = ota_zip(z, source_parts(row, files, "src%d %s" % (i, path)))
        fix.append(dict(row, sha=sha, count=None, list=None, what="a FULL OTA zip of this run"))
        srcs.append(z)
    with table_as(real, table_text(real, fix)):
        out = io.StringIO()
        for i, z in enumerate(srcs):
            with contextlib.redirect_stdout(out):
                cp.make_stock(code, os.path.join(d, "s%d.stock" % i), z)
            _, body, bsha = REAL["read_list"](os.path.join(d, "s%d.stock" % i), cp.STOCK_HEAD,
                                              ("source", "models", "version", "dirs", "reader", "count"))
            fix[i].update(count=len(body), list=bsha)
    p = os.path.join(d, "stock.tsv")
    with open(p, "w") as f:
        f.write(table_text(real, fix))
    FIXTABLE[real] = p
    FIXROWS[path] = (fix, srcs, code, real)
    STOCKS[path] = d
    return d


def made_of(code):
    """the image paths the model's recipe places (its public plans at VERSION)"""
    return plans_of(code)["made"]


def plans_of(code):
    """the public plans of the model's recipe at VERSION over this run's base of its pin (check_public
    Run.recipe_plans: made, expect, plans, placing, meta, gones, resigns, unpack), as a scan of the model's made-up image
    plans them"""
    return planned(code).recipe_plans()


def listed_base(code):
    """this run's base of the model's pin as the scanner reads its base list (Run.base: kinds, files, links, meta)"""
    return planned(code).base


@functools.lru_cache(maxsize=None)
def planned(code):
    r = cp.Run(code, stock=[stock_folder(rules_file(code))])
    r.props = {"ro.lumen.version": VERSION, "ro.lumen.build_id": BUILD_ID}
    r.op_base("base", "lineage/bases/arm64/image/base_keys.tsv")
    return r


def release_value(code, key_):
    """the one value the public plans of the model's recipe give KEY (the recipe-prop rows)"""
    vals = set()
    for names, indir, steps in plans_of(code)["plans"]:
        vals |= cp.plan_prop_values(ROOT, names, indir, steps, key_)
    return vals.pop() if len(vals) == 1 else None


def fixture(code, path):
    """-> {path: (bytes, uid, mode[, gid[, capability]])} of an image that holds what the rules of CODE ask for."""
    files, dev = {}, oc.device(ROOT, code)
    with open(os.path.join(ROOT, "devices", code, "image", "otacerts.zip"), "rb") as f:
        certs = f.read()
    with open(path, encoding="utf-8") as f:
        rows = [l.rstrip("\n").split("\t") for l in f if l.strip() and not l.startswith("#")]
    # the base's own paths with their owner, mode and capability (the base list of this run's base image), but those
    # the first composing plan takes out; at every path the public plans of the recipe place or edit, what they put
    # there (a staged tree file or a base file the base list carries, after the plan's own apply scripts and props.py
    # recipes: the build.prop files of the plan's edits; a base file with the plan's appended rules after its own
    # bytes; the base signing's mac_permissions; a built APK on the model's key) with the owner and mode the plan
    # declares (else the base's); a pinned build or the privapp list of the image is left out (a file the image lacks
    # is checked by the rows that need it)
    base, plans, lb = base_files(real_pin(code)), plans_of(code), listed_base(code)
    gone = plans["gones"][0] if plans["gones"] else set()

    def own(p, data):
        """DATA at P with the owner and mode the plans declare there, else the base's, else 0644 root's"""
        d = sorted(m for m in plans["meta"].get(p, ()) if m and m[0] != "capex")
        m = d[0] + (None,) if d else lb["meta"].get(p) if lb["kinds"].get(p) == "file" else (0o644, 0, 0, None)
        return (data, m[1], "%04o" % m[0], m[2], m[3])
    for p, k in lb["kinds"].items():
        if p in gone:
            continue
        m = lb["meta"][p]
        files[p] = Dir(*m[:3]) if k == "dir" else lb["links"][p] if k == "link" else (
            base[p], m[1], "%04o" % m[0], m[2], m[3])
    for p, specs in plans["expect"].items():
        s = specs[0]
        if s[0] == "bytes":
            files[p] = own(p, s[1])
        elif s[0] == "tail":
            files[p] = own(p, base[p] + s[2])
        elif s[0] == "apk":
            files[p] = own(p, apk_bytes(package_of(p)))
    # a base app the base signing moves to the model's key (a resign row of BASE_KEYS) and a base APEX re-signed on
    # the AOSP module key the base key table names (BASE_KEYS), each at its own path
    files[RESIGN_APK] = own(RESIGN_APK, apk_bytes("com.android.baseplat"))
    files[KEYED_APEX] = own(KEYED_APEX, apex_bytes())
    for row in rows:
        op, a = row[0], row[1:]
        if op == "same":
            with open(os.path.join(ROOT, a[2]), "rb") as f:
                files[a[1]] = own(a[1], f.read())
        elif op == "placeholder":
            files[a[1]] = own(a[1], b"")
        elif op == "apk":
            files[a[1]] = own(a[1], apk_bytes(package_of(a[1])))
        elif op == "otacerts":
            files[a[0]] = own(a[0], certs)
    # the prop files: the two build.prop files are the plans' edits over the base's (above), the base's prop.default
    # repeats the release values
    check(dev.get("ota") is not None and getprop(files, "ro.lumen.build_id") is not None and getprop(
        files, "ro.lumen.build_id").endswith(BUILD_ID[-12:]), "%s: the made-up image's build.prop files are the plans' "
          "edits of the base's (build id %s)" % (code, getprop(files, "ro.lumen.build_id")))
    # a placed APK with its native library extracted next to it (the bytes of its own lib/ entry)
    files[INSTALLER] = own(INSTALLER, apk_bytes(package_of(INSTALLER), entries={"lib/arm64-v8a/libjni.so": JNI}))
    files[INSTALLER_LIB] = (JNI, 0, "0644")
    return files


def setprop(files, key_, value, p="/system/product/etc/build.prop"):
    lines = [l for l in files[p][0].decode().split("\n") if l and not l.startswith(key_ + "=")]
    if value is not None:
        lines.append("%s=%s" % (key_, value))
    files[p] = (("\n".join(lines) + "\n").encode(),) + tuple(files[p][1:])


def put(files, path, data=b"made up\n", mode=None, uid=None, gid=None, cap=None):
    """DATA at PATH: the owner and mode of the file there before (else 0644 root's) but those given"""
    old = files.get(path) if isinstance(files.get(path), tuple) else (b"", 0, "0644", 0, None)
    old = tuple(old) + (0, None)[len(old) - 3:]
    files[path] = (data, old[1] if uid is None else uid, old[2] if mode is None else mode,
                   old[3] if gid is None else gid, old[4] if cap is None else cap)


def getprop(files, key_):
    for l in files["/system/product/etc/build.prop"][0].decode().split("\n"):
        if l.startswith(key_ + "="):
            return l.split("=", 1)[1]
    return None


def foreign_updaters():
    """the APK names of the one updater (apps/app_dirs.tsv) but the RS / X50 images' own"""
    out = []
    with open(os.path.join(ROOT, "apps", "app_dirs.tsv"), encoding="utf-8") as f:
        for ln in f:
            c = ln.rstrip("\n").split("\t")
            if not ln.startswith("#") and len(c) >= 2 and c[1] == "apps/updater" and c[0] != "LumenUpdater":
                out.append(c[0])
    return out


def legacy_names(new):
    """the older names of NEW that the first start moves to it (platform/image/lumen_legacy_names.tsv)"""
    out = []
    with open(os.path.join(ROOT, "platform", "image", "lumen_legacy_names.tsv"), encoding="utf-8") as f:
        for ln in f:
            c = ln.rstrip("\n").split("\t")
            if not ln.startswith("#") and len(c) >= 3 and c[2] == new:
                out.append(c[1])
    return out


def old_names():
    """every old name of the apk, file and merge rows of tools/rename/names.tsv (an APK name, or a file name)"""
    out = []
    with open(os.path.join(ROOT, "tools", "rename", "names.tsv"), encoding="utf-8") as f:
        for ln in f:
            c = ln.rstrip("\n").split("\t")
            if ln.startswith("#") or len(c) < 3:
                continue
            if c[0] in ("apk", "file"):
                out.append((c[0], c[1]))
            elif c[0] == "merge":
                out += [("file", os.path.basename(x)) for x in c[2:]]
    return sorted(set(out))


def old_path(kind, name):
    """where an image would carry an old name: an app folder, an init file, a permission file, a file elsewhere"""
    if kind == "apk":
        return "/system/priv-app/%s/%s.apk" % (name, name)
    if name.endswith(".rc"):
        return "/system/etc/init/" + name
    if name.endswith(".xml"):
        return "/system/etc/permissions/" + name
    return "/system/etc/" + name


def lumen_prefixes():
    """the Lumen package prefixes of rule S1 (tools/devices/check_device_signers.py LUMEN_PREFIXES, and its rule 5
    uses that tuple: pkg.startswith(LUMEN_PREFIXES))"""
    with open(os.path.join(ROOT, "tools", "devices", "check_device_signers.py"), encoding="utf-8") as f:
        text = f.read()
    m = re.search(r"^LUMEN_PREFIXES = \(([^)]*)\)$", text, re.M)
    if not m or "pkg.startswith(LUMEN_PREFIXES)" not in text:
        return []
    return re.findall(r"\"([^\"]+)\"", m.group(1))


# ---- the stock scan in both modes
def tree_scan(code, img, stock):
    r, out = cp.Run(code, stock=stock), io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
        try:
            rc = r.go(img)
        except (SystemExit, cp.Stop) as e:
            return "exit", [str(e)], out.getvalue()
    return rc, list(r.errors), out.getvalue()


def tree_mode(rel, path, text, code):
    """the rules file's tree mode blocks every stock byte the base does not hold, and refuses a missing stock list"""
    row = scan_row(text, "tree")
    # the start of the row's two findings: a stock file, a stock entry inside a zip of the image
    start = {"file": row[3].split("{")[0], "entry": row[4].split("{")[0]}
    rows, _ = stock_table(path)
    base, stock, cases = tree_cases(rows[0]["dirs"][0])
    for name, want, image in cases:
        with tempfile.TemporaryDirectory(dir=TMP) as t:
            write_tree(os.path.join(t, "img"), image)
            rc, errs, out = tree_scan(code, os.path.join(t, "img"), [stock_folder(path)])
        hits = [str(e) for e in errs if str(e).startswith(tuple(start.values()))]
        ran = re.search(r"\d+ files, \d+ not byte-equal", out)
        if want is None:
            check(ran and not hits and not [e for e in errs if str(e).startswith(("stock:", "base:"))],
                  "%s tree mode: %s passes the stock scan (%s)" % (
                      rel, name, hits[:2] or ("scanned" if ran else "no scan: %s" % out.strip()[-200:])))
        else:
            check(any(h.startswith(start[want[0]] + want[1]) for h in hits),
                  "%s tree mode: %s refused (wants %s %s; got %s)" % (rel, name, want[0], want[1], hits[:2] or errs[:2] or rc))
    with tempfile.TemporaryDirectory(dir=TMP) as t:
        write_tree(os.path.join(t, "img"), cases[0][2])
        lists = os.path.join(t, "lists")
        os.makedirs(lists)
        for f in os.listdir(stock_folder(path)):
            if f.endswith(".base"):
                shutil.copy(os.path.join(stock_folder(path), f), lists)
        rc, errs, out = tree_scan(code, os.path.join(t, "img"), [lists])
    check(rc == 1 and any("no stock list of source" in str(e) for e in errs),
          "%s tree mode: no stock list refuses the tree (rc %s, %s)" % (rel, rc, [str(e)[:120] for e in errs[:2]]))


def image_stock_mutants(path, text):
    """the stock cases in the image mode, on a made-up public image (nested zips opened as in the tree mode)"""
    row = scan_row(text, "image")
    start = {"file": row[3].split("{")[0], "entry": row[4].split("{")[0]}
    rows, _ = stock_table(path)
    _, _, cases = tree_cases(rows[0]["dirs"][0])
    out = []
    for name, want, image in cases[1:]:
        more = {"/" + k: v for k, v in image.items() if k == want[1]}
        out.append(("image mode: " + name, start[want[0]].replace("{rel}", "") + want[1], more))
    return out


def list_mutants(path, code):
    """(name, expected text, the --stock entries) for the bound lists: each one wrong way, deny by default"""
    good = stock_folder(path)
    first = FIXROWS[path][0][0]
    other = next(p for p in sorted({rules_file(c) for c in OTA}) if p != path and "stock-scan\t" in open(p).read())
    stock_folder(other)
    foreign_row = FIXROWS[other][0][0]
    own = lambda d: os.path.join(d, "s0.stock")  # noqa: E731
    _, body, _ = REAL["read_list"](own(good), cp.STOCK_HEAD, ("source", "models", "version", "dirs", "reader", "count"))
    _, bbody, _ = REAL["read_list"](os.path.join(good, "base.base"), cp.BASE_HEAD, ("base", "reader", "count"))
    out = []

    def variant(name, want, change, extra=()):
        d = tempfile.mkdtemp(prefix="lists.", dir=TMP)
        for f in os.listdir(good):
            if f.endswith((".stock", ".base")):
                shutil.copy(os.path.join(good, f), d)
        named = change(d) or []
        out.append((name, want, [d] + list(named) + list(extra)))

    def changed(b):
        return [(hashlib.sha256(b"changed").hexdigest(), b[0][1])] + b[1:]
    variant("no stock list of a source", "no stock list of source", lambda d: os.remove(own(d)))
    variant("an empty stock list", "an empty list", lambda d: write_stock(d, first, name="s0", body=[]) and None)
    variant("a short stock list", "the table binds", lambda d: write_stock(d, first, name="s0", body=body[:-1]) and None)
    variant("a longer stock list", "the table binds",
            lambda d: write_stock(d, first, name="s0", body=body + filler(1, "more")) and None)
    variant("a changed stock list (one hash, the same count)", "its body sha256",
            lambda d: write_stock(d, first, name="s0", body=changed(body)) and None)

    def cut(d):
        with open(own(d)) as f:
            lines = f.readlines()
        with open(own(d), "w") as f:
            f.writelines(lines[:-1])
    variant("a stock list cut short", "cut short", cut)
    variant("a stock list of a stale version", "its version are",
            lambda d: write_stock(d, first, name="s0", version="v0.0.0-stale", body=body) and None)
    variant("a foreign family's list alone", "no stock list of source",
            lambda d: (os.remove(own(d)), write_stock(d, foreign_row, name="foreign")) and None)
    variant("a foreign family's list given by name", "no source of",
            lambda d: [write_stock(tempfile.mkdtemp(dir=TMP), foreign_row, name="foreign")])

    def old(d):
        p = os.path.join(tempfile.mkdtemp(dir=TMP), "old.stock")
        with open(p, "w") as f:
            f.write("# check_public stock list 3\n")
        return [p]
    variant("a list of the older reader given by name", "head line", old)

    def other_base(d):
        os.remove(os.path.join(d, "base.base"))
        write_base(d, "0" * 64, base_files(real_pin(code)), name="other")
    variant("a base list of another base", "no base list", other_base)
    variant("no base list", "no base list", lambda d: os.remove(os.path.join(d, "base.base")))
    variant("a changed base list (one hash, the same count)", "a changed or stale list", lambda d: cp.write_list(
        os.path.join(d, "base.base"), cp.BASE_HEAD, [("base", fixture_base(code)["sha"] + "\tbase.img")],
        changed(bbody)) and None)
    return out


def make_err(fn, *args):
    """the SystemExit text of a make (--make-stock, --make-base) of the scanner, None when it made its list"""
    try:
        with contextlib.redirect_stdout(io.StringIO()):
            fn(*args)
    except SystemExit as e:
        return str(e)
    return None


def make_checks(path):
    """--make-stock and --make-base from the source alone: a list made again from the same zip is the same list (the
    table's count and body sha256); refused: an unregistered zip, a zip whose file systems are not its row's, an
    operation whose data is not its sha256, a delta operation, an image that is not its new_partition_info, a zip
    without payload.bin, a row binding another list, a base image that is not the pin, the gone STOCK_FS and BASE_ROOT"""
    rel = os.path.relpath(path, ROOT)
    fix, srcs, code, real = FIXROWS[path]
    d = tempfile.mkdtemp(prefix="make.", dir=TMP)
    again = os.path.join(d, "again.stock")
    err = make_err(cp.make_stock, code, again, srcs[0])
    with open(again, "rb") as a, open(os.path.join(STOCKS[path], "s0.stock"), "rb") as b:
        same = not err and a.read() == b.read()
    check(same, "%s: --make-stock of the same FULL OTA zip again is the same list, count %d, body sha256 %s (%s)" % (
        rel, fix[0]["count"], fix[0]["list"][:16], err or "made"))
    table = FIXTABLE[real]
    with open(table) as f:
        text = f.read()
    row = fix[0]
    cases = []
    z = os.path.join(d, "unregistered.zip")
    ota_zip(z, source_parts(row, tag="unregistered"))
    cases.append(("an unregistered zip", text, z, "is no source of"))
    fewer = dict(row, dirs=row["dirs"][:-1])
    cases.append(("a zip whose file systems are not its row's",
                  text.replace(table_text(real, [row]).split("\n", 1)[1], table_text(real, [fewer]).split("\n", 1)[1]),
                  srcs[0], ("the file systems of", "lacks the file systems")))
    for bad, want in (("data", "is not its sha256"), ("delta", "no full-payload operation"),
                      ("image", "is not its new_partition_info")):
        z = os.path.join(d, bad + ".zip")
        sha = ota_zip(z, source_parts(row, tag=bad), bad=bad)
        cases.append(("a payload with " + {"data": "an operation whose data is not its sha256", "delta": "a delta "
                      "operation", "image": "an image that is not its new_partition_info"}[bad],
                      text + table_text(real, [dict(row, sha=sha, count=None, list=None)]).split("\n", 1)[1], z, want))
    z = os.path.join(d, "nopayload.zip")
    sha = ota_zip(z, [], payload=False)
    cases.append(("a zip without payload.bin", text + table_text(real, [dict(row, sha=sha, count=None, list=None)]).split(
        "\n", 1)[1], z, "has no payload.bin"))
    cases.append(("a row binding another list", text.replace(row["list"], "0" * 64), srcs[0],
                  "another reader or another source"))
    for name, t, zp, want in cases:
        with table_as(real, t):
            err = make_err(cp.make_stock, code, os.path.join(d, "x.stock"), zp)
        want = want if isinstance(want, tuple) else (want,)
        check(err is not None and any(w in err for w in want), "%s: --make-stock refuses %s (wants %s; got %s)" % (
            rel, name, " or ".join(want), (err or "made")[:160]))
    err = make_err(cp.make_base, code, os.path.join(d, "x.base"), srcs[0])
    check(err is not None and "pins" in err, "%s: --make-base refuses an image that is not the pin (%s)" % (
        rel, (err or "made")[:120]))
    me = os.path.join(ROOT, "build-logic", "image", "check_public.py")
    for args in (["--make-stock", os.path.join(d, "o"), "--model", code, "--source", srcs[0], d],
                 ["--make-stock", os.path.join(d, "o"), "--model", code, srcs[0], d],
                 ["--make-base", os.path.join(d, "o"), "--model", code, fixture_base(code)["image"], d],
                 ["--make-keys", os.path.join(d, "o"), "--model", code, fixture_base(code)["image"], d]):
        r = subprocess.run([sys.executable, "-B", me] + args, capture_output=True, text=True)
        check(r.returncode == 2 and "are gone" in r.stderr, "%s: %s with a separate folder (%s) is refused: rc %s" % (
            rel, args[0], "--source" if "--source" in args else "STOCK_FS/BASE_ROOT", r.returncode))


def table_checks(path, codes):
    """the real stock table is bound to the registry and covers every (model, version) of its models with updates;
    made-up rows of another family, a stale version, an unknown model, without a needed file system, without its
    list, of another kind, and a table without a row are refused; the base key table binds a base list to the base pin"""
    rel = os.path.relpath(path, ROOT)
    rows, why = stock_table(path)
    check(rows and not why, "%s: its stock table resolves, bound (%d sources: %s)" % (
        rel, len(rows), "; ".join(why[:4]) or ", ".join("%s %s %d" % (",".join(r["models"]), r["version"], r["count"])
                                                        for r in rows)))
    table = os.path.join(ROOT, scan_row(open(path).read(), "image")[1])
    reg = devices.load(ROOT)
    fam = cp.family_of(ROOT, codes[0])
    pairs = [(m, v) for m in sorted(reg) if devices.ota_conf(reg[m]) and cp.family_of(ROOT, m) == fam
             for v in reg[m].get("vendor_firmware", [])]
    miss = cp.uncovered(ROOT, reg, {r["sha"]: r for r in rows}, fam)
    check(pairs and not miss, "%s: a source for each of the %d (model, version) of its models with updates (%s)" % (
        rel, len(pairs), ", ".join("%s %s" % x for x in miss) or "none missing"))
    other = next(c for c in sorted(OTA) if rules_file(c) not in (path, None))
    r0 = rows[0]
    with open(table) as f:
        text = f.read()
    line = text.split("\n").index(next(ln for ln in text.split("\n") if ln.startswith(r0["sha"])))
    lines = text.split("\n")

    def row_of(**k):
        r = dict(r0, **k)
        return table_text(table, [r]).split("\n", 1)[1]
    need = next(ln for ln in lines if ln.startswith("need\t")).split("\t")[1].split(",")
    for name, t, want in (
            ("a model of another family", text + row_of(sha=r0["sha"][:-1] + "1", models=[other],
                                                       version=OTA[other]["vendor_firmware"][0]), "another family"),
            ("a stale version", text + row_of(sha=r0["sha"][:-1] + "2", models=[codes[0]], version="v0.0.0"),
             "a stale source"),
            ("a model the registry lacks", text + row_of(sha=r0["sha"][:-1] + "3", models=["zz9999"], version="v1"),
             "no model of the registry"),
            ("a source without a needed file system", text + row_of(sha=r0["sha"][:-1] + "4",
                                                                    dirs=[x for x in r0["dirs"] if x != need[0]]),
             "lacks the file systems"),
            ("a source without its list", text + row_of(sha=r0["sha"][:-1] + "5", count=None, list=None),
             "has no count and list sha256"),
            ("a source of another kind", text + row_of(sha=r0["sha"][:-1] + "6", kind="dump"), "kind dump"),
            ("a table without the row of %s %s" % (",".join(r0["models"]), r0["version"]),
             "\n".join(lines[:line] + lines[line + 1:]), "no source of %s %s" % (r0["models"][0], r0["version"])),
            ("a table without its need row", "\n".join(ln for ln in lines if not ln.startswith("need\t")),
             "has no need row")):
        with tempfile.TemporaryDirectory(dir=TMP) as t_:
            p = os.path.join(t_, "stock.tsv")
            with open(p, "w") as o:
                o.write(t)
            _, w = REAL["stock_rows"](ROOT, p, codes[0])
        check(any(want in x for x in w), "%s: %s is refused (%s)" % (rel, name, [x for x in w if want in x][:1] or w[:2]))
    for op, i in (("apk-allow", 4), ("apex-allow", 2), ("base", 2)):
        ln = next(ln for ln in open(path).read().split("\n") if ln.startswith(op + "\t"))
        keys = ln.split("\t")[i]
        with open(os.path.join(ROOT, keys)) as f:
            got = re.search(r"^base\t([0-9a-f]{64})\t([0-9]+)\t([0-9a-f]{64})$", f.read(), re.M)
        pins = {REAL["pin_of"](ROOT, c)[0] for c in codes}
        check(got and pins == {got.group(1)}, "%s: %s %s binds the base list (count %s, body sha256 %s) of the rules' "
              "base pin %s" % (rel, op, keys, got and got.group(2), got and got.group(3)[:16],
                               ",".join(p[:16] for p in pins)))
    with tempfile.TemporaryDirectory(dir=TMP) as t_:
        p = os.path.join(t_, "keys.tsv")
        with open(p, "w") as o:
            o.write("base\t%s\n" % next(iter(pins)))
        try:
            REAL["base_row"](p)
            check(False, "%s: a base key table whose base row binds no list is refused" % rel)
        except cp.Stop as e:
            check("no one base row" in e.template, "%s: a base key table whose base row binds no list is refused" % rel)
    with open(os.path.join(ROOT, keys)) as f:
        apex = [ln for ln in f if ln.startswith("apex\t")]
    check(len(apex) >= 30, "%s: %s names the AOSP module key of %d base APEXes" % (rel, keys, len(apex)))
    rows = {ln.split("\t")[0]: ln.split("\t") for ln in open(path).read().split("\n")
            if ln.startswith(("apk-allow\t", "recipe-files\t"))}
    pre, r = lumen_prefixes(), cp.Run(codes[0])
    got = r.lumen_prefixes(rows["apk-allow"][2])
    check(len(pre) >= 2 and "S1" in rows["apk-allow"][2].split(",") and set(pre) <= set(got),
          "%s: the Lumen packages of apk-allow are every prefix of rule S1 (%s), read from it" % (rel, ", ".join(pre)))
    words = r.namespace(rows["recipe-files"][3])
    check("S1" in rows["recipe-files"][3].split(",")
          and {p.rstrip(".").split(".")[-1] for p in pre} <= set(words) and "lumen" in words,
          "%s: the Lumen namespace of recipe-files is the last word of every prefix of rule S1 (%s)" % (
              rel, ", ".join(words)))


# ---- the compose-time public check (build-logic/image/verify.py) of a recipe's public_verify.tsv
def public_verify_files():
    out = []
    for top in ("devices", "vendors"):
        for d, _, fs in os.walk(os.path.join(ROOT, top)):
            if "public_verify.tsv" in fs:
                out.append(os.path.join(d, "public_verify.tsv"))
    return sorted(out)


def verify_sys(code, ota=True):
    prod = "ro.lumen.device=%s\nro.lumen.version=%s\nro.adb.secure=1\npersist.sys.usb.config=none\n" % (code, VERSION)
    files = {"build.prop": ("ro.lumen.device=%s\nro.build.display.id=Lumen OS %s\n" % (code, VERSION)).encode(),
             "product/etc/build.prop": prod.encode(), "etc/prop.default": b"ro.debuggable=1\n",
             "system_ext/etc/build.prop": b"ro.adb.secure=1\n",
             "etc/security/otacerts.zip": zip_of({"ota.x509.pem": b"made up"}),
             "app/LumenHome/LumenHome.apk": b"PK made up"}
    if ota:
        files.update({"app/LumenUpdater/LumenUpdater.apk": b"PK made up",
                      "priv-app/LumenDsuInstall/LumenDsuInstall.apk": b"PK made up"})
    return files


def run_verify(recipe, code, sysfiles, flags, inputs):
    with tempfile.TemporaryDirectory(dir=TMP) as t:
        s, i = os.path.join(t, "system"), os.path.join(t, "in")
        os.makedirs(i)
        for path in inputs:
            shutil.copy(os.path.join(ROOT, path), i)
        write_tree(s, sysfiles)
        r = subprocess.run([sys.executable, "-I", os.path.join(ROOT, "build-logic", "image", "verify.py"), recipe,
                            "codename=" + code, "v=" + VERSION, "sys=" + s, "flags=" + flags, "in=" + i],
                           capture_output=True, text=True)
        return r.returncode, r.stdout + r.stderr


def public_verify(codes):
    """every public_verify.tsv passes a made-up public image tree and refuses each change of one public rule"""
    sys.path.insert(0, os.path.join(ROOT, "tools", "build"))
    import build  # noqa: E402  # pyright: ignore[reportMissingImports]

    # Match each recipe to its real staged inputs. The first update-capable
    # model can belong to a different family and supply a different table.
    owners = {}
    for code in codes:
        staged = build.stage_files(ROOT, build.descriptor(ROOT, code))
        inputs = tuple(sorted(p for p in staged if os.path.basename(p) in ("app_dirs.tsv", "app_aliases.tsv")))
        for path in staged:
            if os.path.basename(path) == "public_verify.tsv":
                owners.setdefault(path, {}).setdefault(inputs, code)
    updater = "app/LumenUpdater/LumenUpdater.apk"
    installer = INSTALLER.removeprefix("/system/")
    # Derive the old APK fixtures from rename history, not the table the mounted-tree check reads.
    retired = [n for kind, n in old_names() if kind == "apk" and n.endswith("Updater")]
    check(len(retired) >= 2, "the compose verifier tests both retired updater names (%s)" % ", ".join(retired))
    files = public_verify_files()
    check(len(files) >= 1, "the compose-time public checks: %s" % ", ".join(os.path.relpath(p, ROOT) for p in files))
    for p in files:
        rel = os.path.relpath(p, ROOT)
        variants = owners.get(rel, {})
        check(bool(variants), "%s is staged by a tested model" % rel)
        for inputs, code in variants.items():
            print("compose verifier %s: %s (%s)" % (rel, code, ", ".join(inputs)))
            rc, out = run_verify(p, code, verify_sys(code), "ota,pub", inputs)
            check(rc == 0, "%s passes a made-up public image (%s)" % (rel, out.strip().splitlines()[-3:]))
            rc, out = run_verify(p, code, verify_sys(code, ota=False), "pub", inputs)
            check(rc == 0, "%s passes a made-up image without updates (%s)" % (rel, out.strip().splitlines()[-3:]))

            def m(more, ota=True):
                d = verify_sys(code, ota)
                for k, v in more.items():
                    if isinstance(v, bytes) and k in d and (k.endswith(".prop") or k.endswith("prop.default")):
                        d[k] = d[k] + v
                    else:
                        d[k] = v
                return d

            cases = [("an adb key as a link", "adb keys", m({"etc/adb_keys": "/data/misc/adb/adb_keys"}), "ota,pub"),
                     ("a remembered Network debugging switch", "in any prop file", m({"etc/prop.default": ADB_NET.encode() + b"=1\n"}), "ota,pub"),
                     ("an adb port in the vendor-side prop file", "in any prop file",
                      m({"system_ext/etc/build.prop": b"service.adb.tcp.port=5555\n"}), "ota,pub"),
                     ("adb without the key last", "asks for the key", m({"product/etc/build.prop": b"ro.adb.secure=0\n"}), "ota,pub"),
                     ("the update client in an image without updates", "no updates", m({}, ota=True), "pub"),
                     ("another model's identity", "identity only", m({"etc/build.prop": b"ro.lumen.device=zz0000\n"}), "ota,pub")]
            missing = verify_sys(code)
            del missing[updater]
            cases += [("an OTA image missing the current updater", "updates require " + updater, missing, "ota,pub"),
                      ("only the update client in an image without updates", "no LumenUpdater (no updates",
                       m({updater: b"PK made up"}, ota=False), "pub"),
                      ("only the installer in an image without updates", "no LumenDsuInstall (no updates",
                       m({installer: b"PK made up"}, ota=False), "pub")]
            cases += [("the switch under its older name (%s)" % o, "in any prop file",
                       m({"etc/prop.default": o.encode() + b"=1\n"}), "ota,pub") for o in legacy_names(ADB_NET)]
            cases += [("a retired updater (%s) %s" % (n, label), "no %s (a retired updater)" % n,
                       m({"app/%s/%s.apk" % (n, n): b"PK made up"}, ota), flags)
                      for n in retired for label, ota, flags in (("alongside the current updater", True, "ota,pub"),
                                                                ("in an image without updates", False, "pub"))]
            for name, want, sysfiles, flags in cases:
                rc, out = run_verify(p, code, sysfiles, flags, inputs)
                fails = [ln for ln in out.splitlines() if "FAIL" in ln]
                check(rc != 0 and any(want in ln for ln in fails), "%s refuses %s (wants '%s'; got rc %s %s)" % (
                    rel, name, want, rc, fails[:2]))


# ---- the plans: the image check runs on every compose, and an image without updates runs no update-client row
def rows(path):
    with open(path, encoding="utf-8") as f:
        return [ln.rstrip("\n").split("\t") for ln in f if ln.strip() and not ln.startswith("#")]


def plans(codes):
    """every model of the rules with the update client runs build-logic/image/verify.py in its release plan; a plan of
    its recipe without flag ota (the recipe's derive rule of ota taken out, in memory) still resolves, hands every
    verify.py run flags without ota, and every row of those image checks that names the update client or the install
    for good runs under flag ota only"""
    sys.path.insert(0, os.path.join(ROOT, "tools", "build"))
    import build  # noqa: E402  # pyright: ignore[reportMissingImports]
    seen = set()
    for code in codes:
        d = build.descriptor(ROOT, code)
        args = (build.variants(d) or [("", [])])[0][1]
        v, steps = build.plan_variant(d, VERSION, args, ROOT)
        runs = [a for _, op, a in steps if op == "run_root" and a[:1] == ["verify.py"]]
        check(bool(runs), "%s %s: the release plan runs verify.py (%s)" % (
            code, VERSION, ", ".join(os.path.basename(a[1]) for a in runs) or "none"))
        if d.raw["steps"] in seen:
            continue
        seen.add(d.raw["steps"])
        derive = d.list("derive")
        keep = [r for r in derive if r.partition(":")[0] != "ota"]
        if len(keep) == len(derive):
            continue
        d.raw["derive"] = " ".join(keep)
        try:
            v, steps = build.plan_variant(d, VERSION, args, ROOT)
        except build.recipe.RecipeError as e:
            check(False, "%s without flag ota: the plan resolves (%s)" % (code, e))
            continue
        runs = [a for _, op, a in steps if op == "run_root" and a[:1] == ["verify.py"]]
        got = [x.split("=", 1)[1] for a in runs for x in a if x.startswith("flags=")]
        check("ota" not in v.flags and runs and len(got) == len(runs) and not any("ota" in g.split(",") for g in got),
              "%s %s without flag ota (%s): the plan resolves and every verify.py run gets flags=%s" % (
                  code, VERSION, d.raw["steps"], "/".join(got) or "none"))
        staged = {os.path.basename(f): f for f in build.stage_files(ROOT, d)}
        for a in runs:
            src = staged.get(os.path.basename(a[1]))
            if not src:
                check(False, "%s: %s is a staged input" % (code, os.path.basename(a[1])))
                continue
            loose = ["%s %s" % (r[0], r[1]) for r in rows(os.path.join(ROOT, src))
                     if len(r) > 2 and "ota" not in r[0].split(",") and "!ota" not in r[0].split(",")
                     and any(w in "\t".join(r[2:]) for w in OTA_WORDS)]
            check(not loose, "%s: every row naming the update client runs under flag ota only (%s)" % (
                src, "; ".join(loose[:3]) or "ok"))


def scan(code, files, magic=True, stock=None):
    """-> (exit code, findings, output) of the scanner on an image made of FILES, with the made-up bound lists of its
    rules file (or the --stock entries STOCK)."""
    with tempfile.TemporaryDirectory(dir=TMP) as tmp:
        img = os.path.join(tmp, "system_test.img")
        with open(img, "wb") as f:
            f.write(b"\0" * 1024 + (bytes.fromhex("e2e1f5e0") if magic else b"\0\0\0\0") + b"\0" * 1024)
        cp.Erofs = lambda i, d: Fake(files)
        r, out = cp.Run(code, stock=stock or [stock_folder(rules_file(code))]), io.StringIO()
        r.dump = "unused"
        with contextlib.redirect_stdout(out):
            try:
                rc = r.go(img)
            except SystemExit as e:
                return "exit", [str(e)], out.getvalue()
        return rc, list(r.errors), out.getvalue()


def shared_mutants(files, code):
    """(name, expected text in a finding, the files with that one change[, --stock entries]): what every public
    image's rules refuse."""
    def m(change):
        f = dict(files)
        change(f)
        return f

    upd = sorted(p for p in files if p.endswith("/LumenUpdater.apk"))[0]
    sdk_cert = cp.der(open(os.path.join(ROOT, "apps", "sdk", "platform.x509.pem"), "rb").read())
    made = made_of(code)
    proj = sorted(p for p in made if p.endswith("/LumenProjector.apk"))
    out = [
        ("an adb key", "adb_keys", m(lambda f: put(f, "/system/etc/security/adb_keys"))),
        ("an adb key as a link", "adb_keys", m(lambda f: f.update({"/system/etc/adb_keys": "/data/misc/adb/adb_keys"}))),
        ("a link named adb_keys elsewhere", "adb_keys", m(lambda f: f.update(
            {"/system/product/etc/lumen/adb_keys": "/data/local/tmp/k"}))),
        ("a remembered Network debugging switch", "persist.lumen.adb_net", m(
            lambda f: setprop(f, "persist.lumen.adb_net", "1"))),
        ("the switch in another prop file", "persist.lumen.adb_net", m(
            lambda f: setprop(f, "persist.lumen.adb_net", "1", "/system/etc/prop.default"))),
        ("an adb port in another prop file", "service.adb.tcp.port", m(
            lambda f: setprop(f, "service.adb.tcp.port", "5555", "/system/etc/prop.default"))),
        ("the test keys", "ro.lumen.keys", m(lambda f: setprop(f, "ro.lumen.keys", "test"))),
        ("an APK that is no APK", "no APK", m(lambda f: put(f, upd, b"PK"))),
        ("an unsigned Lumen APK", "does not verify", m(lambda f: put(f, upd, apk_bytes(package_of(upd), sign=False)))),
        ("a Lumen APK on another key", "Lumen package signed by", m(
            lambda f: put(f, upd, apk_bytes(package_of(upd), signer="other")))),
        ("a Lumen APK changed after signing", "changed after signing", m(lambda f: put(
            f, upd, apk_bytes(package_of(upd)).replace(b"made up", b"made UP")))),
        ("an APK naming the AOSP test platform certificate", "platform.x509.pem", m(lambda f: put(
            f, BASE_APK, apk_bytes("com.android.baseapp", signer="base", cert_of=sdk_cert)))),
        ("a rescue file of another family", "Lumen place", m(lambda f: put(f, "/system/etc/init/lumen_rescue.rc"))),
        ("a recovery file of another family", "Lumen place", m(lambda f: put(f, "/system/etc/lumen/lumen_recovery.sh"))),
        # the allowlist: the review's old gate files, an unknown file in etc/lumen, a placed APK missing
        ("the old gate's init file etc/init/lumen_ota_v1.rc", "lumen_ota_v1.rc is in a Lumen place",
         m(lambda f: put(f, "/system/etc/init/lumen_ota_v1.rc"))),
        ("the old gate's script etc/lumen/lumen_ota_v1.sh", "lumen_ota_v1.sh is in a Lumen place",
         m(lambda f: put(f, "/system/etc/lumen/lumen_ota_v1.sh"))),
        ("an unknown file in etc/lumen", "lumen_extra.sh is in a Lumen place",
         m(lambda f: put(f, "/system/etc/lumen/lumen_extra.sh"))),
        ("a link in an init folder", "lumen_more.rc is neither the base's nor the recipe's: a link to",
         m(lambda f: f.update({"/system/etc/init/lumen_more.rc": "/data/local/tmp/x.rc"}))),
        ("a library next to a placed APK that is none of its entries", "libjni.so is in a Lumen place",
         m(lambda f: put(f, INSTALLER_LIB, b"\x7fELF another library" * 8))),
        ("an extra library next to a placed APK", "libextra.so is in a Lumen place",
         m(lambda f: put(f, INSTALLER_LIB.replace("libjni", "libextra"), JNI))),
        # the signers, deny by default
        ("org.z9x.review on a foreign certificate", "(org.z9x.review) is a Lumen package signed by", m(lambda f: put(
            f, "/system/app/Review/Review.apk", apk_bytes("org.z9x.review", signer="foreign")))),
        ("an unknown APK on a random certificate", "(com.example.unknown) is signed by", m(lambda f: put(
            f, "/system/app/Unknown/Unknown.apk", apk_bytes("com.example.unknown", signer="random")))),
        ("an unknown APK outside the Lumen places", "(com.example.hidden) is signed by", m(lambda f: put(
            f, "/system/framework/hidden.apk", apk_bytes("com.example.hidden", signer="random")))),
        ("a base APK on another key than its base key row", "(com.android.basetwo) is signed by", m(lambda f: put(
            f, KEYED_APK, apk_bytes("com.android.basetwo", signer="other")))),
        ("an extra APEX org.example.extra.apex", "org.example.extra.apex is signed by", m(lambda f: put(
            f, "/system/apex/org.example.extra.apex", apex_bytes(signer="random")))),
        ("a base APEX on another container key", "com.android.tzdata.apex is signed by", m(lambda f: put(
            f, KEYED_APEX, apex_bytes(signer="other")))),
        ("a base APEX with another payload key", "com.android.tzdata.apex is signed by", m(lambda f: put(
            f, KEYED_APEX, apex_bytes(payload_key=b"another payload key")))),
        ("an unsigned APEX", "com.android.tzdata.apex does not verify", m(lambda f: put(
            f, KEYED_APEX, apex_bytes(sign=False)))),
        ("a base APEX changed (not the base's bytes, no key)", "com.android.adbd.capex does not verify", m(lambda f: put(
            f, BASE_APEX, zip_of({"apex_pubkey": blob("adbd key"), "x": b"changed"})))),
        # the APEX payload (avbtool verify_image on apex_pubkey) and the oat output of a placed APK
        ("an APEX whose payload is text", "payload does not verify on its payload key", m(lambda f: put(
            f, KEYED_APEX, apex_bytes(payload=b"a text payload\n" * 64)))),
        ("an APEX whose payload is re-signed on another key", "payload does not verify on its payload key", m(
            lambda f: put(f, KEYED_APEX, apex_bytes(payload=avb_payload("other"))))),
        ("an APEX whose payload changed after signing", "payload does not verify on its payload key", m(
            lambda f: put(f, KEYED_APEX, apex_bytes(payload=b"X" + avb_payload()[1:])))),
        ("a compressed APEX whose original_apex is on another key", "payload does not verify on its payload key", m(
            lambda f: put(f, BASE_APEX, capex_bytes(inner_signer="other")))),
        # the compiled files, by sha256 only: the base's own bytes at their path, nothing else
        ("an odex next to a placed APK", "LumenDsuInstall.odex (sha256", m(lambda f: put(
            f, OAT % "odex", b"\x7fELF" + blob("a compiled Lumen app", 1024)))),
        ("a vdex next to a placed APK", "LumenDsuInstall.vdex (sha256", m(lambda f: put(
            f, OAT % "vdex", b"vdex027\0" + blob("verifier deps", 256)))),
        ("an app image (.art) of a placed APK", "LumenDsuInstall.art (sha256", m(lambda f: put(
            f, OAT % "art", b"ART\n" * 64))),
        ("a base odex with one bit changed", "BaseApp.odex (sha256", m(lambda f: put(
            f, BASE_ODEX, f[BASE_ODEX][0][:2048] + bytes([f[BASE_ODEX][0][2048] ^ 1]) + f[BASE_ODEX][0][2049:]))),
        # adb in every prop file of the image: the recipe's release values only
        ("USB adb in the product prop file", "persist.sys.usb.config", m(
            lambda f: setprop(f, "persist.sys.usb.config", "adb"))),
        ("USB adb in another prop file", "persist.sys.usb.config", m(
            lambda f: setprop(f, "persist.sys.usb.config", "adb", "/system/etc/prop.default"))),
        ("USB mtp,adb in another prop file", "persist.sys.usb.config", m(
            lambda f: setprop(f, "persist.sys.usb.config", "mtp,adb", "/system/build.prop"))),
        ("adb without the key in another prop file", "ro.adb.secure", m(
            lambda f: setprop(f, "ro.adb.secure", "0", "/system/build.prop"))),
    ]
    # the recipe's bytes: every file the public plans place holds what they put there (a placed init file or script
    # with one more line, the network adb init file changed)
    expect = plans_of(code)["expect"]
    staged = sorted(p for p, s in expect.items() if s[0][0] == "bytes" and s[0][1] and p in files)
    for ext, more in ((".rc", b"\non property:sys.boot_completed=1\n    setprop persist.sys.usb.config adb\n"),
                      (".sh", b"\nsetprop persist.sys.usb.config adb\n")):
        hit = [p for p in staged if p.endswith(ext)]
        adb = [p for p in hit if "adb" in os.path.basename(p)]
        for p in sorted(set(adb[:1] + hit[:1])):
            out.append(("the placed %s with one more line" % os.path.basename(p), "%s does not hold what the recipe" % p[1:],
                        m(lambda f, p=p, more=more: put(f, p, f[p][0] + more, f[p][2]))))
    check(any(p.endswith(".rc") for p in staged), "%s: the public plans place an init file of the tree (%d staged files)"
          % (code, len(staged)))
    # every other path of the base, by sha256 or link target; the base files the plans edit in place, by the edit's
    # bytes (the prop files props.py and first_start.py edit, the policy the recipe appends its rules to, the base
    # signing's mac_permissions); a link where the plan puts a file; a file every placing plan puts there missing
    base, plans = base_files(real_pin(code)), plans_of(code)

    def where(p):
        return ("%s does not hold what the recipe" % p[1:]) if p in expect else ("%s comes from the base, but" % p[1:])
    out += [
        ("an init file of the base with one more line", where(BASE_RC), m(lambda f: put(
            f, BASE_RC, base[BASE_RC] + b"on property:sys.boot_completed=1\n    setprop persist.sys.usb.config adb\n"))),
        ("an init file of the base as a link", where(BASE_RC), m(lambda f: f.update({BASE_RC: "/data/local/tmp/x.rc"}))),
        ("a link of the base to another target", where(BASE_LINK), m(lambda f: f.update(
            {BASE_LINK: "/data/local/tmp/sh"}))),
        ("a link of the base as a file", where(BASE_LINK), m(lambda f: put(f, BASE_LINK, b"#!/bin/sh\n"))),
        ("the base's policy changed before the recipe's rules", where(BASE_CIL), m(lambda f: put(
            f, BASE_CIL, b"(allow untrusted_app su (process (transition)))\n" + f[BASE_CIL][0][len(base[BASE_CIL]):]))),
        ("the system build.prop with one more line", where("/system/build.prop"), m(lambda f: put(
            f, "/system/build.prop", f["/system/build.prop"][0] + b"ro.extra.mark=1\n"))),
        ("the system_ext build.prop with one more line", where(SYSEXT_PROP), m(lambda f: put(
            f, SYSEXT_PROP, f[SYSEXT_PROP][0] + b"ro.extra.mark=1\n"))),
        ("ro.debuggable other than the base's", "ro.debuggable='2'", m(lambda f: setprop(f, "ro.debuggable", "2"))),
        ("a new library outside the Lumen places", "system/lib64/libextra.so is neither the base's", m(lambda f: put(
            f, "/system/lib64/libextra.so", b"\x7fELF a library nobody placed" * 8))),
        ("a new prop file outside the Lumen places", "system/vendor_extra.prop is neither the base's", m(lambda f: put(
            f, "/system/vendor_extra.prop", b"ro.extra.mark=1\n"))),
    ]
    # every inode type of every path: a folder, a link or a fifo where the base has a file, a link or a folder is
    # refused, and so is every new link whatever its name (no recipe step makes one), a new fifo, a new folder of
    # nobody's and a base app's bytes at a new path
    bdir = os.path.dirname(KEYED_APK)

    def new(p):
        return "%s is neither the base's nor the recipe's: " % p[1:]
    out += [
        ("an init file of the base as a folder", where(BASE_RC), m(lambda f: f.update({BASE_RC: DIR}))),
        ("an init file of the base as a folder with a file in it", where(BASE_RC), m(lambda f: (
            f.pop(BASE_RC), put(f, BASE_RC + "/x.rc")))),
        ("an init file of the base as a fifo", where(BASE_RC), m(lambda f: f.update({BASE_RC: FIFO}))),
        ("a link of the base as a folder", where(BASE_LINK), m(lambda f: f.update({BASE_LINK: DIR}))),
        ("a folder of the base as a link", "%s comes from the base, but is not the base's: a link to /data/local/tmp/app "
         "where the base has a folder" % bdir[1:], m(lambda f: (f.pop(KEYED_APK), f.update({bdir: "/data/local/tmp/app"})))),
        ("a folder of the base as a file", "%s comes from the base, but is not the base's: a regular file where the base "
         "has a folder" % bdir[1:], m(lambda f: (f.pop(KEYED_APK), put(f, bdir, b"x\n")))),
        ("a new empty folder", new("/system/etc/nobody") + "a folder", m(lambda f: f.update({"/system/etc/nobody": DIR}))),
        ("a new fifo", new("/system/etc/pipe") + "a file of another kind", m(lambda f: f.update({"/system/etc/pipe": FIFO}))),
        ("a new link named .apk outside the Lumen places", new("/system/framework/evil.apk") + "a link to", m(
            lambda f: f.update({"/system/framework/evil.apk": "/data/local/tmp/evil.apk"}))),
        ("a new link named .apk in an app folder", new("/system/app/Evil/Evil.apk") + "a link to", m(
            lambda f: f.update({"/system/app/Evil/Evil.apk": "/data/local/tmp/evil.apk"}))),
        ("a new link named .apex in /system/apex", new("/system/apex/com.evil.apex") + "a link to", m(
            lambda f: f.update({"/system/apex/com.evil.apex": "/data/local/tmp/evil.apex"}))),
        ("a new link named .capex in /system/apex", new("/system/apex/com.evil.capex") + "a link to", m(
            lambda f: f.update({"/system/apex/com.evil.capex": "/data/local/tmp/evil.capex"}))),
        ("a new link in /system/apex", new("/system/apex/com.evil") + "a link to", m(
            lambda f: f.update({"/system/apex/com.evil": "/data/local/tmp/evil"}))),
        ("a new link to a base APEX in /system/apex", new("/system/apex/com.android.other.apex") + "a link to", m(
            lambda f: f.update({"/system/apex/com.android.other.apex": KEYED_APEX}))),
        ("a new link named .odex", new("/system/framework/oat/arm64/evil.odex") + "a link to", m(
            lambda f: f.update({"/system/framework/oat/arm64/evil.odex": "/data/local/tmp/evil.odex"}))),
        ("an odex next to a placed APK as a link", new(OAT % "odex") + "a link to", m(
            lambda f: f.update({OAT % "odex": BASE_ODEX}))),
        ("a new link named .jar", new("/system/framework/evil.jar") + "a link to", m(
            lambda f: f.update({"/system/framework/evil.jar": "/data/local/tmp/evil.jar"}))),
        ("a base app copied to a new path", new("/system/framework/copy.apk") + "the bytes of the base's %s" % BASE_APK,
         m(lambda f: put(f, "/system/framework/copy.apk", base[BASE_APK]))),
    ]
    # bound to the path: a base APK or APEX path holding the bytes of another base APK or APEX (review #7: CertInstaller
    # with CompanionDeviceManager's bytes, cts.shim with btservices'), the model's re-signed copy of another package at
    # a path the base signing re-signs, the model's key or a base key row's key where no step of the recipe signs
    keyed_cert = "(com.android.basetwo) is signed by"
    out += [
        ("a base APK path holding another base APK's bytes", keyed_cert, m(lambda f: put(f, RESIGN_APK, base[KEYED_APK]))),
        ("a base APK path holding the bytes of a base APK of another key", "(com.android.baseapp) is signed by", m(
            lambda f: put(f, KEYED_APK, base[BASE_APK]))),
        ("a base APEX path holding another base APEX's bytes", "com.android.tzdata.apex is signed by", m(
            lambda f: put(f, KEYED_APEX, base[OTHER_APEX]))),
        ("a base APEX path holding the re-signed copy of another APEX", "com.android.btservices.apex is signed by", m(
            lambda f: put(f, OTHER_APEX, f[KEYED_APEX][0]))),
        ("the model's copy of another package where the base signing re-signs",
         "(com.android.other) at a path of the base is neither", m(lambda f: put(
             f, RESIGN_APK, apk_bytes("com.android.other")))),
        ("the model's copy of a base app the base signing does not re-sign",
         "(com.android.basetwo) at a path of the base is neither", m(lambda f: put(
             f, KEYED_APK, apk_bytes("com.android.basetwo")))),
        ("a base app re-signed on its own base key row's key, no step signing it", keyed_cert, m(lambda f: put(
            f, KEYED_APK, apk_bytes("com.android.basetwo", signer="base2")))),
    ]
    # the owner, mode and capability of every path: the base's, the recipe's declared ones, root's 0644 / 0755 at a new
    # path; no setuid, setgid or capability the base does not have there (review #7: chmod 4755 /system/bin/toybox)
    placed_sh = sorted(p for p in expect if p.endswith(".sh") and isinstance(files.get(p), tuple)
                       and files[p][2] == "0755")
    out += [
        ("setuid on a base binary (chmod 4755 toybox)", "%s has the owner and mode 4755 0:2000: a setuid or setgid bit "
         "where the base has 0755 0:2000" % TOYBOX[1:], m(lambda f: put(f, TOYBOX, base[TOYBOX], mode="4755"))),
        ("setgid on a base binary", "a setuid or setgid bit", m(lambda f: put(f, TOYBOX, base[TOYBOX], mode="2755"))),
        ("a base binary of another group", "%s has the owner and mode 0755 0:0, the base's is 0755 0:2000" % TOYBOX[1:],
         m(lambda f: put(f, TOYBOX, base[TOYBOX], gid=0))),
        ("a base binary of another owner", "the base's is 0755 0:2000", m(lambda f: put(f, TOYBOX, base[TOYBOX], uid=1000))),
        ("a base binary writable by others", "the base's is 0755 0:2000", m(lambda f: put(f, TOYBOX, base[TOYBOX],
                                                                                         mode="0757"))),
        ("a file capability on a base binary", "%s has the owner and mode 0755 0:2000 with the capability" % TOYBOX[1:],
         m(lambda f: put(f, TOYBOX, base[TOYBOX], cap=CAP))),
        ("the base's file capability dropped", "%s has the owner and mode 0750 0:2000, the base's is 0750 0:2000 with "
         "the capability" % RUNAS[1:], m(lambda f: put(f, RUNAS, base[RUNAS], cap=b""))),
        ("another file capability than the base's", "a file capability where the base has", m(lambda f: put(
            f, RUNAS, base[RUNAS], cap=bytes.fromhex("0100000200000000000000000000000000000000")))),
        ("the base's setuid moved to another base binary", "a setuid or setgid bit", m(lambda f: (
            put(f, SUID, base[SUID], mode="0750"), put(f, RUNAS, base[RUNAS], mode="4750")))),
        ("a base folder of another mode", "system/bin has the owner and mode 0755 0:2000, the base's is 0751 0:2000",
         m(lambda f: f.update({"/system/bin": Dir(0o755, 0, 2000)}))),
        ("a new setuid file outside the Lumen places", "system/framework/extra/x.apk has the owner and mode 4755 0:0",
         m(lambda f: put(f, "/system/framework/extra/x.apk", apk_bytes("com.example.extra"), mode="4755"))),
        ("a new APK of another owner", "system/framework/extra/x.apk has the owner and mode 0644 1000:0",
         m(lambda f: put(f, "/system/framework/extra/x.apk", apk_bytes("com.example.extra"), uid=1000))),
        ("a new folder writable by its group", "system/framework/extra has the owner and mode 0775 0:0", m(lambda f: (
            put(f, "/system/framework/extra/x.apk", apk_bytes("com.example.extra")),
            f.update({"/system/framework/extra": Dir(0o775, 0, 0)})))),
        ("a placed APK's library with a capability", "libjni.so has the owner and mode 0644 0:0 with the capability",
         m(lambda f: put(f, INSTALLER_LIB, JNI, cap=CAP))),
    ]
    for p in placed_sh[:1]:
        out += [("a placed script without its declared mode", "%s has the owner and mode 0644 0:0, the recipe declares "
                 "0755 0:0" % p[1:], m(lambda f, p=p: put(f, p, f[p][0], mode="0644"))),
                ("a placed script setuid", "%s has the owner and mode 4755 0:0: a setuid" % p[1:], m(
                    lambda f, p=p: put(f, p, f[p][0], mode="4755"))),
                ("a placed script of another group", "the recipe declares 0755 0:0", m(
                    lambda f, p=p: put(f, p, f[p][0], gid=2000)))]
    check(bool(placed_sh), "%s: the public plans place a script with mode 0755 (%s)" % (code, placed_sh[:1]))
    # every base path the image lacks is one a step of the recipe takes out, and none of those is back in the image
    # whatever its bytes or signer (review #7: mke2fs.conf deleted; Updater and DynamicSystemInstallationService re-added)
    gone = plans["gones"][0] if plans["gones"] else set()
    kdir = os.path.dirname(KEYED_APK)
    out += [
        ("a base file deleted (mke2fs.conf)", "%s (a regular file) is a path of the base the image lacks" % MKE2FS[1:],
         m(lambda f: f.pop(MKE2FS))),
        ("a base folder emptied", "%s (a regular file) is a path of the base the image lacks" % KEYED_APK[1:],
         m(lambda f: (f.pop(KEYED_APK), f.update({kdir: Dir()})))),
        ("a base folder deleted", "%s (a folder" % kdir[1:], m(
            lambda f: [f.pop(q) for q in list(f) if q == kdir or q.startswith(kdir + "/")])),
        ("a base link deleted", "%s (a link to toybox) is a path of the base the image lacks" % BASE_LINK[1:],
         m(lambda f: f.pop(BASE_LINK))),
    ]
    for p in (UPDATER, DSIS):
        d = os.path.dirname(p)
        if p not in gone:
            continue
        back = "%s (a folder" % d[1:]
        out += [("the removed %s back with the base's bytes" % os.path.basename(p), back,
                 m(lambda f, p=p: put(f, p, base[p]))),
                ("the removed %s back on the model's key" % os.path.basename(p), back,
                 m(lambda f, p=p: put(f, p, apk_bytes("com.android.dynsystem")))),
                ("the removed folder of %s back empty" % os.path.basename(p), "%s (a folder in the base) is in the "
                 "image, but the recipe of %s takes it out" % (d[1:], code), m(lambda f, d=d: f.update({d: Dir()})))]
    check(UPDATER in gone, "%s: the first composing plan takes out %s (its remove list)" % (code, UPDATER))
    # a folder a step makes (mkdir, an app folder) as a link: the paths of the made-up image in it taken out first
    made_dirs = sorted(p for p in made if p not in expect and p not in base)
    for p in made_dirs[:1]:
        out.append(("a link where the recipe makes a folder", new(p) + "a link to /data/local/tmp/d where the recipe "
                    "makes a folder", m(lambda f, p=p: [f.pop(q) for q in list(f) if q.startswith(p + "/")] + [
                        f.update({p: "/data/local/tmp/d"})])))
    check(bool(made_dirs), "%s: the public plans make a folder (mkdir) the base does not have (%s)" % (
        code, made_dirs[:1]))
    check(all(p in expect for p in ("/system/build.prop", "/system/product/etc/build.prop", SYSEXT_PROP, PLAT_MAC)),
          "%s: the plans' edits of the base's prop and mac_permissions files are replayed (%s)" % (
              code, ", ".join(sorted(p for p in expect if cp.CARRY.fullmatch(os.path.basename(p))))))
    if BASE_CIL in expect:
        out += [("the recipe's appended rules changed", where(BASE_CIL), m(lambda f: put(
                    f, BASE_CIL, f[BASE_CIL][0][:-2] + b"X\n"))),
                ("the recipe's rules not appended (the base's own policy)", where(BASE_CIL), m(lambda f: put(
                    f, BASE_CIL, base[BASE_CIL])))]
    # (a plan without the base signing, such as an unsigned variant, keeps the base's own bytes there: no mutant then)
    if all(s[0] == "bytes" and s[1] != base[PLAT_MAC] for s in expect.get(PLAT_MAC, [("",)])):
        out.append(("the base's mac_permissions left on the AOSP test platform certificate", where(PLAT_MAC), m(
            lambda f: put(f, PLAT_MAC, base[PLAT_MAC]))))
    out.append(("the mac_permissions naming another signer", where(PLAT_MAC), m(lambda f: put(
        f, PLAT_MAC, f[PLAT_MAC][0].replace(b'<seinfo value="platform"', b'<seinfo value="platform_app"')))))
    rc = [p for p in staged if p.endswith(".rc") and len(expect[p]) == plans["placing"]][:1]
    for p in rc:
        out += [("a placed init file as a link to its bytes elsewhere", "a link to /system/etc/lumen/x.rc where the recipe "
                 "puts a regular file", m(lambda f, p=p: f.update({p: "/system/etc/lumen/x.rc"}))),
                ("a placed init file as a folder", "a folder where the recipe puts a regular file",
                 m(lambda f, p=p: f.update({p: DIR}))),
                ("a placed init file missing", "%s is placed by the recipe" % p[1:], m(lambda f, p=p: f.pop(p)))]
    check(bool(rc), "%s: an init file every placing plan puts in place (%s)" % (code, rc))
    if proj:
        out.append(("the recipe's LumenProjector removed", "LumenProjector.apk is placed by the recipe",
                    m(lambda f: f.pop(proj[0]))))
    for kind, name in old_names():
        p = old_path(kind, name)
        if p in made:
            continue
        out.append(("the old name %s (%s)" % (name, os.path.relpath(p, "/system")), "is in a Lumen place", m(
            lambda f, p=p, k=kind, n=name: put(f, p, apk_bytes("org.lumen." + n.lower()) if k == "apk" else b"old\n"))))
    for old in legacy_names(ADB_NET):
        out.append(("the switch under its older name (%s)" % old, old, m(
            lambda f, o=old: setprop(f, o, "1", "/system/etc/prop.default"))))
    for name in foreign_updaters():
        out.append(("the updater of another projector (%s)" % name, "is in a Lumen place", m(
            lambda f, n=name: put(f, "/system/app/%s/%s.apk" % (n, n), apk_bytes("org.lumen.updater")))))
    for name, want, more in image_stock_mutants(rules_file(code), open(rules_file(code)).read()):
        out.append((name, want, m(lambda f, more=more: f.update({k: (v, 0, "0644") for k, v in more.items()}))))
    for name, want, stock in list_mutants(rules_file(code), code):
        out.append((name, want, dict(files), stock))
    return out


def prop_safety(files, code):
    """recipe-prop holds the safe values whatever the plans say: a plan that gives USB adb, adb without the key, adb as
    root or a debuggable build is refused although the image holds that plan's value; the base's own ro.debuggable is
    the named exception debuggable-base"""
    real = cp.plan_prop_values
    rel = os.path.relpath(rules_file(code), ROOT)
    rc, errs, out = scan(code, files)
    check(rc == 0 and "named exception debuggable-base: ro.debuggable=1" in out, "%s: the base's own ro.debuggable is "
          "the named exception debuggable-base (%s)" % (rel, errs[:1] or rc))
    for key, val in (("persist.sys.usb.config", "adb"), ("persist.sys.usb.config", "mtp,adb"), ("ro.adb.secure", "0"),
                     ("service.adb.root", "1"), ("ro.debuggable", "1")):
        def fake(root, names, indir, steps, k, key=key, val=val):
            return {val} if k == key else real(root, names, indir, steps, k)
        f = dict(files)
        setprop(f, key, val)
        cp.plan_prop_values = fake
        try:
            rc, errs, out = scan(code, f)
        finally:
            cp.plan_prop_values = real
        want = "give %s=%s, not a safe value" % (key, val)
        check(rc == 1 and any(want in e for e in errs), "%s: a plan giving %s=%s is refused although the image holds it "
              "(wants '%s'; got %s)" % (rel, key, val, want, errs[:2] or rc))


def kind_checks(files, code):
    """what the inode type rules leave alone: a new regular APK on the model's certificate outside the Lumen places (the
    signer rows bind it) in a new folder, an empty folder a step of the recipe makes, a base folder emptied"""
    rel = os.path.relpath(rules_file(code), ROOT)
    plans = plans_of(code)
    base = base_files(real_pin(code))
    made_dirs = sorted(p for p in plans["made"] if p not in plans["expect"] and p not in base and not any(
        q.startswith(p + "/") for q in files))
    cases = [("a new APK on the model's certificate in a new folder outside the Lumen places",
              {"/system/framework/extra/extra.apk": (apk_bytes("com.example.extra"), 0, "0644")}, ())]
    if made_dirs:
        cases.append(("an empty folder a step of the recipe makes", {made_dirs[0]: DIR}, ()))
    for name, more, drop in cases:
        f = {k: v for k, v in files.items() if k not in drop}
        f.update(more)
        rc, errs, out = scan(code, f)
        check(rc == 0 and not errs, "%s: %s passes (%s)" % (rel, name, errs[:2] or rc))


def reader_kinds():
    """every reader gives every path its inode type, folders too: a tree (Tree.kinds), its erofs image (mkfs.erofs,
    Erofs.kinds through dump.erofs) and the base list of that image (base_body of its fsck.erofs extract) name a file, a
    folder with a file, an empty folder, a link to a file, a link to a folder, a link to nothing and a fifo alike"""
    want = {"/a": "file", "/d": "dir", "/d/f.apk": "file", "/e": "dir", "/l.apk": "link", "/ld": "link",
            "/lb.odex": "link", "/p": "other"}
    rows = {"file": lambda h: HEX.fullmatch(h), "dir": lambda h: h == cp.DIR_ROW, "link": lambda h: h.startswith("@"),
            "other": lambda h: h == "-"}
    with tempfile.TemporaryDirectory(dir=TMP) as t:
        root = os.path.join(t, "root")
        os.makedirs(os.path.join(root, "d"))
        os.makedirs(os.path.join(root, "e"))
        for p, b in (("a", b"a\n"), ("d/f.apk", b"PK not an apk\n")):
            with open(os.path.join(root, p), "wb") as f:
                f.write(b)
        os.symlink("a", os.path.join(root, "l.apk"))
        os.symlink("d", os.path.join(root, "ld"))
        os.symlink("/nowhere", os.path.join(root, "lb.odex"))
        os.mkfifo(os.path.join(root, "p"))
        got = cp.Tree(root).kinds()
        check(got == want, "the tree reader names every inode type (%s)" % sorted(set(got.items()) ^ set(want.items())))
        img = os.path.join(t, "k.img")
        r = subprocess.run(["mkfs.erofs", img, root], capture_output=True, text=True)
        dump = os.environ.get("DUMP") or shutil.which("dump.erofs")
        try:
            got = EROFS(img, dump).kinds() if dump and not r.returncode else {"no image or dump.erofs": r.stderr}
        except RuntimeError as e:
            got = {"dump.erofs": str(e)}
        check(got == want, "the erofs reader names every inode type (%s)" % sorted(set(got.items()) ^ set(want.items())))
        # the erofs inode reader against the tree it was made of: mode, owner and capability of every path (a link's
        # own mode bits aside)
        os.chmod(os.path.join(root, "a"), 0o4750)
        os.chmod(os.path.join(root, "e"), 0o2711)
        r = subprocess.run(["mkfs.erofs", img, root], capture_output=True, text=True)
        try:
            em = EROFS(img, dump).meta() if dump and not r.returncode else {"no image": r.stderr}
        except RuntimeError as e:
            em = {"dump.erofs": str(e)}
        tm = cp.tree_meta(root, cp.Tree(root).kinds())
        bad = sorted(p for p in set(em) | set(tm) if em.get(p) != tm.get(p) and not (
            want.get(p) == "link" and (em.get(p) or (0,))[1:] == (tm.get(p) or (0,))[1:]))
        check(not bad and em.get("/a", (0,))[0] == 0o4750 and em.get("/e", (0,))[0] == 0o2711, "the erofs inode reader "
              "reads the mode, owner and capability of every path as the tree has them (%s)" % [
                  (p, em.get(p), tm.get(p)) for p in bad])
        faked, cp.Erofs = cp.Erofs, EROFS      # the base list reads the image's owners through the real reader
        try:
            body = cp.base_image(img, os.path.join(t, "x"))[1]
        except SystemExit as e:
            body = [("?", str(e))]
        finally:
            cp.Erofs = faked
        got = {p: k for h, p in body if "!" not in p and not h.startswith("=") for k in rows if rows[k](h)}
        check(got == want, "the base list names every inode type of its image (%s%s)" % (sorted(
            set(got.items()) ^ set(want.items())), [r[1] for r in body if r[0] == "?"]))
        owners = {p: h for h, p in body if h.startswith("%")}
        check(sorted(owners) == sorted(want), "the base list has an owner row of every path (%s)" % sorted(
            set(owners) ^ set(want)))


def base_list_checks(code):
    """a base list (format 8) whose carried bytes are not the sha256 of their file, a carried file without its bytes,
    a bytes row away from its file's row, a link row without a target, a path without the folder row of its folder, a
    path with two rows (a folder and a file), a folder row of the root, a path without its owner row, an owner row
    away from its path's type row, an owner row that is none, and a list of the older formats (7: no owner rows; 6: no
    folder rows) are refused, each bound to a key table of its own body (only the list's own checks stand between it
    and the scan)"""
    fb = fixture_base(code)
    _, body, _ = REAL["read_list"](fb["list"], cp.BASE_HEAD, ("base", "reader", "count"))
    data = [i for i, (h, _) in enumerate(body) if h.startswith("=")]
    link = [i for i, (h, _) in enumerate(body) if h.startswith("@")]
    dirs = [i for i, (h, p) in enumerate(body) if h == cp.DIR_ROW and any(q.startswith(p + "/") for _, q in body)]
    owners = [i for i, (h, _) in enumerate(body) if h.startswith("%")]
    check(len(data) >= 4 and len(link) >= 1 and len(dirs) >= 3 and len(owners) == len(
        [r for r in body if "!" not in r[1] and not r[0].startswith(("%", "="))]), "this run's base list carries prop "
          "and mac_permissions bytes (%d), link targets (%d), folder rows (%d) and an owner row per path (%d)" % (
              len(data), len(link), len(dirs), len(owners)))
    i, j, k = data[0], link[0], dirs[-1]
    o = k + 1
    check(body[k + 1][0].startswith("%") and body[k + 1][1] == body[k][1], "a folder row's owner row follows it")
    cases = [("carried bytes that are not their file's", body[:i] + [("=" + base64.b64encode(b"x=1\n").decode(),
                                                                       body[i][1])] + body[i + 1:], "not the sha256"),
             ("a carried file without its bytes", body[:i] + body[i + 1:], "or are missing"),
             ("a bytes row away from its file's row", [body[i]] + body[:i] + body[i + 1:], "a damaged row"),
             ("a link row without a target", body[:j] + [("@", body[j][1])] + body[j + 1:], "a damaged row"),
             ("a path without the folder row of its folder", body[:k] + body[k + 2:], "no folder row"),
             ("a path with two rows (a folder and a file)", body + [(hashlib.sha256(b"x").hexdigest(), body[k][1]),
                                                                    ("%0644,0,0", body[k][1])], "two rows"),
             ("a folder row of the root", body + [(cp.DIR_ROW, "/")], "a damaged row"),
             ("a path without its owner row", body[:o] + body[o + 1:], "no owner row"),
             ("an owner row away from its path's type row", [body[o]] + body[:o] + body[o + 1:], "a damaged row"),
             ("an owner row that is none", body[:o] + [("%0644,0", body[o][1])] + body[o + 1:], "a damaged row"),
             ("a list of format 7", [r for r in body if not r[0].startswith("%")], "head line"),
             ("a list of format 6", [r for r in body if r[0] != cp.DIR_ROW and not r[0].startswith("%")], "head line")]
    for name, b, want in cases:
        d = tempfile.mkdtemp(prefix="blist.", dir=TMP)
        head = cp.BASE_HEAD if want != "head line" else "# check_public base list %s" % name[-1]
        cp.write_list(os.path.join(d, "base.base"), head, [("base", fb["sha"] + "\tsystem.img")], b)
        with open(os.path.join(d, "keys.tsv"), "w") as f:
            f.write("base\t%s\t%d\t%s\n" % (fb["sha"], len(b), cp.body_sha(b)))
        r = cp.Run(code, stock=[d])
        r.msgs["base.bad"] = "base: {why}"
        with contextlib.redirect_stdout(io.StringIO()):
            r.op_base("base", os.path.join(d, "keys.tsv"))
        check(r.base is None and any(want in e for e in r.errors), "a base list with %s is refused (wants '%s'; got %s)"
              % (name, want, [e[:140] for e in r.errors[:1]]))


def mutants(files, code):
    """(name, expected text in a finding, the files with that one change[, --stock entries])."""
    def m(change):
        f = dict(files)
        change(f)
        return f

    other = next((c for c in sorted(OTA) if c != code and os.path.isfile(
        os.path.join(ROOT, "devices", c, "image", "otacerts.zip"))
        and open(os.path.join(ROOT, "devices", c, "image", "otacerts.zip"), "rb").read() != files[
            "/system/etc/security/otacerts.zip"][0]), None)
    gate = "/system/etc/lumen/lumen_ota.sh"
    out = [
        ("adb asks no key", "ro.adb.secure", m(lambda f: setprop(f, "ro.adb.secure", "0"))),
        ("adb not set", "ro.adb.secure", m(lambda f: [setprop(f, "ro.adb.secure", None, p) for p in sorted(f)
                                                      if p.endswith(".prop") and not isinstance(f[p], str)])),
        ("usb adb on", "persist.sys.usb.config", m(lambda f: setprop(f, "persist.sys.usb.config", "adb"))),
        ("adb port", "service.adb.tcp.port", m(lambda f: setprop(f, "service.adb.tcp.port", "5555"))),
        ("persistent adb port", "persist.adb.tcp.port", m(lambda f: setprop(f, "persist.adb.tcp.port", "5555"))),
        ("adb as root", "service.adb.root", m(lambda f: setprop(f, "service.adb.root", "1"))),
        ("lineage root", "persist.lineage.service.adb.root", m(
            lambda f: setprop(f, "persist.lineage.service.adb.root", "1"))),
        ("ro.secure off", "ro.secure", m(lambda f: setprop(f, "ro.secure", "0"))),
        ("network adb init file", "lumen_netadb_logsize.rc", m(
            lambda f: put(f, "/system/etc/init/lumen_netadb_logsize.rc"))),
        ("test adb init file", "lumen_dsu_testadb.rc", m(lambda f: put(f, "/system/etc/init/lumen_dsu_testadb.rc"))),
        ("test mark in the name", "a test image", m(lambda f: setprop(
            f, "ro.build.display.id", "Lumen OS test-%s (AP2A.240905.003, 202612160000, test)" % VERSION))),
        ("another model", "ro.lumen.device", m(lambda f: setprop(f, "ro.lumen.device", "x0000"))),
        ("no install", "ro.lumen.dsu_install", m(lambda f: setprop(f, "ro.lumen.dsu_install", "0"))),
        ("stock write switch", "stock_write", m(lambda f: setprop(f, "ro.lumen.dsu_install.stock_write", "1"))),
        ("no installer APK", "installer APK", m(lambda f: f.pop("/system/priv-app/LumenDsuInstall/LumenDsuInstall.apk"))),
        ("an installer that is no APK", "not an APK", m(lambda f: put(
            f, "/system/priv-app/LumenDsuInstall/LumenDsuInstall.apk", b"PK"))),
        ("gate off", "ro.lumen.ota.gate", m(lambda f: setprop(f, "ro.lumen.ota.gate", "0"))),
        ("wrong wire id", "ro.lumen.ota.device", m(lambda f: setprop(f, "ro.lumen.ota.device", "zzz"))),
        ("the installer's channel", "manifest_url", m(lambda f: setprop(
            f, "ro.lumen.ota.manifest_url", files["/system/product/etc/build.prop"][0].decode().split(
                "ro.lumen.ota.manifest_url=")[1].split("\n")[0].replace("-test.json", "-beta.json")))),
        ("version code", "ro.lumen.version_code", m(lambda f: setprop(f, "ro.lumen.version_code", "1"))),
        ("update list with the last-copy partition", "ro.product.ab_ota_partitions", m(lambda f: setprop(
            f, "ro.product.ab_ota_partitions", getprop(files, "ro.product.ab_ota_partitions") + "," + getprop(
                files, "ro.lumen.ota.last_copy")))),
        ("no last copy", "ro.lumen.ota.last_copy", m(lambda f: setprop(f, "ro.lumen.ota.last_copy", None))),
        ("gate script differs", "lumen_ota.sh", m(lambda f: f.update({gate: (f[gate][0] + b"\n# x\n", 0, "0755")}))),
        ("gate script not root's", "not owned by root", m(lambda f: f.update({gate: (f[gate][0], 2000, "0755")}))),
        ("gate data differs", "ota_gate.conf", m(lambda f: f.update(
            {"/system/etc/lumen/ota_gate.conf": (b"hal=hidl\n", 0, "0644")}))),
        ("the older gate", "lumen_ota_v1.rc", m(lambda f: put(f, "/system/etc/init/lumen_ota_v1.rc"))),
        ("no updater APK", "updater APK", m(lambda f: f.pop("/system/app/LumenUpdater/LumenUpdater.apk"))),
        ("no otacerts.zip", "otacerts.zip", m(lambda f: f.pop("/system/etc/security/otacerts.zip"))),
        ("the blobs reader differs", "lumen_blobs.sh", m(lambda f: f.update(
            {"/system/etc/lumen/lumen_blobs.sh": (b"#!/bin/sh\n", 0, "0755")}))),
    ]
    if other:
        out.append(("another model's otacerts.zip", "otacerts.zip", m(lambda f: f.update(
            {"/system/etc/security/otacerts.zip": (open(os.path.join(
                ROOT, "devices", other, "image", "otacerts.zip"), "rb").read(), 0, "0644")}))))
    ph = sorted(p for p, v in files.items() if isinstance(v, tuple) and v[0] == b"")
    if ph:
        out.append(("a filled placeholder", "0-byte placeholder", m(lambda f: f.update({ph[0]: (b"blob", 0, "0644")}))))
        out.append(("a missing placeholder", "missing", m(lambda f: f.pop(ph[-1]))))
    return out + shared_mutants(files, code)


OTA = {}


def main():
    cp.der = functools.lru_cache(maxsize=None)(cp.der)   # the same certificates are converted on every scan
    real_run, seen = subprocess.run, {}

    def run_cached(args, *a, **kw):
        # make_otacerts.py --check takes seconds: one run per device and zip, whatever image holds it
        if any(str(x).endswith("make_otacerts.py") for x in args):
            with open(args[-1], "rb") as f:
                k = (args[args.index("--device") + 1], f.read())
            if k not in seen:
                seen[k] = real_run(args, *a, **kw)
            return seen[k]
        return real_run(args, *a, **kw)

    subprocess.run = run_cached
    # no build host holds a model's platform key: in this run the model's own certificates (devices/<code>/certs) are
    # the throwaway key "model" the made-up APKs are signed with
    real_shas = cp.Run.cert_shas

    def cert_shas(self, patterns):
        out = real_shas(self, patterns)
        own = "devices/%s/certs/" % self.ctx["model"]
        if any(p.startswith(own) for p in self.text(patterns).split(",")):
            out[cert_sha("model")] = own + "platform.x509.pem"
        return out

    cp.Run.cert_shas = cert_shas
    # the bound lists of this run: the scanner reads the table of this run's FULL OTA zips where it reads a real stock
    # table (FIXTABLE, made by stock_folder from the real rows), this run's base image is the pin and its key table
    # (made by --make-keys of it) is the one every rules file names; the real tables are checked as they are first
    # (table_checks, with the scanner's own functions in REAL)
    REAL.update(stock_rows=cp.stock_rows, pin_of=cp.pin_of, base_row=cp.base_row, read_list=cp.read_list)

    def stock_rows(root, table, model, bound=True):
        return REAL["stock_rows"](root, FIXTABLE.get(os.path.abspath(table)) or table, model, bound)

    def pin_of(root, model):
        fb = FIXBASES.get(real_pin(model))
        return (fb["sha"], "the base image of this run") if fb else REAL["pin_of"](root, model)

    real_tree = cp.Run.tree

    def tree(self, rel):
        p = real_tree(self, rel)
        fb = FIXBASES.get(real_pin(self.ctx["model"]))
        return fb["keys"] if fb and p.endswith("/base_keys.tsv") else p

    cp.stock_rows, cp.pin_of, cp.Run.tree = stock_rows, pin_of, tree
    # nobody holds the AOSP module keys or the AOSP test platform key: the base key table of this run adds one APEX row
    # on keys of this run and one resign row (the table --make-keys made of this run's base image is read and checked
    # against the base pin first)
    real_keys = cp.Run.base_keys

    def base_keys(self, table):
        out = real_keys(self, table)
        out["apex"].setdefault("com.android.tzdata", []).append(
            (cert_sha("apexkey"), hashlib.sha256(avb_key("payload")[1]).hexdigest(), KEYED_APEX))
        # the base's compressed APEX of adbd on the same keys (a row of a .capex path, as --make-keys writes them)
        out["apex"].setdefault("com.android.adbd", []).append(
            (cert_sha("apexkey"), hashlib.sha256(avb_key("payload")[1]).hexdigest(), BASE_APEX))
        out["resign"][RESIGN_APK] = "com.android.baseplat"
        return out

    cp.Run.base_keys = base_keys
    # the recipe planned once per model and version, a bound list read once per file version (the scans of this run
    # read the same lists hundreds of times)
    real_plans, plans_cache = cp.Run.recipe_plans, {}

    def recipe_plans(self):
        k = (self.ctx["model"], self.props.get("ro.lumen.version"), self.base is not None)
        if k not in plans_cache:
            plans_cache[k] = real_plans(self)
        return plans_cache[k]

    cp.Run.recipe_plans = recipe_plans
    real_read, read_cache = cp.read_list, {}

    def read_list(path, first, keys):
        st = os.stat(path)
        k = (path, first, keys, st.st_mtime_ns, st.st_size)
        if k not in read_cache:
            try:
                read_cache[k] = real_read(path, first, keys)
            except cp.ListError as e:
                read_cache[k] = e
        if isinstance(read_cache[k], cp.ListError):
            raise read_cache[k]
        return read_cache[k]

    cp.read_list = read_list
    reg = devices.load(ROOT)
    for code in sorted(reg):
        if devices.ota_conf(reg[code]):
            OTA[code] = reg[code]
    check(len(OTA) > 0, "the registry has models with ota_conf=yes (%d)" % len(OTA))
    for code in sorted(OTA):
        if real_pin(code) and rules_file(code) and "\nbase\t" in open(rules_file(code)).read():
            fb = fixture_base(code)
            check(os.path.getsize(fb["list"]) > 0, "this run's base image %s of %s: its key table and base list made by "
                  "the scanner (--make-keys, --make-base)" % (fb["sha"][:16], fb["pin"]))

    files_of = {}
    deep_codes = []
    for code in OTA:
        p = rules_file(code)
        check(p is not None, "%s: image/public.tsv resolves (devices/%s or a family folder)" % (code, code))
        if p:
            files_of.setdefault(p, []).append(code)
        try:
            scanner = oc.device(ROOT, code)["ota"]["scanner"]
        except oc.OtaError as e:
            scanner = str(e)
        check(scanner == "build-logic/image/check_public.py", "%s: [ota] scanner is check_public.py (%s)" % (code, scanner))
    for p, codes in sorted(files_of.items()):
        rel = os.path.relpath(p, ROOT)
        bad = validate(p)
        check(not bad, "%s is well formed (%s)" % (rel, "; ".join(bad[:3]) if bad else "%d models" % len(codes)))
        if bad:
            continue
        with open(p, encoding="utf-8") as f:
            text = f.read()
        deep, signers = DEEP in text, SIGNERS in text
        if deep:
            deep_codes += codes
        if "stock-scan\t" in text:
            table_checks(p, codes)
            stock_folder(p)
            make_checks(p)
            tree_mode(rel, p, text, codes[0])
        if not deep and not signers:
            print("note %s: no install for good and no signer rows, checked for form only" % rel)
            continue
        for code in codes if deep else codes[:1]:
            rc, errs, out = scan(code, fixture(code, p))
            check(rc == 0 and not errs, "%s passes its own rules on a made-up image (%s)" % (
                code, "; ".join(errs[:2]) if errs else out.strip().splitlines()[-1]))
        first = codes[0]
        base = fixture(first, p)
        for t in (mutants(base, first) if deep else shared_mutants(base, first)):
            name, want, files = t[:3]
            rc, errs, out = scan(first, files, stock=t[3] if len(t) > 3 else None)
            check(rc == 1 and any(want in e for e in errs),
                  "%s refused: %s (wants '%s'; got %s)" % (name, rel, want, errs[:2] if errs else rc))
        rc, errs, out = scan(first, base, magic=False)
        if deep:
            check(rc == "exit" and "erofs magic" in errs[0], "a file with no erofs magic stops the scan")
        if "\nrecipe-prop\t" in text:
            prop_safety(base, first)
        if "\nrecipe-files\t" in text:
            kind_checks(base, first)
        if "\nbase\t" in text:
            base_list_checks(first)
    reader_kinds()
    check(len(files_of) >= 1, "%d rules files serve the %d models" % (len(files_of), len(OTA)))
    check(len(deep_codes) >= 1, "%d models take the rules of the update client" % len(deep_codes))
    if deep_codes:
        public_verify(sorted(deep_codes))
        plans(sorted(deep_codes))
    print("\n%d failed" % len(FAILS) if FAILS else "\nall ok")
    return 1 if FAILS else 0


if __name__ == "__main__":
    try:
        if len(sys.argv) == 3 and sys.argv[1] == "--compose-verify":
            public_verify([sys.argv[2]])
            print("\n%d failed" % len(FAILS) if FAILS else "\nall ok")
            sys.exit(1 if FAILS else 0)
        if len(sys.argv) != 1:
            sys.exit("usage: public_rules_test.py [--compose-verify MODEL]")
        sys.exit(main())
    finally:
        subprocess.run(["rm", "-rf", TMP])
