#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""installer_catalog.py: the signed catalog of Lumen Installer (apps/installer, 1.0.3 and later).

A projector can take Lumen OS from the app when, and only when, this catalog lists a build for its model code. The
catalog is made from what is really published: the device descriptors say where a model's builds are and which
certificates sign them, the GitHub releases of Project-Lumen-OS/lumen-os say which builds exist. Nothing else.

  inputs   devices/<codename>/catalog.conf      tag (release tag, {version}), tags_before (the tags of releases
                                                published under an older slug: still this model's builds),
                                                image (file name, {version} optional),
                                                certs (when installer.conf has none), stable_manifest / beta_manifest
                                                (the update channel the updater reads: must name the same build),
                                                the way back (restore_file, restore_files, restore_stock: below)
                                                app_update = FILE LUMEN... (Lumen Installer 1.0.6: an app of an
                                                installed Lumen OS it updates on those Lumen OS versions, FILE with
                                                {version} once, an .apk asset of a release of this tag)
           devices/<codename>/device.conf       name, models, platform, hardware (board), vendor_firmware, slots
           devices/<codename>/installer.conf    via installer_index.py: the stock rows of each model (which stock
                                                versions, install from the trial per version), product, config check,
                                                refused versions with their texts, certificates
           the releases                         per channel (a pre-release is beta, a release is stable) the newest
                                                version whose release has the image, SHA256SUMS and SHA256SUMS.sig;
                                                the signature must verify with the model's certificates, the image
                                                must be listed once; a beta older than the stable build is left out
  rules    a model is listed only with at least one build; a build is 'trial' (the app starts it as a trial) on an
           A/B projector (/metadata and gsid), 'computer' on a single-slot one (the guide's computer installer);
           'install' = the image carries the installer that installs from the trial (erofs lookup of its two files
           over HTTP ranges, cached by sha256), and the release is not one of Lumen OS Live alone (its image has a name of
           images_before); a model that has only such releases gets no stock version with install; the build's stock list is the model's stock versions, narrowed to the
           channel manifest's when it names this build; a channel manifest that names another version stops the
           build (the updater and the app must offer the same build); 'clears_leftovers' = the build installs
           from the trial and is at least the version of catalog.conf leftovers_cleared_from (its in-trial installer
           clears what a finished XGIMI update left in super, so the app may say so). An app_update row comes from
           the newest release of the tag that carries FILE: its package and version code read from the APK, which must
           be signed with the model's platform certificate (devices/<codename>/certs/platform.x509.pem, the key of the
           installed app it replaces); no release carries it = no row
  trial    a trial starts from the newest beta: Lumen Installer 1.0.3 to 1.0.5 start the stable build unless the user
           picks Beta, so a stable trial build keeps only the stock versions no beta trial build of the model takes
           and is left out when none is left (the app then reads the beta without a choice). Every trial build that
           stays must carry the reader that gives a trial the projector's own vendor files (release/ota/image/
           lumen_blobs.sh with its blobs.conf, or the X50 family's older blobs_stock_dsu.sh: sound path, codecs, secure
           video): erofs lookup over HTTP ranges, cached by sha256 in readers.json next to the --cache file. A trial
           build without it, or an image that cannot be read, stops the build
  models   a trial build is offered to a model only when its image is for that model: ro.lumen.models of its build.prop
           files (the blobs reader of a trial refuses every other model), cached by sha256 in models.json. A model the
           registry lists before its first image so gets no row from an older image. An image that names no model
           (built before the prop, 2026-11-14) or whose props cannot be read keeps exactly the rows the published
           catalog gives it (--live DIR, or the FILE of check: same model, same image and sha256) and never becomes a
           new row; with no published catalog to compare such a build is left out

  dlp      a model whose registry entry has dlp_controller (a published fact, tools/devices/dlp_parts.py) gets
           "dlp_controller": the part the card Firmware versions of Lumen Installer 1.0.14 shows; the app itself
           knows no model, older versions ignore the key

  restore  the way back to the XGIMI system (Settings > About > Back to the XGIMI system, apps/core/lumen-about):
           restore_file = the file name the XGIMI recovery USB stick needs (NAME [CODE:NAME ...]: the first for every
           model, CODE:NAME for a model XGIMI builds on its own line under its own name, e.g. a Play 6 Speed Edition
           G0080 XN03C01 beside the Play 6 G0058 XN03C), restore_files = the official XGIMI files
           (VERSION:SIZE:URL, on XGIMI's firmware server under one of those names), restore_stock = per model the stock versions
           and the official version each goes back with (MODEL:STOCK>VERSION,STOCK>VERSION, the guide's Back to stock
           table). A model of restore_stock gets "restore": {"file", "files": [{"stock", "version", "size", "url"}]}.
           Never an older file: the stick may refuse a file older than the projector's firmware (XGIMI's anti-rollback
           compares build times). A stock goes back with its own version, or with a newer official one only when its
           own has no file. The address must name its version and build time (..._6.15.62_20260325-154151/), and a
           higher version of the same name must be built later, else the version number says nothing about what the stick takes.
           A model gets only the files of its own stick name.

  live     Lumen Installer 1.0.15 (catalog-v3.json) knows no model and no maker: every row says how to recognise its
           projector and how to work with its stock system, from its vendor's vendors/<vendor>/live.conf (maker,
           model_props, stock_prop, root, product_prop, config_file): "match" (one rule set per model property, the
           property equal to the model code), "maker", "stock_prop", "root" (a stock init service that runs a command
           property as root, or the stock adb), "product_prop", "config_file" (a row with config_check);
           catalog.conf note.<lang> = TEXT gives the row a "note" the app shows with the model (a first test build:
           what it cannot do yet). The catalog's "makers" (every live.conf) name a projector no row matches yet

  files    three files from one build, one serial: catalog.json for Lumen Installer 1.0.3, which refuses that WHOLE
           file for a model code other than a G and four digits, so it holds the G rows only; catalog-v2.json for 1.0.4
           to 1.0.14, which refuse it for a code other than a capital letter and four digits or a stock version without
           its v; catalog-v3.json for 1.0.15 and later, every row with its live keys (a capital letter and 3 to 11
           capitals or digits). The older apps have one stock system in code (LEGACY): a row goes into their files
           (without the live keys) only when its live keys say exactly that (needs())
           Each file has its own serial: the app keeps and compares a copy of the file it reads only, so --live checks
           each file against its own live copy

    installer_catalog.py build [--serial N] [--out-dir DIR] [--out FILE] [--out-v2 FILE] [--out-v3 FILE] [--live DIR]
                               [--from DIR] [--record DIR] [--cache FILE]
        --out-dir DIR   DIR/catalog.json, DIR/catalog-v2.json and DIR/catalog-v3.json; --out FILE = catalog.json only
                        (also the default on stdout), --out-v2 FILE = catalog-v2.json only, --out-v3 FILE =
                        catalog-v3.json only; --live DIR holds the live files (the index release): per file the serial
                        may not go back, changed rows need a newer one, the changed models are printed
    installer_catalog.py check FILE [--v2|--v3] [--from DIR]   FILE says the same as a fresh build (the serial aside)
    installer_catalog.py sign FILE --key PK8        FILE.sig (RSA PKCS#1 v1.5 SHA-256, the list key)
    installer_catalog.py verify FILE SIG CERT [--v2|--v3]   the signature and the strict format
    installer_catalog.py show FILE                  one line per model and build
--v2 / --v3 (or the file name catalog-v2.json / catalog-v3.json) reads FILE with the rules of that file.
--from DIR reads a recorded snapshot (releases.json, files/<tag>/<name>, handover.json, readers.json, models.json) instead of
the network, --record DIR writes one. GH_TOKEN, when set, is sent to the GitHub API only.
"""
import hashlib
import json
import os
import re
import struct
import subprocess
import sys
import tempfile
import time
import urllib.request
import zipfile
from pathlib import Path

G = Path(os.path.abspath(__file__)).parents[2]
sys.path.insert(0, str(G / "tools" / "devices"))
sys.path.insert(0, str(G / "tools" / "lumen"))
import apkinfo  # noqa: E402
import devices as registry  # noqa: E402
import installer_index  # noqa: E402

KIND = "lumen-installer-catalog"
REPO = "Project-Lumen-OS/lumen-os"
RELEASES = "https://github.com/%s/releases" % REPO
GUIDE = "https://github.com/%s/blob/main/docs/install/en.md" % REPO
# the report addresses of the stock system info (Lumen Installer "Send info"), one per line: the place of
# ro.lumen.report.url on the XGIMI system. No file or no line: no "reports" key, the app sends to its default (our
# server). A new list names only Lumen servers (ours_report_url: https, lumen-os.net or a name under it made of valid
# DNS labels, no port but 443, no user part, the path /lumen/v1/report); a published catalog of before may hold another
# address (REPORT_RE, `verify` reads it; the app takes only Lumen names from it). A catalog this script builds carries
# only addresses ours_report_url takes (strict(..., ours=True)).
REPORTS_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "installer_reports.txt")
REPORT_RE = re.compile(r"^https://[A-Za-z0-9.-]{1,200}(:[0-9]{2,5})?/lumen/v1/report$")
# one DNS label: 1 to 63 of a-z 0-9 and hyphen, never a hyphen first or last
DNS_LABEL = r"[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"
OURS_RE = re.compile(r"\Ahttps://(?:%s\.)*lumen-os\.net(?::443)?/lumen/v1/report\Z" % DNS_LABEL)


def ours_report_url(u):
    """a report address of ours: the whole text is https://, lumen-os.net or a chain of valid DNS labels under it (the
    name at most 253 characters), port absent or 443, no user part, no query or fragment, the path /lumen/v1/report"""
    if not isinstance(u, str) or not u.isascii() or OURS_RE.fullmatch(u) is None:
        return False
    host = u[len("https://"):].split("/", 1)[0].split(":", 1)[0]
    return len(host) <= 253


def report_urls(path=None):
    """the addresses of REPORTS_FILE in order (comments and blank lines skipped), each checked"""
    path = REPORTS_FILE if path is None else path
    if not os.path.isfile(path):
        return []
    out = []
    with open(path) as f:
        for line in f:
            u = line.split("#", 1)[0].strip()
            if not u:
                continue
            if not REPORT_RE.match(u) or not ours_report_url(u) or u in out:
                die("%s: bad or repeated address, or not a name under lumen-os.net: %r" % (path, u))
            out.append(u)
    if len(out) > 4:
        die("%s: at most 4 addresses" % path)
    return out
API = "https://api.github.com/repos/%s/releases?per_page=100&page=%d"
VERSION = r"[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}(?:-(?:beta|rc)[0-9]{1,2})?"
CONF_KEYS = {"tag", "tags_before", "image", "images_before", "certs", "stable_manifest", "beta_manifest", "leftovers_cleared_from", "restore_file",
             "restore_files", "restore_stock", "app_update"}
# catalog.conf note.<lang> = TEXT (Catalog.java LANG, a text of at most 400 characters, English needed)
NOTE_KEY = r"note\.([a-z]{2}(?:-r[A-Z]{2})?)"
RESTORE_KEYS = ("restore_file", "restore_files", "restore_stock")
STICK = r"XGIMI_[A-Z0-9_]{1,48}\.bin"
XGIMI_FIRMWARE = "https://product-library.static.xgimi.com/firmware/"
STOCK = r"[vV][0-9]{1,4}(?:\.[0-9]{1,4}){1,4}"
MAX_STOCK_FILE = 8 << 30
HANDOVER = ("/system/priv-app/LumenDsuInstall/LumenDsuInstall.apk", "/system/etc/init/lumen_dsu_install.rc")
# image paths of the reader that gives a trial the projector's own vendor files (newest first): the shared one
# (release/ota/image/lumen_blobs.sh with its model settings), the X50 family's before it
STOCK_READERS = (
    ("system/etc/lumen/blobs.conf", "shared reader"),
    ("system/etc/lumen/blobs_stock_dsu.sh", "x50 reader"),
)
# the same readers under the folder of the images published before the round 2 names (the catalog still offers them)
LEGACY_ETC = "system/etc/" + "z9" + "x/"
STOCK_READERS += tuple((LEGACY_ETC + path.rsplit("/", 1)[1], how) for path, how in STOCK_READERS)
READERS = "readers.json"
# the build.prop files of an image in the order init reads them: the last ro.lumen.models wins (the HB writes it into
# the product one), the model codes the image is for (the blobs reader and every Lumen model check read the same prop)
PROP_FILES = ("system/build.prop", "system/system_ext/etc/build.prop", "system/product/etc/build.prop")
MODELS_PROP = "ro.lumen.models"
MODELS = "models.json"
# erofs compressed files (fs/erofs/erofs_fs.h): logical cluster types and the one advise bit read here
Z_PLAIN, Z_HEAD, Z_NONHEAD = 0, 1, 2
Z_COMPACTED_2B = 0x0001
MAX_IMAGE = 4 << 30
MAX_APK = 64 << 20
PKG = r"[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*){1,7}"
BS = 4096
# file version -> its name on the index release and the model codes it may carry (1.0.3 refuses all of catalog.json
# for any other code, 1.0.4 to 1.0.14 all of catalog-v2.json: Catalog.java CODE)
FILES = {1: "catalog.json", 2: "catalog-v2.json", 3: "catalog-v3.json"}
CODES = {1: r"G[0-9]{4}", 2: r"[A-Z][0-9]{4}", 3: r"[A-Z][A-Z0-9]{3,11}"}
# the stock versions each file may carry: XGIMI's with their v before catalog-v3.json, any maker's (1.1.52.6) in it
STOCKS = {1: r"[vV][0-9]{1,4}(\.[0-9]{1,4}){1,4}", 2: r"[vV][0-9]{1,4}(\.[0-9]{1,4}){1,4}",
          3: r"[vV]?[0-9]{1,4}(\.[0-9]{1,4}){1,4}"}
# what Lumen Installer 1.0.3 to 1.0.14 do in their code for every row (they read no live key): the facts of
# vendors/xgimi/live.conf (installer_catalog_test.py proves they are equal). A row whose live keys say exactly this goes
# into catalog.json and catalog-v2.json too, without the keys (needs())
LEGACY = {"maker": "XGIMI", "model_props": "ro.boot.xgimi.modelname ro.xgimi.modelname",
          "stock_prop": "ro.vendor.build.version.incremental", "root": "service", "root.cmd_prop": "vendor.xgimi.system.debug.cmd",
          "root.service": "debugserver", "root.trigger_prop": "vendor.xgimi.system.debugserver",
          "product_prop": "ro.vendor.xgimi.product.name", "config_file": "/mnt/vendor/xgimiconfig/{code}/system.ini"}
LIVE_KEYS = ("match", "maker", "stock_prop", "root", "product_prop", "config_file", "note")
ROUTES = ("service", "adb")
STOCK_PROP = "ro.vendor.build.version.incremental"
PROP = r"[a-z][a-z0-9_]*(\.[a-z0-9_]+){1,8}"
VALUE = r"[A-Za-z0-9._:/+-]{1,91}"
SERVICE = r"[a-z0-9_.-]{1,40}"


def die(msg):
    print("installer_catalog: " + msg, file=sys.stderr)
    sys.exit(2)


def note(msg):
    print("installer_catalog: " + msg, file=sys.stderr)


def version_key(v):
    m = re.fullmatch(r"([0-9]+)\.([0-9]+)\.([0-9]+)(?:-(beta|rc)([0-9]+))?", v)
    if not m:
        raise ValueError(v)
    stage = {"beta": 0, "rc": 1, None: 2}[m.group(4)]
    return int(m.group(1)), int(m.group(2)), int(m.group(3)), stage, int(m.group(5) or 0)


# ------------------------------------------------------------------------------------------------ network
class Net:
    """GitHub over HTTPS, or a recorded snapshot (--from); --record keeps what was read."""

    def __init__(self, src=None, record=None, cache=None):
        self.src = Path(src) if src else None
        self.record = Path(record) if record else None
        self.cache = Path(cache) if cache else (Path(src) / "handover.json" if src else
                                                 Path.home() / ".cache" / "lumen-catalog" / "handover.json")
        self.handover = json.loads(self.cache.read_text()) if self.cache.is_file() else {}
        self.kept = {}
        self.rcache = self.cache.with_name(READERS)
        self.readers = json.loads(self.rcache.read_text()) if self.rcache.is_file() else {}
        self.rkept = {}
        self.mcache = self.cache.with_name(MODELS)
        self.mlist = json.loads(self.mcache.read_text()) if self.mcache.is_file() else {}
        self.mkept = {}

    def _open(self, url, headers=None):
        req = urllib.request.Request(url, headers=dict(headers or {}, **{"User-Agent": "lumen-catalog"}))
        for i in range(4):
            try:
                return urllib.request.urlopen(req, timeout=60)
            except OSError as e:
                if i == 3 or getattr(e, "code", 500) in (403, 404):
                    raise
                time.sleep(2 * (i + 1))

    def releases(self):
        if self.src:
            return json.loads((self.src / "releases.json").read_text())
        out, page = [], 1
        tok = os.environ.get("GH_TOKEN", "")
        while True:
            h = {"Accept": "application/vnd.github+json"}
            if tok:
                h["Authorization"] = "Bearer " + tok
            with self._open(API % (REPO, page), h) as r:
                got = json.loads(r.read())
            for x in got:
                out.append({"tag_name": x["tag_name"], "prerelease": x["prerelease"], "draft": x["draft"],
                            "assets": [{"name": a["name"], "size": a["size"]} for a in x["assets"]]})
            if len(got) < 100:
                break
            page += 1
        out.sort(key=lambda x: x["tag_name"])
        if self.record:
            self.record.mkdir(parents=True, exist_ok=True)
            (self.record / "releases.json").write_text(json.dumps(out, indent=1) + "\n")
        return out

    def file(self, tag, name, limit=1 << 20):
        if self.src:
            p = self.src / "files" / tag / name
            return p.read_bytes() if p.is_file() else None
        try:
            with self._open("https://github.com/%s/releases/download/%s/%s" % (REPO, tag, name)) as r:
                b = r.read(limit + 1)
        except OSError as e:
            if getattr(e, "code", 0) == 404:
                return None
            raise
        if len(b) > limit:
            die("%s/%s is larger than %d bytes" % (tag, name, limit))
        if self.record:
            p = self.record / "files" / tag / name
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_bytes(b)
        return b

    def install(self, tag, name, sha):
        """1 the image carries the installer that installs from the trial, 0 it does not, -1 cannot tell"""
        if sha not in self.handover:
            if self.src:
                die("no recorded install-from-trial lookup for %s/%s (%s)" % (tag, name, sha))
            url = "https://github.com/%s/releases/download/%s/%s" % (REPO, tag, name)
            self.handover[sha] = handover(lambda off, n: self._range(url, off, n))
            self.cache.parent.mkdir(parents=True, exist_ok=True)
            self.cache.write_text(json.dumps(self.handover, indent=1, sort_keys=True) + "\n")
        if self.record:
            self.kept[sha] = self.handover[sha]
            (self.record / "handover.json").write_text(json.dumps(self.kept, indent=1, sort_keys=True) + "\n")
        return self.handover[sha]

    def reader(self, tag, name, sha):
        """the reader that gives a trial of this image the projector's own vendor files: its name, '' when the image
        has none. An image that cannot be read stops the build (nothing is cached for it)"""
        if sha not in self.readers:
            if self.src:
                die("no recorded vendor file reader lookup for %s/%s (%s)" % (tag, name, sha))
            url = "https://github.com/%s/releases/download/%s/%s" % (REPO, tag, name)
            how = stock_reader(lambda off, n: self._range(url, off, n))
            if how is None:
                die("%s/%s: the image cannot be read, so nobody can tell what its trial gets" % (tag, name))
            self.readers[sha] = how
            self.rcache.parent.mkdir(parents=True, exist_ok=True)
            self.rcache.write_text(json.dumps(self.readers, indent=1, sort_keys=True) + "\n")
        if self.record:
            self.rkept[sha] = self.readers[sha]
            self.record.mkdir(parents=True, exist_ok=True)
            (self.record / READERS).write_text(json.dumps(self.rkept, indent=1, sort_keys=True) + "\n")
        return self.readers[sha]

    def models(self, tag, name, sha):
        """the model codes the image is for (image_models), cached by sha256 in models.json next to the cache; None when
        the image cannot be read (never cached, the next run reads it again; a recorded snapshot keeps it as null)"""
        if sha in self.mlist:
            got = self.mlist[sha]
        elif self.src:
            die("no recorded model lookup for %s/%s (%s)" % (tag, name, sha))
        else:
            url = "https://github.com/%s/releases/download/%s/%s" % (REPO, tag, name)
            got = image_models(lambda off, n: self._range(url, off, n))
            if got is None:
                note("%s/%s: the image cannot be read, so it is no new row for any model" % (tag, name))
            else:
                self.mlist[sha] = got
                self.mcache.parent.mkdir(parents=True, exist_ok=True)
                self.mcache.write_text(json.dumps(self.mlist, indent=1, sort_keys=True) + "\n")
        if self.record:
            self.mkept[sha] = got
            self.record.mkdir(parents=True, exist_ok=True)
            (self.record / MODELS).write_text(json.dumps(self.mkept, indent=1, sort_keys=True) + "\n")
        return got

    def _range(self, url, off, n):
        with self._open(url, {"Range": "bytes=%d-%d" % (off, off + n - 1)}) as r:
            if r.status != 206:
                raise OSError("no range answer (%d) for %s" % (r.status, url))
            b = r.read(n)
        if len(b) != n:
            raise OSError("short range read")
        return b


# ------------------------------------------------------------------------------------------------ erofs
class Erofs:
    """Path lookup in an erofs image through read(off, n) (the app's former core/Erofs, directories only)."""
    MAGIC = 0xE0F5E1E2

    def __init__(self, read):
        self.read = read
        sb = read(1024, 128)
        if struct.unpack_from("<I", sb, 0)[0] != self.MAGIC:
            raise ValueError("not erofs")
        self.bits = sb[12]
        if not 9 <= self.bits <= 16:
            raise ValueError("erofs block size bits %d" % self.bits)
        self.blk = 1 << self.bits
        self.root = struct.unpack_from("<H", sb, 14)[0]
        self.meta = struct.unpack_from("<I", sb, 40)[0]
        # feature_incompat bit 0: compressed data ends at its block end, zero bytes before it
        self.zero_pad = bool(struct.unpack_from("<I", sb, 80)[0] & 1)

    def inode(self, nid):
        base = self.meta * self.blk + nid * 32
        h = self.read(base, 32)
        fmt, xcount, mode = struct.unpack_from("<HHH", h, 0)
        if fmt & 1:
            e = self.read(base, 64)
            size, blkaddr, isize = struct.unpack_from("<Q", e, 8)[0], struct.unpack_from("<I", e, 16)[0], 64
        else:
            size, blkaddr, isize = struct.unpack_from("<I", h, 8)[0], struct.unpack_from("<I", h, 16)[0], 32
        xsize = 0 if xcount == 0 else 12 + (xcount - 1) * 4
        return {"layout": (fmt >> 1) & 7, "mode": mode, "size": size, "blkaddr": blkaddr, "base": base,
                "isize": isize, "xsize": xsize}

    def _block(self, d, i):
        n = (d["size"] + self.blk - 1) // self.blk
        if i >= n:
            raise ValueError("dir block out of range")
        ln = min(self.blk, d["size"] - i * self.blk)
        if d["layout"] == 0:
            return self.read((d["blkaddr"] + i) * self.blk, ln)
        if d["layout"] == 2:
            if i < d["size"] // self.blk:
                return self.read((d["blkaddr"] + i) * self.blk, self.blk)
            return self.read(d["base"] + d["isize"] + d["xsize"], ln)
        raise ValueError("directory layout %d" % d["layout"])

    def find(self, d, name):
        if d["mode"] & 0xF000 != 0x4000:
            return -1
        for i in range((d["size"] + self.blk - 1) // self.blk):
            b = self._block(d, i)
            if len(b) < 12:
                continue
            first = struct.unpack_from("<H", b, 8)[0]
            count = first // 12
            if count <= 0 or first > len(b):
                raise ValueError("bad dirent block")
            for k in range(count):
                noff = struct.unpack_from("<H", b, k * 12 + 8)[0]
                end = struct.unpack_from("<H", b, k * 12 + 20)[0] if k + 1 < count else len(b)
                if noff > end or end > len(b):
                    raise ValueError("bad dirent name")
                nm = b[noff:end].split(b"\0", 1)[0]
                if nm == name.encode():
                    return struct.unpack_from("<Q", b, k * 12)[0]
        return -1

    def lookup(self, path):
        """the inode number of path, -1 when there is none"""
        nid = self.root
        for part in [p for p in path.split("/") if p]:
            nid = self.find(self.inode(nid), part)
            if nid < 0:
                return -1
        return nid

    def exists(self, path):
        return self.lookup(path) >= 0

    def _get(self, off, n):
        return self.read(off, n) if n else b""

    def read_file(self, path, limit=1 << 20):
        """the bytes of the regular file at path, None when there is none: plain and inline files, and LZ4 compressed
        ones as the 5.15 kernel reads them (full or compact indexes, one block per physical cluster, zero padding)"""
        nid = self.lookup(path)
        if nid < 0:
            return None
        d = self.inode(nid)
        if d["mode"] & 0xF000 != 0x8000:
            return None
        if d["size"] > limit:
            raise ValueError("%s: %d bytes" % (path, d["size"]))
        if d["layout"] == 0:
            return self._get(d["blkaddr"] * self.blk, d["size"])
        if d["layout"] == 2:
            full = d["size"] // self.blk * self.blk
            return self._get(d["blkaddr"] * self.blk, full) + self._get(d["base"] + d["isize"] + d["xsize"], d["size"] - full)
        if d["layout"] in (1, 3):
            return self._zread(d)
        raise ValueError("file layout %d" % d["layout"])

    def _zread(self, d):
        size, hpos = d["size"], (d["base"] + d["isize"] + d["xsize"] + 7) // 8 * 8
        advise, algo, cbits = struct.unpack_from("<HBB", self.read(hpos, 8), 4)
        # only the compact 2-byte packs; big physical clusters, inline tails, interlaced and fragments are not read
        if advise & ~Z_COMPACTED_2B or algo & 0x0F or cbits & 7:
            raise ValueError("erofs compression advise %#x algorithm %#x cluster bits %#x" % (advise, algo, cbits))
        lbits = self.bits
        n = (size + self.blk - 1) >> lbits
        lcl = self._full(hpos + 8, n) if d["layout"] == 1 else self._compact(hpos + 8, n, lbits, advise)
        heads = [((i << lbits) + lo, t, pblk) for i, (t, lo, pblk) in enumerate(lcl) if t != Z_NONHEAD]
        if not heads or heads[0][0] != 0:
            raise ValueError("erofs: no head cluster at 0")
        out = bytearray()
        for k, (la, t, pblk) in enumerate(heads):
            n_out = (heads[k + 1][0] if k + 1 < len(heads) else size) - la
            blk = self.read(pblk * self.blk, self.blk)
            if t == Z_PLAIN:
                out += blk[:n_out]
            elif t == Z_HEAD:
                i = 0
                while self.zero_pad and i < len(blk) and blk[i] == 0:
                    i += 1
                out += lz4_block(blk[i:], n_out)
            else:
                raise ValueError("erofs cluster type %d" % t)
        if len(out) != size:
            raise ValueError("erofs: %d bytes read, the inode says %d" % (len(out), size))
        return bytes(out)

    def _full(self, pos, n):
        """(type, clusterofs, blkaddr) of every logical cluster of the full index layout"""
        raw = self.read(pos, n * 8)
        out = []
        for i in range(n):
            adv, ofs, addr = struct.unpack_from("<HHI", raw, i * 8)
            out.append((adv & 3, ofs, addr))
        return out

    def _compact(self, ebase, n, lbits, advise):
        """(type, clusterofs or delta, blkaddr) of every logical cluster of the compact index layout (fs/erofs/zmap.c)"""
        init4 = (32 - ebase % 32) // 4 % 8
        two = (n - init4) // 16 * 16 if advise & Z_COMPACTED_2B and init4 < n else 0
        start = ebase // 32 * 32
        raw = self.read(start, (ebase - start) + n * 4 + 64)
        out = []
        for lcn in range(n):
            if lcn < init4:
                shift, pos = 2, ebase + lcn * 4
            elif lcn < init4 + two:
                shift, pos = 1, ebase + init4 * 4 + (lcn - init4) * 2
            else:
                shift, pos = 2, ebase + init4 * 4 + two * 2 + (lcn - init4 - two) * 4
            vcnt = 2 if shift == 2 else 16
            if shift == 1 and lbits != 12:
                raise ValueError("erofs 2-byte packs need 4 KiB clusters")
            pack = vcnt << shift
            base = pos // pack * pack - start
            bits = (pack - 4) * 8 // vcnt
            i = (pos - start - base) >> shift

            def dec(j):
                v = struct.unpack_from("<I", raw, base + bits * j // 8)[0] >> (bits * j & 7)
                return (v >> lbits) & 3, v & ((1 << lbits) - 1)
            t, lo = dec(i)
            if t == Z_NONHEAD:
                out.append((t, lo, 0))
                continue
            nblk, j = 1, i
            while j > 0:
                j -= 1
                tj, loj = dec(j)
                if tj == Z_NONHEAD:
                    j -= loj
                if j >= 0:
                    nblk += 1
            out.append((t, lo, struct.unpack_from("<I", raw, base + pack - 4)[0] + nblk))
        return out


def handover(read):
    try:
        e = Erofs(read)
        if not e.exists("/system/build.prop"):
            return -1
        return 1 if all(e.exists(p) for p in HANDOVER) else 0
    except (ValueError, OSError, struct.error):
        return -1


def reader_of(e):
    """the name of the vendor file reader in the erofs image e (STOCK_READERS), '' when it has none"""
    for path, how in STOCK_READERS:
        if e.exists(path):
            return how
    return ""


def stock_reader(read):
    """reader_of the erofs image behind read(off, n), None when it cannot be read"""
    try:
        e = Erofs(read)
        if not e.exists("/system/build.prop"):
            return None
        return reader_of(e)
    except (ValueError, OSError, struct.error):
        return None


def lz4_block(src, want):
    """the first want bytes an LZ4 block decodes to (the format erofs keeps its compressed clusters in)"""
    out, i, n = bytearray(), 0, len(src)

    def more(x, i):
        while True:
            b = src[i]
            i += 1
            x += b
            if b != 255:
                return x, i
    while len(out) < want:
        tok = src[i]
        i += 1
        lit = tok >> 4
        if lit == 15:
            lit, i = more(lit, i)
        if i + lit > n:
            raise ValueError("lz4: literals past the end")
        out += src[i:i + lit]
        i += lit
        if len(out) >= want:
            break
        off = src[i] | src[i + 1] << 8
        i += 2
        ml = tok & 15
        if ml == 15:
            ml, i = more(ml, i)
        if not 0 < off <= len(out):
            raise ValueError("lz4: offset %d" % off)
        for _ in range(ml + 4):
            out.append(out[-off])
    return bytes(out[:want])


def image_models(read):
    """the model codes the erofs image behind read(off, n) is for: ro.lumen.models of its build.prop files (the last
    one wins), [] when it names none, None when the image cannot be read"""
    try:
        e = Erofs(read)
        if not e.exists("/system/build.prop"):
            return None
        val = ""
        for p in PROP_FILES:
            b = e.read_file(p)
            for line in (b or b"").decode("utf-8", "replace").splitlines():
                k, sep, v = line.partition("=")
                if sep and k.strip() == MODELS_PROP:
                    val = v
        return val.split()
    except (ValueError, OSError, struct.error, IndexError):
        return None


# ------------------------------------------------------------------------------------------------ descriptors
def read_conf(path):
    out = {}
    for n, line in enumerate(registry.layered.read_text(str(path)).splitlines(), 1):
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if "=" not in line:
            die("%s:%d: no '='" % (path, n))
        k, v = (x.strip() for x in line.split("=", 1))
        if k not in CONF_KEYS and not re.fullmatch(NOTE_KEY, k):
            die("%s:%d: unknown key %s" % (path, n, k))
        if k in out:
            die("%s:%d: %s twice" % (path, n, k))
        out[k] = v
    for k in ("tag", "image"):
        if not out.get(k):
            die("%s: %s missing" % (path, k))
    if out["tag"].count("{version}") != 1 or out["image"].count("{version}") > 1:
        die("%s: tag needs {version} once, image at most once" % path)
    if any(t.count("{version}") != 1 or t == out["tag"] for t in out.get("tags_before", "").split()):
        die("%s: tags_before needs {version} once in each old tag, none the current tag" % path)
    for k, v in list(out.items()):
        if re.fullmatch(NOTE_KEY, k) and not 0 < len(v) <= 400:
            die("%s: %s needs a text of 1 to 400 characters" % (path, k))
    if any(re.fullmatch(NOTE_KEY, k) for k in out) and "note.en" not in out:
        die("%s: a note needs its English text (note.en)" % path)
    if "app_update" in out:
        w = out["app_update"].split()
        if (len(w) < 2 or w[0].count("{version}") != 1 or not re.fullmatch(r"[A-Za-z0-9._{}-]{1,120}\.apk", w[0])
                or not all(re.fullmatch(VERSION, v) for v in w[1:]) or len(set(w[1:])) != len(w) - 1):
            die("%s: app_update needs FILE.apk with {version} once and the Lumen OS versions it is for" % path)
    return out


def stock_key(v):
    """v6.15.58 -> (6, 15, 58): XGIMI versions compare by number (V6.15.100 is newer than V6.15.99)"""
    return tuple(int(x) for x in v[1:].split("."))


def official_file(url, name):
    """an address on XGIMI's firmware server whose last part is the stick file name (Lumen About keeps no other)"""
    return (isinstance(url, str) and url.startswith(XGIMI_FIRMWARE) and url.endswith("/" + name) and len(url) <= 300
            and ".." not in url and re.fullmatch(r"[A-Za-z0-9._~/:-]+", url) is not None)


def stick_names(d, conf, where):
    """{model: stick file name} of restore_file 'NAME [CODE:NAME ...]': the first word for every model without its own
    CODE:NAME (a model code of this entry that XGIMI builds on its own line under its own name); dies on anything odd"""
    words = conf["restore_file"].split()
    if not words or not re.fullmatch(STICK, words[0]):
        die("%s: restore_file %r is no XGIMI stick file name" % (where, conf["restore_file"]))
    own = {}
    for w in words[1:]:
        code, _, name = w.partition(":")
        if code not in d["models"] or code in own or not re.fullmatch(STICK, name) or name == words[0]:
            die("%s: restore_file %r: not CODE:NAME of a model of %s with a stick name of its own, or twice"
                % (where, w, d["codename"]))
        own[code] = name
    return {m: own.get(m, words[0]) for m in d["models"]}


def restore_of(d, conf):
    """{model: restore entry} of catalog.conf's way back, {} without one; dies on anything odd"""
    have = [k for k in RESTORE_KEYS if conf.get(k)]
    where = d["codename"] + "/catalog.conf"
    if not have:
        return {}
    if len(have) != len(RESTORE_KEYS):
        die("%s: the way back needs %s together" % (where, ", ".join(RESTORE_KEYS)))
    names = stick_names(d, conf, where)
    files, built_at = {}, {}
    for item in conf["restore_files"].split():
        parts = item.split(":", 2)
        if len(parts) != 3 or not re.fullmatch(STOCK, parts[0]) or not parts[1].isdigit():
            die("%s: restore_files %r is not VERSION:SIZE:URL" % (where, item))
        v, size, url = parts[0].lower(), int(parts[1]), parts[2]
        name = url.rsplit("/", 1)[-1]
        if v in files or not 0 < size <= MAX_STOCK_FILE or name not in names.values() or not official_file(url, name):
            die("%s: restore_files %s: twice, an odd size or not %s on XGIMI's firmware server"
                % (where, v, " or ".join(sorted(set(names.values())))))
        built = re.search(r"_%s_([0-9]{8}-[0-9]{6})/[^/]+$" % re.escape(v[1:]), url)
        if not built:
            die("%s: restore_files %s: the address does not name this version and its build time" % (where, v))
        files[v] = {"version": v, "size": size, "url": url}
        built_at[v] = (name, built.group(1))
    for name in set(names.values()):
        order = [built_at[v][1] for v in sorted(files, key=stock_key) if built_at[v][0] == name]
        if order != sorted(order):
            die("%s: restore_files: a higher version was built earlier, its number says nothing about the stick" % where)
    out = {}
    for item in conf["restore_stock"].split():
        model, _, pairs = item.partition(":")
        if model not in d["models"] or model in out or not pairs:
            die("%s: restore_stock %r: not a model of %s, or twice" % (where, item, d["codename"]))
        mine = {v for v in files if built_at[v][0] == names[model]}
        rows = []
        for pair in pairs.split(","):
            stock, _, v = (x.lower() for x in pair.partition(">"))
            if stock not in d["vendor_firmware"] or v not in mine or stock in [r["stock"] for r in rows]:
                die("%s: restore_stock %s %r: stock not in device.conf vendor_firmware, no %s file or twice"
                    % (where, model, pair, names[model]))
            if stock_key(v) < stock_key(stock):
                die("%s: restore_stock %s %r: a file older than the stock, the stick may refuse it" % (where, model, pair))
            if v != stock and stock in mine:
                die("%s: restore_stock %s %r: the stock has its own file, offer that one" % (where, model, pair))
            rows.append(dict({"stock": stock}, **files[v]))
        out[model] = {"file": names[model], "files": rows}
    return out


def verify_sig(data, sig, pems):
    """RSA PKCS#1 v1.5 SHA-256 by any of the certificates (openssl, as the app's Release.verify)"""
    if data is None or sig is None:
        return False
    with tempfile.TemporaryDirectory() as t:
        d, s = Path(t) / "data", Path(t) / "sig"
        d.write_bytes(data)
        s.write_bytes(sig)
        for i, pem in enumerate(pems):
            c, k = Path(t) / ("c%d" % i), Path(t) / ("k%d" % i)
            c.write_text(pem)
            # the key from stdout: LibreSSL (the openssl of macOS) prints it there and leaves -out empty
            r = subprocess.run(["openssl", "x509", "-in", str(c), "-pubkey", "-noout"], capture_output=True)
            k.write_bytes(r.stdout)
            if r.returncode == 0 and subprocess.run(["openssl", "dgst", "-sha256", "-verify", str(k), "-signature", str(s),
                                                      str(d)], capture_output=True).returncode == 0:
                return True
    return False


def sums_line(sums, name):
    found = None
    for line in sums.decode("utf-8", "replace").splitlines():
        f = line.strip().split(None, 1)
        if len(f) != 2:
            continue
        n = f[1][1:] if f[1].startswith("*") else f[1]
        if n != name:
            continue
        if found or not re.fullmatch(r"[0-9a-f]{64}", f[0]):
            return None
        found = f[0]
    return found


def model_rows(devs):
    """the stock rows of each model: installer_index's supported entries, else the registry's versions"""
    rows = {}
    for e in installer_index.build(serial=1)["models"]:
        if e["status"] == "supported":
            rows[e["model"]] = e
    return rows


def live_conf(vendor):
    """vendors/<vendor>/live.conf: what the Lumen OS Live app needs to know about that stock system; {} without one"""
    f = G / "vendors" / vendor / "live.conf"
    if not f.is_file():
        return {}
    lc = registry.vendor_conf(str(f))
    if not lc.get("maker") or not lc.get("model_props") or lc.get("root", "service") not in ROUTES:
        die("%s: needs maker, model_props and a root of %s" % (f.relative_to(G), " ".join(ROUTES)))
    if lc.get("root") == "service" and not (lc.get("root.cmd_prop") and lc.get("root.service")):
        die("%s: root service needs root.cmd_prop and root.service" % f.relative_to(G))
    return lc


def route_of(lc):
    """the root route of a live.conf, None without one"""
    if "root" not in lc:
        return None
    if lc["root"] == "adb":
        return {"route": "adb"}
    r = {"route": "service", "cmd_prop": lc["root.cmd_prop"], "service": lc["root.service"]}
    if lc.get("root.trigger_prop"):
        r["trigger_prop"] = lc["root.trigger_prop"]
    return r


def live_keys(lc, code, config_check):
    """the live keys of a row (catalog-v3.json): its projector recognised by any model property equal to its code, the
    maker, the stock version property, the root route, the product property, the config file of a row that checks it"""
    out = {"match": [{"all": [{"prop": p, "equals": code}]} for p in lc["model_props"].split()],
           "maker": lc["maker"], "stock_prop": lc.get("stock_prop", STOCK_PROP)}
    r = route_of(lc)
    if r:
        out["root"] = r
    if lc.get("product_prop"):
        out["product_prop"] = lc["product_prop"]
    if config_check and lc.get("config_file"):
        out["config_file"] = lc["config_file"].replace("{code}", code)
    return out


def makers():
    """the catalog's makers (catalog-v3.json): every vendor's live.conf, so a projector no row matches is still named"""
    out = []
    for v in sorted(x.name for x in (G / "vendors").iterdir() if (x / "live.conf").is_file()):
        lc = live_conf(v)
        m = {"maker": lc["maker"], "model_props": lc["model_props"].split(), "stock_prop": lc.get("stock_prop", STOCK_PROP)}
        r = route_of(lc)
        if r:
            m["root"] = r
        out.append(m)
    return out


def notes_of(conf):
    """catalog.conf note.<lang> = TEXT: the row's note, English first"""
    note = {re.fullmatch(NOTE_KEY, k).group(1): v for k, v in sorted(conf.items()) if re.fullmatch(NOTE_KEY, k)}
    return dict(sorted(note.items(), key=lambda x: x[0] != "en"))


def entries_of(d, conf, rows, iconf):
    out = []
    ways = restore_of(d, conf)
    lc, note = live_conf(d.get("vendor", "xgimi")), notes_of(conf)
    for m in d["models"]:
        name = registry.model_name(d, m)
        r = rows.get(m)
        if r:
            if conf.get("certs"):
                die("%s: certs are in installer.conf already" % d["codename"])
            e = {"model": m, "name": r["name"], "board": r["board"], "product": r["product"],
                 "config_check": r["config_check"], "stock": [{"version": s["version"], "install": s["install"]}
                                                              for s in r["stock"] if s["trial"]],
                 "refused": r.get("refused", []), "certs": r["certs"]}
        else:
            certs = [installer_index.pem(x) for x in conf.get("certs", "").split()]
            if not certs:
                die("%s: certs missing (catalog.conf, no installer.conf entry)" % d["codename"])
            e = {"model": m, "name": name, "board": d["hardware"], "product": None,
                 "config_check": bool(iconf.get(d["installer_id"], {}).get("MODEL_CONFIG")),
                 "stock": [{"version": v, "install": False} for v in d["vendor_firmware"]], "refused": [],
                 "certs": certs}
        e["platform"] = d["platform"]
        if d.get("dlp_controller"):
            # the published DLP controller (registry key, Lumen Installer 1.0.14 shows it, older ones ignore the key)
            e["dlp_controller"] = d["dlp_controller"]
        if m in ways:
            e["restore"] = ways[m]
        if lc:
            e.update(live_keys(lc, m, e["config_check"]))
        if note:
            e["note"] = note
        out.append(e)
    return out


def manifest(net, url, pems, what):
    tag, name = url.split("/releases/download/", 1)[1].split("/", 1)
    b, s = net.file(tag, name, 1 << 20), net.file(tag, name + ".sig", 4096)
    if b is None:
        die("%s: channel manifest %s not published" % (what, url))
    if not verify_sig(b, s, pems):
        die("%s: channel manifest %s does not verify with the model's certificates" % (what, url))
    return json.loads(b)


def tag_re(conf):
    """the release tags of a device, group 1 the version: catalog.conf tag and the tags_before of a slug that changed
    (its published releases keep their tags)"""
    pats = [conf["tag"]] + conf.get("tags_before", "").split()
    heads, tails = {p.split("{version}")[0] for p in pats}, {p.split("{version}")[1] for p in pats}
    if len(tails) != 1:
        die("tags %s: every tag needs the same text after {version}" % " ".join(pats))
    return re.compile("(?:%s)(%s)%s$" % ("|".join(re.escape(h) for h in sorted(heads, key=len, reverse=True)), VERSION,
                                         re.escape(tails.pop())))


def builds_of(d, conf, pems, rels, net):
    """the newest build per channel of one device: [(channel, build dict without stock)]"""
    pat = tag_re(conf)
    newest = {}
    for r in rels:
        m = pat.match(r["tag_name"])
        if r.get("draft") or not m:
            continue
        v = m.group(1)
        names = {a["name"]: a["size"] for a in r["assets"]}
        # a release made before the model's image name changed carries an older name (images_before: the trial image
        # system_dsu.img of the releases before the updater); such a build has no channel manifest
        name = conf["image"].replace("{version}", v)
        if name not in names:
            name = next((o.replace("{version}", v) for o in conf.get("images_before", "").split()
                         if o.replace("{version}", v) in names), name)
        if name not in names or "SHA256SUMS" not in names or "SHA256SUMS.sig" not in names:
            note("%s: release %s has no %s with SHA256SUMS(.sig), not a build" % (d["codename"], r["tag_name"], name))
            continue
        ch = "beta" if r["prerelease"] else "stable"
        if ch not in newest or version_key(v) > version_key(newest[ch][0]):
            newest[ch] = (v, r["tag_name"], name, names[name])
    if "beta" in newest and "stable" in newest and version_key(newest["beta"][0]) <= version_key(newest["stable"][0]):
        del newest["beta"]
    way = "computer" if d["slots"] == "single" else "trial"
    out = []
    for ch in ("stable", "beta"):
        if ch not in newest:
            continue
        v, tag, name, size = newest[ch]
        allowed = None
        # an image under a name of images_before is a release of Lumen OS Live alone. It has no channel file, so a projector on which somebody
        # installed it for good would never see an update: no install is offered, whatever the image carries
        live_alone = name != conf["image"].replace("{version}", v)
        if conf.get(ch + "_manifest") and not live_alone:
            man = manifest(net, conf[ch + "_manifest"], pems, d["codename"])
            if man.get("version") != v:
                die("%s: the %s channel manifest names %s, the newest %s release is %s: publish or flip the channel first"
                    % (d["codename"], ch, man.get("version"), ch, v))
            allowed = man["requires"]["vendor_incremental"]
        sums, sig = net.file(tag, "SHA256SUMS", 65536), net.file(tag, "SHA256SUMS.sig", 4096)
        if not verify_sig(sums, sig, pems):
            die("%s: %s SHA256SUMS does not verify with the model's certificates" % (d["codename"], tag))
        sha = sums_line(sums, name)
        if not sha:
            die("%s: %s SHA256SUMS does not list %s exactly once" % (d["codename"], tag, name))
        if size <= 0 or size % BS or size > MAX_IMAGE:
            die("%s: %s %s has %d bytes (4 KiB blocks, at most 4 GiB)" % (d["codename"], tag, name, size))
        base = "https://github.com/%s/releases/download/%s/" % (REPO, tag)
        b = {"version": v, "channel": ch, "edition": "gms" if "-gms-" in name else "nogms", "way": way,
             "image": base + name, "size": size, "sha256": sha, "sums": base + "SHA256SUMS",
             "install": way == "trial" and not live_alone and net.install(tag, name, sha) == 1, "live_alone": live_alone}
        since = conf.get("leftovers_cleared_from")
        if since and not re.fullmatch(VERSION, since):
            die("%s: leftovers_cleared_from %r is not a version" % (d["codename"], since))
        b["clears_leftovers"] = b["install"] and bool(since) and version_key(v) >= version_key(since)
        if allowed is not None:
            img = man.get("image")
            if img and (img.get("sha256") != sha or img.get("size") != size or img.get("name") != name):
                die("%s: the %s channel manifest's image is not %s" % (d["codename"], ch, name))
        out.append((b, allowed))
    return out


def app_updates_of(d, conf, rels, net):
    """the app update row of a device (catalog.conf app_update = FILE LUMEN...): FILE of the newest release of the
    device's tag that carries it; package and version code from the APK, signed with the model's platform certificate"""
    if not conf.get("app_update"):
        return []
    words = conf["app_update"].split()
    pat = tag_re(conf)
    tags = []
    for r in rels:
        m = pat.match(r["tag_name"])
        if m and not r.get("draft"):
            tags.append((version_key(m.group(1)), m.group(1), r))
    for _, v, r in sorted(tags, key=lambda x: x[0], reverse=True):
        name = words[0].replace("{version}", v)
        size = {a["name"]: a["size"] for a in r["assets"]}.get(name)
        if size is None:
            continue
        tag = r["tag_name"]
        apk = net.file(tag, name, MAX_APK)
        if apk is None or len(apk) != size:
            die("%s: %s/%s cannot be read (%s bytes, the release says %d)" % (d["codename"], tag, name, None if apk is None else len(apk), size))
        cert = G / "devices" / d["codename"] / "certs" / "platform.x509.pem"
        if not cert.is_file():
            die("%s: app_update needs %s" % (d["codename"], cert.relative_to(G)))
        try:
            facts, signer = apkinfo.manifest_bytes(apk), apkinfo.signer_sha256(apk)
        except (ValueError, KeyError, IndexError, OSError, struct.error, zipfile.BadZipFile, subprocess.CalledProcessError) as e:
            die("%s: %s/%s is not a signed APK (%s)" % (d["codename"], tag, name, e))
        if signer != apkinfo.der_sha256_of_pem(str(cert)):
            die("%s: %s/%s is not signed with the model's platform certificate" % (d["codename"], tag, name))
        pkg, vc = facts.get("package"), facts.get("versionCode")
        if not isinstance(pkg, str) or not re.fullmatch(PKG, pkg) or not isinstance(vc, int) or vc <= 0:
            die("%s: %s/%s has package %r version code %r" % (d["codename"], tag, name, pkg, vc))
        return [{"package": pkg, "version_code": vc, "apk": "https://github.com/%s/releases/download/%s/%s" % (REPO, tag, name),
                 "size": size, "sha256": hashlib.sha256(apk).hexdigest(), "signer": signer, "lumen": words[1:]}]
    note("%s: no release carries %s yet, no app update row" % (d["codename"], words[0]))
    return []


def trial_from_beta(builds):
    """the builds of one model entry the app gets: a trial starts from the newest beta, so the stable build keeps only
    the stock versions no beta trial build takes, and is left out when none is left (computer builds take no trial:
    their device has no beta trial build)"""
    beta = {v for b in builds if b["way"] == "trial" and b["channel"] == "beta" for v in b["stock"]}
    out = []
    for b in builds:
        if b["channel"] == "stable":
            b = dict(b, stock=[v for v in b["stock"] if v not in beta])
            if not b["stock"]:
                continue
        out.append(b)
    return out


def published_rows(*catalogs):
    """{model: {(image, sha256)}} of the builds the published catalogs give each model"""
    out = {}
    for c in catalogs:
        for e in (c or {}).get("models", []):
            for b in e.get("builds", []):
                out.setdefault(e.get("model"), set()).add((b.get("image"), b.get("sha256")))
    return out


def for_model(e, net, published=None):
    """the builds the app gets whose image is for that model: a trial build only when its image names the model in
    ro.lumen.models (the blobs reader of a trial refuses any other model, the codecs and sound path stay off), so a
    model the registry lists before its first image gets no build from an older image (after the reader check: an
    image without the reader stops the build before). An image that names no model (built before the prop) or cannot
    be read keeps the rows the published catalog already gives it (published_rows) and is no new row for anyone"""
    out = []
    for b in e["builds"]:
        if b["way"] == "trial":
            tag, name = b["image"].rsplit("/", 2)[1:]
            got = net.models(tag, name, b["sha256"])
            if got and e["model"] not in got:
                note("%s: %s %s (%s) is not for this model (%s=%s)"
                     % (e["model"], b["channel"], b["version"], tag, MODELS_PROP, " ".join(got)))
                continue
            if not got:
                what = "names no model" if got == [] else "cannot be read"
                if (b["image"], b["sha256"]) not in (published or {}).get(e["model"], ()):
                    note("%s: %s %s (%s): the image %s and the published catalog does not offer it to this model, "
                         "left out" % (e["model"], b["channel"], b["version"], tag, what))
                    continue
                note("%s: %s %s (%s): the image %s, kept as the published catalog offers it"
                     % (e["model"], b["channel"], b["version"], tag, what))
        out.append(b)
    return out


def check_readers(e, net):
    """every trial build of the entry carries the reader of the projector's own vendor files, else the build stops"""
    for b in e["builds"]:
        if b["way"] != "trial":
            continue
        tag, name = b["image"].rsplit("/", 2)[1:]
        if not net.reader(tag, name, b["sha256"]):
            die("%s: %s %s (%s) has no reader of the projector's own vendor files, so its trial would run without "
                "the sound path, codecs and secure video: it may not be a trial build"
                % (e["model"], b["channel"], b["version"], tag))


def build(serial=None, net=None, trial_rules=True, published=None):
    """the catalog of the published releases. trial_rules=False keeps every newest build per channel without the
    trial rules (a trial from the newest beta, the vendor file reader, the image's models), only for the app's host
    tests of the Version choice: a catalog that is signed always follows them. published = published_rows of the live
    catalog (for_model)"""
    net = net or Net()
    rels = net.releases()
    # a model with image=none has its data but no image recipe yet (tools/devices/devices.py): no build, no row; the
    # rows keep the order of the published catalog, the registry folders by their old names (devices/ALIASES.tsv)
    devs = [d for _, d in sorted(registry.load(str(G)).items(), key=lambda e: registry.layered.old_name(str(G), e[0]))
            if d.get("image") != "none"]
    rows, iconf = model_rows(devs), installer_index.installer_conf()
    models = []
    for d in devs:
        cp = G / "devices" / d["codename"] / "catalog.conf"
        if not registry.layered.exists(str(cp)):
            continue
        conf = read_conf(cp)
        ents = entries_of(d, conf, rows, iconf)
        found = builds_of(d, conf, ents[0]["certs"], rels, net)
        apps = app_updates_of(d, conf, rels, net)
        for e in ents:
            if e["certs"] != ents[0]["certs"]:
                die("%s: its models have different certificates" % d["codename"])
            mine = [s["version"] for s in e["stock"]]
            e["builds"] = []
            if found and all(b["live_alone"] for b, _ in found):   # no build that anybody could install for good
                e["stock"] = [dict(s, install=False) for s in e["stock"]]
            for b, allowed in found:
                b = {k: x for k, x in b.items() if k != "live_alone"}
                st = [v for v in mine if allowed is None or v in allowed]
                if st:
                    e["builds"].append(dict(b, stock=st))
                else:
                    note("%s: %s %s fits none of its stock versions %s" % (e["model"], b["channel"], b["version"], mine))
            kept = trial_from_beta(e["builds"]) if trial_rules else e["builds"]
            for b in e["builds"]:
                k = [x for x in kept if x["channel"] == b["channel"]]
                if not k:
                    note("%s: stable %s left out, a trial starts from the beta" % (e["model"], b["version"]))
                elif k[0]["stock"] != b["stock"]:
                    note("%s: stable %s only on %s, a trial starts from the beta" % (e["model"], b["version"], k[0]["stock"]))
            e["builds"] = kept
            if trial_rules:
                check_readers(e, net)
                e["builds"] = for_model(e, net, published)
            if not e["refused"]:
                del e["refused"]
            if apps:
                e["app_updates"] = apps
            if e["builds"]:
                models.append(e)
            else:
                note("%s: no build published, not in the catalog" % e["model"])
    codes = [e["model"] for e in models]
    if len(codes) != len(set(codes)):
        die("a model code twice: %s" % codes)
    out = {"schema": 1, "kind": KIND, "serial": int(serial if serial is not None else time.time()),
           "releases": RELEASES, "guide": GUIDE, "models": models}
    reports = report_urls()
    if reports:
        out["reports"] = reports
    mk = makers()
    if mk:
        out["makers"] = mk
    return out


def dump(c):
    return (json.dumps(c, ensure_ascii=False, indent=1) + "\n").encode("utf-8")


def needs(e):
    """the first file version whose app takes the row: its code and stock versions, and for the files of the apps before
    1.0.15 a stock system they have in code (its live keys say exactly LEGACY, no note; a row without live keys is one
    of those files already)"""
    for v in sorted(FILES):
        if not (re.fullmatch(CODES[v], e["model"]) and all(re.fullmatch(STOCKS[v], s["version"]) for s in e["stock"])):
            continue
        live = {k: e[k] for k in LIVE_KEYS if k in e}
        if v >= 3 or not live or ("note" not in e and live == live_keys(LEGACY, e["model"], e.get("config_check"))):
            return v
    return max(FILES) + 1


def for_file(c, v):
    """the catalog of file version v: the rows whose app version takes them (catalog.json without the rows Lumen
    Installer 1.0.3 refuses, catalog-v2.json without those 1.0.4 to 1.0.14 refuse or cannot work with), the live keys
    and the makers only in catalog-v3.json"""
    keep = [e for e in c["models"] if needs(e) <= v]
    for e in c["models"]:
        if e not in keep and needs(e) in FILES:
            note("%s: only in %s (the app of %s cannot take it)" % (e["model"], FILES[needs(e)], FILES[v]))
    if v >= 3:
        return dict(c, models=keep)
    return dict({k: x for k, x in c.items() if k != "makers"},
                models=[{k: x for k, x in e.items() if k not in LIVE_KEYS} for e in keep])


def version_of(path, args):
    for v in sorted(FILES, reverse=True):
        if v > 1 and ("--v%d" % v in args or Path(path).name == FILES[v]):
            return v
    return 1


def live_check(c, v, live_dir):
    """serial rules per file, against the live copy of the same file: the serial never goes back, changed rows get a
    newer serial; prints the models that changed"""
    p = Path(live_dir) / FILES[v]
    if not p.is_file():
        note("%s: no live copy in %s, nothing to compare" % (FILES[v], live_dir))
        return
    live = json.loads(p.read_text(encoding="utf-8"))
    new, old = {e["model"]: e for e in c["models"]}, {e["model"]: e for e in live["models"]}
    changed = sorted(m for m in set(new) | set(old) if new.get(m) != old.get(m))
    rest = [k for k in set(c) | set(live) if k not in ("serial", "models") and c.get(k) != live.get(k)]
    if c["serial"] < live["serial"]:
        die("%s: serial %d is older than the live %d" % (FILES[v], c["serial"], live["serial"]))
    if (changed or rest) and c["serial"] <= live["serial"]:
        die("%s: %s changed, the serial must grow past the live %d" % (FILES[v], " ".join(changed + rest), live["serial"]))
    for m in changed:
        print("installer_catalog: %s: %s %s" % (FILES[v], m, "added" if m not in old else "removed" if m not in new else "changed"))
    print("installer_catalog: %s: serial %d (live %d), %d of %d models changed" % (FILES[v], c["serial"], live["serial"],
                                                                                 len(changed), len(new)))


# ------------------------------------------------------------------------------------------------ strict format
def live_route_ok(r):
    """a root route as Catalog.java 1.0.15 takes it"""
    if not isinstance(r, dict) or r.get("route") not in ROUTES:
        return False
    if r["route"] == "adb":
        return True
    return (re.fullmatch(PROP, r.get("cmd_prop", "")) is not None and re.fullmatch(SERVICE, r.get("service", "")) is not None
            and ("trigger_prop" not in r or re.fullmatch(PROP, r["trigger_prop"]) is not None))


def strict(c, v=1, ours=False):
    """the app's own rules (core/Catalog.java) for file version v, so a catalog the app would refuse is never signed;
    ours: a catalog this script builds, whose report addresses must all be ours (ours_report_url), never only the
    looser REPORT_RE a published catalog of before may hold"""
    def need(ok, what):
        if not ok:
            raise ValueError(what)

    def https(u):
        need(isinstance(u, str) and u.startswith("https://") and len(u) <= 300 and ".." not in u
             and not re.search(r"[\s\"'<>\\]", u), "address %r" % u)

    need(c.get("schema") == 1 and c.get("kind") == KIND, "schema/kind")
    need(isinstance(c.get("serial"), int) and c["serial"] > 0, "serial")
    https(c.get("releases"))
    https(c.get("guide"))
    if "reports" in c:
        need(isinstance(c["reports"], list) and 0 < len(c["reports"]) <= 4 and len(set(c["reports"])) == len(c["reports"])
             and all(isinstance(u, str) and REPORT_RE.match(u) and (not ours or ours_report_url(u)) for u in c["reports"]),
             "reports")
    for m in c.get("makers", []):
        need(isinstance(m, dict) and re.fullmatch(r"[^\x00-\x1f\x7f<>]{1,80}", m.get("maker", ""))
             and isinstance(m.get("model_props"), list) and 0 < len(m["model_props"]) <= 4
             and all(isinstance(x, str) and re.fullmatch(PROP, x) for x in m["model_props"])
             and re.fullmatch(PROP, m.get("stock_prop", STOCK_PROP)) and ("root" not in m or live_route_ok(m["root"])),
             "maker %r" % m)
    seen = set()
    for e in c["models"]:
        code = e.get("model", "")
        need(re.fullmatch(CODES[v], code) and code not in seen, "model %r" % code)
        seen.add(code)
        need(re.fullmatch(r"[a-z0-9_]{1,32}", e.get("board", "")), code + " board")
        need(e.get("stock") and all(re.fullmatch(STOCKS[v], s["version"])
                                    and isinstance(s["install"], bool) for s in e["stock"]), code + " stock")
        # the live keys (Catalog.java 1.0.15): every row of catalog-v3.json has its match rules (the older apps ignore
        # keys they do not know; for_file leaves them out of their files)
        if v >= 3:
            need(isinstance(e.get("match"), list) and e["match"], code + " match")
            for rs in e["match"]:
                rules = rs.get("all") if isinstance(rs, dict) else None
                need(isinstance(rules, list) and 0 < len(rules) <= 8, code + " match all")
                for r in rules:
                    need(isinstance(r, dict) and re.fullmatch(PROP, r.get("prop", "")) and (("equals" in r) != ("matches" in r)),
                         code + " rule %r" % r)
                    need("equals" not in r or (isinstance(r["equals"], str) and re.fullmatch(VALUE, r["equals"])), code + " rule value")
                    if "matches" in r:
                        need(isinstance(r["matches"], str) and 0 < len(r["matches"]) <= 200, code + " rule pattern")
                        try:
                            re.compile(r["matches"])
                        except re.error:
                            need(False, code + " rule pattern")
                need(any(r.get("equals") == code for r in rules), code + " match: no rule names the code")
            need(isinstance(e.get("maker"), str) and re.fullmatch(r"[^\x00-\x1f\x7f<>]{1,80}", e["maker"]), code + " maker")
            need(re.fullmatch(PROP, e.get("stock_prop", STOCK_PROP)), code + " stock_prop")
            if "root" in e:
                need(live_route_ok(e["root"]), code + " root")
            if "product_prop" in e:
                need(re.fullmatch(PROP, e["product_prop"]), code + " product_prop")
            need(not e.get("config_check") or "config_file" in e, code + " config_check without its config_file")
            if "config_file" in e:
                need(isinstance(e["config_file"], str) and re.fullmatch(r"/[A-Za-z0-9._/-]{1,200}", e["config_file"])
                     and ".." not in e["config_file"], code + " config_file")
        if "note" in e:
            need(isinstance(e["note"], dict) and "en" in e["note"] and all(
                re.fullmatch(r"[a-z]{2}(-r[A-Z]{2})?", k) and isinstance(t, str) and 0 < len(t) <= 400
                for k, t in e["note"].items()), code + " note")
        need(1 <= len(e.get("certs", [])) <= 4, code + " certs")
        need(e.get("builds"), code + " builds")
        for b in e["builds"]:
            need(re.fullmatch(VERSION, b["version"]) and b["channel"] in ("stable", "beta")
                 and b["way"] in ("trial", "computer") and b["edition"] in ("gms", "nogms"), code + " build")
            https(b["image"])
            https(b["sums"])
            need(re.fullmatch(r"[0-9a-f]{64}", b["sha256"]) and 0 < b["size"] <= MAX_IMAGE and b["size"] % BS == 0,
                 code + " image")
            need(b["stock"] and set(b["stock"]) <= {s["version"] for s in e["stock"]}, code + " build stock")
            need(isinstance(b["install"], bool) and (b["way"] == "trial" or not b["install"]), code + " install")
            need(isinstance(b.get("clears_leftovers"), bool) and (b["install"] or not b["clears_leftovers"]), code + " clears_leftovers")
        need(len({b["channel"] for b in e["builds"]}) == len(e["builds"]), code + " one build per channel")
        if "dlp_controller" in e:   # Catalog.java NAME: 1 to 80 chars, no control char, no < or >
            need(isinstance(e["dlp_controller"], str) and re.fullmatch(r"[^\x00-\x1f\x7f<>]{1,80}", e["dlp_controller"]),
                 code + " dlp_controller")
        if "restore" in e:
            r = e["restore"]
            need(isinstance(r, dict) and re.fullmatch(STICK, r.get("file", "")) and r.get("files"), code + " restore")
            for f in r["files"]:
                need(re.fullmatch(STOCK, f.get("stock", "")) and re.fullmatch(STOCK, f.get("version", ""))
                     and isinstance(f.get("size"), int) and 0 < f["size"] <= MAX_STOCK_FILE
                     and official_file(f.get("url"), r["file"]), code + " restore file %r" % f)
                need(stock_key(f["version"]) >= stock_key(f["stock"]), code + " restore: a file older than its stock")
            need(len({f["stock"] for f in r["files"]}) == len(r["files"]), code + " restore: one file per stock")
        for a in e.get("app_updates", []):
            https(a.get("apk"))
            need(re.fullmatch(PKG, a.get("package", "")) and isinstance(a.get("version_code"), int) and a["version_code"] > 0
                 and re.fullmatch(r"[A-Za-z0-9._-]{1,120}\.apk", a["apk"].rsplit("/", 1)[-1])
                 and isinstance(a.get("size"), int) and 0 < a["size"] <= MAX_APK
                 and re.fullmatch(r"[0-9a-f]{64}", a.get("sha256", "")) and re.fullmatch(r"[0-9a-f]{64}", a.get("signer", ""))
                 and a.get("lumen") and all(re.fullmatch(VERSION, v) for v in a["lumen"]) and len(set(a["lumen"])) == len(a["lumen"]),
                 code + " app update")


def openssl(*a):
    r = subprocess.run(["openssl"] + list(a), capture_output=True)
    return r.returncode, r.stdout + r.stderr


def arg(args, k, default=None):
    return args[args.index(k) + 1] if k in args else default


def main(argv):
    if len(argv) < 2:
        sys.exit(__doc__)
    cmd, args = argv[1], argv[2:]
    net = lambda: Net(arg(args, "--from"), arg(args, "--record"), arg(args, "--cache"))  # noqa: E731
    if cmd == "build":
        live = [Path(arg(args, "--live")) / FILES[v] for v in FILES] if "--live" in args else []
        c = build(arg(args, "--serial"), net(),
                  published=published_rows(*(json.loads(p.read_text(encoding="utf-8")) for p in live if p.is_file())))
        outs = {}
        if "--out-dir" in args:
            d = Path(arg(args, "--out-dir"))
            d.mkdir(parents=True, exist_ok=True)
            outs = {v: d / FILES[v] for v in FILES}
        for v, k in ((1, "--out"), (2, "--out-v2"), (3, "--out-v3")):
            if k in args:
                outs[v] = Path(arg(args, k))
        for v in FILES:
            x = for_file(c, v)
            strict(x, v, ours=True)
            if (v in outs or not outs and v == 1) and "--live" in args:
                live_check(x, v, arg(args, "--live"))
            if v in outs:
                outs[v].write_bytes(dump(x))
            elif not outs and v == 1:
                sys.stdout.buffer.write(dump(x))
        return 0
    if cmd == "check":
        got = json.loads(Path(args[0]).read_text(encoding="utf-8"))
        want = for_file(build(got.get("serial", 1), net(), published=published_rows(got)), version_of(args[0], args))
        if got != want:
            import difflib
            a, b = dump(got).decode().splitlines(), dump(want).decode().splitlines()
            print("\n".join(list(difflib.unified_diff(b, a, "fresh build", args[0], lineterm=""))[:80]))
            print("installer_catalog: %s does NOT say what the releases say" % args[0])
            return 1
        print("installer_catalog: %s = the published releases (%d models)" % (args[0], len(got["models"])))
        return 0
    if cmd == "sign":
        rc, out = openssl("dgst", "-sha256", "-sign", arg(args, "--key"), "-keyform", "DER", "-out", args[0] + ".sig", args[0])
        if rc:
            die("openssl sign failed: " + out.decode(errors="replace")[-300:])
        print("installer_catalog: %s.sig" % args[0])
        return 0
    if cmd == "verify":
        f, sig, cert = args[0], args[1], args[2]
        data = Path(f).read_bytes()
        ok = verify_sig(data, Path(sig).read_bytes(), [Path(cert).read_text()])
        try:
            c = json.loads(data)
            strict(c, version_of(f, args))
        except (ValueError, KeyError, TypeError) as e:
            print("installer_catalog: %s NOT VERIFIED (format: %s)" % (f, e))
            return 1
        print("installer_catalog: %s %s (serial %s, %d models)" % (f, "VERIFIED" if ok else "NOT VERIFIED (signature)",
                                                                  c["serial"], len(c["models"])))
        return 0 if ok else 1
    if cmd == "show":
        c = json.loads(Path(args[0]).read_text(encoding="utf-8"))
        for e in c["models"]:
            for b in e["builds"]:
                print("%s %-28s %-6s %-14s %-8s install=%s stock=%s %s" % (e["model"], e["name"], b["channel"], b["version"],
                                                                         b["way"], b["install"], ",".join(b["stock"]),
                                                                         b["image"].rsplit("/", 2)[1]))
            for a in e.get("app_updates", []):
                print("%s app %s %d for %s %s" % (e["model"], a["package"], a["version_code"], ",".join(a["lumen"]), a["apk"].rsplit("/", 2)[1]))
        return 0
    sys.exit(__doc__)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
