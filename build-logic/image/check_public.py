#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""check_public.py: the one public-image check of every model: may this system image be published? What a model's
image must and must not hold is model data (its rules file); this file names no model.

  check_public.py --model CODE IMAGE [--dump DUMP_EROFS] [--room BYTES] [--no-signers] [--stock DIR|LIST]...
  check_public.py --model CODE IMAGE_ROOT [--stock DIR|LIST]...
  check_public.py --make-stock OUT --model CODE SOURCE_ZIP
  check_public.py --make-base OUT --model CODE BASE_IMAGE
  check_public.py --make-keys OUT --model CODE BASE_IMAGE

IMAGE is a system image file (mode image): the OTA tools' scanner (release/ota/ota_conf.py check_image runs it with
--model and --dump before a payload or a manifest is made) and the check before a release's SHA256SUMS is signed.
IMAGE_ROOT is a folder, a composed image's file tree (mode tree, at compose time). Both modes read the same bound
lists (deny by default: a missing, empty, short, changed, foreign or stale list refuses the image):
  - a stock list (*.stock) per stock source of the model's family: the sha256 of every non-empty stock file and of
    every non-empty entry of a stock APK / JAR / APEX / compressed APEX / zip (a zip inside one too), made by
    --make-stock from the source itself: an official FULL OTA zip registered in the family's stock table (the
    stock-scan row: sha256 of the zip, the models it is the firmware of, their vendor_firmware version of the
    registry, its file systems, the hash count and the sha256 of the list's body), whose payload.bin it unpacks (full
    operations only, each operation and each partition image checked against the payload's sha256) and whose file
    systems (erofs: fsck.erofs, ext4: debugfs) it reads; the list's head names that source, and the scan refuses a list
    whose source, models, version, file systems or reader are not the table's, whose count or body sha256 is not the
    table's, and a table source without its list; the table also names the file systems every source must have and,
    for every model of the family with updates, each of its vendor_firmware versions needs a source;
  - the base list (*.base) of the model's base: every path of the public base the recipe composes on with its inode
    type (a folder, a file with its sha256 and the sha256 of its zip entries, a link with its target, another kind)
    and its owner row (mode, uid, gid and security.capability, read from the base image's own inodes), and the bytes
    of the files a recipe edits in place (CARRY: prop files,
    mac_permissions), made by --make-base from the base image itself (its sha256 must be the recipe's
    base_pin; read like a stock file system), bound to the base row of the base key table (the pin, the hash count and
    the sha256 of the list's body) the base row of the rules names.
The lists are looked up in the --stock folders or files, else $LUMEN_STOCK, else ~/lumen-stock. --make-keys writes
the base's key table (the base row with the base list's count and body sha256; the AOSP key of every APEX and the
certificate of every APK not on the AOSP test platform certificate, the package of every APK on it, each row with
its path in the base) from the base image itself.
Read only: an erofs image through dump.erofs (--dump, else $DUMP, PATH), an ext4 image through one debugfs rdump into
a temp folder (E2FS=<dir>, Homebrew e2fsprogs, PATH), a tree as it is; a source or a base image through fsck.erofs
($FSCK_EROFS, PATH) or debugfs into a temp folder ($TMPDIR, deleted after). Exit 0: the image may be published; 1: it
may not (every finding listed); 2: usage.

RULES: image/public.tsv in the model's folder devices/<code>/, else in the nearest family folder its device.conf
includes (tools/devices/layered.py find). One op per row, OP<TAB>ARG..., '#' starts a comment line; an argument
"-" is nothing, \\t in it a tab and \\n a new line; {NAME} is a value of the run, {NAME!r} its repr, {NAME!e} it
regex-escaped, {prop:KEY} the image's effective prop KEY (None when unset; {prop?:KEY}: "" then), {{ and }} braces.
Values: model, root (the tree), img, name (its file name), size, mode (image or tree), msg (the text a report line
shows), n (findings so far), n_<group> (rows of the group so far) and what the ops below set. Paths in an image are
absolute (/system/...): {path} is one, {rel} the same without the leading /, {src} a path in the tree.
The rows run in order:
  report KIND TEMPLATE          how the run reports: ok (an info line), fail (a finding, printed when found), head
                                and each (the findings at the end), after (always at the end), bad or good (the last
                                line); unset kinds print nothing (ok: the text itself)
  msg GROUP.EVENT TEMPLATE      the text of EVENT for the rows of GROUP
  if COND / elif COND / else / end   COND: terms that must all hold: mode=image|tree, prop:KEY=VALUE,
                                prop:KEY!=VALUE, clean (no finding yet), clean:MARK (none since the row since MARK),
                                has:NAME (the value is set); !TERM negates
  since MARK                    remember the number of findings
  say TEMPLATE                  an info line
  stop TEMPLATE                 end the run at once (exit 1)
  let NAME TEMPLATE             a value
  fs erofs|ext4|dir             how IMAGE is read
  tool STOP                     the reader's tool is there, else stop with STOP
  open STOP                     read an ext4 image now ({stderr} of a failed rdump)
  name STOP RX...               version = group 1 of the last RX the file name matches, else stop
  magic OFFSET HEX OK FAIL fatal|error   the bytes HEX at OFFSET of the file
  size MAX OK FAIL              the file has at most MAX bytes (--room replaces MAX): {room}, {left} (MiB)
  word NAME FILE                the first word of a tree file
  confkey NAME FILE KEY STOP    the value of the first KEY= line of a tree file: None when absent, or stop with STOP
  code NAME o1|xyz VERSION      the version code of VERSION (o1: ota_conf.version_code, xyz: x*10000+y*100+z)
  otaconf parse|device ARG ERROR   the OTA data: ota_conf.parse of the tree file ARG, or ota_conf.device of the model
                                ARG; sets ota, wire_id, repo, manifest_tag, ab_csv, last_copy_csv ("," lists; None
                                when empty); ERROR ({error}) when it refuses (ota stays None)
  table NAME SHA TEXT / table-py NAME PYFILE ATTR   a table sha256 -> what (rows, or a dict/list of a tree module)
  scan SUMMARY TABLE TEMPLATE ...   every regular file hashed; one whose sha256 is in a TABLE is a finding ({path},
                                {what}); SUMMARY: {files}, {bytes}, {n_TABLE}
  same GROUP PATH SRC           PATH is a regular file with the bytes of SRC: missing, differs, owner (owned by uid 0,
                                checked when set: {st}), ok ({sha16}, {mode})
  repo-same A B DIFFERS SAME MISSING   two tree files hold the same bytes (when A exists)
  absent GROUP PATH             nothing at PATH: found
  present GROUP PATH            a file at PATH: missing
  named base|base+links|suffix|suffix+links|re each|list TEMPLATE NAME...   no file named NAME (base+links: links
                                too), or whose path ends in NAME (suffix+links: links too), or whose name fullmatches
                                the regex NAME (re: links too); each: a finding per file, list: one for all ({list})
  prop-files TEMPLATE NAMERX KEYRX...   no file of the image whose name fullmatches NAMERX sets a key that
                                fullmatches a KEYRX ({key}, {got})
  base GROUP KEYS               read the base list of the model's base pin (the recipe's base_pin) whose count and
                                body sha256 are the ones the base row of the base key table KEYS names: bad
                                ({why}); ok ({base16}, {base_files}, {list})
  recipe-files GROUP NAMES NS OWN AREARX...   deny by default, over every path of the image with its inode type (a
                                regular file, a folder, a link, a device, fifo or socket: the reader's own listing):
                                every path that is no folder in a Lumen place (its
                                path fullmatches an AREARX or /system/etc/<a word of NS>/.*, a part of it has a word of
                                NS in it (any case), or a part is a name of the tree
                                TSV NAMES: every old and new name of its apk, file, name, merge and move rows) is a
                                path the model's recipe places (its public plans: build.py plan_made), a path of the
                                base, or an extracted lib/<isa>/*.so (the bytes of its own entry) of such an APK:
                                unplaced (a regular oat/odex/vdex/art file is the oat-allow row's); any other path of
                                the image that is none of those and no regular APK or APEX (the signer rows'): new
                                ({path}); a path neither the base's nor placed that is no regular file (a link, whatever
                                its name: no recipe step makes a link; a device, fifo or socket), a path a step makes
                                that holds no file of known bytes (a folder of a mkdir row) but is no folder, a regular
                                APK or APEX at a new path with the bytes of a base file, a new folder no step makes with
                                no file of the recipe or the base below it: kind ({why}); every APK the
                                recipe places
                                is in the image: missing ({path}); and every file at a path the recipe places or edits
                                holds what the plan puts there, read from the plan's steps (plan_expect): a staged tree
                                file byte for byte, or a base file the base list carries the bytes of, each after the
                                plan's own 'apply' scripts, props.py write recipes and append rows over it, replayed on
                                a scratch copy (the image's build id and source commit fill the build's UTCMIN and
                                LUMEN_SOURCE_COMMIT), the base signing's mac_permissions rewrite (the AOSP test platform
                                certificate moved to the model's), the base's bytes with the appended bytes after them
                                (a base file the list carries no bytes of), an empty placeholder, an empty zip, a pinned
                                build (gmsprops, prebuilt), the privapp list check_privapp.py gen makes of the image's
                                own APKs, or a built APK (stage) that verifies on the certificates OWN (tree PEM globs)
                                only; anything else is unbound; a folder, a link or another kind where the plan puts a
                                file, too: content ({why}); a file of known bytes every placing plan puts there missing:
                                missing; every other path
                                of the base is of the base's inode type there (a folder where the base has a file or a
                                link, a file or a link where it has a folder ... is refused), a file the base's own bytes
                                (sha256), a link the base's link target there (an APK or APEX: the signer rows, a
                                compiled file: oat-allow, a file of the recipe's framework fix; an APK or APEX with other
                                bytes only where the recipe has a base signing step): inherited ({why}); every path of
                                the base the image lacks is one a step of the composing plan the image is closest to
                                takes out (a remove list, rm, cleanup, unpack_capex; a later placement brings it back; a
                                compressed APEX whose APEX the base signing writes): deleted ({why}), and none of those
                                is in the image, whatever its bytes or signer: removed ({why}); every path has the owner,
                                mode and capability a step of the recipe declares there, else the base's at a path of
                                the base (a link: its owner), else root's without setuid, setgid, sticky or a group or
                                other write bit; a path the recipe places without declaring them is refused, and
                                nowhere a setuid or setgid bit or a file capability the base does not have at that
                                path: meta ({why}); ok
                                ({n} Lumen files, {apks} placed APKs, {checked} placed or edited files checked, {same}
                                base files, {links} base links, {dirs} base folders, {signed}, {fw}, {owned} paths
                                owned, {deleted} base paths taken out)
  recipe-prop GROUP KEY=SAFE... KEY has a safe value, whatever the plans say (SAFE: values joined by '|'; '-': KEY is
                                unset; 'base' among them: a named exception, the plans give no value and the image keeps
                                the pinned base's own value, base ({key}, {got})); that value is the one the public
                                plans of the recipe give it (the props.py apply edit files, vendor rows and MORE= files
                                of every plan: one value, else recipe ({key}, {got}); not safe: unsafe ({key}, {got},
                                {safe})); the image's effective KEY is that value: bad ({key}, {got}, {want}); and every
                                prop file of the image (.*\\.prop, prop.default) that sets KEY sets that value: file
                                ({rel}, {key}, {got}, {want})
  oat-allow GROUP               deny by default, every .odex / .vdex / .art / .oat file of the image is the base's own
                                bytes at its path or the file the recipe's framework= fix puts there (tools/base_patch/
                                framework.tsv, patched sha256): bad ({why}); ok ({base}, {staged}). No structural
                                acceptance: the bases are built once and pinned with their dexpreopt output, a compose
                                runs no dex2oat, so a Lumen app has no oat file in an image (ART compiles it on the
                                projector)
  apk-allow GROUP LUMEN OWN KEYS PREBUILT   deny by default, bound to the path, every APK of the image: has a
                                manifest (notapk, {why}); is a pinned prebuilt of PREBUILT at a path the recipe places;
                                else (no Lumen package) the base's own bytes at that path; else verifies (APK Signature
                                Scheme v2 / v3 / v3.1, RSA, content digest: invalid, {why}) and is signed by
                                certificates of OWN (tree PEM globs) only, at a path of the base the recipe does not
                                place only as the base signing's copy of the package the base key table's resign row
                                names there (path, {why}); or (no Lumen package, at a path the recipe places) by
                                exactly the certificate the base key table KEYS names for that path and package; else
                                signer (a Lumen package, {got}) or unknown ({got}); ok ({n}, {pinned}, {base}, {basekey}).
                                LUMEN: the Lumen package prefixes, a comma list (com.example.); S1 is the tuple
                                LUMEN_PREFIXES of tools/devices/check_device_signers.py (its rule 5)
  apex-allow GROUP KEYS OWNDIR  deny by default, bound to the path, every APEX / compressed APEX of the image: the
                                base's own bytes at that path (or, where the recipe unpacks the base's compressed APEX,
                                its original_apex), else its container verifies (invalid,
                                {why}) and it is signed with its payload key by the model's own key of its name
                                (OWNDIR/<name>.x509.pem and .avbpubkey) or by exactly the certificate and payload key
                                the base key table KEYS names for its name at that path (or its compressed APEX's);
                                else other ({name}, {got}, {key}); at a path of the base the recipe does not place
                                only where the recipe has a base signing step: path ({why}); its payload
                                (a compressed APEX: its original_apex's, whose container is signed the same way and
                                names the same apex_pubkey) verifies on that payload key (tools/sign/apexlib.py
                                avb_verify: the vbmeta signature, the hashtree over the payload and the embedded key):
                                payload ({why}); ok ({base}, {basekey}, {release}, {keys})
  apk-foreign-certs TEMPLATE OWN OTHERS   no APK / APEX names a certificate of OTHERS that is none of OWN ({cert})
  mode GROUP MODE PATH          PATH has MODE: bad
  pin GROUP PATH WANT BASE ABSENT UID MODE   the sha256 of PATH ({got}; ABSENT when missing) is WANT ({want}) and
                                not BASE ({base}), with UID and MODE when given: base, differs, owner ({st}), ok
  placeholder GROUP PATH        an empty file at PATH: missing, big ({bytes})
  apk GROUP PATH zip|pk         an APK at PATH (zip: one with AndroidManifest.xml; pk: PK at its start): missing,
                                notapk, ok ({sha16})
  apk-libs GROUP PATH ABI       an APK whose lib/ABI/*.so are stored and start on 4096 (mapped from the APK): missing,
                                notapk, nolibs, unaligned ({list}), ok ({sha16}, {n})
  applets GROUP PATH OPT... -- TOOL...   every <folder of PATH>/TOOL a link to PATH's name, PATH holds every OPT:
                                links ({list}), missing, lacks ({list}), ok ({n}, {sha16})
  otacerts PATH DEVICE NAMES FOREIGN   PATH is what release/ota/make_otacerts.py builds for DEVICE: build ({tail});
                                missing when set, else a missing file counts as empty; with otacerts.notzip set also
                                a zip of exactly the entries NAMES (comma list: names {names}), no private key
                                (privkey), certificates only (notcert), none of the FOREIGN globs (foreign: {cert});
                                ok ({n}: certificates of other key sets checked)
  run PATH SCRIPT TEMPLATE      python3 SCRIPT on the file PATH (when it is one) passes, else TEMPLATE ({out})
  aot-ref PATH ISA FILTER / aot GROUP APK   the APK has oat/ISA/<name>.odex and .vdex, compiled FILTER against the
                                boot image of the odex PATH (tools/lumen/lumen_checks.py oat_keys): missing, bad
                                ({filter}, {sums}, {base})
  signers SCRIPT FAIL OK        python3 SCRIPT on every APK (skipped with --no-signers): FAIL ({n}, {rc}), OK ({tail})
  stock-scan TABLE PREBUILT FILE ENTRY BAD   (both modes, after base) no non-empty file, nor non-empty entry of an
                                APK / JAR / APEX / compressed APEX / zip (a zip inside one too, two levels), that is not
                                byte-equal at its path in the base has the sha256 of a stock file or stock entry,
                                read from the stock list of every source of the tree TSV TABLE (need FILE_SYSTEMS;
                                sha256 kind models version dirs count list what), whatever its size (a 35-byte config
                                is a stock file too), unless the base carries those bytes (a file or an entry of the
                                bound base list: public, no stock leak); the entries of the APKs of the PREBUILT table
                                whose sha256 is pinned there count as public; a list that is missing (named by its
                                source, models, version, count and body sha256), unbound or wrong, a table row that
                                lacks a needed file system, a vendor_firmware of a model of the family with updates
                                that no row covers are BAD ({why}) and nothing is scanned; sets files, new, stock,
                                stock_new, lists
  props kv|line NEED STOP MISSING FILE...   the effective props of the FILEs (the last line of a key wins; kv: key
                                and value stripped, line: the line); NEED (comma list) must exist, else stop with STOP;
                                MISSING: a finding per missing FILE
  prop GROUP KEY VALUE          bad ({key}, {got}, {want})
  prop-re KEY RX TEMPLATE       the prop ("" when unset) matches RX
  prop-in KEY TEMPLATE VALUE... the prop is one of the VALUEs
  prop-channel KEY RX TEMPLATE  the prop matches RX and its group 1 is no channel of ota_conf.Z9X_CHANNELS ({channel})
  propis KEY VALUE TEMPLATE     the prop is not VALUE
  noprop KEY TEMPLATE           the prop is unset
  noprefix PREFIX TEMPLATE      no prop starts with PREFIX (a finding per key)
  grep TEMPLATE RX FILE...      no stripped line of the FILEs matches RX ({line})
  model-prop KEY RX TEMPLATE    device = the prop: a model code (RX) with devices/<device>/build.conf
  show TEMPLATE KEY...          an info line, {list} = KEY=value, ...
Standard library only.
"""
import ast
import base64
import bz2
import errno
import fnmatch
import glob
import hashlib
import io
import json
import lzma
import os
import re
import shutil
import stat
import struct
import subprocess
import sys
import tempfile
import zipfile
import zlib

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
RULES = "image/public.tsv"
ZIPS = (".apk", ".jar", ".apex", ".capex", ".zip")
TOKEN = re.compile(r"\{\{|\}\}|\{([^{}]*)\}")
HEX64 = re.compile(r"[0-9a-f]{64}")
LEAST = 1           # every non-empty stock file and zip entry is listed and matched, whatever its size
DEPTH = 2           # zips inside zips read that many levels down (a compressed APEX's original_apex)
# the full operations of an update payload a FULL OTA is made of (update_engine InstallOperation.Type)
OPS = {0: "REPLACE", 1: "REPLACE_BZ", 8: "REPLACE_XZ", 6: "ZERO", 7: "DISCARD"}
READER = "zips %s, nested %d, least %d bytes; sources: payload.bin %s, erofs fsck.erofs, ext4 debugfs rdump" % (
    " ".join(ZIPS), DEPTH, LEAST, " ".join(OPS[k] for k in sorted(OPS)))
STOCK_HEAD = "# check_public stock list 5"
BASE_HEAD = "# check_public base list 8"
# the base files a recipe edits in place (the prop files props.py and first_start.py edit, the SELinux mac_permissions
# files the base signing moves to the model's certificate): the base list carries their bytes ('=' + base64 after the
# file's row), so the check replays those edits over the base's own bytes; a link row is '@' + the hex of its target,
# a folder row '/', another kind (a device, fifo or socket) '-': every path of the base has its inode type; right after
# its type row every path has its owner row '%MODE,UID,GID[,CAPABILITY]': the permission bits with setuid, setgid and
# sticky (octal), the owner and group, and the hex of its file capability (security.capability) when it has one
CARRY = re.compile(r".*\.prop|prop\.default|.*_mac_permissions\.xml")
LINK_ROW, DATA_ROW, DIR_ROW = re.compile(r"@(?:[0-9a-f]{2})+"), re.compile(r"=[A-Za-z0-9+/]*={0,2}"), "/"
META_ROW = re.compile(r"%([0-7]{4}),([0-9]+),([0-9]+)(?:,((?:[0-9a-f]{2})+))?")
# setuid and setgid: no path of an image has them unless the base has the same bits at that path
SETID = 0o6000
# a path neither the base's nor placed by a step with a declared owner and mode (a regular APK on the model's key at a
# new path, a placed APK's extracted library, a folder above them) is root's, without setuid, setgid, sticky, a file
# capability, or write access for its group or others
LOOSE = 0o7022
# the file types of an erofs directory entry (dump.erofs --ls TYPE): anything else is a device, fifo or socket
EROFS_KIND = {1: "file", 2: "dir", 7: "link"}
# the test platform certificate of the AOSP build the bases are made with; the base signing (tools/devices/
# sign_device.py stage_base) moves the mac_permissions files from it to the model's own (tools/sign/keymap.json)
TEST_PLATFORM, KEYMAP = "tools/sign/testcerts/platform.x509.pem", "tools/sign/keymap.json"
STOCK_ENV, STOCK_HOME = "LUMEN_STOCK", "~/lumen-stock"
EROFS_MAGIC, EXT4_MAGIC = bytes.fromhex("e2e1f5e0"), b"\x53\xef"   # at 1024 and at 1080
# the compiled output of dex2oat (an APK's or a jar's oat/<isa>/ files, the boot image): matched by bytes, never by shape
OAT_EXT = (".odex", ".vdex", ".art", ".oat")
EMPTY_ZIP = b"PK\x05\x06" + b"\0" * 18          # what tools/build/tree.py zip-empty writes (zipfile, no entry)
# the native libraries of an APK the build extracts next to it: <app folder>/lib/<isa>/<name>.so
LIB = re.compile(r"(.*)/lib/[^/]+/([^/]+\.so)")
USAGE = ("usage: check_public.py --model CODE IMAGE [--dump DUMP_EROFS] [--room BYTES] [--no-signers] [--stock DIR]...\n"
         "       check_public.py --model CODE IMAGE_ROOT [--stock DIR]...\n"
         "       check_public.py --make-stock OUT --model CODE SOURCE_ZIP\n"
         "       check_public.py --make-base OUT --model CODE BASE_IMAGE\n"
         "       check_public.py --make-keys OUT --model CODE BASE_IMAGE")


def sha_bytes(b):
    return hashlib.sha256(b).hexdigest()


def lkind(p):
    """file, dir, link or other: the inode type of the path P itself (lstat, a link is never followed)"""
    m = os.lstat(p).st_mode
    return "link" if stat.S_ISLNK(m) else "dir" if stat.S_ISDIR(m) else "file" if stat.S_ISREG(m) else "other"


def kind_text(kind, target=None):
    """how a finding names an inode type"""
    return {"file": "a regular file", "dir": "a folder", "link": "a link to %s" % target,
            "other": "a file of another kind (a device, fifo or socket)", None: "nothing"}[kind]


def sha_file(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def meta_text(m):
    """how a finding names an owner row (mode, uid, gid, capability bytes or None)"""
    if m is None:
        return "no owner and mode"
    return "%04o %d:%d%s" % (m[0], m[1], m[2], " with the capability %s" % m[3].hex() if m[3] else "")


def meta_row(m):
    return "%%%04o,%d,%d%s" % (m[0], m[1], m[2], "," + m[3].hex() if m[3] else "")


# the inode types of an erofs inode's i_mode (S_IFMT) and of a debugfs stat
IFMT = {0o100000: "file", 0o040000: "dir", 0o120000: "link"}
XATTR_SECURITY = 6      # erofs xattr name index of "security."


def erofs_meta(img, nids, kinds):
    """{path: (mode, uid, gid, capability)} of the erofs image IMG, read from its own inodes: the superblock's block
    size, meta_blkaddr and xattr_blkaddr, the compact (32 bytes) or extended (64 bytes) inode at meta_blkaddr + nid * 32
    of every path of NIDS (the nid of its directory entry), its inline and shared extended attributes (the value of
    security.capability, None without one); the inode type must be the one of KINDS. RuntimeError on an image this
    reader cannot read (another layout: 48-bit or metabox inodes, long xattr name prefixes, a damaged inode)"""
    out = {}
    with open(img, "rb") as f:
        f.seek(1024)
        sb = f.read(128)
        if len(sb) < 128 or sb[:4] != EROFS_MAGIC:
            raise RuntimeError("%s: no erofs superblock" % img)
        bits = sb[12]
        meta, xattrs = struct.unpack_from("<II", sb, 40)
        incompat = struct.unpack_from("<I", sb, 80)[0]
        if not 9 <= bits <= 16 or incompat & 0x180:
            raise RuntimeError("%s: an erofs layout this reader does not read (block bits %d, incompat 0x%x)" % (
                img, bits, incompat))

        def read(off, n):
            f.seek(off)
            b = f.read(n)
            if len(b) != n:
                raise RuntimeError("%s: an inode or xattr past the end of the image" % img)
            return b

        def entry(off):
            nl, idx, vs = struct.unpack("<BBH", read(off, 4))
            return idx, read(off + 4, nl), read(off + 4 + nl, vs), (4 + nl + vs + 3) & ~3
        for p, nid in nids.items():
            at = (meta << bits) + (nid << 5)
            ino = read(at, 32)
            fmt, icount, mode = struct.unpack_from("<HHH", ino, 0)
            if fmt & 1:
                ino = read(at, 64)
                uid, gid = struct.unpack_from("<II", ino, 24)
                size = 64
            else:
                uid, gid = struct.unpack_from("<HH", ino, 24)
                size = 32
            if fmt & ~0x1f or IFMT.get(mode & 0o170000, "other") != kinds.get(p):
                raise RuntimeError("%s: the inode of %s (nid %d) is no %s inode" % (img, p, nid, kinds.get(p)))
            cap = None
            if icount:
                n = 12 + (icount - 1) * 4
                xb = read(at + size, n)
                shared = xb[4]
                found = []
                o = 12 + 4 * shared
                if o > n:
                    raise RuntimeError("%s: the xattrs of %s are damaged" % (img, p))
                while o < n:
                    idx, name, val, step = entry(at + size + o)
                    found.append((idx, name, val))
                    o += step
                if o != n:
                    raise RuntimeError("%s: the inline xattrs of %s run past their size" % (img, p))
                for i in struct.unpack_from("<%dI" % shared, xb, 12):
                    found.append(entry((xattrs << bits) + i * 4)[:3])
                for idx, name, val in found:
                    if idx & 0x80:
                        raise RuntimeError("%s: %s has an xattr with a long name prefix" % (img, p))
                    if idx == XATTR_SECURITY and name == b"capability":
                        cap = val
            out[p] = (mode & 0o7777, uid, gid, cap)
    return out


def debugfs_value(text, size):
    """the bytes of an xattr value as debugfs stat prints it: hex bytes ('01 00 ...') or a C string in quotes"""
    t = text.rstrip()
    if re.fullmatch(r"(?:[0-9a-f]{2} ?)+", t):
        b = bytes.fromhex(t.replace(" ", ""))
    elif len(t) >= 2 and t[0] == t[-1] == '"':
        b, s, i = bytearray(), t[1:-1], 0
        while i < len(s):
            if s[i] == "\\" and re.match(r"[0-7]{3}", s[i + 1:i + 4]):
                b.append(int(s[i + 1:i + 4], 8))
                i += 4
            elif s[i] == "\\" and i + 1 < len(s):
                b += s[i + 1].encode("utf-8", "surrogateescape")
                i += 2
            else:
                b += s[i].encode("utf-8", "surrogateescape")
                i += 1
        b = bytes(b)
    else:
        b = None
    if b is None or len(b) != size:
        raise SystemExit("check_public: debugfs printed an xattr value this reader cannot read: %r" % text[:80])
    return b


def ext4_meta(dbg, img, kinds):
    """{path: (mode, uid, gid, capability)} of every path of KINDS ({path: inode type}) in the ext4 image IMG, from one
    debugfs run of a 'stat' per path (its Mode, User and Group and its security.capability xattr); the inode type
    must be the one of KINDS; SystemExit on any error of debugfs or a path it cannot name"""
    paths = sorted(kinds)
    bad = [p for p in paths if '"' in p or "\\" in p or "\n" in p]
    if bad:
        raise SystemExit("check_public: %s: a path debugfs cannot name: %r" % (img, bad[0]))
    fd, cmd = tempfile.mkstemp(prefix="pubcheck.", suffix=".debugfs", dir=os.environ.get("TMPDIR"))
    try:
        with os.fdopen(fd, "w", encoding="utf-8", errors="surrogateescape") as c:
            for p in paths:
                c.write('stat "%s"\n' % p)
        r = subprocess.run([dbg, "-f", cmd, img], capture_output=True)
    finally:
        os.unlink(cmd)
    err = [ln for ln in r.stderr.decode("utf-8", "replace").splitlines() if ln.strip() and not ln.startswith("debugfs ")]
    if r.returncode or err:
        raise SystemExit("check_public: debugfs stat of %s: %s" % (img, "; ".join(err[:3]) or "rc %d" % r.returncode))
    blocks = re.split(r'^debugfs: stat "', r.stdout.decode("utf-8", "surrogateescape"), flags=re.M)[1:]
    if len(blocks) != len(paths):
        raise SystemExit("check_public: debugfs stat of %s: %d answers for %d paths" % (img, len(blocks), len(paths)))
    out = {}
    for p, b in zip(paths, blocks):
        name, _, rest = b.partition('"\n')
        m = re.search(r"Type: (\S+)\s+Mode:\s+0?([0-7]{3,4})\s", rest)
        u = re.search(r"User:\s+([0-9]+)\s+Group:\s+([0-9]+)", rest)
        kind = {"regular": "file", "directory": "dir", "symlink": "link"}.get(m.group(1), "other") if m else None
        if name != p or not m or not u or kind != kinds[p]:
            raise SystemExit("check_public: debugfs stat of %s: no %s inode of %s" % (img, kinds[p], p))
        cap = None
        for ln in rest.split("\n"):
            x = re.match(r"\s+security\.capability \(([0-9]+)\)(?: = (.*))?$", ln)
            if x:
                cap = debugfs_value(x.group(2) or "", int(x.group(1)))
        out[p] = (int(m.group(2), 8), int(u.group(1)), int(u.group(2)), cap)
    return out


def tree_meta(root, kinds):
    """{path: (mode, uid, gid, capability)} of every path of KINDS below the folder ROOT (lstat, the security.capability
    xattr of the path itself where the file system has xattrs)"""
    out = {}
    for p in kinds:
        f = os.path.join(root, p.lstrip("/"))
        st = os.lstat(f)
        getx = getattr(os, "getxattr", None)
        try:
            cap = getx(f, "security.capability", follow_symlinks=False) if getx else None
        except OSError as e:
            if e.errno not in (errno.ENODATA, errno.ENOTSUP, getattr(errno, "ENOATTR", errno.ENODATA)):
                raise
            cap = None
        out[p] = (stat.S_IMODE(st.st_mode), st.st_uid, st.st_gid, cap)
    return out


# ---- readers: one interface over an erofs image, an ext4 image (rdump) and a tree
class Erofs:
    """An erofs image through dump.erofs. Before a scan a path is read by --path (None when dump.erofs refuses it);
    after one, a path is a regular file of the walk or nothing."""

    def __init__(self, img, dump):
        self.img, self.dump, self.nids, self.shas, self._meta = img, dump, None, {}, None

    def tool(self):
        return os.path.isfile(self.dump) and os.access(self.dump, os.X_OK)

    def open(self, stop):
        pass

    def run(self, *args):
        r = subprocess.run([self.dump, *args, self.img], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        if r.returncode != 0:
            raise RuntimeError("dump.erofs %s: %s" % (" ".join(args), r.stderr.decode(errors="replace").strip()[-200:]))
        return r.stdout

    def info(self, path):
        """(type, uid, mode) of a path, or None when it is not in the image."""
        # (dump.erofs 1.9 exits 0 for a missing path too, with only an error line: the "Path :" header tells)
        r = subprocess.run([self.dump, "--path=" + path, self.img], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        t = r.stdout.decode(errors="replace")
        if r.returncode != 0 or not t.startswith("Path : "):
            return None
        m = re.search(r"Uid: (\d+)\s+Gid: (\d+)\s+Access: ([0-7]{4})", t)
        kind = "dir" if " directory" in t else "file" if "regular file" in t else "other"
        return kind, int(m.group(1)) if m else -1, m.group(3) if m else "?"

    def link(self, path):
        """The target of a symbolic link, or None when the path is no link (or not in the image)."""
        r = subprocess.run([self.dump, "--path=" + path, self.img], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        t = r.stdout.decode(errors="replace")
        if r.returncode != 0 or not t.startswith("Path : ") or "symlink file" not in t:
            return None
        return self.run("--cat", "--path=" + path).decode(errors="replace")

    def files(self):
        """Every regular file of the image, sorted."""
        if self.nids is None:
            nids, kinds, todo, seen, every = {}, {}, [("/", None)], set(), {}
            while todo:
                path, nid = todo.pop()
                out = self.run("--ls", "--nid=%d" % nid if nid is not None else "--path=" + path)
                rows = out.decode(errors="surrogateescape").split("\n")
                start = next((i for i, x in enumerate(rows) if x.split() == ["NID", "TYPE", "FILENAME"]), None)
                if start is None:
                    raise RuntimeError("dump.erofs --ls %s: no listing" % path)
                for x in rows[start + 1:]:
                    p = x.strip().split(None, 2)
                    if len(p) != 3 or p[2] in (".", ".."):
                        continue
                    n, t, name = int(p[0]), int(p[1]), p[2]
                    child = path.rstrip("/") + "/" + name
                    kinds[child] = t
                    every[child] = n
                    if t == 2 and n not in seen:
                        seen.add(n)
                        todo.append((child, n))
                    elif t == 1:
                        nids[child] = n
            self.nids, self.types, self.every = nids, kinds, every
        return sorted(self.nids)

    def names(self):
        """Every path of the image that is no folder: regular files, symbolic links (type 7) and the other kinds."""
        self.files()
        return sorted(p for p, t in self.types.items() if t != 2)

    def entries(self):
        """Every path of the image, folders too."""
        self.files()
        return sorted(self.types)

    def kinds(self):
        """{path: file, dir, link or other} of every path of the image but its root (the erofs file type of its
        directory entry: 1 regular, 2 folder, 7 symbolic link, any other a device, fifo or socket)"""
        self.files()
        return {p: EROFS_KIND.get(t, "other") for p, t in self.types.items()}

    def meta(self):
        """{path: (mode, uid, gid, capability)} of every path of the image but its root, from its own inodes
        (erofs_meta over the nid of every directory entry of the walk)"""
        if self._meta is None:
            self._meta = erofs_meta(self.img, (self.files(), self.every)[1], self.kinds())
        return self._meta

    def bytes(self, path):
        if self.nids is not None:
            return self.run("--cat", "--nid=%d" % self.nids[path]) if path in self.nids else None
        r = subprocess.run([self.dump, "--cat", "--path=" + path, self.img], capture_output=True)
        return r.stdout if r.returncode == 0 and not r.stderr.strip().startswith(b"<E>") else None

    def digest(self, path):
        if path in self.shas:
            return self.shas[path]
        b = self.bytes(path)
        if b is None:
            return None
        self.shas[path] = (sha_bytes(b), len(b))
        return self.shas[path]

    def isfile(self, path):
        return self.bytes(path) is not None

    def exists(self, path):
        return self.info(path) is not None

    def has_mode(self, path, mode):
        st = self.info(path)
        return bool(st) and st[2] == mode

    def lines(self, path):
        b = self.bytes(path)
        return None if b is None else b.decode("utf-8", "replace").splitlines(True)

    def close(self):
        if getattr(self, "tmp", None):
            shutil.rmtree(self.tmp, ignore_errors=True)

    def local(self, path):
        b = self.bytes(path)
        if b is None:
            return None
        if not getattr(self, "tmp", None):
            self.tmp = tempfile.mkdtemp(prefix="pubcheck.", dir=os.environ.get("TMPDIR"))
        p = os.path.join(self.tmp, path.strip("/").replace("/", "_"))
        with open(p, "wb") as f:
            f.write(b)
        return p


class Tree:
    """A folder as an image: a mounted or staged tree (follow=False: links and other non-files are no files) or the
    rdump of an ext4 image (Ext4: a link to a file reads as the file)."""
    follow = False

    def __init__(self, root):
        self.root = root

    def tool(self):
        return True

    def open(self, stop):
        pass

    def close(self):
        pass

    def at(self, path):
        return os.path.join(self.root, path.lstrip("/"))

    def info(self, path):
        f = self.at(path)
        if not os.path.lexists(f):
            return None
        st = os.lstat(f)
        kind = "dir" if os.path.isdir(f) and not os.path.islink(f) else "file" if os.path.isfile(f) else "other"
        return kind, st.st_uid, "%04o" % (st.st_mode & 0o7777)

    def link(self, path):
        f = self.at(path)
        return os.readlink(f) if os.path.islink(f) else None

    def isfile(self, path):
        f = self.at(path)
        return os.path.isfile(f) and (self.follow or not os.path.islink(f))

    def files(self):
        """Every regular file (no link), in os.walk order."""
        out = []
        for d, dirs, fs in os.walk(self.root):
            for n in fs:
                p = os.path.join(d, n)
                if os.path.islink(p) or not os.path.isfile(p):
                    continue
                out.append("/" + os.path.relpath(p, self.root))
        return out

    def names(self):
        """Every path that is no folder, in os.walk order: files, links (a link to a folder too) and the other kinds."""
        out = []
        for d, dirs, fs in os.walk(self.root):
            out += ["/" + os.path.relpath(os.path.join(d, n), self.root) for n in fs]
            out += ["/" + os.path.relpath(os.path.join(d, n), self.root) for n in dirs if os.path.islink(os.path.join(d, n))]
        return out

    def entries(self):
        """Every path of the tree, folders too."""
        out = []
        for d, dirs, fs in os.walk(self.root):
            out += ["/" + os.path.relpath(os.path.join(d, n), self.root) for n in dirs + fs]
        return out

    def kinds(self):
        """{path: file, dir, link or other} of every path of the tree but its root, by lstat (a link to a folder is a
        link, never walked into)"""
        out = {}
        for d, dirs, fs in os.walk(self.root):
            for n in dirs + fs:
                p = os.path.join(d, n)
                out["/" + os.path.relpath(p, self.root)] = lkind(p)
        return out

    def meta(self):
        """{path: (mode, uid, gid, capability)} of every path of the tree (lstat, its security.capability xattr)"""
        return tree_meta(self.root, self.kinds())

    def bytes(self, path):
        if not self.isfile(path):
            return None
        with open(self.at(path), "rb") as f:
            return f.read()

    def digest(self, path):
        if not self.isfile(path):
            return None
        return sha_file(self.at(path)), os.path.getsize(self.at(path))

    def exists(self, path):
        return os.path.lexists(self.at(path))

    def has_mode(self, path, mode):
        st = self.info(path)
        return bool(st) and st[2] == mode

    def lines(self, path):
        if not self.isfile(path):
            return None
        with open(self.at(path), encoding="utf-8", errors="replace") as f:
            return list(f)

    def local(self, path):
        return self.at(path)


class Ext4(Tree):
    follow = True

    def __init__(self, img):
        Tree.__init__(self, None)
        self.img, self.dbg, self.tmp = img, None, None

    def tool(self):
        e2 = os.environ.get("E2FS")
        for c in ([os.path.join(e2, "debugfs")] if e2 else []) + ["/opt/homebrew/opt/e2fsprogs/sbin/debugfs"]:
            if os.access(c, os.X_OK):
                self.dbg = c
                return True
        self.dbg = shutil.which("debugfs")
        return bool(self.dbg)

    def open(self, stop):
        self.tmp = tempfile.mkdtemp(prefix="pubcheck.", dir=os.environ.get("TMPDIR"))
        self.root = os.path.join(self.tmp, "root")
        os.mkdir(self.root)
        r = subprocess.run([self.dbg, "-R", "rdump / " + self.root, self.img], capture_output=True, text=True)
        if not os.path.isfile(os.path.join(self.root, "system", "build.prop")):
            raise Stop(stop, stderr=r.stderr[-500:])

    def close(self):
        if self.tmp:
            shutil.rmtree(self.tmp, ignore_errors=True)

    def has_mode(self, path, mode):
        st = subprocess.run([self.dbg, "-R", "stat " + path, self.img], capture_output=True, text=True).stdout
        return ("Mode:  %s" % mode) in st

    def meta(self):
        """{path: (mode, uid, gid, capability)} of every path of the image, read from its inodes by debugfs (the rdump
        runs as the user: its files are not the image's owners)"""
        if getattr(self, "_meta", None) is None:
            self._meta = ext4_meta(self.dbg, self.img, self.kinds())
        return self._meta


class Stop(Exception):
    """The run ends at once: TEMPLATE to stderr (exit 1), or to stdout with out=True."""

    def __init__(self, template, out=False, **values):
        Exception.__init__(self, template)
        self.template, self.out, self.values = template, out, values


# ---- the run
class Run:
    def __init__(self, model, root=ROOT, flags=(), room=None, stock=()):
        self.root, self.flags, self.room, self.stock = root, set(flags), room, list(stock)
        self.ctx = {"model": model, "root": root, "mode": "image", "n": 0}
        self.props, self.errors, self.report, self.msgs, self.marks, self.tables = {}, [], {}, {}, {}, {}
        self.rd, self.fsname, self.opened, self.dump, self.base = None, None, False, None, None
        self.rules = rules_of(root, model)

    # values and texts
    def value(self, spec, env):
        name, _, conv = spec.partition("!")
        if name.startswith("prop:"):
            v = self.props.get(name[5:])
        elif name.startswith("prop?:"):
            v = self.props.get(name[6:], "")
        elif name in env:
            v = env[name]
        else:
            v = self.ctx[name]
        return repr(v) if conv == "r" else re.escape(str(v)) if conv == "e" else v

    def text(self, s, raw=False, **env):
        if s is None:
            return None
        m = TOKEN.fullmatch(s)
        if raw and m and m.group(1) is not None:
            return self.value(m.group(1), env)
        return TOKEN.sub(lambda m: "{" if m.group(0) == "{{" else "}" if m.group(0) == "}}"
                         else str(self.value(m.group(1), env)), s)

    def tree(self, rel):
        return os.path.join(self.root, self.text(rel))

    def msg(self, group, event):
        return self.msgs.get(group + "." + event)

    def count(self, group):
        self.ctx["n_" + group] = self.ctx.get("n_" + group, 0) + 1

    # reporting
    def info(self, template, **env):
        if template is None:
            return
        m = self.text(template, **env)
        print(self.text(self.report.get("ok") or "{msg}", msg=m))

    def fail(self, template, **env):
        if template is None:
            raise Stop("check_public: a finding without a message (a msg row is missing)")
        m = self.text(template, **env)
        self.errors.append(m)
        self.ctx["n"] = len(self.errors)
        if self.report.get("fail"):
            print(self.text(self.report["fail"], msg=m))

    def finish(self):
        self.ctx["n"] = len(self.errors)
        if self.errors and self.report.get("head"):
            print(self.text(self.report["head"]))
        if self.report.get("each"):
            for e in self.errors:
                print(self.text(self.report["each"], msg=e))
        if self.report.get("after"):
            print(self.text(self.report["after"]))
        last = self.report.get("bad" if self.errors else "good")
        if last:
            print(self.text(last))
        return 1 if self.errors else 0

    @property
    def reader(self):
        if not self.opened:
            raise Stop("check_public: a row reads the image before its fs row")
        return self.rd

    def cond(self, text):
        ok = True
        for t in text.split(" "):
            neg = t.startswith("!")
            t = t[1:] if neg else t
            if t.startswith("mode="):
                v = self.ctx["mode"] == t[5:]
            elif t.startswith("prop:"):
                k, op, want = re.match(r"prop:([^!=]+)(!=|=)(.*)", t).groups()
                v = (self.props.get(k) == want) == (op == "=")
            elif t == "clean":
                v = not self.errors
            elif t.startswith("clean:"):
                v = len(self.errors) == self.marks[t[6:]]
            elif t.startswith("has:"):
                v = self.ctx.get(t[4:]) is not None
            else:
                raise Stop("check_public: unknown condition %s" % t)
            ok = ok and (v != neg)
        return ok

    def go(self, img):
        tree = os.path.isdir(img)
        self.ctx.update(img=img, name=os.path.basename(img), mode="tree" if tree else "image",
                        size=os.path.getsize(img) if os.path.isfile(img) else None)
        self.img = img
        stack = []
        try:
            for n, row in self.rules:
                op, args = row[0], row[1:]
                if op == "if":
                    up = all(f[1] for f in stack)
                    c = up and self.cond(args[0])
                    stack.append([up, c, c])
                elif op == "elif":
                    f = stack[-1]
                    c = f[0] and not f[2] and self.cond(args[0])
                    f[1], f[2] = c, f[2] or c
                elif op == "else":
                    f = stack[-1]
                    f[1], f[2] = f[0] and not f[2], True
                elif op == "end":
                    stack.pop()
                elif all(f[1] for f in stack):
                    getattr(self, "op_" + op.replace("-", "_"))(*args)
            return self.finish()
        except Stop as e:
            t = self.text(e.template, **e.values)
            if e.out:
                print(t)
                return 1
            sys.exit(t)
        finally:
            if self.rd:
                self.rd.close()

    # ---- report and flow
    def op_report(self, kind, template):
        self.report[kind] = template

    def op_msg(self, key, template):
        self.msgs[key] = template

    def op_since(self, mark):
        self.marks[mark] = len(self.errors)

    def op_say(self, template):
        self.info(template)

    def op_stop(self, template):
        raise Stop(template)

    def op_let(self, name, template):
        self.ctx[name] = self.text(template)

    # ---- input
    def op_fs(self, kind):
        self.fsname = kind
        self.rd = {"erofs": lambda: Erofs(self.img, self.dump), "ext4": lambda: Ext4(self.img),
                   "dir": lambda: Tree(self.img)}[kind]()
        self.opened = kind != "ext4"

    def op_tool(self, stop):
        if not self.rd.tool():
            raise Stop(stop)

    def op_open(self, stop):
        self.rd.open(stop)
        self.opened = True

    def op_name(self, stop, *rxs):
        ver = None
        for rx in rxs:
            m = re.fullmatch(rx, self.ctx["name"])
            if m:
                ver = m.group(1)
        if not ver:
            raise Stop(stop)
        self.ctx["version"] = ver

    def op_magic(self, offset, hexbytes, ok, bad, how):
        want = bytes.fromhex(hexbytes)
        with open(self.img, "rb") as f:
            f.seek(int(offset))
            got = f.read(len(want))
        if got == want:
            self.info(ok)
        elif how == "fatal":
            raise Stop(bad)
        else:
            self.fail(bad)

    def op_size(self, most, ok, bad):
        room = int(self.room) if self.room is not None else int(most)
        size = os.path.getsize(self.img)
        self.ctx["size"] = size
        if size > room:
            self.fail(bad, room=room)
        else:
            self.info(ok, room=room, left=(room - size) // 1048576)

    # ---- values
    def op_word(self, name, path):
        with open(self.tree(path)) as f:
            self.ctx[name] = f.read().split()[0]

    def op_confkey(self, name, path, key, stop):
        p = self.tree(path)
        self.ctx[name] = None
        # a descriptor through tools/devices/layered.py, the one reader (the file, else its table in the folder's TOML)
        with _layered(self.root).open_text(p) as f:
            for line in f:
                if line.startswith(key + "="):
                    self.ctx[name] = line.split("=", 1)[1].strip()
                    return
        if stop is not None:
            raise Stop(stop, file=p)

    def ota_conf(self):
        sys.path.insert(0, os.path.join(self.root, "release", "ota"))
        import ota_conf  # noqa: E402  the ota.conf reader and the version code
        return ota_conf

    def op_code(self, name, how, version):
        v = self.text(version)
        if how == "o1":
            self.ctx[name] = str(self.ota_conf().version_code(v))
        else:
            ma, mi, pa = (int(x) for x in v.split("-")[0].split("."))
            self.ctx[name] = str(ma * 10000 + mi * 100 + pa)

    def op_otaconf(self, how, arg, error):
        oc = self.ota_conf()
        self.ctx["ota"] = None
        try:
            c = oc.parse(self.tree(arg)) if how == "parse" else oc.device(self.root, self.text(arg))["ota"]
        except oc.OtaError as e:
            self.fail(error, error=e)
            return
        self.ctx.update(ota=c, wire_id=c["wire_id"], repo=c["repo"], manifest_tag=c["manifest_tag"],
                        ab_csv=",".join(c["ab_ota_partitions"]), last_copy_csv=",".join(c.get("last_copy", [])) or None)

    # ---- files
    def op_table(self, name, sha, what):
        self.tables.setdefault(name, {})[sha] = what
        self.ctx["n_" + name] = len(self.tables[name])

    def op_table_py(self, name, pyfile, attr):
        p = self.tree(pyfile)
        sys.path.insert(0, os.path.dirname(p))
        mod = __import__(os.path.basename(p)[:-3])
        v = getattr(mod, attr)
        self.tables.setdefault(name, {}).update(v if isinstance(v, dict) else {x: x for x in v})
        self.ctx["n_" + name] = len(self.tables[name])

    def op_scan(self, summary, *pairs):
        tabs = [(self.tables[pairs[i]], pairs[i + 1]) for i in range(0, len(pairs), 2)]
        nf = total = 0
        rd = self.reader
        for p in rd.files():
            h, size = rd.digest(p)
            nf, total = nf + 1, total + size
            for tab, t in tabs:
                if h in tab:
                    self.fail(t, path=p, what=tab[h])
        self.info(summary, files=nf, bytes=total)

    def op_same(self, group, path, src):
        self.count(group)
        p = self.tree(src)
        want = sha_file(p)
        owner = self.msg(group, "owner")
        st = self.reader.info(path) if owner or self.msg(group, "ok") else None
        got = self.reader.digest(path)
        env = dict(path=path, rel=path[1:], src=os.path.relpath(p, self.root), st=st)
        if got is None:
            self.fail(self.msg(group, "missing"), **env)
        elif got[0] != want:
            self.fail(self.msg(group, "differs"), **env)
        elif owner and (not st or st[1] != 0):
            self.fail(owner, **env)
        else:
            self.info(self.msg(group, "ok"), sha16=want[:16], mode=st[2] if st else None, **env)

    def op_repo_same(self, a, b, differs, same, missing):
        pa, pb = self.tree(a), self.tree(b)
        if os.path.isfile(pa):
            with open(pa, "rb") as fa, open(pb, "rb") as fb:
                if fa.read() != fb.read():
                    self.fail(differs)
                else:
                    self.info(same)
        else:
            self.info(missing)

    def op_absent(self, group, path):
        self.count(group)
        if self.reader.exists(path):
            self.fail(self.msg(group, "found"), path=path, rel=path[1:])

    def op_present(self, group, path):
        self.count(group)
        if not self.reader.isfile(path):
            self.fail(self.msg(group, "missing"), path=path, rel=path[1:])

    def op_named(self, match, join, template, *names):
        rd = self.reader
        paths = rd.names() if match in ("base+links", "suffix+links", "re") else rd.files()
        if match.startswith("suffix"):
            hits = [p for p in paths if p.endswith(names)]
        elif match == "re":
            hits = [p for p in paths if any(re.fullmatch(n, os.path.basename(p)) for n in names)]
        else:
            hits = [p for p in paths if os.path.basename(p) in names]
        if join == "list":
            if hits:
                self.fail(template, list=", ".join(p[1:] for p in hits))
        else:
            for p in hits:
                self.fail(template, path=p, rel=p[1:])

    def op_prop_files(self, template, namerx, *keyrxs):
        """No prop file of the image (every regular file whose name fullmatches NAMERX) sets a key that fullmatches
        one of KEYRXS (a key under an older name too, which the first start moves to the new one): a finding per line
        ({path}, {key}, {got})."""
        for p in self.reader.files():
            if not re.fullmatch(namerx, os.path.basename(p)):
                continue
            for ln in self.reader.lines(p) or []:
                s = ln.strip()
                if s.startswith("#") or "=" not in s:
                    continue
                k, v = (x.strip() for x in s.split("=", 1))
                if any(re.fullmatch(rx, k) for rx in keyrxs):
                    self.fail(template, path=p, rel=p[1:], key=k, got=v)

    def cert_shas(self, patterns):
        """{sha256 of the DER certificate: tree path} of the PEM files of PATTERNS (a comma list of tree globs)."""
        out = {}
        for pat in self.text(patterns).split(","):
            for f in sorted(glob.glob(os.path.join(self.root, pat))):
                with open(f, "rb") as fh:
                    d = der(fh.read())
                if d:
                    out.setdefault(sha_bytes(d), os.path.relpath(f, self.root))
        return out

    def apks(self, archives=False):
        ends = (".apk", ".apex", ".capex") if archives else (".apk",)
        return [p for p in self.reader.files() if p.endswith(ends)]

    # ---- the base and the recipe: what the image may hold besides stock-free bytes
    def list_files(self, ext):
        """[(path, named)] of the bound lists with EXT: the --stock files (named) and the files of the --stock folders,
        else of $LUMEN_STOCK, else of ~/lumen-stock"""
        out = []
        for d in self.stock or [os.environ.get(STOCK_ENV) or os.path.expanduser(STOCK_HOME)]:
            if os.path.isfile(d):
                if d.endswith(ext):
                    out.append((d, True))
            elif os.path.isdir(d):
                out += [(os.path.join(d, n), False) for n in sorted(os.listdir(d)) if n.endswith(ext)]
        return out

    def where(self):
        return ", ".join(self.stock) or os.environ.get(STOCK_ENV) or STOCK_HOME

    def op_base(self, group, keys):
        """The base list of the model's base (the sha256 of its recipe's base_pin) whose hash count and body sha256 are
        the ones the base row of the base key table KEYS binds: self.base = {files: path -> sha256, shas, entries (sha256
        of the zip entries), orig (of the original_apex entries), names (every path that is no folder)}. A finding
        (bad) when no list of that base is there, the one there is damaged or changed, or the table is unbound."""
        try:
            sha, pin = pin_of(self.root, self.ctx["model"])
            got = base_row(self.tree(keys))
        except Stop as e:
            self.fail(self.msg(group, "bad"), why=self.text(e.template, **e.values))
            return
        if got[0] != sha:
            self.fail(self.msg(group, "bad"), why="%s binds the list of base %s, the recipe's pin %s is %s: make it "
                      "again (--make-keys)" % (self.text(keys), got[0][:16], pin, sha[:16]))
            return
        why = []
        for p, named in self.list_files(".base"):
            try:
                head, body, bsha = read_list(p, BASE_HEAD, ("base", "reader", "count"))
            except ListError as e:
                why.append("%s: %s" % (p, e))
                continue
            if head["base"][0] != sha:
                if named:
                    why.append("%s is the list of base %s, the recipe's pin %s is %s" % (p, head["base"][0][:16], pin,
                                                                                       sha[:16]))
                continue
            if (len(body), bsha) != got[1:]:
                why.append("%s: %d rows, body sha256 %s; %s binds %d rows, body sha256 %s (a changed or stale list: "
                           "make it again with --make-base)" % (p, len(body), bsha[:16], self.text(keys), got[1],
                                                               got[2][:16]))
                continue
            files, entries, orig, names, links, carried, bad, dirs, kinds = {}, set(), set(), set(), {}, {}, [], set(), {}
            dup, meta, origs = [], {}, {}
            for h, path in body:
                if "!" in path:
                    entries.add(h)
                    if path.endswith("!original_apex"):
                        orig.add(h)
                        origs[path[:-len("!original_apex")]] = h
                    continue
                if h.startswith("="):
                    try:
                        b = base64.b64decode(h[1:], validate=True)
                    except ValueError:
                        b = None
                    if b is None or sha_bytes(b) != files.get(path):
                        bad.append(path)
                    carried[path] = b
                    continue
                m = META_ROW.fullmatch(h)
                if m:
                    if path in meta:
                        dup.append(path)
                    meta[path] = (int(m.group(1), 8), int(m.group(2)), int(m.group(3)),
                                  bytes.fromhex(m.group(4)) if m.group(4) else None)
                    continue
                if path in kinds:
                    dup.append(path)
                if h == DIR_ROW:
                    dirs.add(path)
                    kinds[path] = "dir"
                    continue
                names.add(path)
                if h.startswith("@"):
                    links[path] = bytes.fromhex(h[1:]).decode("utf-8", "surrogateescape")
                    kinds[path] = "link"
                elif h != "-":
                    files[path] = h
                    kinds[path] = "file"
                else:
                    kinds[path] = "other"
            bad += sorted(x for x in files if CARRY.fullmatch(os.path.basename(x)) and x not in carried)
            # every folder of a path of the base is a folder row of the list (a list without them is no list of
            # this reader: the inode type of every path is what the image is checked against), and every path has its
            # owner row (the owner, mode and capability every inherited path keeps)
            nodir = sorted({os.path.dirname(x) for x in kinds if os.path.dirname(x) != "/"} - dirs)
            nometa = sorted(set(kinds) ^ set(meta))
            parts = (["the bytes it carries of %s are not the sha256 it names, or are missing" % ", ".join(bad[:3])]
                     if bad else []) + (["%s has two rows" % ", ".join(dup[:3])] if dup else []) + (
                [("%s has no folder row" % ", ".join(nodir[:3]))] if nodir else []) + (
                ["%s has no owner row, or one without its type row" % ", ".join(nometa[:3])] if nometa else [])
            if parts:
                why.append("%s: %s (a damaged list: make it again with --make-base)" % (p, "; ".join(parts)))
                continue
            self.base = {"files": files, "shas": set(files.values()), "entries": entries, "orig": orig, "names": names,
                         "links": links, "carried": carried, "dirs": dirs, "kinds": kinds, "meta": meta,
                         "origs": origs}
            self.ctx.update(base16=sha[:16], base_files=len(files), list=p)
            self.info(self.msg(group, "ok"))
            return
        why.append("no base list of %s (base %s) in %s: make one with check_public.py --make-base <folder>/<name>.base "
                   "--model %s BASE_IMAGE (the base image of that sha256)" % (pin, sha, self.where(), self.ctx["model"]))
        self.fail(self.msg(group, "bad"), why="; ".join(why))

    def recipe_plans(self):
        """The public plans of the model's recipe at the image's ro.lumen.version (every variant with flag pub):
        {"made": the image paths they place (build.py plan_made), "expect": {image path: [what each plan that places
        or edits it puts there (plan_expect, over the bound base list's files)]}, "plans": [(staged names, {in},
        planned steps)], "placing": the number of plans that place a file, "meta": {image path: {the owner and mode a
        plan declares there (plan_meta)}}, "gones": [the base paths each plan that composes a tree takes out
        (plan_gone)], "resigns": a plan signs the base's platform set (base_signed), "unpack": the folders whose
        compressed APEXes a plan unpacks}; read once per run."""
        if getattr(self, "_plans", None) and self._plans.get("base") is self.base:
            return self._plans
        model, version = self.ctx["model"], self.props.get("ro.lumen.version")
        if not version:
            raise Stop("check_public: no ro.lumen.version: the recipe of %s cannot be planned" % model, out=True)
        build = _build(self.root)
        made, expect, plans, placing, meta, gones, resigns, unpack = set(), {}, [], 0, {}, [], False, set()
        run = self.replay_values()
        bkinds = (self.base or {}).get("kinds", {})
        try:
            d = build.descriptor(self.root, model)
            names = {os.path.basename(f): f for f in build.stage_files(self.root, d)}
            for _, args in build.variants(d) or [("", [])]:
                v, steps = build.plan_variant(d, version, args, self.root)
                if "pub" not in v.flags:
                    continue
                sysv, steps = v.expand("{sys}"), build.plan_steps(self.root, names, v, steps)
                made |= build.plan_made(sysv, steps)
                got = plan_expect(self.root, build, d, names, sysv, v.expand("{in}"), steps, self.base, run)
                placing += bool(got)
                for p, spec in got.items():
                    expect.setdefault(p, []).append(spec)
                plans.append((names, v.expand("{in}"), steps))
                for p, m in plan_meta(self.root, build, d, sysv, steps, bkinds).items():
                    meta.setdefault(p, set()).add(m)
                ops = {op for _, op, _ in steps}
                if ops & {"copy_base", "copy_dir"}:
                    gones.append(plan_gone(self.root, build, names, sysv, steps, bkinds))
                resigns |= "base_signed" in ops
                unpack |= {u for u in (plan_img(sysv, a[0]) for _, op, a in steps if op == "unpack_capex" and a) if u}
        except build.RecipeError as e:
            raise Stop("check_public: the recipe of %s does not plan %s: %s" % (model, version, e), out=True)
        if not plans or not made:
            raise Stop("check_public: no public plan of the recipe of %s places a file at %s" % (model, version), out=True)
        self._plans = {"made": made, "expect": expect, "plans": plans, "placing": placing, "base": self.base,
                       "meta": meta, "gones": gones, "resigns": resigns, "unpack": unpack}
        return self._plans

    def replay_values(self):
        """what a replay of the plan's prop edits and base signing needs from the image and the tree: the UTC minute
        of the image's build id (ro.lumen.build_id ends with it), its source commit, the DER of the model's platform
        certificate (devices/<model>/certs/platform.x509.pem) and of the AOSP test platform certificate"""
        out = {}
        m = re.search(r"(?<![0-9])([0-9]{12})$", self.props.get("ro.lumen.build_id") or "")
        if m:
            out["bid"] = m.group(1)
        c = self.props.get("ro.lumen.source_commit")
        if c and re.fullmatch(r"[0-9a-f]{40}", c):
            out["commit"] = c
        for k, rel in (("own", os.path.join("devices", self.ctx["model"], "certs", "platform.x509.pem")),
                       ("test", TEST_PLATFORM)):
            p = os.path.join(self.root, rel)
            if os.path.isfile(p):
                with open(p, "rb") as f:
                    out[k] = der(f.read())
        return out

    def spec_why(self, spec, path, got, own):
        """None when the bytes of the image file PATH (sha256 GOT) are what SPEC (plan_expect) puts there, else why not"""
        kind = spec[0]
        if kind == "bytes":
            return None if sha_bytes(spec[1]) == got else "not %s (sha256 %s)" % (spec[2], sha_bytes(spec[1])[:16])
        if kind == "tail":
            b = self.reader.bytes(path) or b""
            head = b[:len(b) - len(spec[2])]
            if not b.endswith(spec[2]) or sha_bytes(head) != spec[1]:
                return "not %s (the base's bytes, sha256 %s, then %d bytes appended)" % (spec[3], spec[1][:16],
                                                                                        len(spec[2]))
            return None
        if kind == "sha":
            return None if got in spec[1] else "not %s (sha256 %s)" % (spec[2], ", ".join(sorted(s[:16] for s in spec[1])))
        if kind == "apk":
            certs, why = apk_verify(self.reader.bytes(path) or b"")
            if why:
                return "the built APK %s does not verify: %s" % (spec[1], why)
            if not certs or set(certs) - set(own):
                return "the built APK %s is signed by %s, not only by %s" % (
                    spec[1], ", ".join(sorted(c[:16] for c in set(certs))) or "none", ", ".join(sorted(own.values())))
            return None
        if kind == "privapp":
            want, why = self.privapp_text(spec[1], path)
            if why:
                return "the privapp list of %s cannot be made again from the image: %s" % (spec[2], why)
            return None if sha_bytes(want) == got else "not the privapp list check_privapp.py gen makes of the " \
                "image's own APKs %s (sha256 %s)" % (", ".join(sorted(spec[1])), sha_bytes(want)[:16])
        return spec[1]

    def privapp_text(self, stage, out):
        """(bytes, None) of tools/build/check_privapp.py gen over the image (its system tree, without OUT) with the
        image's own copies of the built APKs STAGE as the stage folder, else (None, why)"""
        rd = self.reader
        sys.path.insert(0, os.path.join(self.root, "tools", "build"))
        import check_privapp  # noqa: E402  # pyright: ignore[reportMissingImports]
        files = [p[len("/system/"):] for p in rd.files() if p.startswith("/system/") and p != out]

        class Image:
            def glob(self, pattern):
                rx = re.compile("".join("[^/]*" if c == "*" else re.escape(c) for c in pattern) + r"\Z")
                return sorted(p for p in files if rx.match(p))

            def read(self, rel):
                b = rd.bytes("/system/" + rel)
                if b is None:
                    raise KeyError(rel)
                return b
        with tempfile.TemporaryDirectory(prefix="pubcheck.", dir=os.environ.get("TMPDIR")) as t:
            for i, p in enumerate(sorted(stage)):
                b = rd.bytes(p)
                if b is None:
                    return None, "%s is not in the image" % p
                with open(os.path.join(t, "%03d.apk" % i), "wb") as f:
                    f.write(b)
            try:
                errors, rows = check_privapp.generate(Image(), t)
            except (ValueError, OSError, KeyError, zipfile.BadZipFile) as e:
                return None, str(e)
        if errors:
            return None, "; ".join(errors)
        return check_privapp.text_of(rows).encode("utf-8"), None

    def op_recipe_files(self, group, names, ns, own, *areas):
        """Deny by default: every file or link of the image in a Lumen place is one the recipe places, the base's, or
        an extracted library of such an APK; every APK the recipe places is there; every file at a path the recipe
        places holds what its plan puts there."""
        if self.base is None:
            return
        words = self.namespace(ns)
        nsrx = "(?i)" + "|".join(map(re.escape, words))
        areas = areas + ("/system/etc/(%s)/.*" % "|".join(map(re.escape, words)),)
        plans = self.recipe_plans()
        made, expect = plans["made"], plans["expect"]
        mine = self.cert_shas(own)
        if not mine:
            raise Stop("check_public: no certificate at %s" % self.text(own))
        old = rename_names(self.tree(names))
        known = made | self.base["names"] | set(expect)
        rd, n, libs = self.reader, 0, {}

        def apk_lib(p):
            """a placed APK's own native library: <app folder>/lib/<isa>/<name>.so with the bytes of a lib/*/<name>.so
            entry of an APK the recipe places (or the base has) in that folder (extractNativeLibs)"""
            m = LIB.fullmatch(p)
            if not m:
                return False
            for apk in sorted(x for x in known if x.endswith(".apk") and os.path.dirname(x) == m.group(1)):
                if apk not in libs:
                    libs[apk] = {}
                    try:
                        with zipfile.ZipFile(io.BytesIO(rd.bytes(apk) or b"")) as z:
                            for i in z.infolist():
                                if i.filename.startswith("lib/") and i.filename.endswith(".so"):
                                    libs[apk].setdefault(os.path.basename(i.filename), set()).add(sha_bytes(z.read(i)))
                    except (zipfile.BadZipFile, OSError, ValueError):
                        pass
                d = rd.digest(p)
                if d and d[0] in libs[apk].get(m.group(2), ()):
                    return True
            return False

        # every path of the image with its inode type (a regular file, a folder, a link, another kind): the reader's
        # own listing, folders too, never a list of regular files only
        kinds, bkinds = rd.kinds(), self.base["kinds"]
        byhash = {}
        for q, h in self.base["files"].items():
            byhash.setdefault(h, q)
        # the base's paths the image lacks, each taken out by a step of the recipe (remove, rm, cleanup, unpack_capex;
        # a compressed APEX the base signing replaced by its APEX), and none of those back in the image whatever its
        # bytes or signer: against the composing plan the image is closest to
        missing, back = self.gone_paths(plans, kinds)
        ok = set()      # the paths this loop leaves to the content check, the base check or the signer and oat rows
        for p in sorted(kinds):
            k = kinds[p]
            if k == "dir" or p in back:
                continue
            parts = p.strip("/").split("/")
            lumen = (any(re.fullmatch(a, p) for a in areas) or any(re.search(nsrx, x) for x in parts)
                     or any(x in old or x.split(".")[0] in old for x in parts)
                     or any("/" in o and ("/" + o + "/") in (p + "/") for o in old))
            n += lumen
            env = dict(path=p, rel=p[1:])
            if p in expect or p in bkinds:
                # what the plan puts there (the content check below) or the base's own path: its inode type, bytes
                # and link target (inherited)
                ok.add(p)
                continue
            what = kind_text(k, rd.link(p) if k == "link" else None)
            if p in made:
                # a path a step makes that holds no file whose bytes the plan gives: a folder (mkdir, an app folder),
                # or a file a later step of the plan removes
                self.fail(self.msg(group, "kind"), why="%s where the recipe makes a folder or leaves nothing" % what,
                          **env)
                continue
            if k != "file":
                # no new link and no new device, fifo or socket, whatever its name (an .apk, .apex or .odex name, a
                # link in /system/apex): no step of a recipe makes a link, so none is the recipe's
                self.fail(self.msg(group, "kind"), why="%s, neither the base's nor placed by the recipe (no step of "
                          "it makes a link)" % what, **env)
                continue
            if apk_lib(p):
                ok.add(p)
                continue
            if p.endswith(OAT_EXT) or not lumen and p.endswith((".apk", ".apex", ".capex")):
                # a new regular compiled file (oat-allow: the base's bytes at its path or the framework fix, so none
                # here passes but the fix) or a new regular APK / APEX outside the Lumen places (apk-allow,
                # apex-allow: signed by the model's or the base table's key); never a base file's bytes moved to a
                # new path (a base app copied into priv-app)
                d = rd.digest(p)
                if d and d[0] in byhash and not p.endswith(OAT_EXT):
                    self.fail(self.msg(group, "kind"), why="the bytes of the base's %s at a path the base and the "
                              "recipe do not have" % byhash[d[0]], **env)
                    continue
                ok.add(p)
                continue
            self.fail(self.msg(group, "unplaced" if lumen else "new"), **env)
        # a new folder: one a step of the recipe makes, or a folder of a path above; never an empty one of nobody's
        up = set()
        for q in ok | made:
            while q not in ("/", "") and os.path.dirname(q) not in up:
                q = os.path.dirname(q)
                up.add(q)
        for p in sorted(x for x, k in kinds.items() if k == "dir"):
            if p not in bkinds and p not in expect and p not in made and p not in up:
                self.fail(self.msg(group, "kind"), path=p, rel=p[1:], why="a folder neither the base's nor made by the "
                          "recipe, with no file of either in it")
        apks = sorted(p for p in made if p.endswith(".apk"))
        for p in apks:
            if kinds.get(p) != "file":
                self.fail(self.msg(group, "missing"), path=p, rel=p[1:])
        checked = 0
        for p in sorted(expect):
            k = kinds.get(p)
            if k != "file":
                # a folder, a link or another kind where the plan puts a regular file; a file every placing plan puts
                # there that the image lacks
                if k is not None:
                    self.fail(self.msg(group, "content"), path=p, rel=p[1:], why="%s where the recipe puts a regular "
                              "file" % kind_text(k, rd.link(p) if k == "link" else None))
                elif not p.endswith(".apk") and len(expect[p]) == plans["placing"] and \
                        all(s[0] in ("bytes", "tail") for s in expect[p]):
                    self.fail(self.msg(group, "missing"), path=p, rel=p[1:])
                continue
            d = rd.digest(p)
            checked += 1
            whys = [self.spec_why(s, p, d[0], mine) for s in expect[p]]
            if all(whys):
                self.fail(self.msg(group, "content"), path=p, rel=p[1:], why="; ".join(sorted(set(whys))))
        for name, hits in (("deleted", missing), ("removed", back)):
            # one finding per path whose folder is not itself one
            for p in sorted(q for q in hits if os.path.dirname(q) not in hits):
                below = sum(1 for q in hits if q.startswith(p + "/"))
                self.fail(self.msg(group, name), path=p, rel=p[1:], why=kind_text(bkinds[p], self.base["links"].get(
                    p)) + (" with %d paths below it" % below if below else ""))
        inherited = self.inherited(group, set(expect), {p: k for p, k in kinds.items() if p not in back})
        owned = self.owners(group, kinds, back)
        self.info(self.msg(group, "ok"), n=n, apks=len(apks), checked=checked, owned=owned, deleted=len(
            [q for q in bkinds if q not in kinds]), **inherited)

    def gone_paths(self, plans, kinds):
        """(the paths of the base the image lacks that no step of the recipe takes out, the paths a step of the recipe
        takes out that the image holds) against the composing plan of the recipe (plan_gone) the image is closest to;
        a compressed APEX of the base is gone where the recipe's base signing writes its APEX and the image has that"""
        bkinds = self.base["kinds"] if self.base else {}
        lack = {q for q in bkinds if q not in kinds}
        capex = {q for q in lack if q.endswith(".capex") and plans["resigns"]
                 and kinds.get(q[:-len(".capex")] + ".apex") == "file"}
        best = (set(), set())
        for i, g in enumerate(plans["gones"] or [set()]):
            got = (lack - g - capex, {q for q in g if q in kinds})
            if not i or len(got[0]) + len(got[1]) < len(best[0]) + len(best[1]):
                best = got
        return best

    def owners(self, group, kinds, back):
        """Every path of the image (but those of BACK, refused already) has the owner, mode and file capability it may
        have: what a step of the recipe declares there (place, install, mkdir, gmsprops, a prebuilt app folder, the APEX
        of a base's compressed APEX), else at a path of the base the base's own (an inherited path, a base file edited
        in place, the base signing's re-signed copy); a path the recipe places without declaring them is refused; any
        other path (a regular APK at a new path, a placed APK's extracted library, a folder above them) is root's, with
        no setuid, setgid, sticky or group or other write bit; and nowhere a setuid or setgid bit or a file capability
        unless the base has the same at that path (meta, {why}) -> the number of paths checked"""
        rd, base, plans = self.reader, self.base, self.recipe_plans()
        if base is None:
            return 0
        bmeta, bkinds, declared = base["meta"], base["kinds"], plans["meta"]
        placed = set(plans["expect"]) | plans["made"]
        try:
            got_all = rd.meta()
        except (RuntimeError, OSError) as e:
            self.fail(self.msg(group, "meta"), path="/", rel="", why="no owner and mode this reader can read: %s" % e)
            return 0
        n = 0
        for p in sorted(kinds):
            if p in back:
                continue
            got = got_all.get(p)
            bm = bmeta.get(p) if bkinds.get(p) == kinds[p] else None
            env = dict(path=p, rel=p[1:])
            n += 1
            if got is None:
                self.fail(self.msg(group, "meta"), why="no owner and mode this reader can read", **env)
                continue
            link = kinds[p] == "link"
            if link:
                # a link's own permission bits are never read (e2fsdroid writes the fs_config mode of the base's links,
                # mkfs.erofs 0777): of a link the owner is checked
                got = (0o777,) + tuple(got[1:])
                bm = bm and (0o777,) + tuple(bm[1:])
            if got[0] & SETID and not (bm and bm[0] & SETID == got[0] & SETID):
                self.fail(self.msg(group, "meta"), why="%s: a setuid or setgid bit where the base has %s" % (
                    meta_text(got), meta_text(bm) if bm else "no such path"), **env)
                continue
            if got[3] and not (bm and bm[3] == got[3]):
                self.fail(self.msg(group, "meta"), why="%s: a file capability where the base has %s" % (
                    meta_text(got), meta_text(bm) if bm else "no such path"), **env)
                continue
            if p in declared:
                allowed = set()
                for e in declared[p]:
                    if e and e[0] == "capex" and bmeta.get(e[1]):
                        cm = bmeta[e[1]]
                        allowed.add((cm[0] if e[2] is None else e[2], cm[1], cm[2], None))
                    elif e and e[0] != "capex":
                        allowed.add(((0o777,) + tuple(e[1:]) if link else e) + (None,))
                if got not in allowed:
                    self.fail(self.msg(group, "meta"), why="%s, the recipe declares %s" % (meta_text(got), " or ".join(
                        sorted(meta_text(m) for m in allowed)) or "none (a step that names no owner and mode)"), **env)
            elif bm is not None:
                if got != bm:
                    self.fail(self.msg(group, "meta"), why="%s, the base's is %s" % (meta_text(got), meta_text(bm)),
                              **env)
            elif p in placed:
                self.fail(self.msg(group, "meta"), why="%s, but no step of the recipe that makes it names an owner and "
                          "mode" % meta_text(got), **env)
            elif got[1] or got[2] or (got[0] & LOOSE and not link):
                self.fail(self.msg(group, "meta"), why="%s at a path neither the base's nor placed by the recipe (only "
                          "root's, without setuid, setgid, sticky or a group or other write bit)" % meta_text(got),
                          **env)
        return n

    def inherited(self, group, placed, kinds):
        """Every path of the image (KINDS: path -> its inode type) the recipe does not place or edit that the base has
        is of the base's inode type there (a regular file, a folder, a link, another kind): a folder where the base has
        a file or a link, a link where it has a file or a folder, a file where it has a link or a folder ... is refused
        (inherited, {why}); a file holds the base's own bytes at that path (sha256 of the bound base list) unless it
        is an APK or APEX the recipe's base signing re-signs (the apk-allow and apex-allow rows bind those by their
        signer, path and package: without a base signing step of the recipe other bytes are refused here), a compiled
        file (oat-allow) or a file of the recipe's framework fix; a link has the base's own target there. -> the counts
        for the ok line: same (files), links, dirs (folders), signed (APK / APEX left to their rows), fw (framework fix)"""
        rd, base = self.reader, self.base
        fw = framework_files(self.root, self.ctx["model"])
        resigns = self.recipe_plans()["resigns"]
        n = {"same": 0, "links": 0, "dirs": 0, "signed": 0, "fw": 0}
        for p in sorted(set(kinds) - placed):
            bk = base["kinds"].get(p)
            if bk is None:
                continue
            k = kinds[p]
            want, link = base["files"].get(p), base["links"].get(p)
            env = dict(path=p, rel=p[1:])
            t = rd.link(p) if k == "link" else None
            if k != bk:
                self.fail(self.msg(group, "inherited"), why="%s where the base has %s" % (
                    kind_text(k, t), kind_text(bk, link)), **env)
            elif k == "file":
                h = rd.digest(p)[0]
                if h == want:
                    n["same"] += 1
                elif p.endswith((".apk", ".apex", ".capex")) and resigns:
                    n["signed"] += 1
                elif p.endswith(OAT_EXT):
                    continue
                elif h in fw.get(p, ()):
                    n["fw"] += 1
                else:
                    self.fail(self.msg(group, "inherited"), why="sha256 %s, the base's is %s" % (h[:16], want[:16]),
                              **env)
            elif k == "link":
                if t != link:
                    self.fail(self.msg(group, "inherited"), why="a link to %s, the base's links to %s" % (t, link),
                              **env)
                else:
                    n["links"] += 1
            elif k == "dir":
                n["dirs"] += 1
        return n

    def op_recipe_prop(self, group, *keys):
        """Each KEY=SAFE: the image holds a safe value of KEY that is the one value the public plans of the recipe
        give it, in its effective props and in every prop file that sets it. SAFE: the safe values joined by '|' (the
        plan's value must be one, whatever the plan says), '-' (KEY is unset: no plan gives it, no prop file sets it),
        'base' among them (a named exception, msg base: the plans give no value and the image keeps the pinned base's
        own effective value, read from the base list's carried prop files)."""
        plans = self.recipe_plans()["plans"]
        for spec in keys:
            key, eq, safe = spec.partition("=")
            if not eq or not safe:
                raise Stop("check_public: recipe-prop %s: KEY=SAFE[|SAFE...] (or KEY=-), the safe values of KEY" % spec)
            safe = safe.split("|")
            vals = set()
            for names, indir, steps in plans:
                vals |= plan_prop_values(self.root, names, indir, steps, key)
            if safe == ["-"]:
                if vals:
                    self.fail(self.msg(group, "unsafe"), key=key, got=", ".join(sorted(vals)), safe="unset")
                if key in self.props:
                    self.fail(self.msg(group, "bad"), key=key, got=self.props[key], want=None)
                self.prop_lines(group, key, None)
                continue
            if not vals and "base" in safe and self.base is not None:
                want = self.base_prop(key)
                if want is None or self.props.get(key) != want:
                    self.fail(self.msg(group, "bad"), key=key, got=self.props.get(key), want=want)
                    continue
                self.info(self.msg(group, "base"), key=key, got=want)
                self.prop_lines(group, key, want)
                continue
            if len(vals) != 1:
                self.fail(self.msg(group, "recipe"), key=key, got=", ".join(sorted(vals)) or "no value")
                continue
            want = vals.pop()
            if want not in [s for s in safe if s not in ("base", "-")]:
                self.fail(self.msg(group, "unsafe"), key=key, got=want, safe="|".join(s for s in safe if s != "base"))
                continue
            if self.props.get(key) != want:
                self.fail(self.msg(group, "bad"), key=key, got=self.props.get(key), want=want)
            self.prop_lines(group, key, want)

    def prop_lines(self, group, key, want):
        """every prop file of the image (*.prop, prop.default) that sets KEY sets WANT (None: no file sets KEY)"""
        for p in self.reader.files():
            if not re.fullmatch(r".*\.prop|prop\.default", os.path.basename(p)):
                continue
            for ln in self.reader.lines(p) or []:
                s = ln.strip()
                if s.startswith("#") or "=" not in s:
                    continue
                k, v = (x.strip() for x in s.split("=", 1))
                if k == key and v != want:
                    self.fail(self.msg(group, "file"), path=p, rel=p[1:], key=key, got=v, want=want)

    def base_prop(self, key):
        """the effective value of KEY in the pinned base (its carried prop files in the order init reads them, the last
        line of a key wins), None when unset"""
        got = None
        for p in ("/system/etc/prop.default", "/system/build.prop", "/system/system_ext/etc/build.prop",
                  "/system/product/etc/build.prop"):
            for ln in self.base["carried"].get(p, b"").decode("utf-8", "replace").splitlines():
                s = ln.strip()
                if s and not s.startswith("#") and "=" in s and s.split("=", 1)[0].strip() == key:
                    got = s.split("=", 1)[1].strip()
        return got

    def op_oat_allow(self, group):
        """Deny by default: every compiled dex2oat output of the image (.odex, .vdex, .art, .oat) is the base's own
        bytes at its path or the file the recipe's framework= fix puts at that path."""
        if self.base is None:
            return
        staged = framework_oat(self.root, self.ctx["model"])
        n = {"base": 0, "staged": 0}
        for p in self.reader.files():
            if not p.endswith(OAT_EXT):
                continue
            h = self.reader.digest(p)[0]
            if self.base["files"].get(p) == h:
                n["base"] += 1
            elif h in staged.get(p, ()):
                n["staged"] += 1
            else:
                why = ("the base has other bytes at that path (sha256 %s)" % self.base["files"][p][:16]
                       if p in self.base["files"] else "the base has no file at that path")
                if p in staged:
                    why += ", and it is not the recipe's framework file"
                self.fail(self.msg(group, "bad"), path=p, rel=p[1:], sha16=h[:16], why=why)
        self.info(self.msg(group, "ok"), **n)

    def base_keys(self, table):
        """{"apex": name -> [(certificate sha256, payload key sha256, base path)], "apk": base path -> (package,
        certificate sha256), "resign": base path -> package} of the base key table TABLE, whose base row must be the
        model's base pin; every row is bound to the base path it names"""
        sha, pin = pin_of(self.root, self.ctx["model"])
        p = self.tree(table)
        base = base_row(p)[0]
        out = {"apex": {}, "apk": {}, "resign": {}}
        with open(p, encoding="utf-8") as f:
            for ln in f:
                c = ln.rstrip("\n").split("\t")
                if ln.startswith("#") or not ln.strip() or c[0] == "base":
                    continue
                if len(c) != 5 or not c[4].startswith("/"):
                    raise Stop("check_public: %s: a row that is no base, apex, apk or resign row of a base path: %s"
                               % (table, ln.strip()))
                if c[0] == "apex":
                    out["apex"].setdefault(c[1], []).append((c[2], c[3], c[4]))
                elif c[0] == "apk":
                    out["apk"][c[4]] = (c[1], c[2])
                elif c[0] == "resign":
                    out["resign"][c[4]] = c[1]
                else:
                    raise Stop("check_public: %s: a row that is no base, apex, apk or resign row: %s" % (
                        table, ln.strip()))
        if base != sha:
            raise Stop("check_public: %s was taken from base %s, the recipe's pin %s is %s: make it again (--make-keys)"
                       % (table, base[:16], pin, sha[:16]), out=True)
        return out

    def s1_prefixes(self):
        """The tuple LUMEN_PREFIXES of tools/devices/check_device_signers.py (its rule 5, S1), read as a literal."""
        src = os.path.join(self.root, "tools", "devices", "check_device_signers.py")
        try:
            tree = ast.parse(open(src, encoding="utf-8").read(), src)
            val = [ast.literal_eval(n.value) for n in tree.body if isinstance(n, ast.Assign)
                   and [getattr(t, "id", "") for t in n.targets] == ["LUMEN_PREFIXES"]]
        except (OSError, SyntaxError, ValueError) as e:
            raise Stop("check_public: no Lumen prefixes (S1) in %s: %s" % (src, e))
        if len(val) != 1 or not isinstance(val[0], tuple) or not val[0] \
                or not all(isinstance(p, str) and re.fullmatch(r"[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)*\.", p) for p in val[0]):
            raise Stop("check_public: %s: LUMEN_PREFIXES is no one tuple of package prefixes" % src)
        return val[0]

    def lumen_prefixes(self, spec):
        """The Lumen package prefixes of an apk-allow row: a comma list of package prefixes (org.example.), where S1
        is the tuple LUMEN_PREFIXES of tools/devices/check_device_signers.py (its rule 5)."""
        out = []
        for x in spec.split(","):
            out += self.s1_prefixes() if x == "S1" else [x]
        if not out or not all(re.fullmatch(r"[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)*\.", p) for p in out):
            raise Stop("check_public: Lumen package prefixes %r: each one ends with a dot" % spec)
        return tuple(out)

    def namespace(self, spec):
        """The words of the Lumen namespace of a recipe-files row: a comma list of words, where S1 is the last word of
        each Lumen package prefix (tools/devices/check_device_signers.py LUMEN_PREFIXES)."""
        out = []
        for x in spec.split(","):
            out += [p.rstrip(".").split(".")[-1] for p in self.s1_prefixes()] if x == "S1" else [x]
        if not out or not all(re.fullmatch(r"[A-Za-z0-9_]+", w) for w in out):
            raise Stop("check_public: Lumen namespace %r: words of letters and digits" % spec)
        return sorted(set(out))

    def op_apk_allow(self, group, lumen_spec, own, keys, prebuilt):
        """Deny by default, bound to the path: every APK of the image is a pinned prebuilt where the recipe places it,
        the base's own bytes at that path (no Lumen package), on the model's certificate only (at a path of the base the
        recipe does not place: only the base signing's re-signed copy of the base's own package there, a resign row of
        the key table), or (no Lumen package) on exactly the certificate the base key table names for that path where
        the recipe places it."""
        prefixes = self.lumen_prefixes(lumen_spec)
        want = self.cert_shas(own)
        if not want:
            raise Stop("check_public: no certificate at %s" % self.text(own))
        keyt = self.base_keys(keys)
        tab, resign = keyt["apk"], keyt["resign"]
        pins = set()
        if os.path.isfile(self.tree(prebuilt)):
            for ln in open(self.tree(prebuilt), encoding="utf-8"):
                c = ln.rstrip("\n").split("\t")
                if not ln.startswith("#") and len(c) >= 7:
                    pins.add((c[2], c[6]))
        bfiles = self.base["files"] if self.base else {}
        bkinds = self.base["kinds"] if self.base else {}
        plans = self.recipe_plans() if self.base else None
        placed = (set(plans["expect"]) | plans["made"]) if plans else set()
        resigns = bool(plans and plans["resigns"])
        facts = self.apkinfo()
        n = {"ok": 0, "pinned": 0, "base": 0, "basekey": 0}
        for p in self.apks():
            b = self.reader.bytes(p) or b""
            env = dict(path=p, rel=p[1:])
            try:
                with zipfile.ZipFile(io.BytesIO(b)) as z:
                    pkg = facts.manifest_facts(z.read("AndroidManifest.xml")).get("package") or ""
            except (zipfile.BadZipFile, KeyError, ValueError, IndexError, struct.error, OSError) as e:
                self.fail(self.msg(group, "notapk"), why=e, **env)
                continue
            env["pkg"], h = pkg, sha_bytes(b)
            lumen = pkg.startswith(prefixes) or (pkg + ".") in prefixes
            if (pkg, h) in pins and p in placed:
                n["pinned"] += 1
                continue
            if not lumen and bfiles.get(p) == h:
                n["base"] += 1
                continue
            got, why = apk_verify(b)
            env["got"] = ", ".join(sorted(g[:16] for g in set(got))) or "none"
            if why:
                self.fail(self.msg(group, "invalid"), why=why, **env)
            elif got and not set(got) - set(want):
                # at a path of the base no step of the recipe places: only the base signing's copy of the base's own
                # package there (an APK of the base on the AOSP test platform certificate)
                if p in bkinds and p not in placed and (resign.get(p) != pkg or not resigns):
                    self.fail(self.msg(group, "path"), why="the base has %s there%s" % (
                        "%s on the AOSP test platform certificate" % resign[p] if p in resign else "no app the base "
                        "signing moves to the model's key", "" if resigns else ", and the recipe has no base "
                        "signing step"), **env)
                else:
                    n["ok"] += 1
            elif lumen:
                self.fail(self.msg(group, "signer"), **env)
            elif tab.get(p) == (pkg, got[0]) and len(set(got)) == 1 and p in placed:
                n["basekey"] += 1
            else:
                self.fail(self.msg(group, "unknown"), **env)
        self.info(self.msg(group, "ok"), **n)

    def op_apex_allow(self, group, keys, owndir):
        """Deny by default, bound to the path: every APEX of the image is the base's own bytes at that path (or, where a
        step of the recipe unpacks the base's compressed APEX of that name, its original_apex), or signed (container
        and payload key) by the model's own key of its name or by exactly the AOSP module key the base key table names
        for that path (the base's compressed APEX of that name too); at a path of the base (or of its compressed APEX)
        the recipe does not place, only when the recipe's base signing re-signs; and its payload verifies on that
        payload key (AVB signature, hashtree, embedded key)."""
        tab = self.base_keys(keys)["apex"]
        own = os.path.join(self.root, self.text(owndir))
        bfiles = self.base["files"] if self.base else {}
        bkinds = self.base["kinds"] if self.base else {}
        origs = self.base["origs"] if self.base else {}
        plans = self.recipe_plans() if self.base else None
        placed = (set(plans["expect"]) | plans["made"]) if plans else set()
        n = {"base": 0, "basekey": 0, "release": 0, "keys": sum(len(v) for v in tab.values())}
        for p in self.apks(archives=True):
            if p.endswith(".apk"):
                continue
            b = self.reader.bytes(p) or b""
            name = os.path.basename(p).rsplit(".", 1)[0]
            env = dict(path=p, rel=p[1:], name=name)
            h = sha_bytes(b)
            capex = p[:-len(".apex")] + ".capex" if p.endswith(".apex") else None
            if bfiles.get(p) == h or capex and origs.get(capex) == h and plans and os.path.dirname(p) in plans["unpack"]:
                n["base"] += 1
                continue
            got, why = apk_verify(b)
            key = apex_pubkey(b)
            env.update(got=", ".join(sorted(g[:16] for g in set(got))) or "none", key=(key or "none")[:16])
            if why:
                self.fail(self.msg(group, "invalid"), why=why, **env)
                continue
            kind = None
            mine = [os.path.join(own, name + x) for x in (".x509.pem", ".avbpubkey")]
            if all(os.path.isfile(x) for x in mine) and key:
                with open(mine[0], "rb") as f:
                    cert = sha_bytes(der(f.read()))
                if set(got) == {cert} and key == sha_file(mine[1]):
                    kind = "release"
            if kind is None and any(set(got) == {c} and key == k and q in (p, capex) for c, k, q in tab.get(name, ())):
                kind = "basekey"
            if kind is None:
                self.fail(self.msg(group, "other"), **env)
                continue
            # a path of the base (or the APEX of its compressed APEX) that no step of the recipe places: only the base
            # signing re-signs there
            if (p in bkinds or capex in bkinds) and p not in placed and not (plans and plans["resigns"]):
                self.fail(self.msg(group, "path"), why="not the base's own bytes at that path, and the recipe has no "
                          "base signing step", **env)
                continue
            why = apex_payload_why(b, set(got), self.root)
            if why:
                self.fail(self.msg(group, "payload"), why=why, **env)
                continue
            n[kind] += 1
        self.info(self.msg(group, "ok"), keys_table=self.text(keys), **n)

    def op_apk_foreign_certs(self, template, own, others):
        """No APK, APEX or CAPEX of the image names a certificate of OTHERS (tree PEM globs, comma list) that is not
        one of OWN (the same): signers read from the signing block ({cert}: the tree file)."""
        mine = self.cert_shas(own)
        bad = {k: v for k, v in self.cert_shas(others).items() if k not in mine}
        for p in self.apks(archives=True):
            try:
                got = apk_certs(self.reader.bytes(p) or b"")
            except (ValueError, struct.error):
                continue
            for c in sorted(set(got) & set(bad)):
                self.fail(template, path=p, rel=p[1:], cert=bad[c])

    def apkinfo(self):
        sys.path.insert(0, os.path.join(self.root, "tools", "lumen"))
        import apkinfo  # noqa: E402  the manifest reader (binary XML)
        return apkinfo

    def op_mode(self, group, mode, path):
        self.count(group)
        if not self.reader.has_mode(path, mode):
            self.fail(self.msg(group, "bad"), path=path, rel=path[1:])

    def op_pin(self, group, path, want, base, absent, uid, mode):
        want, base = self.text(want), self.text(base)
        d = self.reader.digest(path)
        got = d[0] if d else absent
        st = self.reader.info(path) if uid is not None or mode is not None else None
        env = dict(path=path, rel=path[1:], got=got, want=want, base=base, st=st)
        if base is not None and got == base:
            self.fail(self.msg(group, "base"), **env)
        elif got != want:
            self.fail(self.msg(group, "differs"), **env)
        elif (uid is not None or mode is not None) and (not st or (uid is not None and st[1] != int(uid))
                                                       or (mode is not None and st[2] != mode)):
            self.fail(self.msg(group, "owner"), **env)
        else:
            self.info(self.msg(group, "ok"), sha16=got[:16], mode=st[2] if st else None, **env)

    def op_placeholder(self, group, path):
        self.count(group)
        b = self.reader.bytes(path)
        if b is None:
            self.fail(self.msg(group, "missing"), path=path, rel=path[1:])
        elif b:
            self.fail(self.msg(group, "big"), path=path, rel=path[1:], bytes=len(b))

    def op_apk(self, group, path, kind):
        b = self.reader.bytes(path)
        env = dict(path=path, rel=path[1:])
        if b is None:
            self.fail(self.msg(group, "missing"), **env)
            return
        if kind == "zip":
            try:
                names = zipfile.ZipFile(io.BytesIO(b)).namelist()
            except zipfile.BadZipFile:
                names = []
            good = "AndroidManifest.xml" in names
        else:
            good = b[:2] == b"PK"
        if not good:
            self.fail(self.msg(group, "notapk"), **env)
        else:
            self.info(self.msg(group, "ok"), sha16=sha_bytes(b)[:16], **env)

    def op_apk_libs(self, group, path, abi):
        apk = self.reader.bytes(path)
        env = dict(path=path, rel=path[1:])
        if apk is None:
            self.fail(self.msg(group, "missing"), **env)
            return
        try:
            libs = [i for i in zipfile.ZipFile(io.BytesIO(apk)).infolist()
                    if i.filename.startswith("lib/%s/" % abi) and i.filename.endswith(".so")]
        except zipfile.BadZipFile:
            libs = None
        if libs is None:
            self.fail(self.msg(group, "notapk"), **env)
        elif not libs or any(i.compress_type != zipfile.ZIP_STORED for i in libs):
            self.fail(self.msg(group, "nolibs"), **env)
        elif unaligned(apk, libs):
            self.fail(self.msg(group, "unaligned"), list=", ".join(unaligned(apk, libs)), **env)
        else:
            self.info(self.msg(group, "ok"), sha16=sha_bytes(apk)[:16], n=len(libs), **env)

    def op_applets(self, group, path, *rest):
        i = rest.index("--")
        opts, tools = [o.encode() for o in rest[:i]], rest[i + 1:]
        folder, target = os.path.dirname(path), os.path.basename(path)
        bad = [t for t in tools if self.reader.link(folder + "/" + t) != target]
        env = dict(path=path, rel=path[1:])
        if bad:
            self.fail(self.msg(group, "links"), list=", ".join(bad), **env)
        tb = self.reader.bytes(path) or b""
        miss = [o.decode() for o in opts if o not in tb]
        if not tb:
            self.fail(self.msg(group, "missing"), **env)
        elif miss:
            self.fail(self.msg(group, "lacks"), list=", ".join(miss), **env)
        if not bad and tb and not miss:
            self.info(self.msg(group, "ok"), n=len(tools), sha16=sha_bytes(tb)[:16], **env)

    def op_otacerts(self, path, device, names, foreign):
        device = self.text(device)
        env = dict(path=path, rel=path[1:], device=device)
        b = self.reader.bytes(path)
        if b is None:
            if self.msg("otacerts", "missing"):
                self.fail(self.msg("otacerts", "missing"), **env)
                return
            b = b""
        before, others = len(self.errors), {}
        with tempfile.TemporaryDirectory() as tmp:
            zp = os.path.join(tmp, "otacerts.zip")
            with open(zp, "wb") as f:
                f.write(b)
            if self.msg("otacerts", "notzip"):
                try:
                    z = zipfile.ZipFile(zp)
                    entries = [(n, z.read(n)) for n in z.namelist()]
                except zipfile.BadZipFile:
                    self.fail(self.msg("otacerts", "notzip"), **env)
                    return
                got = [n for n, _ in entries]
                if got != names.split(","):
                    self.fail(self.msg("otacerts", "names"), names=got, **env)
                for pat in foreign.split(","):
                    for f in glob.glob(os.path.join(self.root, pat)):
                        with open(f, "rb") as fh:
                            d = der(fh.read())
                        if d:
                            others.setdefault(d, os.path.relpath(f, self.root))
                for n, eb in entries:
                    if b"PRIVATE KEY" in eb:
                        self.fail(self.msg("otacerts", "privkey"), entry=n, **env)
                    d = der(eb)
                    if not d:
                        self.fail(self.msg("otacerts", "notcert"), entry=n, **env)
                    elif d in others:
                        self.fail(self.msg("otacerts", "foreign"), entry=n, cert=others[d], **env)
            r = subprocess.run([sys.executable, "-B", os.path.join(self.root, "release", "ota", "make_otacerts.py"),
                                "--root", self.root, "--device", device, "--check", zp], capture_output=True, text=True)
        if r.returncode:
            self.fail(self.msg("otacerts", "build"), tail=(r.stdout + r.stderr).strip().splitlines()[-1:], **env)
        elif len(self.errors) == before:
            self.info(self.msg("otacerts", "ok"), n=len(others), **env)

    def op_run(self, path, script, template):
        if not self.reader.isfile(path):
            return
        r = subprocess.run([sys.executable, "-B", self.tree(script), self.reader.local(path)],
                           capture_output=True, text=True)
        if r.returncode != 0:
            self.fail(template, path=path, rel=path[1:], out=(r.stdout + r.stderr).strip())

    def lumen_checks(self):
        sys.path.insert(0, os.path.join(self.root, "tools", "lumen"))
        import lumen_checks  # noqa: E402  oat_keys
        return lumen_checks

    def op_aot_ref(self, path, isa, flt):
        self.aot = (self.lumen_checks().oat_keys(self.reader.local(path)), isa, flt)

    def op_aot(self, group, apk):
        self.count(group)
        ref, isa, flt = self.aot
        d, nm = os.path.dirname(apk), os.path.basename(apk)[:-4]
        od, vd = "%s/oat/%s/%s.odex" % (d, isa, nm), "%s/oat/%s/%s.vdex" % (d, isa, nm)
        env = dict(path=apk, rel=apk[1:])
        if not (self.reader.isfile(od) and self.reader.isfile(vd)):
            self.fail(self.msg(group, "missing"), **env)
            return
        k = self.lumen_checks().oat_keys(self.reader.local(od))
        if k.get("compiler-filter") != flt or k.get("bootclasspath-checksums") != ref.get("bootclasspath-checksums") \
                or "dex2oat-cmdline" in k:
            self.fail(self.msg(group, "bad"), filter=k.get("compiler-filter"), sums=k.get("bootclasspath-checksums"),
                      base=ref.get("bootclasspath-checksums"), **env)

    def op_signers(self, script, bad, ok):
        if "no-signers" in self.flags:
            return
        apks = sorted(self.reader.local(p) for p in self.reader.files() if p.endswith(".apk"))
        r = subprocess.run([sys.executable, "-B", self.tree(script)] + apks, capture_output=True, text=True)
        out = r.stdout + r.stderr
        tail = out.strip().splitlines()[-2:]
        if r.returncode != 0:
            for line in out.splitlines():
                if "FAIL" in line or "ERROR" in line or "RED" in line:
                    print("     " + line)
            self.fail(bad, n=len(apks), rc=r.returncode)
        else:
            self.info(ok, n=len(apks), tail=" / ".join(tail))

    def op_stock_scan(self, table, prebuilt, file_t, entry_t, bad):
        """Deny by default: the stock list of every source of TABLE, each bound to its source (see stock_rows and
        check_stock), then no stock byte in a non-empty file or zip entry of the image (both modes), whatever its
        size, but the bytes the base carries (a file or an entry of the bound base list: public, no stock leak) and
        the entries of a pinned prebuilt."""
        self.ctx.update(files=None, new=None, stock=None, stock_new=None, lists=None)
        if self.base is None:
            return
        got, why = bound_stock(self.root, self.tree(table), self.ctx["model"], self.list_files(".stock"), self.where())
        if why:
            for w in why:
                self.fail(bad, why=w)
            return
        stock = set().union(*got.values())
        public = self.base["shas"] | self.base["entries"]
        rd = self.reader
        files, shas, entries = rd.files(), {}, {}
        for p in files:
            if p.endswith(ZIPS):
                b = rd.bytes(p)
                shas[p] = (sha_bytes(b), len(b))
                entries[p] = list(zip_entries(b, LEAST))
                if hasattr(rd, "shas"):
                    rd.shas[p] = shas[p]
            else:
                shas[p] = rd.digest(p)
        pinned = set()
        for name, pins in prebuilt_pins(self.tree(prebuilt)).items():
            p = "/system/app/%s/%s.apk" % (name, name)
            if p in shas and shas[p][0] in pins:
                pinned.update(h for _, h, _ in entries[p])

        def leak(h, size):
            """stock bytes no public source gives: any non-empty size, unless the base carries them or a pin names them"""
            return size >= LEAST and h in stock and h not in pinned and h not in public
        new = 0
        for p in files:
            h, size = shas[p]
            if self.base["files"].get(p) == h:
                continue
            new += 1
            if leak(h, size):
                self.fail(file_t, rel=p[1:], path=p, sha16=h[:16])
            for n, eh, es in entries.get(p, ()):
                if leak(eh, es):
                    self.fail(entry_t, rel=p[1:], path=p, entry=n, sha16=eh[:16])
        self.ctx.update(files=len(files), new=new, stock=len(stock), stock_new=len(stock - public), lists=len(got))

    # ---- props
    def op_props(self, strip, need, stop, missing, *files):
        rd = self.reader
        texts = {f: rd.bytes(f) for f in files}
        for f in (need.split(",") if need else []):
            if (texts[f] if f in texts else rd.bytes(f)) is None:
                raise Stop(stop, out=True)
        for f in files:
            t = texts[f]
            if t is None:
                if missing:
                    self.fail(missing, path=f, rel=f[1:])
                continue
            if strip == "kv":
                for line in t.decode(errors="replace").split("\n"):
                    if "=" in line and not line.lstrip().startswith("#"):
                        k, v = line.split("=", 1)
                        self.props[k.strip()] = v.strip()
            else:
                for ln in t.decode("utf-8", "replace").splitlines():
                    ln = ln.strip()
                    if ln and not ln.startswith("#") and "=" in ln:
                        k, v = ln.split("=", 1)
                        self.props[k] = v

    def op_prop(self, group, key, value):
        got, want = self.props.get(key), self.text(value, raw=True)
        if got != want:
            self.fail(self.msg(group, "bad"), key=key, got=got, want=want)

    def op_prop_re(self, key, rx, template):
        if not re.fullmatch(self.text(rx), self.props.get(key, "")):
            self.fail(template, key=key, got=self.props.get(key))

    def op_prop_in(self, key, template, *values):
        got = self.props.get(key)
        if got not in [self.text(v) for v in values]:
            self.fail(template, key=key, got=got)

    def op_prop_channel(self, key, rx, template):
        url = self.props.get(key, "")
        m = re.fullmatch(self.text(rx), url)
        if not m or m.group(1) in self.ota_conf().Z9X_CHANNELS:
            ch = re.search(r"/update-([^/]*)\.json$", url)
            self.fail(template, key=key, got=url, channel=ch.group(1) if ch else "?")

    def op_propis(self, key, value, template):
        if self.props.get(key) == value:
            self.fail(template, key=key, got=value)

    def op_noprop(self, key, template):
        if key in self.props:
            self.fail(template, key=key, got=self.props[key])

    def op_noprefix(self, prefix, template):
        for k in [k for k in self.props if k.startswith(prefix)]:
            self.fail(template, key=k, got=self.props[k])

    def op_grep(self, template, rx, *files):
        for f in files:
            for ln in self.reader.lines(f) or []:
                ln = ln.strip()
                if re.search(rx, ln):
                    self.fail(template, path=f, rel=f[1:], line=ln)

    def op_model_prop(self, key, rx, template):
        c = self.props.get(key, "")
        self.ctx["device"] = c
        if not re.fullmatch(self.text(rx), c) or not _layered(self.root).exists(os.path.join(self.root, "devices", c, "build.conf")):
            self.fail(template)

    def op_vcode(self, version, template, error):
        oc = self.ota_conf()
        v = self.text(version)
        try:
            vc = oc.version_code(v)
            if self.props.get("ro.lumen.version_code") != str(vc):
                self.fail(template, got=self.props.get("ro.lumen.version_code"), vc=vc)
        except oc.OtaError as e:
            self.fail(error, error=e)

    def op_show(self, template, *keys):
        self.info(template, list=", ".join("%s=%s" % (k, self.props.get(k)) for k in keys))


# ---- helpers
def unaligned(apk, infos, page=4096):
    """Stored members whose data does not start on a page boundary. With extractNativeLibs false the libraries
    are mapped straight from the APK, so each one must start at a multiple of 4096 (local header offset + 30 +
    name length + local extra length; the local extra is where zipalign puts its padding)."""
    bad = []
    for i in infos:
        h = apk[i.header_offset:i.header_offset + 30]
        if len(h) < 30 or h[:4] != b"PK\x03\x04":
            bad.append(i.filename)
            continue
        n, e = struct.unpack("<HH", h[26:30])
        if (i.header_offset + 30 + n + e) % page:
            bad.append(i.filename)
    return bad


def der(pem_bytes):
    r = subprocess.run(["openssl", "x509", "-outform", "DER"], input=pem_bytes, capture_output=True)
    return r.stdout if r.returncode == 0 else b""


# ---- APK signatures (APK Signature Scheme v2, v3 and v3.1; standard library only)
SCHEMES = {0x7109871a: "v2", 0xf05368c0: "v3", 0x1b93ad61: "v3.1"}
RSA_PKCS1 = {0x0103: "sha256", 0x0104: "sha512"}   # RSASSA-PKCS1-v1_5 over the chunked SHA-256 / SHA-512 digest
DIGEST_INFO = {"sha256": bytes.fromhex("3031300d060960864801650304020105000420"),
               "sha512": bytes.fromhex("3051300d060960864801650304020305000440")}
RSA_OID = bytes.fromhex("06092a864886f70d010101")


def _lp(b, o):
    n = struct.unpack_from("<I", b, o)[0]
    if o + 4 + n > len(b):
        raise ValueError("a length runs past its block")
    return b[o + 4:o + 4 + n], o + 4 + n


def _seq(b):
    out, o = [], 0
    while o < len(b):
        x, o = _lp(b, o)
        out.append(x)
    return out


def apk_blocks(data):
    """({scheme: value} of the APK signing block, (block start, central directory, end of central directory)); ({},
    None) without a block. ValueError: no zip or a damaged block."""
    e = data.rfind(b"PK\x05\x06", max(0, len(data) - 65557))
    if e < 0 or len(data) < e + 22:
        raise ValueError("no zip end of central directory")
    cd = struct.unpack_from("<I", data, e + 16)[0]
    if cd > e:
        raise ValueError("central directory offset past its end")
    if cd < 32 or data[cd - 16:cd] != b"APK Sig Block 42":
        return {}, None
    size = struct.unpack_from("<Q", data, cd - 24)[0]
    start = cd - size - 8
    if start < 0 or struct.unpack_from("<Q", data, start)[0] != size:
        raise ValueError("damaged APK signing block")
    out, o, end = {}, start + 8, cd - 24
    while o < end:
        n, i = struct.unpack_from("<QI", data, o)
        if n < 4 or o + 8 + n > end:
            raise ValueError("damaged APK signing block pair")
        if i in SCHEMES:
            out[SCHEMES[i]] = data[o + 12:o + 8 + n]
        o += 8 + n
    return out, (start, cd, e)


def _signers(scheme, value):
    """[(signed data, signatures, public key)] of a scheme block"""
    out = []
    for s in _seq(_lp(value, 0)[0]):
        sd, o = _lp(s, 0)
        if scheme != "v2":
            o += 8   # min and max SDK
        sigs, o = _lp(s, o)
        pub, o = _lp(s, o)
        out.append((sd, sigs, pub))
    return out


def _first_cert(sd):
    _, o = _lp(sd, 0)
    certs = _seq(_lp(sd, o)[0])
    if not certs:
        raise ValueError("a signer without a certificate")
    return certs[0]


def apk_certs(data):
    """sha256 of the first certificate of every signer of every scheme block (read, not verified)"""
    blocks, _ = apk_blocks(data)
    return [sha_bytes(_first_cert(sd)) for k, v in sorted(blocks.items()) for sd, _, _ in _signers(k, v)]


def _tlv(b, o):
    """(tag, value start, value end) of the DER element at O"""
    tag, n = b[o], b[o + 1]
    o += 2
    if n & 0x80:
        k = n & 0x7F
        n = int.from_bytes(b[o:o + k], "big")
        o += k
    if o + n > len(b):
        raise ValueError("DER element past its end")
    return tag, o, o + n


def cert_spki(cert):
    """the SubjectPublicKeyInfo element of a DER certificate"""
    _, s, _ = _tlv(cert, 0)               # Certificate
    _, o, _ = _tlv(cert, s)               # TBSCertificate
    if cert[o] == 0xA0:                   # [0] version
        o = _tlv(cert, o)[2]
    for _ in range(5):                    # serial, signature, issuer, validity, subject
        o = _tlv(cert, o)[2]
    return cert[o:_tlv(cert, o)[2]]


def rsa_key(spki):
    """(modulus, exponent) of an RSA SubjectPublicKeyInfo, else None"""
    _, s, _ = _tlv(spki, 0)
    _, a, ae = _tlv(spki, s)
    if RSA_OID not in spki[a:ae]:
        return None
    _, bs, be = _tlv(spki, ae)
    key = spki[bs + 1:be]                 # the BIT STRING without its unused-bits byte
    _, k, _ = _tlv(key, 0)
    _, ns, ne = _tlv(key, k)
    _, es, ee = _tlv(key, ne)
    return int.from_bytes(key[ns:ne], "big"), int.from_bytes(key[es:ee], "big")


def rsa_pkcs1_ok(key, sig, msg, h):
    n, e = key
    k = (n.bit_length() + 7) // 8
    if len(sig) != k:
        return False
    t = DIGEST_INFO[h] + hashlib.new(h, msg).digest()
    return pow(int.from_bytes(sig, "big"), e, n).to_bytes(k, "big") == \
        b"\x00\x01" + b"\xff" * (k - len(t) - 3) + b"\x00" + t


def content_digest(data, where, h):
    """the chunked digest of the APK's contents, central directory and end record (the scheme v2 / v3 digest)"""
    start, cd, e = where
    end = bytearray(data[e:])
    struct.pack_into("<I", end, 16, start)
    chunks = []
    for part in (memoryview(data)[:start], memoryview(data)[cd:e], memoryview(bytes(end))):
        for i in range(0, len(part), 1 << 20):
            c = part[i:i + (1 << 20)]
            chunks.append(hashlib.new(h, b"\xa5" + struct.pack("<I", len(c)) + bytes(c)).digest())
    return hashlib.new(h, b"\x5a" + struct.pack("<I", len(chunks)) + b"".join(chunks)).digest()


def apk_verify(data):
    """([sha256 of each signer's certificate], None) when every signer of every scheme block (v2, v3, v3.1) verifies:
    its public key is its certificate's, an RSA PKCS#1 v1.5 signature (SHA-256 / SHA-512) over its signed data holds,
    and the digest it signed is the APK's content digest; else (certificates read so far, why)."""
    try:
        blocks, where = apk_blocks(data)
    except (ValueError, struct.error) as e:
        return [], str(e)
    if not blocks:
        return [], "no APK signature scheme v2 / v3 block (unsigned, or v1 only)"
    got, digests = [], {}
    try:
        for scheme, value in sorted(blocks.items()):
            signers = _signers(scheme, value)
            if not signers:
                return got, "%s block without a signer" % scheme
            for sd, sigs, pub in signers:
                cert = _first_cert(sd)
                got.append(sha_bytes(cert))
                if cert_spki(cert) != pub:
                    return got, "%s: the signer's public key is not its certificate's" % scheme
                key = rsa_key(pub)
                if key is None:
                    return got, "%s: no RSA key (this check verifies RSA signers only)" % scheme
                signed = {struct.unpack_from("<I", d)[0]: _lp(d, 4)[0] for d in _seq(_lp(sd, 0)[0])}
                done = False
                for s in _seq(sigs):
                    alg = struct.unpack_from("<I", s)[0]
                    if alg not in RSA_PKCS1:
                        continue
                    h = RSA_PKCS1[alg]
                    if not rsa_pkcs1_ok(key, _lp(s, 4)[0], sd, h):
                        return got, "%s: signature 0x%04x does not verify" % (scheme, alg)
                    if h not in digests:
                        digests[h] = content_digest(data, where, h)
                    if signed.get(alg) != digests[h]:
                        return got, "%s: the signed digest is not the APK's (changed after signing)" % scheme
                    done = True
                if not done:
                    return got, "%s: no RSA PKCS#1 v1.5 signature" % scheme
    except (ValueError, struct.error, IndexError) as e:
        return got, "damaged signature block: %s" % e
    return got, None


def tree_files(root):
    """rel -> path of every regular file (no link) of a tree, in os.walk order."""
    out = {}
    for d, dirs, fs in os.walk(root):
        for f in fs:
            p = os.path.join(d, f)
            if os.path.islink(p) or not os.path.isfile(p):
                continue
            out[os.path.relpath(p, root)] = p
    return out


def zip_entries(p, least, depth=DEPTH):
    """(name, sha256, size) of every entry of at least LEAST bytes of the zip P (a path or the bytes), and of the
    entries of a zip inside it, DEPTH levels down (a compressed APEX's original_apex, an APK inside a zip): OUTER!INNER."""
    try:
        with zipfile.ZipFile(p if isinstance(p, str) else io.BytesIO(p)) as z:
            for i in z.infolist():
                if i.file_size < least or i.is_dir():
                    continue
                b = z.read(i)
                yield i.filename, sha_bytes(b), len(b)
                if depth and b[:4] == b"PK\x03\x04":
                    for n, h, s in zip_entries(b, least, depth - 1):
                        yield i.filename + "!" + n, h, s
    except (zipfile.BadZipFile, OSError, RuntimeError, NotImplementedError, EOFError, ValueError):
        return


def prebuilt_pins(path):
    """name -> the sha256 of its published APKs (one row per ABI); empty without the table."""
    pins = {}
    if os.path.isfile(path):
        for ln in open(path, encoding="utf-8"):
            f = ln.rstrip("\n").split("\t")
            if not ln.startswith("#") and len(f) >= 7:
                pins.setdefault(f[0], set()).add(f[6])
    return pins


class ListError(Exception):
    """A bound list (stock or base) that cannot be read: its head line, a key, its count or a body line is wrong.
    .head: the head keys read so far (the source of a stock list, to tell whose list it was)."""

    def __init__(self, why, head=None):
        Exception.__init__(self, why)
        self.head = head or {}


def read_list(path, first, keys):
    """({key: [fields]}, [(sha256 or '-', path)], sha256 of the body) of a bound list: FIRST, then a TAB row per key of
    KEYS (count last: the number of body rows), then the body rows 'sha256<TAB>path' ('-' for another file kind of a
    base; a base list also has '@HEX' rows of its links, HEX their target, '/' rows of its folders, right after a
    path's type row its '%MODE,UID,GID[,CAP]' owner row, and after that a '=BASE64' row with the bytes of a carried
    file); the body's sha256 is over its bytes as written, the value a table row binds the list to."""
    head, h = {}, hashlib.sha256()
    base = first == BASE_HEAD

    def typed(row, path):
        return row[1] == path and (HEX64.fullmatch(row[0]) or row[0] in ("-", DIR_ROW) or LINK_ROW.fullmatch(row[0]))

    def line(f):
        return f.readline().decode("utf-8", "surrogateescape").rstrip("\n")
    with open(path, "rb") as f:
        if line(f) != first:
            raise ListError("no %r head line (a list of an older reader, or no list: make it again)" % first)
        for k in keys:
            c = line(f).split("\t")
            if c[0] != k or len(c) < 2:
                raise ListError("no %s row where it belongs" % k, head)
            head[k] = c[1:]
        if head["reader"] != [READER]:
            raise ListError("made by another reader (%s, this one: %s): make it again" % (head["reader"], READER), head)
        if not head["count"][0].isdigit():
            raise ListError("count %r is no number" % head["count"][0], head)
        body = []
        for raw in f:
            h.update(raw)
            ln = raw.decode("utf-8", "surrogateescape")
            c = ln[:-1].split("\t", 1) if ln.endswith("\n") else []
            if len(c) != 2 or not c[1] or not (HEX64.fullmatch(c[0]) or c[0] == "-" or base and (
                    LINK_ROW.fullmatch(c[0]) or c[0] == DIR_ROW and c[1].startswith("/") and c[1] != "/"
                    or META_ROW.fullmatch(c[0]) and body and typed(body[-1], c[1])
                    or DATA_ROW.fullmatch(c[0]) and len(body) > 1 and META_ROW.fullmatch(body[-1][0])
                    and body[-1][1] == c[1] and body[-2][1] == c[1] and HEX64.fullmatch(body[-2][0]))):
                raise ListError("a damaged row %r" % ln[:80], head)
            body.append((c[0], c[1]))
    if len(body) != int(head["count"][0]):
        raise ListError("%d rows, its count says %s (cut short or changed)" % (len(body), head["count"][0]), head)
    return head, body, h.hexdigest()


def body_sha(body):
    """the sha256 of a bound list's body as write_list writes it (and read_list reads it back)"""
    h = hashlib.sha256()
    for x, p in body:
        h.update(("%s\t%s\n" % (x, p)).encode("utf-8", "surrogateescape"))
    return h.hexdigest()


def _build(root):
    """tools/build/build.py of the tree ROOT: the recipes (descriptors, plans, the paths a plan places)."""
    d = os.path.join(root, "tools", "build")
    if d not in sys.path:
        sys.path.insert(0, d)
    import build  # noqa: E402  # pyright: ignore[reportMissingImports]
    return build


def pin_of(root, model):
    """(sha256, pin file) of the base the model's recipe composes on (its base_pin's first line); Stop without one."""
    build = _build(root)
    try:
        pin = build.descriptor(root, model).raw.get("base_pin", "")
    except build.RecipeError as e:
        raise Stop("check_public: %s has no recipe: %s" % (model, e), out=True)
    if not pin or pin == "none" or not os.path.isfile(os.path.join(root, pin)):
        raise Stop("check_public: the recipe of %s pins no base (base_pin=%r)" % (model, pin), out=True)
    with open(os.path.join(root, pin)) as f:
        w = f.readline().split()
    if not w or not HEX64.fullmatch(w[0]):
        raise Stop("check_public: %s names no sha256 on its first line" % pin, out=True)
    return w[0], pin


def family_of(root, model):
    """the rules file the model resolves (its family): models of one file share their stock sources"""
    conf = os.path.join(root, "devices", model, "device.conf")
    lay = _layered(root)
    return lay.find(conf, RULES) if lay.exists(conf) else None


def stock_rows(root, table, model, bound=True):
    """({sha256: row}, [why]) of the stock source table TABLE: one 'need FILE_SYSTEMS' row, then TAB rows sha256 kind
    models version dirs count list what (an official FULL OTA zip: kind ota). Every row is checked against the
    registry: its models are models of the same rules file as MODEL, its version is a vendor_firmware of each of them;
    its file systems hold the needed ones; with BOUND (the scan) its count and list sha256 are set (made by
    --make-stock); and every vendor_firmware of every model of that rules file with updates (ota_conf=yes) has a row."""
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import devices  # noqa: E402  # pyright: ignore[reportMissingImports]
    reg, rows, why, need = devices.load(root), {}, [], None
    fam = family_of(root, model)
    rel = os.path.relpath(table, root)
    if not os.path.isfile(table):
        return rows, ["no stock source table %s" % rel]
    for n, ln in enumerate(open(table, encoding="utf-8"), 1):
        if ln.startswith("#") or not ln.strip():
            continue
        c = ln.rstrip("\n").split("\t")
        if c[0] == "need" and len(c) == 2 and need is None and c[1]:
            need = c[1].split(",")
            continue
        if len(c) != 8 or not HEX64.fullmatch(c[0]) or not c[4] or not (c[5].isdigit() and int(c[5]) > 0 or c[5] == "-") \
                or not (HEX64.fullmatch(c[6]) or c[6] == "-") or (c[5] == "-") != (c[6] == "-"):
            why.append("%s:%d: no row of sha256 kind models version dirs count list what" % (rel, n))
            continue
        row = {"sha": c[0], "kind": c[1], "models": c[2].split(","), "version": c[3], "dirs": c[4].split(","),
               "count": int(c[5]) if c[5] != "-" else None, "list": c[6] if c[6] != "-" else None, "what": c[7]}
        if c[0] in rows:
            why.append("%s:%d: source %s twice" % (rel, n, c[0][:16]))
        if row["kind"] != "ota":
            why.append("%s:%d: kind %s: a source is an official FULL OTA zip (kind ota), whose payload --make-stock "
                       "reads" % (rel, n, row["kind"]))
        if bound and row["list"] is None:
            why.append("%s:%d: source %s has no count and list sha256: make its list (--make-stock) and write the "
                       "values it prints" % (rel, n, c[0][:16]))
        for m in row["models"]:
            if m not in reg:
                why.append("%s:%d: %s is no model of the registry" % (rel, n, m))
            elif family_of(root, m) != fam:
                why.append("%s:%d: %s is of another family than %s (another rules file)" % (rel, n, m, model))
            elif row["version"] not in reg[m].get("vendor_firmware", []):
                why.append("%s:%d: %s is no vendor_firmware of %s (%s): a stale source" % (
                    rel, n, row["version"], m, " ".join(reg[m].get("vendor_firmware", []))))
        rows[c[0]] = row
    if need is None:
        why.append("%s has no need row (the file systems every source must have)" % rel)
    else:
        for row in rows.values():
            lack = [d for d in need if d not in row["dirs"]]
            if lack:
                why.append("%s: source %s (%s %s) lacks the file systems %s the table needs" % (
                    rel, row["sha"][:16], ",".join(row["models"]), row["version"], ",".join(lack)))
    for m, v in (uncovered(root, reg, rows, fam) if bound else []):
        why.append("%s: no source of %s %s (a vendor_firmware of a model with updates): register its official FULL OTA, "
                   "or that version is not public" % (rel, m, v))
    if not rows and not why:
        why.append("%s has no stock source" % rel)
    return rows, why


def uncovered(root, reg, rows, fam):
    """[(model, version)] of the models of the rules file FAM with updates (ota_conf=yes) whose vendor_firmware has no
    source row in ROWS"""
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import devices  # noqa: E402  # pyright: ignore[reportMissingImports]
    have = {(m, r["version"]) for r in rows.values() for m in r["models"]}
    return [(m, v) for m in sorted(reg) if devices.ota_conf(reg[m]) and family_of(root, m) == fam
            for v in reg[m].get("vendor_firmware", []) if (m, v) not in have]


def check_stock(head, body, bsha, row):
    """why a stock list (its head, body and body sha256) is not the list of its table ROW, or None"""
    for k, want in (("models", row["models"]), ("version", [row["version"]]), ("dirs", row["dirs"])):
        got = head[k][0].split(",") if k != "version" else head[k][:1]
        if got != want:
            return "its %s are %s, the table's %s (another source, or a stale list)" % (k, ",".join(got), ",".join(want))
    if not body:
        return "an empty list"
    if len(body) != row["count"]:
        return "%d hashes, the table binds %d (a short, long or changed list: make it again from the source)" % (
            len(body), row["count"])
    if bsha != row["list"]:
        return "its body sha256 is %s, the table binds %s (a changed list: make it again from the source)" % (
            bsha[:16], row["list"][:16])
    return None


def rename_names(path):
    """every old and new name of the apk, file, name, merge and move rows of the rename table (tools/rename/names.tsv):
    file names, app names, path parts and path pieces (with a /) the image may carry from any rename round"""
    out = set()
    for ln in open(path, encoding="utf-8"):
        c = ln.rstrip("\n").split("\t")
        if ln.startswith("#") or c[0] not in ("apk", "file", "name", "merge", "move") or len(c) < 3:
            continue
        for x in c[1:] if c[0] in ("merge", "move") else c[1:3]:
            x = os.path.basename(x) if c[0] in ("merge", "move") else x
            if x and x != "join" and re.search(r"[A-Za-z]", x):
                out.add(x.strip("/"))
    return out


def apex_pubkey(b):
    """the sha256 of an APEX's payload key (apex_pubkey; a compressed APEX: its own, else its original_apex's)"""
    try:
        with zipfile.ZipFile(io.BytesIO(b)) as z:
            if "apex_pubkey" in z.namelist():
                return sha_bytes(z.read("apex_pubkey"))
            if "original_apex" in z.namelist():
                return apex_pubkey(z.read("original_apex"))
    except (zipfile.BadZipFile, OSError, ValueError, KeyError):
        pass
    return None


def _apexlib(root):
    """tools/sign/apexlib.py of the tree ROOT: the pinned AOSP avbtool (avb_info, avb_verify)"""
    d = os.path.join(root, "tools", "sign")
    if d not in sys.path:
        sys.path.insert(0, d)
    import apexlib  # noqa: E402  # pyright: ignore[reportMissingImports]
    return apexlib


def _der(tag, b):
    n = len(b)
    size = bytes([n]) if n < 0x80 else bytes([0x80 | ((n.bit_length() + 7) // 8)]) + n.to_bytes((n.bit_length() + 7) // 8,
                                                                                                "big")
    return bytes([tag]) + size + b


def avb_pem(key):
    """the PEM SubjectPublicKeyInfo of an AVB public key (apex_pubkey: AvbRSAPublicKeyHeader key bits and n0inv, the
    modulus and rr; the exponent is 65537, as avbtool takes it); ValueError when it is none"""
    if len(key) < 8:
        raise ValueError("no AVB public key")
    bits = struct.unpack_from("!I", key, 0)[0]
    if bits not in (2048, 4096, 8192) or len(key) != 8 + 2 * bits // 8:
        raise ValueError("no AVB public key (%d bytes, %d bits)" % (len(key), bits))
    n = int.from_bytes(key[8:8 + bits // 8], "big")

    def integer(i):
        return _der(0x02, i.to_bytes(i.bit_length() // 8 + 1, "big"))
    spki = _der(0x30, _der(0x30, RSA_OID + b"\x05\x00") + _der(0x03, b"\x00" + _der(0x30, integer(n) + integer(65537))))
    text = base64.b64encode(spki).decode()
    return "-----BEGIN PUBLIC KEY-----\n%s\n-----END PUBLIC KEY-----\n" % "\n".join(
        text[i:i + 64] for i in range(0, len(text), 64))


def apex_payload_why(b, certs, root=ROOT):
    """why the payload of the APEX B does not verify, else None: a compressed APEX's original_apex is an APEX whose
    container verifies on exactly the certificates CERTS of the outer one and that names the same apex_pubkey; its
    apex_payload.img (stored) has one hashtree descriptor and verifies with avbtool verify_image --key (tools/sign/
    apexlib.py avb_verify: the vbmeta signature, the hashtree over the payload, the embedded key is apex_pubkey)"""
    try:
        with zipfile.ZipFile(io.BytesIO(b)) as z:
            names = z.namelist()
            if "original_apex" in names:
                inner = z.read("original_apex")
                got, why = apk_verify(inner)
                if why or set(got) != set(certs):
                    return "its original_apex is not signed like it (%s)" % (why or ", ".join(g[:16] for g in got))
                outer = z.read("apex_pubkey") if "apex_pubkey" in names else None
                with zipfile.ZipFile(io.BytesIO(inner)) as zi:
                    key = zi.read("apex_pubkey")
                    if outer is not None and outer != key:
                        return "its apex_pubkey is not the one of its original_apex"
                    info = zi.getinfo("apex_payload.img")
                    payload = zi.read(info)
            else:
                key = z.read("apex_pubkey")
                info = z.getinfo("apex_payload.img")
                payload = z.read(info)
    except (zipfile.BadZipFile, KeyError, OSError, ValueError, RuntimeError, EOFError, zlib.error) as e:
        return "no apex_payload.img and apex_pubkey to read (%s)" % e
    if info.compress_type != zipfile.ZIP_STORED:
        return "apex_payload.img is compressed"
    try:
        pem = avb_pem(key)
    except ValueError as e:
        return "apex_pubkey: %s" % e
    al = _apexlib(root)
    with tempfile.TemporaryDirectory(prefix="pubcheck.", dir=os.environ.get("TMPDIR")) as t:
        img = os.path.join(t, "payload.img")
        with open(img, "wb") as f:
            f.write(payload)
        try:
            name = al.avb_info(img)["partition_name"]
        except al.ApexError as e:
            return "avbtool info_image: %s" % str(e).strip().splitlines()[-1][:200]
        if name:
            # avbtool reads a hashtree descriptor of partition NAME from <folder>/NAME.img
            if not re.fullmatch(r"[A-Za-z0-9._-]+", name):
                return "a hashtree descriptor of partition %r" % name
            os.rename(img, os.path.join(t, name + ".img"))
            img = os.path.join(t, name + ".img")
        with open(os.path.join(t, "key.pem"), "w") as f:
            f.write(pem)
        ok, out = al.avb_verify(img, os.path.join(t, "key.pem"))
    if not ok:
        return "avbtool verify_image --key apex_pubkey: %s" % " / ".join(out.splitlines()[-2:])[:300]
    return None


def bound_stock(root, table, model, lists, where):
    """({source sha256: set of hashes}, [why]) of the stock lists LISTS ([(path, named)]) bound to the rows of the stock
    table TABLE of MODEL's family (stock_rows, check_stock); a row without its list, a damaged, foreign or changed list
    named on the command line or of a row of the table is a why (WHERE: the folders searched)"""
    rows, why = stock_rows(root, table, model)
    got = {}
    for p, named in lists:
        try:
            head, body, bsha = read_list(p, STOCK_HEAD, ("source", "models", "version", "dirs", "reader", "count"))
        except ListError as e:
            if named or (e.head.get("source") and e.head["source"][0] in rows):
                why.append("%s: %s" % (p, e))
            continue
        row = rows.get(head["source"][0])
        if row is None:
            if named:
                why.append("%s is the list of source %s, no source of %s (another family's, or an unregistered "
                           "source)" % (p, head["source"][0][:16], os.path.relpath(table, root)))
            continue
        w = check_stock(head, body, bsha, row)
        if w:
            why.append("%s: %s" % (p, w))
            continue
        got.setdefault(row["sha"], {h for h, _ in body})
    for sha, row in sorted(rows.items()):
        if sha not in got and row["list"]:
            why.append("no stock list of source %s in %s: the list of %s (%s, models %s, %s, %d hashes, body sha256 %s) "
                       "is missing; make it with check_public.py --make-stock <folder>/<name>.stock --model %s ZIP, "
                       "ZIP the file of that sha256" % (sha, where, row["what"], row["kind"], ",".join(row["models"]),
                                                       row["version"], row["count"], row["list"], row["models"][0]))
    return got, why


def framework_oat(root, model):
    """{image path: {sha256}} of the compiled files (.odex, .vdex, .art, .oat) the recipe's framework= fix puts in
    place (tools/base_patch/framework.tsv, the patched sha256 of the base its descriptor names); {} without one"""
    return {p: s for p, s in framework_files(root, model).items() if p.endswith(OAT_EXT)}


def framework_files(root, model):
    """{image path: {sha256}} of every file the recipe's framework= fix puts in place (tools/base_patch/framework.tsv,
    the patched sha256 of the base its descriptor names); {} without one"""
    build = _build(root)
    try:
        fw = build.descriptor(root, model).raw.get("framework", "")
    except build.RecipeError as e:
        raise Stop("check_public: %s has no recipe: %s" % (model, e), out=True)
    if not fw:
        return {}
    import framework  # noqa: E402  # pyright: ignore[reportMissingImports]  (tools/build, on the path since _build)
    try:
        rows = framework.rows(os.path.join(root, "tools", "base_patch", framework.TABLE), fw)
    except framework.FrameworkError as e:
        raise Stop("check_public: the framework fix %s of %s: %s" % (fw, model, e), out=True)
    out = {}
    for p, _, new in rows:
        out.setdefault("/" + p.lstrip("/"), set()).add(new)
    return out


# the step ops of a plan (tools/build/engine.py) that write no file a plan places: checks, base set-up (before any
# placement), labels, the pack and the mounts; any other op that names a placed path makes its bytes unbound
READ_OPS = {"need", "sha", "sums", "listed", "line", "noline", "sh_n", "dsu_rc", "file_type", "tool", "out_is", "out_eq",
            "echo", "include", "stop", "base_pin", "out", "base_mount", "base_line", "base_prefix", "copy_base",
            "boot_image_gate", "unpack_capex", "base_signed", "keep_rules", "remove", "exists", "is_dir", "absent",
            "nofind", "gone", "only", "same", "link_is", "mkdir", "tar_mkdir", "label", "apk_roles", "apk_apex_list",
            "framework", "tar_framework", "spec", "spec_file", "tar_spec", "tar_same", "tar_line", "tar_noname",
            "tar_noline", "tar_get", "pack", "mount_image", "umount", "budget", "sha256", "set", "info"}


def plan_expect(root, build, d, names, sysv, indir, steps, base=None, run=None):
    """{image path: spec} of what one planned STEPS (build.plan_steps, {sys} = SYSV, {in} = INDIR) put at each path
    it places or edits, replayed from the steps: ("bytes", BYTES, what) a staged tree file (NAMES: staged name -> tree
    path), an empty placeholder or an empty zip, or a file of the BASE (its bound list, Run.base) the list carries the
    bytes of, each after the plan's own 'apply' scripts, props.py write recipes and append rows over it (run on a
    scratch copy of the image tree and of the staged input folder, as the build runs them) and the base signing's
    mac_permissions rewrite; ("tail", base sha256, BYTES, what) a base file the list carries no bytes of with BYTES
    appended; ("sha", {sha256}, what) a pinned build (gmsprops, prebuilt APK); ("apk", source) a built APK of the
    stage; ("privapp", {image paths of the built APKs}, what) the list check_privapp.py gen makes; ("unbound", why)
    else. RUN: the image's own build values a replay needs: bid (the UTC minute of its build id, for UTCMIN), commit
    (its ro.lumen.source_commit, the build's LUMEN_SOURCE_COMMIT), own and test (the DER of the model's and of the
    AOSP test platform certificate)."""
    base, run = base or {}, run or {}
    carried, bfiles = base.get("carried", {}), base.get("files", {})
    scratch = []

    def img(x):
        if x == sysv:
            return "/system"
        if x.startswith(sysv + "/"):
            return "/system" + x[len(sysv):]
        return "/" + x if x.startswith("system/") else None

    def under(p, tops):
        return any(p == t or p.startswith(t.rstrip("/") + "/") for t in tops)

    def tree(name):
        t = names.get(name)
        return os.path.join(root, t) if t and os.path.isfile(os.path.join(root, t)) else None

    def source(src):
        if src == "-":
            return ("bytes", b"", "an empty placeholder")
        if src.startswith(("/", "~")):
            return gen.get(src) or ("unbound", "%s is made by a step this check does not replay" % src)
        if "/" in src:
            if src.endswith(".apk"):
                return ("apk", src)
            return ("unbound", "%s is a built input that is no APK" % src)
        t = tree(src)
        if not t:
            return ("unbound", "%s is no staged file of the tree (an untracked input missing here: fill the inputs "
                               "with tools/kt/kt inputs fill, then check again)" % src)
        with open(t, "rb") as f:
            return ("bytes", f.read(), "the staged %s" % os.path.relpath(t, root))

    def unbind(p, why):
        for q in [q for q in cur if q == p or q.startswith(p.rstrip("/") + "/")]:
            cur[q] = ("unbound", why)

    def seed(p):
        """a base file an in-place step edits, not placed by the plan: its base bytes (carried) or its base sha256"""
        if p not in cur and p in carried:
            cur[p] = ("bytes", carried[p], "the base's own %s" % p)
        elif p not in cur and p in bfiles:
            cur[p] = ("tail", bfiles[p], b"", "the base's own %s" % p)
        return p in cur

    def in_dir():
        """the scratch copy of the staged input folder {in} (the tree files of NAMES, flat), one per plan"""
        if not scratch:
            t = tempfile.mkdtemp(prefix="pubcheck.in.", dir=os.environ.get("TMPDIR"))
            scratch.append(t)
            for n, rel in names.items():
                src = os.path.join(root, rel)
                if "/" not in n and os.path.isfile(src):
                    shutil.copyfile(src, os.path.join(t, n))
                    os.chmod(os.path.join(t, n), 0o755 if os.access(src, os.X_OK) else 0o644)
        return scratch[0]

    def mapped(x, t):
        """an argument of a replayed step in the scratch: an image path, {in} and {in}/NAME, KEY=one of those or a
        comma list of them (props.py MORE=FILE[,FILE...])"""
        if "UTCMIN" in x and run.get("bid"):
            x = x.replace("UTCMIN", run["bid"])
        k, eq, v = x.partition("=")
        if eq and "," in v and re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", k) and all(
                img(p) or p == indir or p.startswith(indir + "/") for p in v.split(",")):
            return k + "=" + ",".join(mapped(p, t) for p in v.split(","))
        if img(x):
            os.makedirs(os.path.dirname(t + img(x)), exist_ok=True)
            return t + img(x)
        if x == indir:
            return in_dir()
        if x.startswith(indir + "/"):
            return in_dir() + x[len(indir):]
        k, eq, v = x.partition("=")
        if eq and re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", k) and (img(v) or v == indir or v.startswith(indir + "/")):
            return k + "=" + mapped(v, t)
        return x

    def replay(script, args, tops):
        """run the staged SCRIPT with ARGS over a scratch copy of the image tree: every file under TOPS whose bytes
        are known (the placed files and the base files the list carries) goes in; each file under TOPS after it is
        what the step leaves there (new, changed or gone); None, or why it could not be replayed"""
        for q in sorted(carried):
            if under(q, tops):
                seed(q)
        hit = sorted(p for p in cur if under(p, tops) and cur[p][0] == "bytes")
        s = os.path.join(in_dir(), os.path.basename(script))
        if not os.path.isfile(s):
            return "%s is no staged tree script" % script
        env = {k: v for k, v in os.environ.items() if k != "LUMEN_SOURCE_COMMIT"}
        if run.get("commit"):
            env["LUMEN_SOURCE_COMMIT"] = run["commit"]
        with tempfile.TemporaryDirectory(prefix="pubcheck.", dir=os.environ.get("TMPDIR")) as t:
            for p in hit:
                os.makedirs(os.path.dirname(t + p), exist_ok=True)
                with open(t + p, "wb") as f:
                    f.write(cur[p][1])
            argv = [mapped(x, t) for x in args]
            r = subprocess.run([sys.executable, "-B", s] + argv, cwd=t, capture_output=True, text=True, env=env)
            if r.returncode:
                return "%s %s: rc %d %s" % (script, " ".join(args[:1]), r.returncode,
                                            (r.stdout + r.stderr).strip().splitlines()[-1:])
            after = {"/" + os.path.relpath(p, t): p for p in tree_files(t).values()}
            for p in hit:
                if p not in after:
                    del cur[p]
            for p, f in sorted(after.items()):
                if not under(p, tops):
                    continue
                with open(f, "rb") as fh:
                    b = fh.read()
                if p in hit:
                    if b != cur[p][1]:
                        cur[p] = ("bytes", b, "%s after %s" % (cur[p][2], os.path.basename(script)))
                elif p in cur:
                    cur[p] = ("unbound", "%s writes over it" % os.path.basename(script))
                else:
                    cur[p] = ("bytes", b, "what %s makes" % os.path.basename(script))
        return None

    def mac_permissions():
        """the mac_permissions files of the base signing (tools/sign/keymap.json), the test platform certificate of
        the base moved to the model's own, as tools/devices/sign_device.py stage_base writes them"""
        with open(os.path.join(root, KEYMAP), encoding="utf-8") as f:
            files = json.load(f).get("mac_permissions", [])
        for q in files:
            p = "/" + q.lstrip("/")
            if p not in carried:
                continue
            if not run.get("own") or not run.get("test"):
                cur[p] = ("unbound", "no model or test platform certificate to replay the base signing of %s" % q)
                continue
            old, new = run["test"].hex().encode(), run["own"].hex().encode()
            cur[p] = ("bytes", re.sub(re.escape(old), lambda m: new, carried[p], flags=re.I),
                      "the base's own %s on the model's platform certificate" % q)

    cur, gen = {}, {}
    try:
        for _, op, a in steps:
            if op in build.RC_PLACE and len(a) > max(build.RC_PLACE[op]):
                s, t = build.RC_PLACE[op]
                p = img(a[t])
                if p and not (op == "install" and "*" in a[s]):
                    cur[p] = source(a[s])
                elif p:
                    cur[p] = ("unbound", "install of a glob %s" % a[s])
            elif op == "zip_empty" and a and img(a[0]):
                cur[img(a[0])] = ("bytes", EMPTY_ZIP, "an empty zip")
            elif op in ("gmsprops", "tar_gmsprops") and a:
                import gmsprops  # noqa: E402  # pyright: ignore[reportMissingImports]  (tools/build)
                top = (img(a[1]) if op == "gmsprops" and len(a) > 1 else None) or "/system"
                data = os.path.join(root, gmsprops.DATA)
                for e in gmsprops.layout(a[0]):
                    if e.arch:
                        pin = gmsprops.pins(data, e.arch)[os.path.basename(e.src)]
                        cur[top + "/" + e.path] = ("sha", {pin}, "the pinned build %s" % e.src)
                    else:
                        with open(os.path.join(data, e.src), "rb") as f:
                            cur[top + "/" + e.path] = ("bytes", f.read(), "the staged %s/%s" % (gmsprops.DATA, e.src))
            elif op in ("prebuilt", "tar_prebuilt") and len(a) >= 3:
                app = img(a[2]) if op == "prebuilt" else "/" + a[2]
                rows = [r for r in build.prebuilt_rows(root, d) if r["name"] == a[0]]
                if not app or not rows:
                    continue
                cur[app + "/" + a[0] + ".apk"] = ("sha", {r["sha256"] for r in rows}, "the pinned APK of %s" % a[0])
                with open(os.path.join(root, rows[0]["notice"]), "rb") as f:
                    cur[app + "/NOTICE.txt"] = ("bytes", f.read(), "the staged %s" % rows[0]["notice"])
            elif op == "base_signed":
                mac_permissions()
            elif op in ("run", "run_root") and a:
                args = [x for x in a[1:] if not x.startswith(">")]
                if os.path.basename(a[0]) == "check_privapp.py" and args[:1] == ["gen"] and len(args) >= 4:
                    rel = os.path.relpath(args[2], indir) if args[2].startswith(indir + "/") else None
                    gen[args[3]] = ("privapp", {p for p, x in cur.items() if x[0] == "apk" and rel
                                                and os.path.dirname(x[1]) == rel}, "the stage %s" % rel)
                elif args[:1] == ["apply"] or os.path.basename(a[0]) == "props.py" and args[:1] == ["write"]:
                    tops = [img(x) for x in args if img(x)]
                    tops += [img(x.partition("=")[2]) for x in args if "=" in x and img(x.partition("=")[2])]
                    if not tops:
                        continue
                    why = replay(a[0], args, tops)
                    for p in [p for p in cur if under(p, tops)] if why else []:
                        cur[p] = ("unbound", why)
            elif op == "append" and len(a) == 2 and img(a[1]):
                p = img(a[1])
                t = tree(a[0])
                if not seed(p):
                    cur[p] = ("unbound", "append of %s onto %s, a file neither the plan nor the base has" % (a[0], p))
                elif not t:
                    cur[p] = ("unbound", "append of %s, no staged file of the tree" % a[0])
                elif cur[p][0] in ("bytes", "tail"):
                    with open(t, "rb") as f:
                        more = f.read()
                    what = "%s with %s appended" % (cur[p][-1], a[0])
                    cur[p] = ("bytes", cur[p][1] + more, what) if cur[p][0] == "bytes" else \
                        ("tail", cur[p][1], cur[p][2] + more, what)
                else:
                    cur[p] = ("unbound", "append of %s over bytes this check cannot read" % a[0])
            elif op in ("rm", "cleanup"):
                for x in a:
                    for q in [q for q in cur if img(x) and (q == img(x) or q.startswith(img(x) + "/"))]:
                        del cur[q]
            elif op not in READ_OPS:
                for x in a:
                    if img(x):
                        unbind(img(x), "step %s %s writes over it" % (op, " ".join(a)[:120]))
                if a and not img(a[0]) and a[0].startswith(("/", "~")):
                    gen.pop(a[0], None)
    finally:
        for t in scratch:
            shutil.rmtree(t, ignore_errors=True)
    return cur


def plan_img(sysv, x):
    """the image path (/system/...) of a path X of a planned step whose system folder is SYSV, None when it is none"""
    if x == sysv:
        return "/system"
    if x.startswith(sysv + "/"):
        return "/system" + x[len(sysv):]
    return "/" + x if x.startswith("system/") else None


def globbed(pattern, paths):
    """the PATHS a remove or cleanup PATTERN names as tools/build/tree.py and the engine expand it against the tree
    (glob: '*', '?' and [...] within one name, a name with a leading dot only by a pattern part with one)"""
    if not any(c in pattern for c in "*?["):
        return {pattern} & paths
    parts = pattern.split("/")
    out = set()
    for q in paths:
        qs = q.split("/")
        if len(qs) == len(parts) and all(
                fnmatch.fnmatchcase(a, b) and (not a.startswith(".") or b.startswith(".")) for a, b in zip(qs, parts)):
            out.add(q)
    return out


def plan_gone(root, build, names, sysv, steps, bkinds):
    """the paths of the base (BKINDS: path -> type) the planned STEPS take out of the image and do not make again:
    every line of the staged list of a remove step below its root folder (tools/build/tree.py remove), the PATH of rm,
    each PATH of cleanup, the compressed APEXes of the folder of unpack_capex, and every path below each; a later step
    that places or makes a path (build.py plan_made) brings it and the folders above it back"""
    def below(ps):
        return {q for q in bkinds for p in ps if q == p or q.startswith(p + "/")}
    paths, gone = set(bkinds), set()
    for step in steps:
        _, op, a = step
        if op == "remove" and len(a) >= 2:
            t = names.get(os.path.basename(a[0]))
            if not t or not os.path.isfile(os.path.join(root, t)):
                continue        # a list this check cannot read removes nothing: every missing path of it is refused
            with open(os.path.join(root, t), encoding="utf-8") as f:
                rows = [ln.rstrip("\n").split("\t")[0].strip() for ln in f]
            for e in rows:
                if not e or e.startswith("#"):
                    continue
                x = plan_img(sysv, a[1].rstrip("/") + "/" + e)
                if x:
                    gone |= below(globbed(x, paths))
        elif op == "rm" and a and plan_img(sysv, a[0]):
            gone |= below({plan_img(sysv, a[0])})
        elif op == "cleanup":
            for x in a:
                if plan_img(sysv, x):
                    gone |= below(globbed(plan_img(sysv, x), paths))
        elif op == "unpack_capex" and a and plan_img(sysv, a[0]):
            gone |= {q for q in paths if os.path.dirname(q) == plan_img(sysv, a[0]) and q.endswith(".capex")}
        for p in build.plan_made(sysv, [step]):
            while p not in ("/", ""):
                gone.discard(p)
                p = os.path.dirname(p)
    return gone


def plan_meta(root, build, d, sysv, steps, bkinds):
    """{image path: what the planned STEPS declare there}: (mode, uid, gid) of place SRC DST MODE UID GID, install MODE
    SRC DST and mkdir MODE DIR... (root's), the files of gmsprops (tools/build/gmsprops.py layout) and of a prebuilt app
    folder (tools/build/prebuilt.py: the folder, its lib folders, the APK and NOTICE.txt, root's); ("capex", the
    base's compressed APEX, mode or None) for the APEX unpack_capex makes of it (0644) or the base signing writes in
    its place (mode keep: the compressed APEX's own), with the compressed APEX's owner; None for a path a step makes
    without a known owner and mode (copy_dir, an install of a glob, a tar member, a mode that is no number). A path
    the plan removes loses its entry; a path no step names keeps the base's (in-place edits, the base signing's
    re-signed files with mode keep)."""
    out, capexes = {}, sorted(q for q in bkinds if q.endswith(".capex"))

    def num(x, base=8):
        try:
            return int(x, base)
        except (TypeError, ValueError):
            return None

    def put(p, mode, uid, gid):
        if p:
            out[p] = (mode, uid, gid) if None not in (mode, uid, gid) else None
    for _, op, a in steps:
        if op == "place" and len(a) >= 5:
            put(plan_img(sysv, a[1]), num(a[2]), num(a[3], 10), num(a[4], 10))
        elif op == "install" and len(a) >= 3:
            put(plan_img(sysv, a[2]), None if "*" in a[1] else num(a[0]), 0, 0)
        elif op == "mkdir" and a:
            for x in a[1:]:
                put(plan_img(sysv, x), num(a[0]), 0, 0)
        elif op in ("gmsprops", "tar_gmsprops") and a:
            import gmsprops  # noqa: E402  # pyright: ignore[reportMissingImports]  (tools/build)
            top = (plan_img(sysv, a[1]) if op == "gmsprops" and len(a) > 1 else None) or "/system"
            for e in gmsprops.layout(a[0]):
                put(top + "/" + e.path, getattr(e, "mode", None), getattr(e, "uid", None), getattr(e, "gid", None))
        elif op == "prebuilt" and len(a) >= 3:
            import prebuilt  # noqa: E402  # pyright: ignore[reportMissingImports]  (tools/build)
            app, isa = plan_img(sysv, a[2]) or "", (getattr(prebuilt, "ABIS", {}).get(a[1]) or (None, None))[1]
            dm, fm = getattr(prebuilt, "DIR_MODE", None), getattr(prebuilt, "FILE_MODE", None)
            for p, m in ((app, dm), (app + "/%s.apk" % a[0], fm), (app + "/NOTICE.txt", fm), (app + "/lib", dm),
                         (app + "/lib/%s" % isa, dm if isa else None)):
                put(p if app else None, m, 0, 0)
        elif op == "unpack_capex" and a and plan_img(sysv, a[0]):
            for q in capexes:
                if os.path.dirname(q) == plan_img(sysv, a[0]):
                    out[q[:-len(".capex")] + ".apex"] = ("capex", q, 0o644)
        elif op == "base_signed" and len(a) >= 4:
            # a base_signed.tsv row whose base file is a compressed APEX writes the APEX in its place (an octal MODE
            # other than keep is no owner row of the base: those files are refused on their owner and mode)
            for q in capexes:
                p = q[:-len(".capex")] + ".apex"
                if p not in out and p not in bkinds:
                    out[p] = ("capex", q, None if a[3] == "keep" else num(a[3]))
        elif op in ("copy_dir", "tar_add", "tar_replace", "tar_mkdir", "tar_prebuilt") and a:
            for p in build.plan_made(sysv, [(0, op, a)]):
                out[p] = None
        elif op in ("rm", "cleanup"):
            for p in plan_gone(root, build, {}, sysv, [(0, op, a)], set(out)):
                out.pop(p, None)
    return out


def plan_prop_values(root, names, indir, steps, key):
    """{value} KEY gets from the props.py apply steps of one planned STEPS: the KEY= and +KEY= rows of its edit file,
    its model rows, its VENDOR= rows and its MORE= edit files (each a staged tree file; '-KEY' drops it: no value)"""
    out = set()
    for _, op, a in steps:
        if op not in ("run", "run_root") or not a or os.path.basename(a[0]) != "props.py" or a[1:2] != ["apply"]:
            continue
        files = a[2:4]
        for w in a[4:]:
            k, eq, v = w.partition("=")
            if eq and k == "VENDOR":
                files.append(v)
            elif eq and k == "MORE":
                files += v.split(",")
        for f in files:
            rel = f[len(indir) + 1:] if f.startswith(indir + "/") else f
            t = names.get(rel)
            if "/" in rel or not t or not os.path.isfile(os.path.join(root, t)):
                raise Stop("check_public: props.py apply of the recipe reads %s, no staged tree file" % f, out=True)
            for ln in open(os.path.join(root, t), encoding="utf-8"):
                s = ln.strip()
                if s in ("-" + key, "+-" + key):
                    out.add("(dropped)")
                k, eq, v = s.lstrip("+").partition("=")
                if eq and k.strip() == key and not s.startswith("#"):
                    out.add(v.strip())
    return out


def write_list(out, first, head, body):
    """write a bound list atomically: FIRST, the head rows, count, the body rows; -> the body's sha256"""
    tmp = out + ".part"
    with open(tmp, "w", encoding="utf-8", errors="surrogateescape", newline="\n") as o:
        o.write(first + "\n")
        for k, v in head:
            o.write("%s\t%s\n" % (k, v))
        o.write("reader\t%s\ncount\t%d\n" % (READER, len(body)))
        for h, p in body:
            o.write("%s\t%s\n" % (h, p))
    os.replace(tmp, out)
    return body_sha(body)


def stock_body(fs, dirs):
    """[(sha256, path)] of every non-empty file of the folders DIRS of FS and every non-empty entry of a zip there"""
    body = []
    for sub in dirs:
        top = os.path.join(fs, sub)
        if not os.path.isdir(top):
            continue
        for rel, p in sorted(tree_files(top).items()):
            if os.path.getsize(p) >= LEAST:
                body.append((sha_file(p), sub + "/" + rel))
            if p.endswith(ZIPS):
                body += [(h, sub + "/" + rel + "!" + n) for n, h, _ in zip_entries(p, LEAST)]
    return body


def _payload_wire(root):
    """release/ota/payload_wire.py of the tree ROOT: the one reader of an update payload's protobuf wire format"""
    d = os.path.join(root, "release", "ota")
    if d not in sys.path:
        sys.path.insert(0, d)
    import payload_wire  # noqa: E402  # pyright: ignore[reportMissingImports]
    return payload_wire


def _pb(raw, pw):
    out = {}
    for n, _, v, _ in pw.fields(raw):
        out.setdefault(n, []).append(v)
    return out


def payload_images(source, out, root=ROOT):
    """[(partition, image path in OUT)] of the official FULL OTA zip SOURCE: its stored payload.bin (CrAU v2) unpacked
    with the full operations only (REPLACE, REPLACE_BZ, REPLACE_XZ, ZERO, DISCARD; a delta operation, a source extent, an
    operation whose data is not its sha256 or a partition image that is not its new_partition_info sha256 is refused:
    SystemExit), one image at a time (yielded, the caller removes it)"""
    pw = _payload_wire(root)
    with zipfile.ZipFile(source) as z:
        try:
            info = z.getinfo("payload.bin")
        except KeyError:
            raise SystemExit("check_public: %s has no payload.bin: no FULL OTA of an A/B line" % source)
        if info.compress_type != zipfile.ZIP_STORED:
            raise SystemExit("check_public: %s: payload.bin is compressed in the zip (an official OTA stores it)" % source)
    with open(source, "rb") as f:
        f.seek(info.header_offset)
        h = f.read(30)
        if h[:4] != b"PK\x03\x04":
            raise SystemExit("check_public: %s: payload.bin has no local header" % source)
        start = info.header_offset + 30 + sum(struct.unpack("<HH", h[26:30]))
        f.seek(start)
        magic, major, msize, msig = struct.unpack("!4sQQI", f.read(24))
        if magic != pw.MAGIC or major != 2:
            raise SystemExit("check_public: %s: payload.bin is no CrAU v2 payload" % source)
        top = pw.top_fields(f.read(msize))
        data = start + 24 + msize + msig
        bs = (top.get(3) or [4096])[0]
        for raw in top.get(13, []):
            pu = _pb(raw, pw)
            name = pu.get(1, [b""])[0].decode("utf-8", "replace")
            if not re.fullmatch(r"[a-z0-9_]+", name) or 7 not in pu:
                raise SystemExit("check_public: %s: a partition %r without its new_partition_info" % (source, name))
            size, want = pw.partition_info(pu[7][0])
            img = os.path.join(out, name + ".img")
            with open(img, "wb") as o:
                o.truncate(size)
                for op in pu.get(8, []):
                    od = _pb(op, pw)
                    t = od.get(1, [0])[0]
                    if t not in OPS or 4 in od:
                        raise SystemExit("check_public: %s: %s: operation %d (%s) is no full-payload operation: a delta "
                                         "OTA, not an official FULL OTA" % (source, name, t, OPS.get(t, "?")))
                    ext = [(e.get(1, [0])[0], e.get(2, [0])[0]) for e in (_pb(x, pw) for x in od.get(6, []))]
                    if t in (6, 7):
                        continue   # zeros: the image was made as long as the partition, every block zero
                    f.seek(data + od.get(2, [0])[0])
                    blob = f.read(od.get(3, [0])[0])
                    if hashlib.sha256(blob).digest() != od.get(8, [b""])[0]:
                        raise SystemExit("check_public: %s: %s: the data of an operation is not its sha256" % (
                            source, name))
                    try:
                        blob = bz2.decompress(blob) if t == 1 else lzma.decompress(blob) if t == 8 else blob
                    except (OSError, lzma.LZMAError, ValueError) as e:
                        raise SystemExit("check_public: %s: %s: %s" % (source, name, e))
                    if len(blob) > sum(nb for _, nb in ext) * bs:
                        raise SystemExit("check_public: %s: %s: an operation longer than its blocks" % (source, name))
                    pos = 0
                    for first, nb in ext:
                        o.seek(first * bs)
                        o.write(blob[pos:pos + nb * bs])
                        pos += nb * bs
                o.truncate(size)
            if sha_file(img) != want:
                os.remove(img)
                raise SystemExit("check_public: %s: the image of %s is not its new_partition_info sha256" % (
                    source, name))
            yield name, img


def fs_kind(img):
    """erofs, ext4 or None (no file system this reader takes) of an image file, by its superblock magic"""
    with open(img, "rb") as f:
        b = f.read(1084)
    return "erofs" if b[1024:1028] == EROFS_MAGIC else "ext4" if b[1080:1082] == EXT4_MAGIC else None


def extract_fs(img, out):
    """every file of the erofs or ext4 image IMG into the new folder OUT (fsck.erofs --extract: $FSCK_EROFS or PATH;
    debugfs rdump: E2FS, Homebrew e2fsprogs, PATH); a missing tool or any error of it: SystemExit"""
    kind = fs_kind(img)
    os.makedirs(out)
    if kind == "erofs":
        tool = os.environ.get("FSCK_EROFS") or shutil.which("fsck.erofs")
        if not tool:
            raise SystemExit("check_public: no fsck.erofs (set FSCK_EROFS) to read %s" % img)
        r = subprocess.run([tool, "--extract=" + out, "--no-preserve", img], capture_output=True, text=True)
        bad = r.returncode != 0
    elif kind == "ext4":
        e = Ext4(img)
        if not e.tool():
            raise SystemExit("check_public: no debugfs (set E2FS) to read %s" % img)
        r = subprocess.run([e.dbg, "-R", "rdump / " + out, img], capture_output=True, text=True)
        # rdump runs as the user: it cannot give the files their owners (the one message it may print)
        bad = r.returncode != 0 or any(ln.strip() and not ln.startswith("debugfs ") and not re.match(
            r"(rdump|dump_file): Operation not permitted while changing ownership of ", ln)
            for ln in r.stderr.splitlines())
    else:
        raise SystemExit("check_public: %s is no erofs or ext4 image" % img)
    if bad:
        raise SystemExit("check_public: %s: reading %s failed: %s" % (kind, img, (r.stdout + r.stderr).strip()[-300:]))
    return kind


def make_stock(model, out, source, root=ROOT):
    """--make-stock: the stock list of the registered source SOURCE (an official FULL OTA zip whose sha256 is a row of
    the family's stock table), from the file systems of its own payload: refused for an unregistered source, a source
    whose file systems are not the row's, and a list whose count and body sha256 are not the ones the row binds"""
    rules = [row for _, row in rules_of(root, model) if row[0] == "stock-scan"]
    if not rules:
        raise SystemExit("check_public: the rules of %s have no stock-scan row" % model)
    rows, why = stock_rows(root, os.path.join(root, rules[0][1]), model, bound=False)
    if why:
        raise SystemExit("check_public: %s" % "; ".join(why))
    sha = sha_file(source)
    row = rows.get(sha)
    if row is None:
        raise SystemExit("check_public: %s (sha256 %s) is no source of %s: register it there first" % (
            source, sha[:16], rules[0][1]))
    tmp = tempfile.mkdtemp(prefix="makestock.", dir=os.environ.get("TMPDIR"))
    try:
        fs, dirs = os.path.join(tmp, "fs"), []
        for name, img in payload_images(source, tmp, root):
            if fs_kind(img):
                extract_fs(img, os.path.join(fs, name))
                dirs.append(name)
            os.remove(img)
        if sorted(dirs) != sorted(row["dirs"]):
            raise SystemExit("check_public: the file systems of %s are %s, its table row names %s: write them as the "
                             "source has them" % (source, ",".join(dirs), ",".join(row["dirs"])))
        body = stock_body(fs, row["dirs"])
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    lsha = body_sha(body)
    if row["list"] is not None and (row["count"], row["list"]) != (len(body), lsha):
        raise SystemExit("check_public: %s gives %d hashes, body sha256 %s; its table row binds %d, %s: another reader "
                         "or another source" % (source, len(body), lsha, row["count"], row["list"]))
    write_list(out, STOCK_HEAD, [("source", "%s\t%s\t%s" % (sha, row["kind"], os.path.basename(source))),
                                 ("models", ",".join(row["models"])), ("version", row["version"]),
                                 ("dirs", ",".join(row["dirs"]))], body)
    print("check_public: %s: %d hashes of %s %s (%s), list sha256 %s; its table row: count %d, list %s" % (
        out, len(body), row["kind"], row["version"], sha[:16], lsha, len(body), lsha))
    return 0


def base_body(root, meta):
    """[(row, /path)] of every path of a base tree but its root, each with its inode type: a folder '/', a file's
    sha256, a link's '@' + the hex of its target, '-' for another kind; right after it its owner row from META ({path:
    (mode, uid, gid, capability)}: the base image's own inodes, the extracted tree is the user's); for a CARRY file
    after that a '=BASE64' row of its bytes, and then the sha256 of every entry of a zip; folders walked in name order"""
    body = []
    for d, dirs, fs in os.walk(root):
        dirs.sort()
        for n in sorted(fs + dirs):
            p = os.path.join(d, n)
            rel = "/" + os.path.relpath(p, root)
            k = lkind(p)
            if rel not in meta:
                raise SystemExit("check_public: no owner and mode of %s" % rel)
            if k == "link":
                t = os.readlink(p).encode("utf-8", "surrogateescape")
                if not t:
                    raise SystemExit("check_public: %s is a link without a target" % rel)
                body += [("@" + t.hex(), rel), (meta_row(meta[rel]), rel)]
                continue
            if k != "file":
                body += [(DIR_ROW if k == "dir" else "-", rel), (meta_row(meta[rel]), rel)]
                continue
            body += [(sha_file(p), rel), (meta_row(meta[rel]), rel)]
            if CARRY.fullmatch(n):
                with open(p, "rb") as f:
                    body.append(("=" + base64.b64encode(f.read()).decode("ascii"), rel))
            if p.endswith(ZIPS):
                body += [(h, rel + "!" + e) for e, h, _ in zip_entries(p, LEAST)]
    return body


def image_meta(image, tree):
    """{path: (mode, uid, gid, capability)} of every path of the extracted TREE as the image IMAGE has it: an ext4
    image's inodes through debugfs, an erofs image's through erofs_meta (the nids of dump.erofs --ls: $DUMP, PATH);
    the image's paths and inode types must be the tree's"""
    kinds = Tree(tree).kinds()
    if fs_kind(image) == "ext4":
        e = Ext4(image)
        if not e.tool():
            raise SystemExit("check_public: no debugfs (set E2FS) to read the owners of %s" % image)
        return ext4_meta(e.dbg, image, kinds)
    dump = os.environ.get("DUMP") or shutil.which("dump.erofs")
    if not dump:
        raise SystemExit("check_public: no dump.erofs (set DUMP) to read the owners of %s" % image)
    try:
        r = Erofs(image, dump)
        got = r.kinds()
        if got != kinds:
            raise SystemExit("check_public: %s: dump.erofs and fsck.erofs list other paths (%s)" % (
                image, sorted(set(got.items()) ^ set(kinds.items()))[:3]))
        return r.meta()
    except RuntimeError as e:
        raise SystemExit("check_public: %s: %s" % (image, e))


def base_image(image, tmp):
    """(the extracted tree, its base list body) of the base image IMAGE read into TMP"""
    tree = base_tree(image, tmp)
    return tree, base_body(tree, image_meta(image, tree))


def bound_base(model, image, root):
    sha, pin = pin_of(root, model)
    got = sha_file(image)
    if got != sha:
        raise SystemExit("check_public: %s is base %s, the recipe of %s pins %s (%s)" % (
            image, got[:16], model, sha[:16], pin))
    return sha


def base_tree(image, tmp):
    """the file tree of the base image IMAGE read into TMP (fsck.erofs or debugfs, as a stock file system); -> its root"""
    tree = os.path.join(tmp, "root")
    extract_fs(image, tree)
    if not any(fs for _, _, fs in os.walk(tree)):
        raise SystemExit("check_public: no file in %s" % image)
    return tree


def base_row(path):
    """(base sha256, list count, list body sha256) of the base row of a base key table: the base list it binds;
    Stop without one"""
    rows = []
    with open(path, encoding="utf-8") as f:
        for ln in f:
            c = ln.rstrip("\n").split("\t")
            if c[0] == "base":
                rows.append(c)
    if len(rows) != 1 or len(rows[0]) != 4 or not HEX64.fullmatch(rows[0][1]) or not rows[0][2].isdigit() \
            or not HEX64.fullmatch(rows[0][3]):
        raise Stop("check_public: %s has no one base row 'base SHA256 COUNT LIST_SHA256' (the base list it binds): make "
                   "it again (--make-keys)" % path, out=True)
    return rows[0][1], int(rows[0][2]), rows[0][3]


def make_base(model, out, image, root=ROOT):
    """--make-base: the base list of the model's pinned base IMAGE (its sha256 must be the pin), read from the image"""
    sha = bound_base(model, image, root)
    tmp = tempfile.mkdtemp(prefix="makebase.", dir=os.environ.get("TMPDIR"))
    try:
        body = base_image(image, tmp)[1]
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    lsha = write_list(out, BASE_HEAD, [("base", "%s\t%s" % (sha, os.path.basename(image)))], body)
    print("check_public: %s: %d rows of base %s, list sha256 %s" % (out, len(body), sha[:16], lsha))
    return 0


def make_keys(model, out, image, root=ROOT):
    """--make-keys: the base key table of the model's pinned base, read from the image: the base row (the pin, the
    count and body sha256 of the base list --make-base makes of it), the container certificate and payload key of every
    APEX, the certificate of every APK not on the AOSP test platform certificate, and the package of every APK on it
    (a resign row: those the recipe's base signing moves to the model's key, at their own paths)"""
    sha = bound_base(model, image, root)
    pin = pin_of(root, model)[1]
    with open(os.path.join(root, "tools", "sign", "testcerts", "platform.x509.pem"), "rb") as f:
        platform = sha_bytes(der(f.read()))
    sys.path.insert(0, os.path.join(root, "tools", "lumen"))
    import apkinfo  # noqa: E402  # pyright: ignore[reportMissingImports]
    rows = []
    tmp = tempfile.mkdtemp(prefix="makekeys.", dir=os.environ.get("TMPDIR"))
    try:
        tree, body = base_image(image, tmp)
        for rel, p in sorted(tree_files(tree).items()):
            if not rel.endswith((".apk", ".apex", ".capex")):
                continue
            with open(p, "rb") as f:
                b = f.read()
            got, why = apk_verify(b)
            if why or len(set(got)) != 1:
                continue
            if rel.endswith(".apk"):
                try:
                    with zipfile.ZipFile(io.BytesIO(b)) as z:
                        pkg = apkinfo.manifest_facts(z.read("AndroidManifest.xml")).get("package")
                except (zipfile.BadZipFile, KeyError, ValueError, IndexError, struct.error):
                    continue
                if pkg and got[0] != platform:
                    rows.append("apk\t%s\t%s\t-\t/%s" % (pkg, got[0], rel))
                elif pkg:
                    rows.append("resign\t%s\t-\t-\t/%s" % (pkg, rel))
            elif apex_pubkey(b):
                rows.append("apex\t%s\t%s\t%s\t/%s" % (os.path.basename(rel).rsplit(".", 1)[0], got[0], apex_pubkey(b),
                                                       rel))
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    head = ("# The base key table of the base %s pins (sha256 on the base row), made from that base image by\n"
            "#   python3 -B build-logic/image/check_public.py --make-keys OUT --model CODE BASE_IMAGE\n"
            "# and read by the base, apk-allow and apex-allow rows of the public-image rules (build-logic/image/\n"
            "# check_public.py). The base row binds the base list (--make-base of the same image): its hash count and\n"
            "# the sha256 of its body; a list of another body refuses every image. Deny by default, bound to the path\n"
            "# each row names: an APEX there that is not the base's own bytes passes only on exactly the container\n"
            "# certificate and payload key (sha256 of apex_pubkey) its apex row names (the base build's AOSP module\n"
            "# test keys), with a payload that verifies on that key, and only where the recipe's base signing\n"
            "# re-signs; an APK of no Lumen package on exactly the certificate its apk row names only where the recipe\n"
            "# places it; at the path of a resign row (an APK on the AOSP test platform certificate, which the base\n"
            "# signing moves to the model's key) only the model's re-signed copy of that package. A new base pin needs\n"
            "# this table made again: the rows refuse a table of another base. Columns (TAB): base SHA256 COUNT\n"
            "# LIST_SHA256 | apex NAME CERT_SHA256 PAYLOAD_KEY_SHA256 PATH | apk PACKAGE CERT_SHA256 - PATH |\n"
            "# resign PACKAGE - - PATH (PATH: the path in the base it was taken from).\n" % pin)
    with open(out, "w") as o:
        o.write(head + "base\t%s\t%d\t%s\n" % (sha, len(body), body_sha(body)) + "\n".join(sorted(set(rows))) + "\n")
    print("check_public: %s: %d rows of base %s, base list %d rows, sha256 %s" % (out, len(rows), sha[:16], len(body),
                                                                               body_sha(body)))
    return 0


def _layered(root):
    """tools/devices/layered.py of the tree ROOT: every descriptor (devices/<c>/build.conf ...) is read through it."""
    d = os.path.join(root, "tools", "devices")
    if d not in sys.path:
        sys.path.insert(0, d)
    import layered  # noqa: E402
    return layered


def rules_of(root, model):
    """[(line number, [op, arg...])] of the model's rules file; SystemExit 2 when the model has none."""
    sys.path.insert(0, os.path.join(root, "tools", "devices"))
    import layered  # noqa: E402  the model's own file, else its nearest family's
    conf = os.path.join(root, "devices", model, "device.conf")
    path = layered.find(conf, RULES) if layered.exists(conf) else None
    if not path:
        print("check_public: no %s for model %s (devices/%s or a family folder of its device.conf)"
              % (RULES, model, model), file=sys.stderr)
        sys.exit(2)
    out = []
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.rstrip("\n")
            if not line.strip() or line.startswith("#"):
                continue
            row = [None if a == "-" else a.replace("\\t", "\t").replace("\\n", "\n") for a in line.split("\t")]
            out.append((n, row))
    return out


def probe(model, path, got, root=ROOT):
    """What the model's pin rows of PATH say about a file there whose sha256 is GOT (None: no file), from the value
    rows of its rules (no image read): {"want": .., "base": .., "findings": [..], "info": [..]} (tests)."""
    class One(Tree):
        def digest(self, p):
            return (got, 0) if p == path and got is not None else None

        def info(self, p):
            return ("file", 0, "0755") if p == path and got is not None else None

    r = Run(model, root)
    r.rd, r.opened, out = One(None), True, {"findings": r.errors, "info": []}
    r.info = lambda t, **env: out["info"].append(r.text(t, **env)) if t is not None else None
    for n, row in r.rules:
        if row[0] in ("let", "word", "confkey", "msg"):
            getattr(r, "op_" + row[0])(*row[1:])
        elif row[0] == "pin" and row[2] == path:
            out["want"], out["base"] = r.text(row[3]), r.text(row[4])
            r.op_pin(*row[1:])
    return out


def main(a):
    opts, flags, stock, pos = {}, [], [], []
    i = 0
    while i < len(a):
        if a[i] in ("--model", "--dump", "--room", "--stock", "--source", "--make-stock", "--make-base",
                    "--make-keys") and i + 1 < len(a):
            if a[i] == "--stock":
                stock.append(a[i + 1])
            else:
                opts[a[i]] = a[i + 1]
            i += 2
            continue
        if a[i] == "--no-signers":
            flags.append("no-signers")
        else:
            pos.append(a[i])
        i += 1
    model, room = opts.get("--model"), opts.get("--room")
    make = [k for k in ("--make-stock", "--make-base", "--make-keys") if k in opts]
    if not model or len(make) > 1 or (room is not None and not room.isdigit()):
        print(USAGE, file=sys.stderr)
        return 2
    if "--source" in opts or (make and len(pos) != 1):
        print(USAGE, file=sys.stderr)
        print("check_public: a list is made from its source or base image alone (the official FULL OTA zip, the base "
              "image): --source and an extracted STOCK_FS or BASE_ROOT are gone", file=sys.stderr)
        return 2
    try:
        if make:
            return {"--make-stock": make_stock, "--make-base": make_base, "--make-keys": make_keys}[make[0]](
                model, opts[make[0]], pos[0])
    except Stop as e:
        print(e.template, file=sys.stderr)
        return 1
    if len(pos) != 1:
        print(USAGE, file=sys.stderr)
        if len(pos) in (3, 4):
            print("check_public: the tree mode reads bound lists now (IMAGE_ROOT BASE_ROOT STOCK_FS CACHE is gone): make "
                  "them with --make-base and --make-stock, then check_public.py --model CODE IMAGE_ROOT", file=sys.stderr)
        return 2
    r = Run(model, flags=flags, room=room, stock=stock)
    r.dump = opts.get("--dump") or os.environ.get("DUMP") or shutil.which("dump.erofs") or "/opt/homebrew/bin/dump.erofs"
    return r.go(pos[0])


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
