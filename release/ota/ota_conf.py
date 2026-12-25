#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""ota_conf.py: the OTA data of a device, devices/<codename>/ota.conf, and what every tool of release/ota
shares (tools/release/README.md). As a program:

  ota_conf.py [--root DIR] CODENAME            print the parsed ota.conf, the channels (open or closed) and the
                                               keys folder
  ota_conf.py [--root DIR] CODENAME KEY        one value
  ota_conf.py version-code VERSION             the version code of x.y.z, x.y.z-betaN or x.y.z-rcN

Format: data only, never sourced. One key=value per line, '#' starts a comment line, empty lines allowed; a key
appears at most once, unknown keys are an error; a list is space-separated. Keys (all required unless marked):
  wire_id            the device id in OTA metadata and manifests: pre-device=, "device"; equal to the registry's
                     installer_id, and to its ota_wire_id once ota_engine is update_engine
  super_group        NAME=SIZE: system's super group without slot suffix and its maximum size in bytes (lpdump)
  vabc               yes: Virtual A/B compression (lz4, as the Z9X); no: legacy uncompressed snapshots
                     (virtual_ab_compression=false: the vendor's ro.virtual_ab.compression.enabled=false)
  sig_size           RSA signature size in bytes: 512 (an RSA-4096 OTA key)
  manifest_tag       the one fixed pre-release tag that holds update-<channel>.json and .sig (never "latest")
  package_tag        the per-version pre-release tag of the packages, with {version} (e.g. z9x-hb-{version})
  repo               the GitHub repository, owner/name
  ab_ota_partitions  the static partitions update_engine copies from the running slot (ro.product.ab_ota_partitions
                     of the image, comma-separated there): exactly the XGIMI set of the device's models in
                     vendors/xgimi/modules/lumen-fwcopy (fwset.py), never vbmeta, never a dynamic partition, no mboot on the HB
  scanner            optional: the check of a finished public image, release/ota/check_finished.py, run as: python3 -B SCANNER
                     --model CODENAME IMAGE --dump DUMP_EROFS (exit 0 = it may go out). Without one no package is made
  stage_channel      optional: a channel that may also list the packages of another channel of this device
                     (staged rollout: test units first; the device itself only checks its own channel)
The channels themselves are the registry's 'channel' list (devices/<codename>/device.conf); each starts with
wire_id followed by '-', none is a Z9X channel. The private OTA key is <keys_dir>/ota/ota.pk8 of the registry, on
the signing computer only; its certificate must be devices/<codename>/certs/ota.x509.pem.

Public channels: every channel except stage_channel stays closed until devices/<codename>/install/OTA_RESULTS.tsv
records the device tests of PUBLIC_TESTS as passed (OTA_CLIENT.md, section 6 and R2). The stage channel is always
open. Format of that file: '#' starts a comment line, empty lines allowed; each row is 5 tab-separated fields:
  test     T1..T9 (OTA_CLIENT.md, section 6)
  result   pass or fail
  date     YYYY-MM-DD
  build    the ro.lumen.build_id the test ran on
  note     free text without tabs (may be empty)
Rows are only appended. The last row of a test decides, so a later fail closes the channels again.

Version code (decision O1, 2026-11-04): x*1000000 + y*10000 + z*100 + n, y and z below 100, n = the beta
number (1..49), 50 + the rc number (rc1..rc48) or 99 for the final release: 1.0.8-beta1 = 1000801,
1.0.8-rc1 = 1000851, 1.0.8 = 1000899.
"""
import atexit
import datetime
import hashlib
import os
import re
import shutil
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))   # the tree
TOOLS = os.path.join(ROOT, "tools", "devices")  # the registry library
sys.path.insert(0, TOOLS)
sys.path.insert(0, HERE)
import devices  # noqa: E402
import fwset  # noqa: E402

FOLDER = "release/ota"
KEYS = ("wire_id", "super_group", "vabc", "sig_size", "manifest_tag", "package_tag", "repo",
        "ab_ota_partitions")
OPTIONAL = ("scanner", "stage_channel", "last_copy")
LISTS = ("ab_ota_partitions", "last_copy")
# never in ab_ota_partitions: the AVB root (an update never writes vbmeta) and the dynamic partitions (in super, not
# copied as static ones). mboot is the model's data in vendors/xgimi/modules/lumen-fwcopy (2026-11-15: the XGIMI set is
# copied like XGIMI's own update; the HB keeps it out by decision O3), checked by device() through fwset.py
NEVER_STATIC = ("vbmeta", "system", "vendor", "product", "system_ext", "odm", "vendor_dlkm", "odm_dlkm",
                "system_dlkm", "super", "userdata", "metadata", "misc")
# the Z9X channels and its manifest files (release/ota/make_manifest.py CHANNELS): never a channel of another device
Z9X_CHANNELS = ("stable", "public", "public-nogms", "public-beta")
KEY_RE = re.compile(r"^[a-z][a-z0-9_]*$")
VERSION_RE = re.compile(r"(\d+)\.(\d{1,2})\.(\d{1,2})(?:-(beta|rc)(\d{1,2}))?")
DPI_OFF = ("virtual_ab=true\nvirtual_ab_compression=false\n"
           "super_partition_groups={g}\n{g}_size={size}\n{g}_partition_list=system\n")
DPI_ON = ("virtual_ab=true\nvirtual_ab_compression=true\nvirtual_ab_compression_method=lz4\n"
          "super_partition_groups={g}\n{g}_size={size}\n{g}_partition_list=system\n")


# the device tests that must pass before any channel other than stage_channel takes a manifest: T7 a real OTA a to b.
# Until 2026-11-04 also T5 (the MBOOT fallback drill, R2) and T6 (the rollback drills, R1); the user dropped those
# drills on 2026-11-04 ("Собери уже релиз ... и выложи", after the real OTAs beta3 -> beta4 -> beta5 on the HB).
PUBLIC_TESTS = ("T7",)
RESULTS = "install/OTA_RESULTS.tsv"


class OtaError(Exception):
    pass


def temp_dir(prefix="lumen-ota-"):
    """A new temp dir that is removed when the program exits (also on die). Only this dir is ever removed."""
    d = tempfile.mkdtemp(prefix=prefix)
    atexit.register(shutil.rmtree, d, True)
    return d


def version_code(v):
    """The version code of a version string (O1), or OtaError."""
    m = VERSION_RE.fullmatch(v or "")
    if not m:
        raise OtaError("version %r: expected x.y.z, x.y.z-betaN or x.y.z-rcN (y, z below 100)" % v)
    x, y, z, kind, n = m.group(1), m.group(2), m.group(3), m.group(4), m.group(5)
    if kind == "beta":
        if not 1 <= int(n) <= 49:
            raise OtaError("version %s: beta number 1..49" % v)
        n = int(n)
    elif kind == "rc":
        if not 1 <= int(n) <= 48:
            raise OtaError("version %s: rc number 1..48" % v)
        n = 50 + int(n)
    else:
        n = 99
    return int(x) * 1000000 + int(y) * 10000 + int(z) * 100 + n


def parse(path):
    """devices/<codename>/ota.conf -> dict (list keys split); OtaError with every reason."""
    vals, errs = {}, []
    with devices.layered.open_text(path) as f:
        for n, line in enumerate(f, 1):
            line = line.rstrip("\n")
            if not line.strip() or line.startswith("#"):
                continue
            if "=" not in line:
                errs.append("%s:%d: not key=value" % (path, n))
                continue
            k, v = line.split("=", 1)
            if not KEY_RE.match(k) or k not in KEYS + OPTIONAL:
                errs.append("%s:%d: unknown key %r" % (path, n, k))
            elif k in vals:
                errs.append("%s:%d: %s given twice" % (path, n, k))
            elif not re.match(r"^[A-Za-z0-9 ._:/=,{}-]*$", v):
                errs.append("%s:%d: %s: character outside the allowed set" % (path, n, k))
            else:
                vals[k] = v
    for k in KEYS:
        if k not in vals:
            errs.append("%s: missing %s" % (path, k))
    if errs:
        raise OtaError("; ".join(errs))
    c = {k: (v.split() if k in LISTS else v) for k, v in vals.items()}
    if not re.fullmatch(r"[a-z0-9]+", c["wire_id"]):
        errs.append("wire_id %r is not [a-z0-9]+" % c["wire_id"])
    m = re.fullmatch(r"([A-Za-z0-9_]+)=(\d+)", c["super_group"])
    if not m or re.search(r"_[ab]$", m.group(1)):
        errs.append("super_group %r: NAME=SIZE, the group without slot suffix" % c["super_group"])
    else:
        c["group"], c["group_size"] = m.group(1), int(m.group(2))
    if c["vabc"] not in ("yes", "no"):
        errs.append("vabc=%s, not yes or no" % c["vabc"])
    if c["sig_size"] != "512":
        errs.append("sig_size=%s: the OTA keys are RSA-4096 (512)" % c["sig_size"])
    else:
        c["sig_size"] = 512
    if c.get("scanner", "").startswith("/") or ".." in c.get("scanner", "").split("/"):
        errs.append("scanner %s: a path relative to the tree" % c["scanner"])
    for k in ("manifest_tag", "package_tag"):
        t = c[k].replace("{version}", "1.0.0")
        if not re.fullmatch(r"[a-z0-9][a-z0-9.-]*", t) or t == "latest" or re.match(r"v\d", t):
            errs.append("%s=%s: a lower-case tag that is never latest and never a Z9X v* tag" % (k, c[k]))
    if c["package_tag"].count("{version}") != 1:
        errs.append("package_tag %s: needs {version} once" % c["package_tag"])
    elif c["package_tag"].replace("{version}", "") == c["manifest_tag"]:
        errs.append("package_tag must differ from manifest_tag")
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", c["repo"]):
        errs.append("repo %s: owner/name" % c["repo"])
    parts = c["ab_ota_partitions"]
    if not parts or len(set(parts)) != len(parts):
        errs.append("ab_ota_partitions: empty or a partition twice")
    for p in parts:
        if not re.fullmatch(r"[a-z0-9_]+", p) or re.search(r"_[ab]$", p):
            errs.append("ab_ota_partitions: %r is not a partition name without slot suffix" % p)
        elif p in NEVER_STATIC:
            errs.append("ab_ota_partitions: %s is never in the list (an update never writes it)" % p)
    if errs:
        raise OtaError("%s: %s" % (path, "; ".join(errs)))
    return c


def dpi(conf):
    """The dynamic_partitions_info.txt of the device's payloads."""
    return (DPI_ON if conf["vabc"] == "yes" else DPI_OFF).format(g=conf["group"], size=conf["group_size"])


def expand(p):
    return os.path.realpath(os.path.expanduser(p))


def device(root, codename, publish=False):
    """The registry device with its ota.conf ('ota' key), its channels and its key folder, after every refusal:
    an update_engine device without ota_conf=yes (the Z9X), another engine (the Play 6: release/ota/block), no ota.conf,
    a wire id that is not the installer id or the registry's ota_wire_id, a Z9X channel, a shared key folder.
    publish=True (manifests, the release audit): the registry must already say ota_engine=update_engine."""
    try:
        reg = devices.load(root)
    except devices.RegistryError as e:
        raise OtaError(str(e))
    d = reg.get(codename)
    if d is None:
        raise OtaError("unknown device %r (devices.py list)" % codename)
    if d.get("ota_conf") != "yes" and d["ota_engine"] == "update_engine":
        raise OtaError("%s: no ota_conf=yes in its device.conf: its updates are made without --device (the Z9X "
                       "rules of %s), never from an ota.conf" % (d["name"], FOLDER))
    if d["ota_engine"] not in ("update_engine", "none"):
        raise OtaError("%s: ota_engine %s, these tools are for update_engine only" % (d["name"], d["ota_engine"]))
    rel = "devices/%s/ota.conf" % codename
    if not devices.layered.exists(os.path.join(root, rel)):
        raise OtaError("%s: no %s" % (d["name"], rel))
    c = parse(os.path.join(root, rel))
    want = fwset.update_list(d["models"])
    if want is None or c["ab_ota_partitions"] != want:
        raise OtaError("%s: ab_ota_partitions=%s, the XGIMI set of %s (vendors/xgimi/modules/lumen-fwcopy) is %s"
                       % (rel, " ".join(c["ab_ota_partitions"]), " ".join(d["models"]), " ".join(want or ["none"])))
    last = fwset.last_list(d["models"])
    if c.get("last_copy", []) != (last or []):
        raise OtaError("%s: last_copy=%s, the last copy of %s (vendors/xgimi/modules/lumen-fwcopy) is %s"
                       % (rel, " ".join(c.get("last_copy", [])) or "(none)", " ".join(d["models"]),
                          " ".join(last or []) or "(none)"))
    if c["wire_id"] != d["installer_id"]:
        raise OtaError("%s: wire_id %s is not the installer_id %s" % (rel, c["wire_id"], d["installer_id"]))
    if d["ota_engine"] == "none":
        if publish:
            raise OtaError("%s: the registry says ota_engine=none (devices/%s/device.conf is switched last): "
                           "nothing is published" % (d["name"], codename))
    elif d["ota_wire_id"] != c["wire_id"]:
        raise OtaError("%s: wire_id %s, the registry's ota_wire_id is %s" % (rel, c["wire_id"], d["ota_wire_id"]))
    for o in reg.values():
        if o["codename"] != codename and c["wire_id"] in (o["ota_wire_id"], o["installer_id"]):
            raise OtaError("%s: wire_id %s is also %s's id" % (rel, c["wire_id"], o["codename"]))
    chans = [x for x in d["channel"] if x != "none"]
    for ch in chans:
        if ch in Z9X_CHANNELS or not ch.startswith(c["wire_id"] + "-") or not re.fullmatch(r"[a-z0-9-]+", ch):
            raise OtaError("%s: channel %s is not one of this device's (%s-...)" % (d["name"], ch, c["wire_id"]))
    if publish and not chans:
        raise OtaError("%s: no channel in the registry" % d["name"])
    if c.get("stage_channel") and chans and c["stage_channel"] not in chans:
        raise OtaError("%s: stage_channel %s is not a registry channel" % (rel, c["stage_channel"]))
    refuse_keys(reg, codename, d["keys_dir"])
    kd = os.path.join(d["keys_dir"], "ota")
    refuse_keys(reg, codename, kd)
    return dict(d, ota=c, channels=chans, keys_ota=kd, root=root)


def refuse_keys(reg, codename, kd):
    """A key folder that is the directory of your keys itself (the Z9X release set), its ota folder, or another device's keys_dir."""
    real = expand(kd)
    z9x = expand(devices.layered.KEYS)
    bad = {z9x: "the directory of your keys itself (the Z9X release keys)", os.path.join(z9x, "ota"): "its ota folder"}
    for o in reg.values():
        if o["codename"] != codename:
            for p in (expand(o["keys_dir"]), os.path.join(expand(o["keys_dir"]), "ota")):
                bad.setdefault(p, "the keys of %s (%s)" % (o["name"], o["keys_dir"]))
    if real in bad:
        raise OtaError("key folder %s is %s: never for this device" % (kd, bad[real]))
    if not (real + "/").startswith(z9x + "/"):
        raise OtaError("key folder %s is not in the directory of your keys (LUMEN_KEYS)" % kd)


def tool(name):
    """A host tool: $NAME (upper case), PATH, then the build hosts' otatools folders."""
    p = os.environ.get(name.upper().replace(".", "_")) or shutil.which(name)
    if p:
        return p
    # e2fsprogs lies where only root looks, and Homebrew keeps it apart
    for d in ("~/lumen-builder-backup/otatools/bin", "~/otatools/bin", "~/lineage/out/host/linux-x86/bin", "/usr/sbin", "/sbin", "/opt/homebrew/opt/e2fsprogs/sbin", "/usr/local/opt/e2fsprogs/sbin"):
        d = os.path.expanduser(d)
        if os.access(os.path.join(d, name), os.X_OK):
            return os.path.join(d, name)
    raise OtaError("%s not found ($%s, PATH, ~/lumen-builder-backup/otatools/bin)" % (name, name.upper().replace(".", "_")))


def tool_env(path):
    """The environment for an otatools binary: LD_LIBRARY_PATH=<its folder>/../lib64 when that folder exists."""
    env = dict(os.environ)
    lib = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(path))), "lib64")
    if os.path.isdir(lib):
        env["LD_LIBRARY_PATH"] = lib + (":" + env["LD_LIBRARY_PATH"] if env.get("LD_LIBRARY_PATH") else "")
    return env


