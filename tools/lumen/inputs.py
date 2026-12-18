#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""inputs.py: the input rules of an image built from a base tar that are not a model's (the self-build of a model's
steps file runs them before anything is composed; the model's own file rules import these helpers). Every subcommand
exits 1 with 'ERROR ...' lines on a failure.

  inputs.py suffix SUFFIX           the build id suffix of the no-Google public edition (ends in 'np')
  inputs.py nogms LIST REMOVE       tools/lumen/nogms_remove.txt: the Google paths the edition leaves out, none at,
                                    under or above a path of the list REMOVE (the image's other removals)
  inputs.py gapps OTAIMG [ROOT]     the boot side of the Google services add-on (release/ota/image)
  inputs.py scaling RC              the base's init.lineage.atv.scaling.rc is LineageOS's 'on fs' 1920,1080 @ 320
  inputs.py keys KEYS CERTS ROOT    the signing keys of a self-build: outside the tree, mode 700, their certificates
                                    are CERTS (not the project's release certificates)
  inputs.py free DIR KB             DIR has more than KB kilobytes free
"""
import os
import re
import shutil
import subprocess
import sys
import tarfile
import zipfile

sys.dont_write_bytecode = True
ERR = []


def err(msg):
    ERR.append(msg)
    print("ERROR " + msg)


def done(msg):
    if ERR:
        sys.exit(1)
    print(msg)


def read(path):
    return open(path, encoding="utf-8", errors="replace").read()


def nocomment(path):
    """The lines that are no comment and not blank, runs of spaces squeezed (grep -v; tr -s ' ')."""
    return "\n".join(re.sub(" +", " ", l) for l in read(path).split("\n")
                     if not re.match(r"^[\s]*#", l) and not re.match(r"^[\s]*$", l))


def code(path):
    """The lines that are no comment (blank ones kept)."""
    return [l for l in read(path).split("\n") if not re.match(r"^[\s]*#", l)]


def after(text, line):
    """The line after the last exact LINE (grep -A1 -x LINE | tail -n 1)."""
    rows = text.split("\n")
    hits = [i for i, l in enumerate(rows) if l == line]
    if not hits:
        return None
    return rows[hits[-1] + 1] if hits[-1] + 1 < len(rows) else rows[hits[-1]]


def need(path):
    if not os.path.isfile(path) or os.path.getsize(path) == 0:
        err("missing or empty file: %s" % path)
        return False
    return True


def first_line(path, what):
    if read(path).split("\n", 1)[0] != "#!/system/bin/sh":
        err("%s: first line is not #!/system/bin/sh" % what)


def shlint(path):
    """The device shell is mksh: every POSIX shell of this host must accept the script (sh -n)."""
    for sl in (["dash"], ["busybox", "ash"], ["sh"], ["ksh"]):
        if shutil.which(sl[0]) and (sl[0] != "busybox" or subprocess.run(sl + ["true"], capture_output=True).returncode == 0):
            r = subprocess.run(sl + ["-n", path], capture_output=True, text=True)
            if r.returncode:
                err("%s: syntax (%s): %s" % (path, " ".join(sl), (r.stdout + r.stderr).strip()))


def check_suffix(suffix):
    """lumen-<version>-<date><suffix>: 1-4 of [a-z0-9] after a letter; the public edition ends in 'p', the no-Google
    one in 'np' (an 'n' before the variant letter only there), so build ids never coincide across editions."""
    if not re.fullmatch(r"[a-z][a-z0-9]{0,3}", suffix):
        err("BUILD_ID_SUFFIX: 1-4 of [a-z0-9], starting with a letter (got '%s')" % suffix)
    elif not suffix.endswith("p"):
        err("the public image: BUILD_ID_SUFFIX must end in 'p' (no-Google: np, e.g. snp), got '%s'" % suffix)
    elif not suffix[:-1].endswith("n"):
        err("the no-Google edition: BUILD_ID_SUFFIX must end in 'np' (e.g. snp), got '%s'" % suffix)


def list_paths(path):
    return [re.sub(r"\s", "", l.split("#", 1)[0]) for l in open(path, encoding="utf-8") if re.sub(r"\s", "", l.split("#", 1)[0])]


def check_nogms(path, static_list):
    """26 base paths under system/, no duplicate, nothing equal to, under or above a path of STATIC_LIST or another of
    them (patch_tar.py would see a path twice)."""
    static = list_paths(static_list)
    paths = []
    for raw in open(path, encoding="utf-8"):
        line = raw.split("#", 1)[0].strip()
        if not line:
            continue
        if not re.fullmatch(r"system/[A-Za-z0-9_./-]+", line) or ".." in line or "//" in line or line.endswith("/"):
            err("%s: bad path %r" % (path, raw))
        paths.append(line)
    if len(paths) != 26:
        err("%s: %d paths, expected 26" % (path, len(paths)))
    dup = sorted({p for p in paths if paths.count(p) > 1})
    if dup:
        err("%s: duplicates %s" % (path, dup))
    for p in paths:
        for q in paths + static:
            if q != p and (q.startswith(p + "/") or p.startswith(q + "/")):
                err("%s: %s overlaps %s" % (path, p, q))
        if p in static:
            err("%s: %s is already in %s" % (path, p, static_list))
    print("nogms_remove ok: %d paths" % len(paths))


# ------------------------------------------------------------------------------- the public image (blobs)
# The one write of lumen_gapps_addon.sh on a block device (its header, step 3, sbfix): the 20 bytes at 1088 of its own
# add-on partition (erofs volume_name and feature_incompat), from the exact head the install from Lumen OS Live wrote
# between the rename of the volume name and the fix (GSB_OLD: lumen_gapps_addo + 0x6e) to the fixed writer's bytes
# (GSB_NEW: lumen_gapps, feature_incompat 0), once (the marker FIX first), read back. These lines are the only ones
# allowed to set the device read-write and to write it; check_gapps refuses every other.
GAPPS_REPAIR_WRITE = ("printf 'lumen_gapps\\000\\000\\000\\000\\000\\000\\000\\000\\000' | "
                      "dd of=\"$hd\" bs=1 seek=1088 count=20 conv=notrunc,fsync 2>/dev/null")
GAPPS_REPAIR_RW = 'blockdev --setrw "$dev" 2>/dev/null || { REP="repair:refused read-only"; say "$REP"; return 1; }'
GAPPS_REPAIR_HD = 'hd=$dev; if [ -n "$R" ] && [ -d "$dev" ]; then hd=$dev.head; fi'
GAPPS_REPAIR_OLD = (b"lumen_gapps_addon" + b"\0" * 3).hex()     # the 17-byte name copied over feature_incompat
GAPPS_REPAIR_NEW = (b"lumen_gapps" + b"\0" * 9).hex()            # what the fixed writer writes there
# sbfix, in this order (a line starting with each)
GAPPS_REPAIR_STEPS = ['[ "$MODE" = boot ] || return 1', "budget repair", 'why=$(sbwhy "$GSB_OLD")',
                      'if [ -z "$why" ] && [ -e "$FIX" ]; then', '[ -z "$why" ] || {', GAPPS_REPAIR_RW,
                      'echo "try $cur $bid" 2>/dev/null > "$FIX" || {', GAPPS_REPAIR_WRITE, "wr=$?",
                      'blockdev --setro "$dev" 2>/dev/null', 'blockdev --flushbufs "$dev" 2>/dev/null',
                      'if [ "$wr" = 0 ]; then why=$(sbwhy "$GSB_NEW"); else why=write; fi', 'if [ -n "$why" ]; then',
                      'echo "fail $cur $bid $why" 2>/dev/null > "$FIX"', 'echo "done $cur $bid" 2>/dev/null > "$FIX"']
GAPPS_REPAIR_CALL = 'mnt || { sbfix && mnt; } || fail bad:mount "$dev${REP:+ ($REP)}"'
# every mv / cp / rm / ln / dd / tee of lumen_gapps_addon.sh: the log's move, the repair's two reads of its partition
# head and its one write
GAPPS_OPS = ['mv -f "$LOG" "${LOG%.txt}.old" 2>/dev/null', 'dd if="$hd" bs=1 skip="$1" count="$2" 2>/dev/null ',
             'dd if="$hd" bs=1 skip=1060 count=4 2>/dev/null ', GAPPS_REPAIR_WRITE.split(" | ", 1)[1]]


def check_gapps_repair(c, t):
    """lumen_gapps_addon.sh: its one repair write is exactly that (GAPPS_REPAIR_*); returns its two lines (stripped)."""
    s = [re.sub(r"\s+#.*$", "", l).strip() for l in c]
    if [l for l in s if "of=" in l] != [GAPPS_REPAIR_WRITE] or [l for l in s if "setrw" in l] != [GAPPS_REPAIR_RW]:
        err("lumen_gapps_addon.sh: the only block-device write is the repair's 20 bytes at 1088 (%s), the only "
            "read-write switch the repair's (%s)" % (GAPPS_REPAIR_WRITE, GAPPS_REPAIR_RW))
    if [l for l in s if l.startswith("hd=")] != [GAPPS_REPAIR_HD]:
        err("lumen_gapps_addon.sh: the repair writes only its own partition (%s)" % GAPPS_REPAIR_HD)
    for k, v in (("GSB_OLD", GAPPS_REPAIR_OLD), ("GSB_NEW", GAPPS_REPAIR_NEW)):
        if re.findall(r"(?m)^%s=(\S*)" % k, t) != [v]:
            err("lumen_gapps_addon.sh: %s must be %s" % (k, v))
    if "FIX=$R/metadata/lumen_gapps_addon/repair" not in t.split("\n"):
        err("lumen_gapps_addon.sh: the repair's marker FIX stays in /metadata/lumen_gapps_addon")
    if [l for l in s if re.search(r"(^|[^a-z_])sbfix([^a-z_(]|$)", l)] != [GAPPS_REPAIR_CALL]:
        err("lumen_gapps_addon.sh: the repair runs only when every mount failed (%s)" % GAPPS_REPAIR_CALL)
    body = []
    if "sbfix() {" in s:
        for l in s[s.index("sbfix() {") + 1:]:
            if l == "}":
                break
            body.append(l)
    # each step on a later line than the one before it, the first one first
    at, ok = -1, bool(body) and body[0].startswith(GAPPS_REPAIR_STEPS[0])
    for p in GAPPS_REPAIR_STEPS:
        if not ok:
            break
        at = next((i for i in range(at + 1, len(body)) if body[i].startswith(p)), -1)
        ok = at >= 0
    if not ok:
        err("lumen_gapps_addon.sh: the repair (sbfix) must run only at boot, within the budget, on an exact match, with "
            "no marker yet, read-write just around its one write, the marker before it, then read back")
    return {GAPPS_REPAIR_WRITE, GAPPS_REPAIR_RW}


def check_gapps(otaimg, root):
    """The boot side of the Google services add-on (release/ota/image, section 2b of its notes): lumen_gapps_addon.sh runs while
    init waits and in front of PackageManager, so it may only read its partition (read-only, bounded), overlay it
    read-only, set its properties and write its marker, its log and its one repair (check_gapps_repair); it never
    unpacks anything at boot."""
    f = {n: os.path.join(otaimg, n) for n in ("lumen_gapps_addon.sh", "lumen_gapps_addon.rc", "gapps_allow.txt", "lumen-gapps-addon-sysconfig.xml")}
    if not all(need(p) for p in f.values()):
        return
    sh = f["lumen_gapps_addon.sh"]
    first_line(sh, "lumen_gapps_addon.sh")
    shlint(sh)
    if nocomment(f["lumen_gapps_addon.rc"]) != "on post-fs-data\n exec u:r:su:s0 root root -- /system/bin/sh /system/etc/lumen/lumen_gapps_addon.sh":
        err("lumen_gapps_addon.rc: expected only the post-fs-data exec of /system/etc/lumen/lumen_gapps_addon.sh")
    c = code(sh)
    t = read(sh)
    repair = check_gapps_repair(c, t)
    if any(re.search(r"of=|setrw|mke2fs|make_f2fs|unzip|tar |lpdump|sys\.powerctl|setprop persist\.|(^|[^a-z])reboot|/data/|rw,|,rw|remount", l)
           for l in c if re.sub(r"\s+#.*$", "", l).strip() not in repair):
        err("lumen_gapps_addon.sh: block-device write / read-write mount / unpacking / lpdump / reboot / persist prop / /data (never allowed)")
    um = set()
    for l in c:
        for m in re.finditer(r"(^|[^A-Za-z0-9_.:-])(u?mount +[^;&|)]*)", l):
            um.add(re.sub(r"\s+$", "", re.sub(r" *2>/dev/null.*", "", m.group(2))))
    want = {'mount -t ext4 -o ro,nosuid,nodev,context=$CTX "$dev" "$M"', 'mount -t erofs -o ro,nosuid,nodev,context=$CTX "$dev" "$M"',
            'mount -t erofs -o ro,nosuid,nodev "$dev" "$M"', 'mount -t overlay overlay -o "ro,lowerdir=$1:$R$2" "$R$2"',
            'umount "$M"', 'umount "$t"'}
    if um != want:
        err("lumen_gapps_addon.sh: unexpected mounts: %s" % sorted(um ^ want))
    t = read(sh)
    bad_mount = [l for l in c if re.search(r"mount -t (ext4|erofs)", l)
                 and not re.search(r"(^|if |elif )timeout [1-5] mount -t (ext4|erofs) -o ro,", l)]
    if bad_mount or not re.search(r"(?m)(^|if |elif )timeout [1-5] mount -t ext4 -o ro,", t) \
            or 'blockdev --setro "$dev"' not in t or "CTX=u:object_r:system_file:s0" not in t:
        err("lumen_gapps_addon.sh: the partition must be mounted read-only (system_file, timeout <= 5 s on every mount) after blockdev --setro")
    if "# lumen-gapps-fs: erofs ext4" not in t.split("\n"):
        err("lumen_gapps_addon.sh: needs its line '# lumen-gapps-fs: erofs ext4' (the installer's --gapps-zip reads it)")
    b = re.findall(r"(?m)^BUDGET=([0-9]+)\s", t)
    if not b or int(b[0]) > 300 or "budget mount" not in t.split("\n") or any(re.search(r'\$\(find "\$M" ', l) for l in c):
        err("lumen_gapps_addon.sh: needs its time budget (BUDGET <= 300 centiseconds, 'budget mount') and timeouts on its tree listings")
    props = {m.group(0) for l in c for m in re.finditer(r"setprop [^ ]+", l)}
    if props != {"setprop ro.com.google.gmsversion", "setprop sys.lumen.gapps", "setprop sys.lumen.gapps_addon",
                 "setprop sys.lumen.gapps_addon.fs", "setprop sys.lumen.gapps_addon.zip"}:
        err("lumen_gapps_addon.sh: setprop only of sys.lumen.gapps (the Google services signal of every model), sys.lumen.gapps_addon, "
            "sys.lumen.gapps_addon.zip, sys.lumen.gapps_addon.fs and ro.com.google.gmsversion")
    w = set()
    for l in c:
        for m in re.finditer(r"[^2>]>>?[\s]*([^ &|;)>]+)", l):
            if "/dev/null" not in m.group(0):
                w.add(m.group(1))
    if w != {'"$LOG"', '"$OFF"', '"$FIX"'}:
        err("lumen_gapps_addon.sh: it may write only its marker $OFF, its log $LOG and the repair's marker $FIX (got: %s)" % " ".join(sorted(w)))
    ops = [re.sub(r"^[^a-z]", "", m.group(0)) for l in c for m in re.finditer(r"(^|[^A-Za-z0-9_.-])(mv|cp|rm|ln|dd|tee) [^;&|)]*", l)]
    if "OFF=$R/metadata/lumen_gapps_addon/off" not in t.split("\n") or "LOG=$R/metadata/lumen_gapps_addon/log.txt" not in t.split("\n") \
            or sorted(ops) != sorted(GAPPS_OPS):
        err("lumen_gapps_addon.sh: OFF and LOG must stay in /metadata/lumen_gapps_addon, and the only mv / cp / rm / ln / dd / tee are the "
            "log's move to log.old, the repair's reads of its partition and its one write (got: %s)" % ops)
    ga = os.path.join(os.path.dirname(otaimg), "gapps_allow.py")
    if root:
        inst = os.path.join(root, "installer", "lib", "gapps_allow.txt")
        if os.path.isfile(inst) and os.path.samefile(otaimg, os.path.join(root, "release", "ota", "image")) \
                and open(inst, "rb").read() != open(f["gapps_allow.txt"], "rb").read():
            err("installer/lib/gapps_allow.txt differs from release/ota/image/gapps_allow.txt (must be identical)")
        ga = os.path.join(root, "release", "ota", "gapps_allow.py")
    if need(ga) and subprocess.run([sys.executable, ga, "check", f["gapps_allow.txt"]]).returncode:
        err("gapps_allow.txt check failed")


def tarcat(tar, member):
    with tarfile.open(tar) as t:
        for m in t:
            if m.name.rstrip("/") == member:
                return t.extractfile(m).read() if m.isreg() else b""
    return b""


def check_bootanimation(path):
    """STORED, small box, 'c' intro + 'f' fading loop, frames <= 1 MiB, the power-on sound part0/audio.wav (PCM 16 bit
    48 kHz stereo, at most 640 KiB)."""
    z = zipfile.ZipFile(path)
    snd = [i for i in z.infolist() if i.filename.endswith("audio.wav")]
    if [i.filename for i in snd] != ["part0/audio.wav"] or snd[0].file_size > 640 << 10:
        err("bootanimation.zip: power-on sound %s" % [i.filename for i in snd])
        return
    wav = z.read("part0/audio.wav")
    if not (wav[:4] == b"RIFF" and wav[8:12] == b"WAVE" and wav[20:24] == b"\x01\x00\x02\x00"
            and wav[24:28] == (48000).to_bytes(4, "little") and wav[34:36] == b"\x10\x00"):
        err("bootanimation.zip: the power-on sound is not PCM 16 bit 48 kHz stereo")
    if os.path.getsize(path) - snd[0].file_size > 1 << 20:
        err("bootanimation.zip: frames bigger than 1 MiB")
    bad = [i.filename for i in z.infolist() if i.compress_type != zipfile.ZIP_STORED]
    if bad:
        err("bootanimation.zip: compressed entries %s" % bad[:3])
    d = z.read("desc.txt").decode().split("\n")
    w, h, fps = map(int, d[0].split())
    if not (w <= 1920 and h <= 1080 and fps == 60 and w % 2 == 0 and h % 2 == 0):
        err("bootanimation.zip: desc.txt %s" % d[0])
    parts = [l.split() for l in d[1:] if l.strip()]
    if parts[0][:4] != ["c", "1", "0", "part0"] or parts[-1][0] != "f" or parts[-1][3] != "part1":
        err("bootanimation.zip: parts %s" % parts)
    names = z.namelist()
    for part in [x[3] for x in parts]:
        fr = [n for n in names if n.startswith(part + "/") and n.endswith(".png")]
        if not fr or not all(z.read(n)[:8] == b"\x89PNG\r\n\x1a\n" for n in fr):
            err("bootanimation.zip: frames of %s" % part)
    if any(n.endswith("trim.txt") for n in names):
        err("bootanimation.zip: a trim.txt")
    frames = sum(1 for n in names if n.endswith(".png"))
    print("bootanimation ok: %dx%d@%d, %d frames, %.1f MB GL peak, %d bytes" % (w, h, fps, frames, frames * w * h * 4 / 1e6,
                                                                              os.path.getsize(path)))


def check_certs(relcerts, testcerts):
    if not os.path.isdir(testcerts) or not need(os.path.join(relcerts, "platform.x509.pem")):
        err("no public certificates in %s / %s" % (testcerts, relcerts))
        return
    for d in (relcerts, testcerts):
        for top, _, fs in os.walk(d):
            for f in fs:
                p = os.path.join(top, f)
                if f.endswith((".pk8", ".key")):
                    err("a private key file in the cert dirs: %s" % p)
                elif re.search(rb"-----BEGIN [A-Z ]*PRIVATE KEY-----", open(p, "rb").read()):
                    err("a private key in the cert dirs: %s" % p)
    need(os.path.join(relcerts, "apex", "FINGERPRINTS.txt"))


def check_scaling(rc):
    """The base's init.lineage.atv.scaling.rc (lumen_uires replaces it) is still exactly LineageOS's two 'on fs'
    setprops: a rebase that changes it is noticed before the replacement hides it."""
    rows, t = [], ""
    for l in nocomment(rc).split("\n"):
        w = l.split()
        if l.startswith("on ") and len(w) > 1:
            t = w[1]
        if w and w[0] == "setprop":
            rows.append("%s:%s=%s" % (t, w[1] if len(w) > 1 else "", w[2] if len(w) > 2 else ""))
    if rows != ["fs:ro.config.size_override=1920,1080", "fs:ro.config.density_override=320"]:
        err("base init.lineage.atv.scaling.rc is not LineageOS's 'on fs' 1920,1080 @ 320 file (lumen_uires replaces it): %s"
            % rows)
    done("base init.lineage.atv.scaling.rc: LineageOS's 1920,1080 @ 320 (replaced by lumen_uires)")


def check_signing_keys(keys, certs, root):
    """The keys of a self-build: given, outside the tree, mode 700, with platform.pk8; each certificate is the one of
    CERTS (the user's own public certificates, never the project's tools/sign/release_certs)."""
    import hashlib
    if not keys or not certs:
        err("a self-build needs KEYS_DIR (your keys) and LUMEN_RELEASE_CERTS (their certificates)")
        done("")
    rel = os.path.realpath(os.path.join(root, "tools", "sign", "release_certs"))
    if os.path.realpath(certs) == rel:
        err("LUMEN_RELEASE_CERTS must be YOUR certificates, not tools/sign/release_certs")
    if (os.path.realpath(keys) + "/").startswith(os.path.realpath(root) + "/"):
        err("keys inside the tree: %s" % keys)
    if not os.path.isdir(keys) or not os.path.isfile(os.path.join(keys, "platform.pk8")) \
            or os.path.getsize(os.path.join(keys, "platform.pk8")) == 0:
        err("no keys in %s" % keys)
        done("")
    if os.stat(keys).st_mode & 0o777 != 0o700:
        err("%s must be mode 700" % keys)

    def der(path):
        r = subprocess.run(["openssl", "x509", "-in", path, "-outform", "DER"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        return hashlib.sha256(r.stdout).hexdigest() if r.returncode == 0 else None
    for c in ("platform", "shared", "media", "networkstack", "sdk_sandbox", "bluetooth", "nfc", "releasekey", "ota", "ota_next"):
        a, b = der(os.path.join(keys, c + ".x509.pem")), der(os.path.join(certs, c + ".x509.pem"))
        if a is None or a != b:
            err("%s/%s.x509.pem differs from %s/%s.x509.pem" % (keys, c, certs, c))
    done("keys: %s (mode 700), certificates %s" % (keys, certs))


def main(a):
    if len(a) == 2 and a[0] == "suffix":
        check_suffix(a[1])
        done("suffix ok: %s" % a[1])
    elif len(a) == 3 and a[0] == "nogms":
        check_nogms(a[1], a[2])
        done("nogms ok")
    elif len(a) in (2, 3) and a[0] == "gapps":
        check_gapps(os.path.abspath(a[1]), os.path.abspath(a[2]) if len(a) == 3 else None)
        done("gapps ok")
    elif len(a) == 2 and a[0] == "scaling":
        check_scaling(a[1])
    elif len(a) == 4 and a[0] == "keys":
        check_signing_keys(*a[1:])
    elif len(a) == 3 and a[0] == "free" and a[2].isdigit():
        st = os.statvfs(a[1])
        kb = st.f_bavail * st.f_frsize // 1024
        if kb <= int(a[2]):
            err("not enough space in %s (%d KB, more than %s KB needed)" % (a[1], kb, a[2]))
        done("free: %d KB in %s" % (kb, a[1]))
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
