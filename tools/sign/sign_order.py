#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""sign_order.py: sign the files that the orders of a build name. Only on the computer that has the keys.

  sign_order.py ORDER SIGNED --keys DIR [--models g0111,g0155] [--jobs N] [--apex-tools DIR] [--module-keys DIR] [--finished DIR] [--film-key FILE] [--check]

The build makes ORDER out of its unsigned images, and it puts the files of SIGNED into them. Nothing else goes over the line, in either
direction. This program needs no Gradle and no checkout: tools/sign/pack_signer.sh packs it with its tools for a computer that has a JDK,
the Android build-tools, openssl and Python 3 (JAVA_HOME and BUILD_TOOLS, without them ~/tools/jdk-21 and ~/tools/build-tools-36.0.0).

  ORDER/objects/<sha256 of the unsigned file>       every file once, however many models have it
  ORDER/<model>/order.tsv
      lumen-sign-order  1
      model, version, buildId, commit, baseSha256, reviewSha256: one line each, the name and the value
      certificate  ROLE  sha256 of the DER certificate that the signed file must have, for each key of a package that is used
      path  kind  role  sha256  size  inner
      one row for each file, sorted by path
  SIGNED/objects/<sha256 of the signed file>
  SIGNED/<model>/signed.tsv
      lumen-signed  1
      order  sha256 of order.tsv
      path  unsigned  signed  size
      one row for each row of the order, in the same order

kind is apk, apex or capex (sign the module inside, then pack it again). The role of a package is the name of its key. A module with the role
`module` keeps the public AOSP keys that it has in the base (--module-keys) and only gets the packages that inner names, PATH IN THE PAYLOAD=ROLE.
One with the role `release` gets the keys of its own name, <keys of the model>/apex. keys.tsv says for each model in which folder below --keys its keys lie,
which keys its packages may get, and what becomes of its modules: `module` keeps the AOSP keys, `release` signs each one with keys of its own, `changed` only
those that change with a package. A model without a row is refused.

The key of the film database lies with the other keys (--film-key, else DIR/tmdb_key, one line). Lumen Home gets it here, as its last entry assets/tmdb_key, if it came
without one. So no build computer has it. An order for a release is refused without it: Lumen Home would show no posters.

The keys of all orders are held to the certificates of the orders before the first signature. A payload is rebuilt with the AOSP tools of
--apex-tools, first as it is: the result must be the file system of the base byte for byte, so the tools are proven on each module. Then with
the signed packages, and each node must have the owner, mode, label, capabilities and times that it had. Refused: a file that no order names, one
that differs from its name, a package with another certificate than the AOSP one of its role, and a package with such a certificate inside a
module that the order says nothing of.