def props_text(b):
    out = {}
    for line in b.decode("utf-8", "replace").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            out[k.strip()] = v.strip()
    return out


PROP_FILES = ("/system/build.prop", "/system/system_ext/etc/build.prop", "/system/product/etc/build.prop")


def cat(img, path, dump=None):
    """A file of an erofs image (dump.erofs --cat, read only), or None when it is not there."""
    dump = dump or tool("dump.erofs")
    r = subprocess.run([dump, "--cat", "--path=" + path, img], capture_output=True)
    if r.returncode or not r.stdout:
        return None
    return r.stdout


# The inode type of `dump.erofs --path=P IMG`. Nothing is searched: the answer must be exactly the six lines that
# erofs-utils v1.9.1 (dump/main.c erofsdump_show_fileinfo, stdout) prints for an inode, each line matched whole against
# the grammar of its printf format, and only then the type field is read. The fields, with the source format they come
# from (U64 = PRIu64 digits, no sign, no leading zero, below 2**64; U32 = %u the same below 2**32):
#   Path : <P>                                       "Path : %s\n"  (erofs_get_pathname: must equal the path asked)
#   Size: U64  On-disk size: U64  <type>             "Size: %" PRIu64 "  On-disk size: %" PRIu64 "  %s\n", the type
#                                                    one of the 8 of file_category_types[erofs_mode_to_ftype()]
#   NID: U64   Links: U32   Layout: [0-4]   Compression ratio: R%
#                                                    "NID: %" PRIu64 "   " "Links: %u   " "Layout: %d   Compression
#                                                    ratio: %.2f%%\n"; the layout is the datalayout, 0..4
#                                                    (EROFS_INODE_FLAT_PLAIN .. EROFS_INODE_CHUNK_BASED, any other one
#                                                    makes the tool fail before it prints); R is the value the tool
#                                                    computes, (double)(100 * size) / (double)i_size, as %.2f ("nan",
#                                                    "-nan" for 0/0, "inf" for x/0), checked against Size and On-disk size
#   Inode size: (32|64)   Xattr size: U32            "Inode size: %d   " "Xattr size: %u\n"; the size of a compact or
#                                                    of an extended inode
#   Uid: U32   Gid: U32  Access: 0OOO/rwxrwxrwx      "Uid: %u   Gid: %u  " "Access: %04o/%s\n"; i_mode & 0777, and the
#                                                    9 characters of "rwxrwxrwx" with a '-' for each bit that is 0:
#                                                    they must be those of the octal number
#   Timestamp: T.NNNNNNNNN                           "Timestamp: %s.%09d\n"; T is strftime "%Y-%m-%d %H:%M:%S" of
#                                                    localtime(i_mtime) or, where localtime fails, "%lld" of (s64)i_mtime
#                                                    (17..19 digits); the nanoseconds are %09d, taken here only as 9
#                                                    digits (a u32 outside 0..999999999 can come only from a corrupt inode)
# `dump.erofs --version` must print, on stdout, exactly one line equal to one of DUMP_VERSIONS (the banner of
# erofsdump_print_version: "dump.erofs (erofs-utils) %s\n") and nothing on stderr; it is asked before every answer.
DUMP_VERSIONS = ("dump.erofs (erofs-utils) 1.9", "dump.erofs (erofs-utils) 1.9.1")
INODE_TYPES = {"regular file": "file", "directory": "dir", "symlink file": "link", "unknown type": "other",
               "char dev": "other", "block dev": "other", "FIFO file": "other", "SOCK file": "other"}
_U64 = r"(0|[1-9][0-9]{0,19})"
_U32 = r"(0|[1-9][0-9]{0,9})"
_LOCALTIME = (r"[0-9]{4,10}-(?:0[1-9]|1[0-2])-(?:0[1-9]|[12][0-9]|3[01]) (?:[01][0-9]|2[0-3]):[0-5][0-9]:(?:[0-5][0-9]|60)"
              r"|-?[1-9][0-9]{16,18}")
_INODE_LINES = (
    re.compile(r"Size: %s  On-disk size: %s  (.*)" % (_U64, _U64)),
    re.compile(r"NID: %s   Links: %s   Layout: ([0-4])   Compression ratio: (nan|-nan|inf|(?:0|[1-9][0-9]*)\.[0-9]{2})%%" % (_U64, _U32)),
    re.compile(r"Inode size: (32|64)   Xattr size: %s" % _U32),
    re.compile(r"Uid: %s   Gid: %s  Access: (0[0-7]{3})/([r-][w-][x-][r-][w-][x-][r-][w-][x-])" % (_U32, _U32)),
    re.compile(r"Timestamp: (%s)\.([0-9]{9})" % _LOCALTIME))


def _inode_fields(lines):
    """The type token of the five inode lines when every field is in its grammar and the derived ones agree, else
    (None, why)."""
    m = [rx.fullmatch(x) for rx, x in zip(_INODE_LINES, lines)]
    if not all(m):
        return None, "line %d is not the printed form of the inode layout" % (m.index(None) + 2)
    size, disk, tok = int(m[0].group(1)), int(m[0].group(2)), m[0].group(3)
    if size >= 1 << 64 or disk >= 1 << 64 or int(m[1].group(1)) >= 1 << 64 or int(m[1].group(2)) >= 1 << 32:
        return None, "a number out of its C type"
    if int(m[2].group(2)) >= 1 << 32 or int(m[3].group(1)) >= 1 << 32 or int(m[3].group(2)) >= 1 << 32:
        return None, "a number out of its C type"
    ts = m[4].group(1)
    if re.fullmatch(r"-?[0-9]+", ts):
        if not -(1 << 63) <= int(ts) < 1 << 63:
            return None, "the timestamp is out of its C type"
    else:
        y, mo, d = int(ts[:ts.index("-")]), int(ts[ts.index("-") + 1:][:2]), int(ts[ts.index("-") + 4:][:2])
        if d > [31, 29 if y % 4 == 0 and (y % 100 != 0 or y % 400 == 0) else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31][mo - 1]:
            return None, "the timestamp names a day the month does not have"
    num = (100 * disk) % (1 << 64)
    want = ("nan", "-nan") if size == 0 and num == 0 else ("inf",) if size == 0 else ("%.2f" % (float(num) / float(size)),)
    if m[1].group(4) not in want:
        return None, "the compression ratio is not the one of the sizes"
    mode = int(m[3].group(3), 8)
    if m[3].group(4) != "".join(c if mode >> (8 - i) & 1 else "-" for i, c in enumerate("rwxrwxrwx")):
        return None, "the access string is not the one of the access number"
    if tok not in INODE_TYPES:
        return None, "unknown inode type %r" % tok
    return tok, ""