Finished files stay in --finished by key and unsigned sha256 (~/.cache/lumen/sign-order, it may be deleted at any time). What lies there is not
signed again. At the end every file of SIGNED is read again and held to its order. A private key is read by apksigner, openssl and avbtool only,
it is never copied and never printed. --check stops before the first signature.
"""
import argparse
import concurrent.futures
import hashlib
import io
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import time
import zipfile
import zlib

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
import apexlib  # noqa: E402
from key_files import Key, Refused, check_folder, need, read  # noqa: E402

WAY = "1"    # raise it when the same file and the same key shall give other bytes than before, then no finished file is taken
FACTS = ("model", "version", "buildId", "commit", "baseSha256", "reviewSha256")
COLUMNS = ("path", "kind", "role", "sha256", "size", "inner")
PLATFORM = "platform"
ROLES = (PLATFORM, "shared", "media", "networkstack", "releasekey", "sdk_sandbox", "bluetooth", "nfc")
MODULE, RELEASE, CHANGED = "module", "release", "changed"
SHA = re.compile(r"[0-9a-f]{64}")
PATH = re.compile(r"[A-Za-z0-9_@+.-]+(/[A-Za-z0-9_@+.-]+)*")
MIN_SDK = ["--min-sdk-version", "34"]
ALGORITHM = "SHA256_RSA4096"
V2, V3 = 0x7109871A, 0xF05368C0
HOME, FILM = "LumenHome.apk", "assets/tmdb_key"          # the one package that gets one more file, and that file
FILM_KEY = re.compile(rb"[A-Za-z0-9._-]{16,512}")
V1_FILE = re.compile(r"META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)")
AOSP_TOOLS = ("apexer", "mke2fs", "e2fsdroid", "resize2fs", "sefcontext_compile", "debugfs_static")
RESERVED_INODES = 10
KEYMAP = os.path.join(HERE, "keymap.json")
RULES = os.path.join(HERE, "keys.tsv")
# what apksigner verify -v --print-certs says
SCHEME_RX = re.compile(r"^Verified using (v[0-9.]+) scheme.*?: (true|false)$", re.M)
SIGNER_RX = re.compile(r"^Signer #(\d+) certificate SHA-256 digest: ([0-9a-f]{64})$", re.M)
DN_RX = re.compile(r"^Signer #(\d+) certificate DN: (.*)$", re.M)
OF_AOSP = re.compile(r"(?:^|,\s*)O=Android\s*(?:,|$)")


def log(what):
    print(time.strftime("%H:%M:%S ") + what, flush=True)


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def run(cmd, env=None):
    r = subprocess.run(cmd, capture_output=True, text=True, env=env)
    need(r.returncode == 0, "%s ended with %d:\n%s" % (os.path.basename(cmd[0]) + " " + cmd[1], r.returncode, (r.stdout + r.stderr)[-3000:]))
    return r.stdout


# ------------------------------------------------------------------ the order
def key_rules():
    """{model: (the folder of its keys below --keys, the roles that its packages may have, what becomes of its modules)}"""
    head, *rows = [line.split("\t") for line in read(RULES).decode().splitlines() if not line.startswith("#")]
    need(head == ["model", "keys", "packages", "modules"], RULES + " is no table of this form")
    out = {}
    for model, folder, packages, modules in rows:
        roles = set(packages.split(","))
        need(roles <= set(ROLES) and modules in (MODULE, RELEASE, CHANGED) and model not in out, "%s: the row of %s" % (RULES, model))
        need(folder == "." or PATH.fullmatch(folder) and ".." not in folder.split("/"), "%s: %s has its keys in %s" % (RULES, model, folder))
        out[model] = folder, roles, modules
    return out


class Row:
    """One file of an order."""

    def __init__(self, cells, where):
        need(len(cells) == len(COLUMNS), "%s: %d columns, not %d" % (where, len(cells), len(COLUMNS)))
        self.path, self.kind, self.role, self.sha, size, inner = cells
        where += ": " + self.path
        need(PATH.fullmatch(self.path) and ".." not in self.path.split("/"), where + " is no path")
        need(self.kind in ("apk", "apex", "capex"), "%s: kind %s" % (where, self.kind))
        need(self.role in (ROLES if self.kind == "apk" else (MODULE, RELEASE)), "%s: role %s for kind %s" % (where, self.role, self.kind))
        need(SHA.fullmatch(self.sha), where + " has no sha256")
        need(re.fullmatch(r"[1-9][0-9]*", size), where + " has no size")
        self.size, self.inner = int(size), {}
        for part in [] if inner == "-" else inner.split(","):
            path, _, role = part.partition("=")
            need(self.kind != "apk" and PATH.fullmatch(path) and path.endswith(".apk") and role in ROLES, "%s: inner %s" % (where, part))
            need(path not in self.inner, "%s: %s twice" % (where, path))
            self.inner[path] = role
        self.name = None if self.kind == "apk" else os.path.basename(self.path).rsplit(".", 1)[0]


class Order:
    """ORDER/<model>/order.tsv"""

    def __init__(self, folder, model):
        file = os.path.join(folder, model, "order.tsv")
        need(os.path.isdir(os.path.join(folder, model)) and os.listdir(os.path.join(folder, model)) == ["order.tsv"], "%s/%s is no folder with an order.tsv alone" % (folder, model))
        data = read(file)
        self.model, self.sha, self.facts, self.certificates, self.rows = model, sha256(data), {}, {}, []
        try:
            text = data.decode("utf-8")
        except UnicodeDecodeError:
            raise Refused(file + " is not UTF-8")
        need(text.endswith("\n") and "\r" not in text, file + " does not end with a line")
        first, *lines = [line.split("\t") for line in text[:-1].split("\n")]
        need(first == ["lumen-sign-order", "1"], file + " is no order of this form")
        while lines and lines[0] != list(COLUMNS):
            cells = lines.pop(0)
            if cells[0] == "certificate":
                need(len(cells) == 3 and SHA.fullmatch(cells[2]) and cells[1] not in self.certificates, "%s: %s" % (file, " ".join(cells)))
                self.certificates[cells[1]] = cells[2]
            else:
                need(len(cells) == 2 and cells[0] in FACTS and cells[1] and cells[0] not in self.facts, "%s: %s" % (file, " ".join(cells)))
                self.facts[cells[0]] = cells[1]
        need(lines, file + " has no table")
        need(set(self.facts) == set(FACTS), "%s says nothing of %s" % (file, ", ".join(f for f in FACTS if f not in self.facts)))
        need(self.facts["model"] == model, "%s is the order of %s" % (file, self.facts["model"]))
        self.rows = [Row(cells, file) for cells in lines[1:]]
        paths = [r.path for r in self.rows]
        need(self.rows and paths == sorted(set(paths)), file + ": the files are not sorted, or one is there twice")
        rules = key_rules()
        need(model in rules, "%s: %s has no row in %s" % (file, model, os.path.basename(RULES)))
        self.keys, self.may, own = rules[model]
        self.full = own == RELEASE
        self.roles = {r.role for r in self.rows if r.kind == "apk"} | {role for r in self.rows for role in r.inner.values()}
        need(self.roles <= self.may, "%s: %s signs with the key %s alone, not with %s" % (file, model, ", ".join(sorted(self.may)), ", ".join(sorted(self.roles - self.may))))
        for r in self.rows:
            need(r.kind == "apk" or r.role == (MODULE if own == MODULE else RELEASE), "%s: %s: role %s is not for this model" % (file, r.path, r.role))
            need(r.kind == "apk" or self.full or r.inner, "%s: %s: no package in it changes: it does not belong into an order" % (file, r.path))
        modules = {r.name for r in self.rows if r.name}
        need(self.roles <= set(self.certificates), "%s names no certificate for %s" % (file, ", ".join(sorted(self.roles - set(self.certificates)))))
        need(set(self.certificates) <= self.roles | modules, "%s names a certificate that nothing gets: %s" % (file, ", ".join(sorted(set(self.certificates) - self.roles - modules))))


def orders(folder, wanted):
    """(the orders of the wanted models, or all; the other ones). Each file of the folder must belong to an order."""
    need(os.path.isdir(os.path.join(folder, "objects")), folder + " has no objects")
    all_of_them = {m: Order(folder, m) for m in sorted(os.listdir(folder)) if m != "objects"}
    need(all_of_them, folder + " has no order")
    unknown = [m for m in wanted if m not in all_of_them]
    need(not unknown, "no order for " + ", ".join(unknown))
    strays = set(os.listdir(os.path.join(folder, "objects"))) - {r.sha for o in all_of_them.values() for r in o.rows}
    need(not strays, "%s: no order names %s" % (folder, ", ".join(sorted(strays)[:5])))
    return [[o for m, o in all_of_them.items() if (not wanted or m in wanted) == chosen] for chosen in (True, False)]


def object_is(folder, sha, size):
    file = os.path.join(folder, "objects", sha)
    need(os.path.isfile(file) and not os.path.islink(file), "%s is missing" % file)
    need(os.path.getsize(file) == size and apexlib.sha256_file(file) == sha, "%s is not the file that its name says" % file)


# ------------------------------------------------------------------ certificates and signatures
def signing_block(data):
    """{id: value} of the block with the signatures that lies before the directory of a package, {} if there is none"""
    directory = struct.unpack_from("<I", data, data.rfind(b"PK\5\6") + 16)[0]
    if data[directory - 16:directory] != b"APK Sig Block 42":
        return {}
    at, out = directory - struct.unpack_from("<Q", data, directory - 24)[0], {}
    while at < directory - 24:
        size, scheme = struct.unpack_from("<QI", data, at)
        out[scheme] = data[at + 12:at + 8 + size]
        at += 8 + size
    return out


def chunk(data, at=0):
    """(the part with its length before it, where the next one begins)"""
    size = struct.unpack_from("<I", data, at)[0]
    need(at + 4 + size <= len(data), "a signature block is cut off")
    return data[at + 4:at + 4 + size], at + 4 + size


def certificates(data):
    """{scheme: [sha256 of the certificate of each signer]} of the v2 and v3 signatures, read without apksigner"""
    out = {}
    for scheme, value in signing_block(data).items():
        if scheme in (V2, V3):
            signers, at, out[scheme] = chunk(value)[0], 0, []
            while at < len(signers):
                signer, at = chunk(signers, at)
                signed = chunk(signer)[0]
                out[scheme].append(sha256(chunk(chunk(signed, chunk(signed)[1])[0])[0]))
    return out


def entries(data):
    """What a package holds beside its signature, in the order of its directory"""
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        return [(i.filename, i.compress_type, i.CRC, i.file_size, i.compress_size, i.date_time, i.external_attr) for i in z.infolist() if not V1_FILE.fullmatch(i.filename)]


def lacks_film_key(path, file):
    """whether this is Lumen Home without the key of the film database"""
    if os.path.basename(path) != HOME:
        return False
    with zipfile.ZipFile(file) as z:
        return FILM not in z.namelist()


def film_key(file, chosen, folder):
    """The key for the packages that lack one, None if no order has such a one or a checking build does without it"""
    wants = [o for o in chosen for r in o.rows if r.kind == "apk" and lacks_film_key(r.path, os.path.join(folder, "objects", r.sha))]
    if not os.path.isfile(file):
        need(all(o.facts["version"] == "0.0.0" for o in wants), "%s: Lumen Home has no key of the film database, and there is none in %s" % (", ".join(o.model for o in wants), file))
        return None
    need(not os.stat(file).st_mode & 0o077, "%s must have the mode 600" % file)
    key = read(file).strip()
    need(FILM_KEY.fullmatch(key), "%s is no file with a key in one line" % file)
    return key if wants else None


def with_film_key(file, key, to):
    """The package file with one entry more behind all others. No byte in front of the directory changes, and none of its rows"""
    data = read(file)
    end = data.rfind(b"PK\5\6")
    count, length, directory = struct.unpack_from("<HII", data, end + 10)
    need(directory + length == end and not signing_block(data), "%s is no plain package without a signature" % file)
    packer = zlib.compressobj(9, zlib.DEFLATED, -15)
    body, name = packer.compress(key) + packer.flush(), FILM.encode()
    # version 2.0, deflated, 1 January 2009 as in every package of the build
    fact = struct.pack("<HHHHHIIIHH", 20, 0, 8, 0, (2009 - 1980) << 9 | 1 << 5 | 1, zlib.crc32(key), len(body), len(key), len(name), 0)
    entry = b"PK\3\4" + fact + name + body
    row = b"PK\1\2" + struct.pack("<H", 20) + fact + struct.pack("<HHHII", 0, 0, 0, 0, directory) + name
    with open(to, "wb") as f:
        f.write(data[:directory] + entry + data[directory:end] + row)
        f.write(struct.pack("<4sHHHHIIH", b"PK\5\6", 0, 0, count + 1, count + 1, length + len(row), directory + len(entry), 0))
    need(entries(read(to))[:-1] == entries(data) and zipfile.ZipFile(to).read(FILM) == key, "%s was not rebuilt as it was" % file)
    return to


class ModuleKey(Key):
    """The two keys of a module: the container has the certificate, the payload the key <name>.pem with its public half <name>.avbpubkey."""

    def __init__(self, folder, name, openssl, secret, work):
        super().__init__(folder, name, openssl, secret)
        self.payload, public = [os.path.join(folder, name + end) for end in (".pem", ".avbpubkey")]
        for f in (self.payload, public):
            need(os.path.isfile(f), "no key file %s" % f)
        need(not secret or not os.stat(self.payload).st_mode & 0o077, "%s must have the mode 600" % self.payload)
        made = os.path.join(work, name + ".avbpubkey")
        apexlib.run_avb(["extract_public_key", "--key", self.payload, "--output", made])
        self.public = read(public)
        need(read(made) == self.public and struct.unpack(">I", self.public[:4]) == (4096,), "%s is not the public half of %s, or no RSA key of 4096 bits" % (public, self.payload))
        self.public_pem = os.path.join(work, name + ".pubkey.pem")
        run([openssl, "pkey", "-in", self.payload, "-pubout", "-out", self.public_pem])
        # as apexlib.verify_signed_apex wants them
        self.open = {"module": name, "cert_sha256": self.sha, "avbpubkey": self.public, "pubkey_pem": self.public_pem}


class Keys:
    """The keys of one order, all of them held to its certificates."""

    def __init__(self, tools, order, a, work):
        folder = os.path.normpath(os.path.join(a.keys, order.keys))
        check_folder(folder)
        if any(r.role == RELEASE for r in order.rows):
            check_folder(os.path.join(folder, "apex"))
        self.may, self.of, self.modules = order.may, {}, {}
        for role in sorted(order.roles):
            self.of[role] = Key(folder, role, tools.openssl)
            need(self.of[role].sha == order.certificates[role], "%s: the order wants %s for %s, and %s has %s" % (order.model, order.certificates[role], role, self.of[role].pem, self.of[role].sha))
            need(self.of[role].sha not in tools.aosp, "%s: %s is a public AOSP key" % (order.model, self.of[role].pem))
        work = os.path.join(work, order.model)
        os.makedirs(work)
        for r in order.rows:
            if r.name:
                own = r.role == RELEASE
                need(own or a.module_keys, "%s: %s needs --module-keys" % (order.model, r.path))
                k = ModuleKey(os.path.join(folder, "apex") if own else a.module_keys, r.name, tools.openssl, own, work)
                need(order.certificates.get(r.name, k.sha) == k.sha, "%s: the order wants %s for %s, and %s has %s" % (order.model, order.certificates.get(r.name), r.name, k.pem, k.sha))
                self.modules[r.name] = k


class Tools:
    """The programs, with their digest: another version of one of them makes its files anew."""

    def __init__(self, a, orders):
        java, build = self.place("JAVA_HOME", "jdk-21", "bin/java"), self.place("BUILD_TOOLS", "build-tools-36.0.0", "apksigner")
        self.apksigner, self.zipalign, self.openssl = os.path.join(build, "apksigner"), os.path.join(build, "zipalign"), shutil.which("openssl")
        need(self.openssl, "there is no openssl")
        self.env = dict(os.environ, JAVA_HOME=java, PATH=os.path.join(java, "bin") + os.pathsep + os.environ.get("PATH", ""),
                        JDK_JAVA_OPTIONS="-XX:TieredStopAtLevel=1 -XX:+UseSerialGC")        # each run is short
        self.bin = os.path.join(os.path.abspath(a.apex_tools), "bin") if a.apex_tools else None
        kinds = {r.kind for o in orders for r in o.rows}
        wanted = AOSP_TOOLS if kinds & {"apex", "capex"} else ()
        lacks = [t for t in wanted if not self.bin or not os.access(os.path.join(self.bin, t), os.X_OK)]
        need(not lacks, "--apex-tools has no %s, tools/sign/pack_signer.sh packs them" % ", ".join(lacks))
        self.debugfs = os.path.join(self.bin, "debugfs_static") if wanted else None
        keymap = json.loads(read(KEYMAP))
        self.aosp = {sha: of["release"] for sha, of in keymap["test_certs"].items()}     # {an AOSP certificate: the role that replaces it}
        self.aosp_inside = keymap["apex"]["inner_apk_default"]                           # the role for the other ones, which only packages in modules have
        self.known = {}
        self.sha = sha256("".join(apexlib.sha256_file(f) for f in (os.path.join(build, "lib", "apksigner.jar"), self.zipalign)).encode())
        self.sha_apex = sha256("".join([self.sha, apexlib.AVBTOOL_SHA256] + [apexlib.sha256_file(os.path.join(self.bin, t)) for t in wanted]).encode())

    @staticmethod
    def place(variable, folder, program):
        """Where a tool lies: $variable, or the folder in ~/tools"""
        at = os.environ.get(variable) or os.path.expanduser("~/tools/" + folder)
        need(os.access(os.path.join(at, program), os.X_OK), "there is no %s in %s, %s names the place" % (program, at, variable))
        return at

    def signers_of_base(self, file, sha):
        """The same for an unsigned file of the order: one answer serves all models"""
        if sha not in self.known:
            self.known[sha] = self.signers(file)
        return self.known[sha]

    def signers(self, file, more=()):
        """({scheme: holds}, [(sha256, name) of each certificate]) as apksigner says it, None if the signature does not hold"""
        r = subprocess.run([self.apksigner, "verify", "-v", "--print-certs", *more, file], capture_output=True, text=True, env=self.env)
        need(r.returncode == 0 or "DOES NOT VERIFY" in r.stdout + r.stderr, "apksigner verify ended with %d for %s:\n%s" % (r.returncode, file, (r.stdout + r.stderr)[-3000:]))
        names = dict(DN_RX.findall(r.stdout))
        return None if r.returncode else ({s: v == "true" for s, v in SCHEME_RX.findall(r.stdout)}, [(d, names.get(n, "")) for n, d in SIGNER_RX.findall(r.stdout)])


# ------------------------------------------------------------------ signing
class Finished:
    """The files that are signed already: <folder>/<digest of all that decides their bytes>/<sha256 of the file>"""

    def __init__(self, folder):
        self.folder = folder

    def get(self, key):
        try:
            name, = os.listdir(os.path.join(self.folder, key))
        except (FileNotFoundError, ValueError):
            return None
        file = os.path.join(self.folder, key, name)
        if apexlib.sha256_file(file) == name:
            return file
        log("%s is damaged and is made anew" % file)
        shutil.rmtree(os.path.dirname(file))
        return None

    def put(self, key, file):
        os.chmod(file, 0o444)
        part = tempfile.mkdtemp(prefix=".new-", dir=self.folder)
        os.rename(file, os.path.join(part, apexlib.sha256_file(file)))
        try:
            os.rename(part, os.path.join(self.folder, key))
        except OSError:     # the same file under another path was faster
            shutil.rmtree(part)
        return self.get(key)


class Signer:
    def __init__(self, tools, finished, work, film=None):
        self.t, self.finished, self.work, self.made, self.proven, self.film = tools, finished, work, [], set(), film

    def once(self, what, make):
        """The finished file for what (all that decides its bytes), make(folder) signs it if there is none."""
        key = sha256("\n".join([WAY] + what).encode())
        file = self.finished.get(key)
        if not file:
            w = tempfile.mkdtemp(dir=self.work)
            try:
                file = self.finished.put(key, make(w))
            finally:
                shutil.rmtree(w, ignore_errors=True)
            self.made.append(key)
        return file

    # ---- a package
    def right_before(self, file, sha, what, role, inside):
        """The schemes of a package that is signed, None for one without a signature. Its certificate must be the one that this role replaces."""
        data = read(file)
        with zipfile.ZipFile(file) as z:
            if not signing_block(data) and not any(V1_FILE.fullmatch(n) for n in z.namelist()):
                return None
        said = self.t.signers_of_base(file, sha)
        need(said, what + " has a signature that does not hold")
        need(len(said[1]) == 1, "%s has %d signers" % (what, len(said[1])))
        digest, name = said[1][0]
        need(self.role_after(digest, name, inside) == role, "%s has the certificate %s (%s), which is not the one that %s replaces" % (what, digest, name, role))
        return said[0]

    def role_after(self, digest, name, inside):
        """The role that replaces an AOSP certificate, None for the certificate of somebody else"""
        return self.t.aosp.get(digest) or (self.t.aosp_inside if inside and OF_AOSP.search(name) else None)

    def package(self, file, sha, what, key, role, inside=False):
        film = [sha256(self.film)] if self.film and lacks_film_key(what, file) else []

        def make(w):
            return self.sign_package(with_film_key(file, self.film, os.path.join(w, "film.apk")) if film else file, sha, what, key, role, inside, os.path.join(w, "a.apk"))
        return self.once(["apk", sha, key.sha, self.t.sha] + film, make)

    def sign_package(self, file, sha, what, key, role, inside, to):
        """The schemes of a package stay as they are, one without a signature gets v2 and v3. The bytes in front of the signature stay too, but if a stored
        file in it does not lie on four bytes: Android would refuse that one."""
        schemes = self.right_before(file, sha, what, role, inside)
        v1, v3 = (False, True) if schemes is None else (schemes.get("v1", False), schemes.get("v3", False) or schemes.get("v3.1", False))
        if subprocess.run([self.t.zipalign, "-c", "4", file], capture_output=True).returncode:
            file, unaligned = to + ".aligned", file
            run([self.t.zipalign, "-P", "16", "-f", "4", unaligned, file])
        run([self.t.apksigner, "sign", "--key", key.pk8, "--cert", key.pem, "--alignment-preserved", "true", "--v1-signing-enabled", str(v1).lower(),
             "--v2-signing-enabled", "true", "--v3-signing-enabled", str(v3).lower(), "--v4-signing-enabled", "false"] + (MIN_SDK if schemes is None else []) + ["--out", to, file], self.t.env)
        run([self.t.zipalign, "-c", "4", to])
        said = self.t.signers(to, MIN_SDK if schemes is None else ())
        need(said and [d for d, _ in said[1]] == [key.sha], "%s: the signature does not hold, or it is not the one of %s" % (what, key.pem))
        need(schemes is None or said[0] == dict(schemes), "%s had the signatures %s and has %s" % (what, schemes, said[0]))
        need(entries(read(file)) == entries(read(to)), what + " has other files after signing")
        return to

    # ---- a module
    def module(self, row, file, keys):
        k = keys.modules[row.name]
        inner = ["%s=%s" % (p, keys.of[role].sha) for p, role in sorted(row.inner.items())]
        return self.once([row.kind, row.name, row.role, row.sha, k.sha, sha256(k.public), self.t.sha_apex] + inner, lambda w: self.sign_module(row, file, keys, k, w))

    def sign_module(self, row, file, keys, k, w):
        box = apexlib.read_apex(file)
        need(box["kind"] == row.kind, "%s is a file of the kind %s" % (row.path, box["kind"]))
        z = box["inner"]
        name = apexlib.manifest_facts(z.read(apexlib.MANIFEST))["name"]
        need(name == row.name, "%s is the module %s" % (row.path, name))
        said = self.t.signers_of_base(file, row.sha)
        need(said, row.path + " has a container whose signature does not hold")
        if row.role == MODULE:
            need([d for d, _ in said[1]] == [k.sha] and z.read(apexlib.PUBKEY) == k.public, "%s has other keys than %s in --module-keys" % (row.path, row.name))
        before = os.path.join(w, "before.img")
        with open(before, "wb") as f:
            f.write(z.read(apexlib.PAYLOAD))
        was = apexlib.avb_info(before)
        need(was["algorithm"] == ALGORITHM and was["salt"] == sha256(z.read(apexlib.MANIFEST)), "%s has no payload as apexer makes it" % row.path)
        system = read(before)[:was["original_image_size"]]
        if row.inner:
            system = self.payload(row, before, system, z, keys, w)
        signed = os.path.join(w, "signed.apex")
        self.container(row, z, {apexlib.PAYLOAD: read(self.footer(row, system, was, k, w)), apexlib.PUBKEY: k.public}, k, signed)
        if row.kind == "capex":
            signed = self.compress(row, box["outer"], was["root_digest"], signed, k, w)
        errors = apexlib.verify_signed_apex(signed, row.path, k.open, lambda p: (self.t.signers(p) or (None, None))[1], self.t.debugfs, w, ALGORITHM)
        need(not errors, "\n".join(errors))
        return signed

    def payload(self, row, before, system, z, keys, w):
        """The file system of the module with the signed packages. Everything else in it stays as it is."""
        tree = os.path.join(w, "tree")
        files = apexlib.rdump(self.t.debugfs, before, tree)
        gone = [p for p in row.inner if "/" + p not in files]
        need(not gone, "%s has no %s" % (row.path, ", ".join(gone)))
        nodes_before, signed = self.nodes(before, tree, w), {}
        for path in sorted(p[1:] for p in files if p.endswith(".apk")):
            what, here = row.path + "!" + path, os.path.join(tree, path)
            if path in row.inner:
                role = row.inner[path]
                signed[path] = self.package(here, files["/" + path], what, keys.of[role], role, True)
            else:
                said = self.t.signers_of_base(here, files["/" + path])
                need(said, what + " has a signature that does not hold")
                roles = {self.role_after(d, n, True) for d, n in said[1]}
                need(not roles & keys.may, "%s has an AOSP certificate that has to go, and the order does not name it" % what)
        for part in (apexlib.MANIFEST, "apex_build_info.pb"):
            need(part in z.namelist(), "%s has no %s" % (row.path, part))
            with open(os.path.join(w, part), "wb") as f:
                f.write(z.read(part))
        own = os.path.join(tree, "apex_manifest.json")      # apexer puts the manifests in itself
        if os.path.exists(own):
            os.rename(own, os.path.join(w, "apex_manifest.json"))
        os.unlink(os.path.join(tree, apexlib.MANIFEST))
        shutil.rmtree(os.path.join(tree, "lost+found"), ignore_errors=True)
        if row.sha not in self.proven:
            again = self.rebuild(tree, os.path.join(w, "again.img"), w)
            need(read(again) == system, "%s: the tools of --apex-tools do not make the payload that the base has" % row.path)
            self.proven.add(row.sha)
        for path, file in signed.items():
            shutil.copyfile(file, os.path.join(tree, path))
        after = self.rebuild(tree, os.path.join(w, "after.img"), w)
        files_after = apexlib.rdump(self.t.debugfs, after, os.path.join(w, "after"))
        self.compare(row, nodes_before, self.nodes(after, os.path.join(w, "after"), w), files, files_after, {"/" + p: apexlib.sha256_file(f) for p, f in signed.items()})
        need(self.frame(system) == self.frame(read(after)), row.path + ": the file system has another head")
        return read(after)

    def rebuild(self, tree, to, w):
        own = os.path.join(w, "apex_manifest.json")
        run([os.path.join(self.t.bin, "apexer"), "--force", "--unsigned_payload_only", "--do_not_check_keyname", "--apexer_tool_path", self.t.bin,
             "--manifest", os.path.join(w, apexlib.MANIFEST), "--build_info", os.path.join(w, "apex_build_info.pb")]
            + (["--manifest_json", own] if os.path.exists(own) else []) + [tree, to], dict(os.environ, TMPDIR=w, PATH=self.t.bin + os.pathsep + os.environ.get("PATH", "")))
        return to

    def nodes(self, img, tree, w):
        """{path: all that debugfs says of a node, but for the places on the disk}. tree is what debugfs took out of the image."""
        paths = ["/"] + ["/" + os.path.relpath(os.path.join(d, n), tree) for d, folders, files in os.walk(tree) for n in folders + files]
        with open(img, "rb") as f:
            head = f.read(2048)[1024:]
        used = struct.unpack_from("<I", head, 0)[0] - struct.unpack_from("<I", head, 16)[0]
        need(used == RESERVED_INODES + len(paths) - 1, "%s has %d nodes, and debugfs shows %d" % (img, used - RESERVED_INODES + 1, len(paths)))     # the root is a reserved one
        ask = os.path.join(w, "ask")
        with open(ask, "w") as f:
            f.writelines('stat "%s"\n' % p for p in paths)
        out, node = {}, None
        for line in run([self.t.debugfs, "-f", ask, img]).split("\n"):
            m = re.fullmatch(r'debugfs: stat "(.*)"', line)
            if m:
                node = out[m.group(1)] = []
            elif re.match(r"(EXTENTS|BLOCKS):", line):
                node = None
            elif node is not None:
                node.append(re.sub(r"(Inode|File ACL|Blockcount): \d+", "", line).strip())
        need(set(out) == set(paths) and all(len(v) > 8 for v in out.values()), img + ": debugfs does not tell the nodes")
        return out

    @staticmethod
    def frame(system):
        """The head of the file system without the sizes: features, UUID, times, owner of the reserve, hash seed"""
        head = system[1024:2048]
        return head[44:200], head[236:268]

    @staticmethod
    def compare(row, before, after, files_before, files_after, signed):
        need(set(before) == set(after) and set(files_before) == set(files_after), "%s: other paths: %s" % (row.path, ", ".join(sorted(set(before) ^ set(after))[:5])))
        for path in before:
            a, b = before[path], after[path]
            if path in signed:
                a, b = [[re.sub(r"Size: \d+$", "", line) for line in v] for v in (a, b)]
                need(files_after[path] == signed[path], "%s!%s is not the signed package" % (row.path, path))
            else:
                need(files_before.get(path) == files_after.get(path), "%s!%s has another content" % (row.path, path))
            need(a == b, "%s!%s was %s and is %s" % (row.path, path, " ".join(a), " ".join(b)))

    def footer(self, row, system, was, k, w):
        """The hash tree and the signature behind the file system, with the algorithm, salt and properties that the base has"""
        img = os.path.join(w, "payload.img")
        with open(img, "wb") as f:
            f.write(system)
        apexlib.run_avb(["add_hashtree_footer", "--do_not_generate_fec", "--algorithm", was["algorithm"], "--hash_algorithm", was["hash_algorithm"], "--key", k.payload,
                         "--prop", "apex.key:" + was["props"].get("apex.key", row.name), "--salt", was["salt"], "--image", img]
                        + (["--no_hashtree"] if was["no_hashtree"] else []) + (["--rollback_index", str(was["rollback_index"])] if was["rollback_index"] else []))
        now = apexlib.avb_info(img)
        size = -(-(now["vbmeta_offset"] + now["vbmeta_size"]) // apexlib.BLOCK) * apexlib.BLOCK + apexlib.BLOCK
        apexlib.run_avb(["resize_image", "--image", img, "--partition_size", str(size)])        # as apexer
        now = apexlib.avb_info(img)
        for f in ("salt", "hash_algorithm", "algorithm", "no_hashtree", "props", "flags", "rollback_index", "partition_name"):
            need(now[f] == was[f], "%s: %s of the payload was %s and is %s" % (row.path, f, was[f], now[f]))
        need(now["original_image_size"] == len(system) and read(img)[:len(system)] == system, row.path + ": signing changed the file system")
        need(row.inner or now["root_digest"] == was["root_digest"], row.path + ": an untouched payload has another root digest")
        return img

    def container(self, row, was, new, k, to):
        """The container was with the new entries. The other ones, their order and their dates stay."""
        apexlib.rebuild_zip(was, to + ".unsigned", new)
        apexlib.sign_container(to + ".unsigned", to, k.pk8, k.pem, self.t.zipalign, self.t.apksigner, self.t.env)
        with zipfile.ZipFile(to) as now:
            need(apexlib.same_entries(was, now, set(new)), row.path + ": the container has other files than before")

    def compress(self, row, was, old, signed, k, w):
        """The signed module as a compressed one, as in the base. Its manifest names the root digest of the payload in it, once."""
        img, to, manifest = os.path.join(w, "payload.img"), os.path.join(w, "signed.capex"), was.read(apexlib.MANIFEST)
        need(manifest.count(old.encode()) == 1 and apexlib.manifest_facts(manifest)["capex_digest"] == old, row.path + ": the compressed module does not name the payload in it")
        manifest = manifest.replace(old.encode(), apexlib.avb_info(img)["root_digest"].encode())
        self.container(row, was, {apexlib.ORIGINAL: read(signed), apexlib.PUBKEY: k.public, apexlib.MANIFEST: manifest}, k, to)
        return to


# ------------------------------------------------------------------ the way back
def signed_table(order, results):
    return "".join("\t".join(line) + "\n" for line in [["lumen-signed", "1"], ["order", order.sha], ["path", "unsigned", "signed", "size"]]
                   + [[r.path, r.sha, os.path.basename(results[r]), str(os.path.getsize(results[r]))] for r in order.rows])


def write(folder, order, results):
    for file in {results[r] for r in order.rows}:
        to = os.path.join(folder, "objects", os.path.basename(file))
        if not os.path.exists(to):
            try:
                os.link(file, to)
            except OSError:     # another disk
                shutil.copyfile(file, to + ".part")
                os.replace(to + ".part", to)
    os.makedirs(os.path.join(folder, order.model), exist_ok=True)
    table = os.path.join(folder, order.model, "signed.tsv")
    with open(table + ".part", "w", encoding="utf-8") as f:
        f.write(signed_table(order, results))
    os.replace(table + ".part", table)


def returned(folder, order):
    """The rows of a signed.tsv, held to its order: {path: (signed, size)}"""
    file = os.path.join(folder, order.model, "signed.tsv")
    lines = [line.split("\t") for line in read(file).decode("utf-8").split("\n")]
    need(lines[:3] == [["lumen-signed", "1"], ["order", order.sha], ["path", "unsigned", "signed", "size"]] and lines[-1] == [""], file + " is not the answer to this order")
    rows = lines[3:-1]
    need([(c[0], c[1]) for c in rows] == [(r.path, r.sha) for r in order.rows], file + " has other rows than the order")
    return {c[0]: (c[2], int(c[3])) for c in rows}


def check_pair(order_folder, signed_folder, row, signed, size, certificate, key):
    """One signed file as it lies there, against the unsigned one and the certificate of the order. None of the programs that signed it has a part in it."""
    object_is(signed_folder, signed, size)
    need(signed != row.sha, row.path + " is not signed")
    before, after = [read(os.path.join(f, "objects", sha)) for f, sha in ((order_folder, row.sha), (signed_folder, signed))]
    found = certificates(after)
    need(V2 in found and all(v == [certificate] for v in found.values()), "%s has the certificates %s, not %s" % (row.path, sorted(set(sum(found.values(), []))), certificate))
    if row.kind == "apk":
        was, now = entries(before), entries(after)
        if os.path.basename(row.path) == HOME and now and now[-1][0] == FILM and FILM not in [e[0] for e in was]:
            now.pop()
        need(was == now, row.path + " has other files than the unsigned one")
        return
    a, b = apexlib.read_apex(before), apexlib.read_apex(after)
    need(b["kind"] == row.kind and all(v == [certificate] for v in certificates(b["apex"]).values()), row.path + " holds a module with another certificate")
    need(b["inner"].read(apexlib.PUBKEY) == key.public, row.path + " has another payload key")
    names = [[(n, t, c, s) for n, t, c, s, _ in apexlib.entries_except(x["inner"], {apexlib.PAYLOAD, apexlib.PUBKEY})] for x in (a, b)]
    need(names[0] == names[1], row.path + " has other files beside its payload")


def there_already(folder, chosen, others):
    """The files that SIGNED has for models which are not signed now. SIGNED may be new, or have the answers to the orders of this ORDER."""
    os.makedirs(os.path.join(folder, "objects"), exist_ok=True)
    models = set(os.listdir(folder)) - {"objects"} - {o.model for o in chosen}
    strays = models - {o.model for o in others}
    strays |= {n for n in os.listdir(os.path.join(folder, "objects")) if not SHA.fullmatch(n.removesuffix(".part"))}
    need(not strays, "%s has something else: %s" % (folder, ", ".join(sorted(strays)[:5])))
    return {signed for o in others if o.model in models for signed, _ in returned(folder, o).values()}


def all_of(pool, what):
    """The results of all calls [(function, arguments...)]. The first refusal ends the rest."""
    futures = [pool.submit(*call) for call in what]
    try:
        for f in concurrent.futures.as_completed(futures):
            f.result()
    except BaseException:
        pool.shutdown(wait=True, cancel_futures=True)
        raise
    return [f.result() for f in futures]


def sign_all(a, chosen, others, pool, work):
    for o in chosen:
        log("%s %s, build %s of %s: %d files, %d of them modules" % (o.model, o.facts["version"], o.facts["buildId"], o.facts["commit"][:9], len(o.rows), sum(r.kind != "apk" for r in o.rows)))
    tools = Tools(a, chosen)
    keys = dict(zip(chosen, all_of(pool, [(Keys, tools, o, a, work) for o in chosen])))
    all_of(pool, [(object_is, a.order, sha, size) for sha, size in sorted({(r.sha, r.size) for o in chosen for r in o.rows})])
    film = film_key(a.film_key or os.path.join(a.keys, "tmdb_key"), chosen, a.order)
    log("the keys are those of the orders, and the %d files are those that they name%s" % (len({r.sha for o in chosen for r in o.rows}), ". Lumen Home gets the key of the film database" if film else ""))
    if a.check:
        return
    named = there_already(a.signed, chosen, others)
    signer = Signer(tools, Finished(a.finished), work, film)

    def one(o, r):
        file = os.path.join(a.order, "objects", r.sha)
        return signer.package(file, r.sha, r.path, keys[o].of[r.role], r.role) if r.kind == "apk" else signer.module(r, file, keys[o])

    rows = sorted(((o, r) for o in chosen for r in o.rows), key=lambda x: (x[1].kind == "apk", -x[1].size))      # the long ones first
    results = dict(zip([r for _, r in rows], all_of(pool, [(one, o, r) for o, r in rows])))
    log("%d files signed now, packages inside of modules counted too, the others were finished" % len(set(signer.made)))
    for o in chosen:
        write(a.signed, o, results)
    checks = []
    for o in chosen:
        for r, (signed, size) in zip(o.rows, returned(a.signed, o).values()):
            key = keys[o].of[r.role] if r.kind == "apk" else keys[o].modules[r.name]
            named.add(signed)
            checks.append((check_pair, a.order, a.signed, r, signed, size, o.certificates.get(r.role, key.sha), key))
    all_of(pool, checks)
    for old in set(os.listdir(os.path.join(a.signed, "objects"))) - named:       # of an order before this one
        os.unlink(os.path.join(a.signed, "objects", old))
    log("checked: %d files for %d models, %d MB in %s" % (len(checks), len(chosen), sum(os.path.getsize(os.path.join(a.signed, "objects", n)) for n in named) >> 20, a.signed))


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("order")
    ap.add_argument("signed")
    ap.add_argument("--keys", required=True)
    ap.add_argument("--models", default="", help="with commas, without it all of ORDER")
    ap.add_argument("--jobs", type=int, default=os.cpu_count())
    for name, folder in (("--apex-tools", "apex-tools"), ("--module-keys", "module-keys")):     # where pack_signer.sh puts them
        folder = os.path.join(ROOT, folder)
        ap.add_argument(name, default=folder if os.path.isdir(folder) else None)
    ap.add_argument("--finished", default=os.path.expanduser("~/.cache/lumen/sign-order"))
    ap.add_argument("--film-key")
    ap.add_argument("--check", action="store_true")
    a = ap.parse_args(argv)
    a.keys = os.path.abspath(os.path.expanduser(a.keys))
    a.finished = os.path.abspath(a.finished)
    os.makedirs(a.finished, exist_ok=True)
    work = tempfile.mkdtemp(prefix=".work-", dir=a.finished)
    try:
        check_folder(a.keys)
        with concurrent.futures.ThreadPoolExecutor(a.jobs) as pool:
            sign_all(a, *orders(a.order, [m for m in a.models.split(",") if m]), pool, work)
    except (Refused, apexlib.ApexError, zipfile.BadZipFile, struct.error, OSError) as e:
        print("sign_order: %s" % (e if isinstance(e, (Refused, apexlib.ApexError)) else "%s: %s" % (type(e).__name__, e)), file=sys.stderr)
        return 1
    finally:
        shutil.rmtree(work, ignore_errors=True)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