def dump_banner(dump):
    """(ok, shown): ok when `dump --version` printed on stdout exactly one line of DUMP_VERSIONS and nothing on stderr;
    shown is what it printed, for the stop message. Asked every time, never cached."""
    try:
        r = subprocess.run([dump, "--version"], capture_output=True, timeout=30)
    except (OSError, subprocess.SubprocessError) as e:
        return False, "cannot run: %s" % e
    out = r.stdout.decode("utf-8", "replace")
    return r.returncode == 0 and r.stderr == b"" and out in [v + "\n" for v in DUMP_VERSIONS], \
        "stdout %r stderr %r rc %d" % (out, r.stderr.decode("utf-8", "replace"), r.returncode)


def kind_info(img, path, dump=None):
    """(type, why) of a path of an erofs image (dump.erofs --path, read only): type is "file" (regular), "link"
    (symlink), "dir", "other" or None when the path is not there; why says what made it "other" (else ""). dump.erofs
    --cat answers a symlink with its target, so a reader that wants a file asks for this first. The formatter must
    print the banner of DUMP_VERSIONS (asked right before, every time); the answer must be exactly the six lines above,
    the first being "Path : " + path as asked (a path with a newline is refused), with a trailing newline and nothing
    on stderr: anything else is "other". Only the type field of the second line is read, never searched."""
    dump = dump or tool("dump.erofs")
    ok, shown = dump_banner(dump)
    if not ok:
        return "other", "dump.erofs --version printed %s, not exactly one line of: %s" % (shown, ", ".join(DUMP_VERSIONS))
    if "\n" in path:
        return "other", "a path with a newline"
    r = subprocess.run([dump, "--path=" + path, img], capture_output=True)
    t = r.stdout.decode("utf-8", "replace")
    # not there: the tool failed, printed nothing, or printed only its "<E> ..." error lines (dump.erofs 1.9 exits 0)
    if r.returncode or all(x == "" or x.startswith("<E> ") for x in t.split("\n")):
        return None, ""
    if r.stderr:
        return "other", "dump.erofs printed on stderr: %r" % r.stderr.decode("utf-8", "replace")[:200]
    lines = t.split("\n")
    if len(lines) != 7 or lines[6] != "":
        return "other", "the answer is not exactly six lines"
    if lines[0] != "Path : " + path:
        return "other", "the answer names %r, not the path asked" % lines[0][len("Path : "):]
    tok, why = _inode_fields(lines[1:6])
    if tok is None:
        return "other", why
    return INODE_TYPES[tok], ""


def kind(img, path, dump=None):
    """kind_info without the reason."""
    return kind_info(img, path, dump)[0]


def published(dev, img, sums):
    """img is the system image a release published: sums (its SHA256SUMS) is signed with this device's OTA key
    (sums + ".sig") and lists img's sha256. An older release was built from an older tree, so this tree's scanner may
    refuse its files; the signed list is what proves it was checked and published then. Raises OtaError."""
    sig = sums + ".sig"
    if not (os.path.isfile(sums) and os.path.isfile(sig)):
        raise OtaError("%s: no SHA256SUMS + .sig of its release" % os.path.basename(img))
    pub = pubkey(tree_cert(dev), temp_dir())
    r = subprocess.run(["openssl", "dgst", "-sha256", "-verify", pub, "-signature", sig, sums], capture_output=True)
    if r.returncode:
        raise OtaError("%s is not signed with %s" % (sums, os.path.relpath(tree_cert(dev), dev["root"])))
    h = hashlib.sha256()
    with open(img, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    if (h.hexdigest(), os.path.basename(img)) not in [tuple(l.split()[:2]) for l in open(sums) if l.strip()]:
        raise OtaError("%s: its sha256 is not in %s" % (os.path.basename(img), sums))


def image_props(img, dump=None):
    """The effective props of a system image: system, system_ext, then product build.prop (the last one wins)."""
    out = {}
    for p in PROP_FILES:
        b = cat(img, p, dump)
        if b is not None:
            out.update(props_text(b))
    if not out:
        raise OtaError("%s: no build.prop (not a system image)" % img)
    return out


def check_image(dev, img, dump=None, scan=True):
    """The image is this device's public image with the OTA props: the device scanner passes (scan=False: only for the
    source of a delta that is a published release, see published()), then
    ro.lumen.ota.device = wire_id, ro.lumen.ota.gate=1, ro.product.ab_ota_partitions = ota.conf (a published source
    may also list ota.conf's last copy after it), the manifest URL on the manifest tag and a registry channel, a
    version with its O1 code. -> (props, channel)."""
    c, root = dev["ota"], dev["root"]
    if not os.path.isfile(img):
        raise OtaError("no %s" % img)
    if os.path.getsize(img) % 4096:
        raise OtaError("%s: size is not a multiple of 4096" % img)
    dump = dump or tool("dump.erofs")
    if scan and not c.get("scanner"):
        raise OtaError("%s: its ota table names no check of a finished image (scanner), so no update is made of it (tools/release/README.md)"
                       % os.path.basename(img))
    if scan:
        print("+ %s %s (the device's public-image check)" % (c["scanner"], os.path.basename(img)), flush=True)
    r = subprocess.run([sys.executable, "-B", os.path.join(root, c["scanner"]), "--model", dev["codename"], img, "--dump", dump], capture_output=True,
                       text=True) if scan else None
    if r is not None and r.returncode:
        tail = (r.stdout + r.stderr).strip().splitlines()[-6:]
        raise OtaError("%s: the device's public-image check refused it: %s" % (os.path.basename(img), " | ".join(tail)))
    p = image_props(img, dump)
    errs = []
    if p.get("ro.lumen.ota.device") != c["wire_id"]:
        errs.append("ro.lumen.ota.device=%s, not %s" % (p.get("ro.lumen.ota.device"), c["wire_id"]))
    if p.get("ro.lumen.ota.gate") != "1":
        errs.append("ro.lumen.ota.gate=%s, not 1 (no boot gate: never an OTA target)" % p.get("ro.lumen.ota.gate"))
    ab = [x for x in p.get("ro.product.ab_ota_partitions", "").split(",") if x]
    # a published delta source (scan=False) built before its last copy left update_engine's list
    # still names it there: that build's own update_engine copies it, as for its full update; the delta is system only
    old_list = not scan and c.get("last_copy") and ab == c["ab_ota_partitions"] + c["last_copy"]
    if ab != c["ab_ota_partitions"] and not old_list:
        errs.append("ro.product.ab_ota_partitions=%s, ota.conf says %s" % (",".join(ab), ",".join(c["ab_ota_partitions"])))
    url = p.get("ro.lumen.ota.manifest_url", "")
    base = "https://github.com/%s/releases/download/%s/" % (c["repo"], c["manifest_tag"])
    ch = None
    if not url.startswith(base) or not re.fullmatch(r"update-[a-z0-9-]+\.json", url[len(base):]):
        errs.append("ro.lumen.ota.manifest_url=%s, not %supdate-<channel>.json" % (url, base))
    else:
        ch = url[len(base) + len("update-"):-len(".json")]
        if dev["channels"] and ch not in dev["channels"]:
            errs.append("the image reads channel %s, the registry has %s" % (ch, " ".join(dev["channels"])))
        elif not ch.startswith(c["wire_id"] + "-") or ch in Z9X_CHANNELS:
            errs.append("the image reads channel %s, not one of this device's" % ch)
    v = p.get("ro.lumen.version", "")
    try:
        vc = version_code(v)
        if p.get("ro.lumen.version_code") != str(vc):
            errs.append("ro.lumen.version_code=%s, %s needs %d (x*1000000 + y*10000 + z*100 + n)"
                        % (p.get("ro.lumen.version_code"), v, vc))
    except OtaError as e:
        errs.append(str(e))
    if not re.fullmatch(r"[A-Za-z0-9._-]+", p.get("ro.lumen.build_id", "")):
        errs.append("no ro.lumen.build_id")
    if errs:
        raise OtaError("%s: %s" % (os.path.basename(img), "; ".join(errs)))
    return p, ch


def results(dev):
    """devices/<codename>/install/OTA_RESULTS.tsv -> {test: (result, date, build, note)}, the last row of each
    test. A missing file is no results; a bad row is an OtaError."""
    rel = "devices/%s/%s" % (dev["codename"], RESULTS)
    path = os.path.join(dev["root"], rel)
    if not os.path.isfile(path):
        return {}
    out, errs = {}, []
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.rstrip("\n")
            if not line.strip() or line.startswith("#"):
                continue
            row = line.split("\t")
            if len(row) != 5:
                errs.append("%s:%d: %d fields, expected 5 (test, result, date, build, note)" % (rel, n, len(row)))
                continue
            t, r, d, b, note = row
            if not re.fullmatch(r"T[1-9]", t):
                errs.append("%s:%d: test %r is not T1..T9" % (rel, n, t))
            elif r not in ("pass", "fail"):
                errs.append("%s:%d: result %r is not pass or fail" % (rel, n, r))
            elif not date_ok(d):
                errs.append("%s:%d: date %r is not a past or present YYYY-MM-DD" % (rel, n, d))
            elif not re.fullmatch(r"[A-Za-z0-9._-]+", b):
                errs.append("%s:%d: build %r is not a build id" % (rel, n, b))
            else:
                out[t] = (r, d, b, note)
    if errs:
        raise OtaError("; ".join(errs))
    return out


def date_ok(d):
    """A real calendar date YYYY-MM-DD, not after today."""
    if not re.fullmatch(r"20\d\d-\d\d-\d\d", d):
        return False
    try:
        return datetime.date.fromisoformat(d) <= datetime.date.today()
    except ValueError:
        return False


def channel_open(dev, channel):
    """OtaError unless CHANNEL may take a manifest now: the stage channel always, every other channel only once
    the last row of each test of PUBLIC_TESTS in install/OTA_RESULTS.tsv says pass."""
    if channel == dev["ota"].get("stage_channel"):
        return
    res = results(dev)
    miss = ["%s %s" % (t, "%s on %s" % (res[t][0], res[t][2]) if t in res else "not recorded")
            for t in PUBLIC_TESTS if res.get(t, ("",))[0] != "pass"]
    if miss:
        raise OtaError("channel %s is public: it stays closed until devices/%s/%s records %s as passed (%s)%s"
                       % (channel, dev["codename"], RESULTS, ", ".join(PUBLIC_TESTS), "; ".join(miss),
                          "; use the stage channel %s" % dev["ota"]["stage_channel"]
                          if dev["ota"].get("stage_channel") else ""))


def tree_cert(dev, name="ota"):
    return os.path.join(dev["root"], "devices", dev["codename"], "certs", name + ".x509.pem")


def pem_der(pem):
    r = subprocess.run(["openssl", "x509", "-in", pem, "-outform", "DER"], capture_output=True)
    if r.returncode or not r.stdout:
        raise OtaError("%s is not a certificate" % pem)
    return r.stdout


def signing_key(dev, keys=None):
    """{pem, pk8, sha256} of the device's OTA key: the registry's <keys_dir>/ota (or KEYS after the same refusals),
    outside the tree, mode 700, pk8 mode 600 matching its certificate, which must be the tree's
    devices/<codename>/certs/ota.x509.pem. Nothing is printed of the key."""
    kd = keys or dev["keys_ota"]
    refuse_keys(devices.load(dev["root"]), dev["codename"], kd)
    sys.path.insert(0, os.path.join(ROOT, "tools", "sign"))
    import sign_tar  # noqa: E402  (keys-dir checks, read only)
    real = expand(kd)
    sign_tar.check_keys_dir(real)
    k = sign_tar.release_cert(real, "ota", "openssl", need_key=True)
    if k["der"] != pem_der(tree_cert(dev)):
        raise OtaError("%s/ota.x509.pem is not devices/%s/certs/ota.x509.pem: not this device's OTA key"
                       % (kd, dev["codename"]))
    return k


def pubkey(pem, tmp):
    out = os.path.join(tmp, "pub.pem")
    r = subprocess.run(["openssl", "x509", "-in", pem, "-pubkey", "-noout"], capture_output=True)
    if r.returncode:
        raise OtaError("cannot read %s" % pem)
    open(out, "wb").write(r.stdout)
    return out


def main(argv):
    root = ROOT
    if argv[:1] == ["--root"] and len(argv) > 1:
        root, argv = os.path.abspath(argv[1]), argv[2:]
    try:
        if len(argv) == 2 and argv[0] == "version-code":
            print(version_code(argv[1]))
            return 0
        if len(argv) in (1, 2):
            dev = device(root, argv[0])
            if len(argv) == 2:
                v = dev["ota"].get(argv[1])
                if v is None:
                    raise OtaError("unknown key %r" % argv[1])
                print(" ".join(v) if isinstance(v, list) else v)
                return 0
            for k in KEYS + OPTIONAL:
                if k in dev["ota"]:
                    v = dev["ota"][k]
                    print("%s=%s" % (k, " ".join(v) if isinstance(v, list) else v))
            print("# channels: %s" % (" ".join(dev["channels"]) or "none (registry)"))
            print("# keys: %s" % dev["keys_ota"])
            results(dev)   # a bad results file is an error here too
            for ch in dev["channels"]:
                try:
                    channel_open(dev, ch)
                    print("# channel %s: open" % ch)
                except OtaError as e:
                    print("# channel %s: closed (%s)" % (ch, e))
            return 0
    except OtaError as e:
        print("ota_conf: ERROR %s" % e, file=sys.stderr)
        return 1
    print(__doc__.split("\n\n")[0], file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
