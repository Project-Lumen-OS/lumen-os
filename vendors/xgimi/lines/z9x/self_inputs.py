#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""self_inputs.py: the input rules of the Z9X self-build (devices/g0082/image/selfbuild.tsv, tools/build/build.py self
g0082), checked before anything is composed: the init files, scripts, prop snippets, key layouts, XML files and
rebuilt libraries the recipe installs, against the rules they were reviewed with; the rules that are no model's are
tools/lumen/inputs.py. Every subcommand exits 1 with 'ERROR ...' lines on a failure.

  self_inputs.py all ROOT KEY=VALUE...   every rule; VER, VCODE, BUILD_DATE, SUFFIX, EPOCH (the build), APPS (the APK
                                         set), OTAIMG (release/ota/image), V1 (devices/g0082/image/v1: the rebuilt
                                         libraries), RELCERTS, TESTCERTS, AB_OTA, MANIFEST_BASE (build.conf), WORK
  self_inputs.py public OTAIMG [ROOT]    the blobs reader of the public image, its settings, its allow-list,
                                         lumen_compat.rc, then the boot side of the Google services add-on
  self_inputs.py publicbase BASE OTAIMG  the base's XGIMI files are the allow-listed ones, the public xgimi_compat.rc
                                         is the base's without their binds
The files live where the tree keeps them (SRC below); the recipe installs the same paths.
"""
import hashlib
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

sys.dont_write_bytecode = True
ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", ".."))
sys.path.insert(0, os.path.join(ROOT, "tools", "lumen"))
from inputs import (ERR, after, check_bootanimation, check_certs, check_gapps, check_nogms, check_suffix, code,  # noqa: E402
                    done, err, first_line, nocomment, need, read, shlint, tarcat)

# the image name of each input (system/etc/init, system/etc/xgimi, ...) -> its file in the tree
SRC = {
    "lumen_always_on.rc": "vendors/xgimi/image/always_on.rc",
    "lumen_first_boot.rc": "vendors/xgimi/image/first_boot.rc",
    "lumen_nui_fifo.rc": "vendors/xgimi/image/nui_fifo.rc",
    "lumen_nui_fifo.sh": "vendors/xgimi/image/nui_fifo.sh",
    "lumen_poweroff.rc": "devices/g0082/image/v1/lumen_poweroff.rc",
    "lumen_poweroff.sh": "devices/g0082/image/v1/lumen_poweroff.sh",
    "lumen_bootinfo.rc": "devices/g0082/image/v1/lumen_bootinfo.rc",
    "lumen_bootinfo.sh": "devices/g0082/image/v1/lumen_bootinfo.sh",
    "lumen_swappiness.rc": "devices/g0082/image/v1/lumen_swappiness.rc",
    "lumen_adb_net.rc": "devices/g0082/image/v1/lumen_adb_net.rc",
    "lumen_trapezoid.rc": "devices/g0082/image/v1/lumen_trapezoid.rc",
    "lumen_diag.rc": "devices/g0082/image/v1/lumen_diag.rc",
    "lumen_diag.sh": "devices/g0082/image/v1/lumen_diag.sh",
    "lumen_power.rc": "devices/g0082/image/v1/lumen_power.rc",
    "lumen_pwm_early.rc": "devices/g0082/image/lumen_pwm_early.rc",
    "z9x-sysconfig.xml": "devices/g0082/image/v1/z9x-sysconfig.xml",
    "z9x-sysconfig-nogms.xml": "platform/image/etc/sysconfig-nogms.xml",
    "build_prop_v1.txt": "devices/g0082/image/build_prop_v1.txt",
    "product_prop_v1.txt": "devices/g0082/image/product_prop_v1.txt",
    "z9x-projector-default-permissions.xml": "platform/image/etc/projector-default-permissions.xml",
    "z9x-airplay-default-permissions.xml": "platform/image/etc/airplay-default-permissions.xml",
    "z9x-home-default-permissions.xml": "platform/image/etc/home-default-permissions.xml",
    "lumen-miracast-default-permissions.xml": "platform/image/etc/lumen-miracast-default-permissions.xml",
    "privapp-permissions-z9xhome.xml": "platform/image/etc/privapp-permissions-home.xml",
    "privapp-permissions-z9xsetup.xml": "platform/image/etc/privapp-permissions-setup.xml",
    "privapp-permissions-lumen-miracast.xml": "platform/image/etc/privapp-permissions-lumen-miracast.xml",
    "bootanimation.zip": "platform/image/bootanimation.zip",
    "LineageCustomizer.apk": "devices/g0082/image/v1/LineageCustomizer.apk",
    "lumen-cast-sysconfig.xml": "platform/image/etc/lumen-cast-sysconfig.xml",
}
KEYLAYOUT, IDC_DIR = "vendors/xgimi/image/keylayout", "vendors/xgimi/image/idc"
UIRES = "devices/g0082/image/lumen_uires"
FIRST = "devices/_image/first_start_prop.txt"
NOGMS_LIST = "tools/lumen/nogms_remove.txt"
STATIC_REMOVE = "devices/g0082/image/self_remove.txt"
RCS = ["lumen_always_on.rc", "lumen_first_boot.rc", "lumen_poweroff.rc", "lumen_nui_fifo.rc", "lumen_bootinfo.rc", "lumen_swappiness.rc", "lumen_adb_net.rc",
       "lumen_trapezoid.rc"]
SCRIPTS = ["lumen_diag.sh", "lumen_poweroff.sh", "lumen_nui_fifo.sh", "lumen_bootinfo.sh"]
POWER_RC = ["lumen_power.rc"]     # the PM51 wake sources (lumen_power*.rc but lumen_poweroff.rc)
POWER_SH = []
KL = ["Vendor_0001_Product_0001", "Vendor_000d_Product_3838", "Vendor_000d_Product_3839", "Vendor_000d_Product_3840",
      "Vendor_000d_Product_3841", "Vendor_000d_Product_3842", "Vendor_000d_Product_3843", "Vendor_1d5a_Product_c081",
      "Vendor_26e3_Product_af02", "Vendor_3697_Product_0001", "Vendor_3697_Product_0002", "Vendor_9999_Product_0666",
      "Vendor_9999_Product_0777"]
IDC = ["Vendor_000d_Product_3838", "Vendor_000d_Product_3839", "Vendor_000d_Product_3840", "Vendor_000d_Product_3841",
       "Vendor_000d_Product_3842", "Vendor_000d_Product_3843", "Vendor_1d5a_Product_c081", "Vendor_26e3_Product_af02"]
OTA = ["lumen_ota_v1.rc", "lumen_ota_v1.sh", "lumen_rescue.rc", "lumen_rescue.sh", "update_verifier.rc",
       "z9x-updater-default-permissions.xml", "ota_props.txt", "lumen-gapps-addon-sysconfig.xml"]
# the MediaTek Codec2 libs a public image carries as 0-byte placeholders (their stock sha256: the blobs allow-list)
C2LIBS = ["system_ext/lib/libc2plugin_store.so", "system_ext/lib64/libc2plugin_store.so",
          "system_ext/lib/vendor.mediatek.hardware.c2.info@1.0.so", "system_ext/lib64/vendor.mediatek.hardware.c2.info@1.0.so",
          "system/lib/libcodec2_soft_common.so", "system/lib64/libcodec2_soft_common.so"]
C2SHA = ["4d848dec4b480ed37690095d67702466bb1d17e924c6af42fa7e2c50e784b0ea",
         "4f6d375fb4d7c0aae92ccd901ca01e9a0a8c368c145c1c45a666a8a1c0f66d5c",
         "e8eb86b04fa79f33739df5a417381be8125938b7692ba29270b20c1790fbeaaa",
         "f1e325c8955b1af57dafadc77bdd09efc9f8b3cd0119b1846d606abc34385c65",
         "66e9a1676bcaa8a7dddb724eab3e5d9f4b474ea857bf09eca1ea2e2372953b83",
         "21dffeba0d3fae032d53b607d838141d58aea2e826a0a44e803d9ae73e260645"]
VNDKLIBS = ["system/lib/libcodec2_vndk.so", "system/lib64/libcodec2_vndk.so"]
# the system library slot: libandroid_servers.so of the LineageOS build with lineage/patches/tvinput (JTvInputHal no
# longer locks its stream lock twice), a symbol only the patched source exports
SYSLIBS = ["system/lib/libandroid_servers.so", "system/lib64/libandroid_servers.so"]
SYSLIBMARK = "_ZN7android11JTvInputHal18removeStreamLockedEii"
# the base's XGIMI / MediaTek audio files a public image leaves out (lumen_blobs.sh binds the user's own copies)
XGIMI_FILES = ["system/etc/xgimi/audio_policy_configuration.xml", "system/etc/xgimi/libstagefright_foundation.so",
               "system/etc/xgimi/libstagefright_foundation64.so"]




def check_public(otaimg, root):
    """The blobs reader (lumen_blobs.sh, its rc, the Z9X settings blobs.conf), its allow-list and lumen_compat.rc:
    the reader only reads its partition and binds checked copies; the allow-list names exactly the files the public
    image does not carry."""
    f = {n: os.path.join(otaimg, n) for n in ("lumen_blobs.sh", "lumen_blobs.rc", "blobs.conf", "blobs_allow.txt",
                                              "lumen_compat.rc")}
    if not all(need(p) for p in f.values()):
        return
    sh = f["lumen_blobs.sh"]
    first_line(sh, "lumen_blobs.sh")
    shlint(sh)
    if nocomment(f["lumen_blobs.rc"]) != "on post-fs-data\n exec u:r:su:s0 root root -- /system/bin/sh /system/etc/lumen/lumen_blobs.sh":
        err("lumen_blobs.rc: expected only the post-fs-data exec of /system/etc/lumen/lumen_blobs.sh")
    c = code(sh)
    if any(re.search(r'>[\s]*"?[$A-Za-z_]*/dev/block|of=[^ ]*/dev/|avbtool|vbmeta|sys\.powerctl|setprop persist\.|(^|[^a-z])reboot', l)
           for l in c):
        err("lumen_blobs.sh: block-device write / reboot / persist prop (never allowed)")
    ok_lp = re.compile(r'^  (command -v lpdump >/dev/null 2>&1 && command -v dmctl |\[ -n "\$_lpdone" \] \|\| \{ _lp=\$\(timeout 3 lpdump --slot='
                       r'|timeout 3 dmctl create "lumen_ro_\$1" -ro |STOCK_DEV=\$\(timeout 3 dmctl getpath '
                       r'|for _d in \$_dms; do timeout 3 dmctl delete )')
    if any(re.search(r"lpdump|dmctl", l) and not ok_lp.search(l) for l in c):
        err("lumen_blobs.sh: lpdump / dmctl outside the bounded trial-run calls")
    if " ".join(nocomment(f["blobs.conf"]).split("\n")) + " " != \
            "tag=lumen_blobs allow=blobs_allow.txt blocks=64 tmpfs=8m maxf=4194304 eye=0 src_partition=0 stock_apex=zip " \
            "model_prop=ro.boot.xgimi.modelname model_code=[A-Z][0-9][0-9][0-9][0-9] ":
        err("blobs.conf: not the Z9X reader settings")
    t = read(sh)
    if not re.search(r'(?m)^  timeout [1-5] dd if="\$dev" of=\$img bs=65536 count=\$BLOCKS ', t):
        err("lumen_blobs.sh: the partition read must be one bounded dd (timeout <= 5 s, blocks of blobs.conf)")
    if not (re.search(r"(?m)^  \( cd \$M/x && timeout [1-5] tar -xf \$img \) ", t)
            and re.search(r"(?m)^  timeout [1-5] tar -tf \$img .*&& fail bad:path$", t)
            and "odd=$(timeout 3 tar -tvf $img 2>/dev/null | grep '^[lhcbps]' | head -n 1)" in t
            and "odd=$(find $M/x ! -type d \\( ! -type f -o -size +${MAXF}c \\)" in t):
        err("lumen_blobs.sh: the untar must be bounded and followed by the name and entry checks")
    if not re.search(r'(?m)^\[ -n "\$R" \] \|\| mount -t tmpfs .*\|\| fail bad:tmpfs$', t):
        err("lumen_blobs.sh: its tmpfs must be required (|| fail bad:tmpfs)")
    um = set()
    for l in c:
        for m in re.finditer(r"(^|[^A-Za-z0-9_.-])(u?mount +[^;&|)]*)", l):
            um.add(re.sub(r"\s+$", "", re.sub(r" *2>/dev/null.*", "", m.group(2))))
    want = {'mount --bind "$f" "$R$dst"', 'mount --bind "$f" "$dst"', 'mount -o remount,ro $M',
            'mount -t erofs -o "$_o" "$1" "$2"', 'mount -t ext4 -o "$_o,noload" "$1" "$2"',
            'mount -t tmpfs -o mode=0700,uid=0,gid=0,size=64m,nosuid,nodev,noexec tmpfs "$_s"',
            'mount -t tmpfs -o mode=0750,uid=0,gid=0,size=$TMPFS,nosuid,nodev tmpfs $M',
            'umount "$_d"', 'umount "$_s"', 'umount "$dst"', 'umount failed'}
    if um != want:
        err("lumen_blobs.sh: unexpected mounts: %s" % sorted(um ^ want))
    if root:
        inst = os.path.join(root, "installer", "lib", "blobs_allow.txt")
        if os.path.isfile(inst) and os.path.samefile(otaimg, os.path.join(root, "release", "ota", "image")) \
                and open(inst, "rb").read() != open(f["blobs_allow.txt"], "rb").read():
            err("installer/lib/blobs_allow.txt differs from release/ota/image/blobs_allow.txt (must be identical)")
    # placeholder lines = the private image's pinned Codec2 libs at their image paths; bind= lines = exactly the
    # XGIMI files the public image drops
    c2 = {("system/" + l if l.startswith("system_ext/") else l): h for l, h in zip(C2LIBS, C2SHA)}
    place, binds, sets = {}, {}, []
    for line in open(f["blobs_allow.txt"]):
        w = line.split()
        if not w or w[0].startswith("#"):
            continue
        if w[0].startswith("set="):
            if not (re.fullmatch(r"set=[a-z0-9][a-z0-9.-]{0,40}", w[0]) and len(w) == 1):
                err("blobs_allow.txt: %r" % line)
            sets.append(w[0])
            continue
        if not (re.fullmatch(r"[0-9a-f]{64}", w[0]) and len(w) >= 3):
            err("blobs_allow.txt: %r" % line)
            continue
        h, rel, src, opts = w[0], w[1], w[2], w[3:]
        if not re.fullmatch(r"[A-Za-z0-9_.@/-]+", rel) or rel.startswith("/") or ".." in rel \
                or not src.startswith("/") or ".." in src:
            err("blobs_allow.txt: %r" % line)
        o = dict(x.split("=", 1) for x in opts if "=" in x)
        if len(o) != len(opts) or not set(o) <= {"bind", "from"}:
            err("blobs_allow.txt: %r" % line)
        if "from" in o and not ("bind" in o and re.fullmatch(r"[0-9a-f]{64}:\d+(,\d+)?d(;\d+(,\d+)?d)*", o["from"])):
            err("blobs_allow.txt: %r" % line)
        if "bind" in o:
            if not re.fullmatch(r"/(vendor/etc|apex/com\.android\.vndk\.v\d+/lib(64)?)/[A-Za-z0-9_.@-]+", o["bind"]):
                err("blobs_allow.txt: %r" % line)
            binds["system/" + rel] = h
        else:
            place["system/" + rel] = h
    if len(sets) != 1:
        err("blobs_allow.txt: exactly one set= line: %s" % sets)
    if place != c2:
        err("blobs_allow.txt: placeholder lines %s != the Codec2 pins %s" % (place, c2))
    if sorted(binds) != sorted(XGIMI_FILES):
        err("blobs_allow.txt: bind= lines %s != %s" % (sorted(binds), XGIMI_FILES))
    if not ERR:
        print("blobs_allow ok: %s, %d placeholders (= the private Codec2 pins), %d bind= files" % (sets[0], len(place), len(binds)))
    # lumen_compat.rc keeps no bind of a dropped file, and no init file or script of ours uses one
    files = [f["lumen_compat.rc"]] + [os.path.join(otaimg, n) for n in sorted(os.listdir(otaimg)) if n.endswith(".rc")]
    if root:
        files += [os.path.join(root, SRC[n]) for n in SRC if n.endswith((".rc", ".sh"))]
        files += [os.path.join(root, UIRES, "init.lineage.atv.scaling.rc")]
    for p in files:
        if os.path.isfile(p) and re.search(r"/system/etc/xgimi/(libstagefright_foundation|audio_policy_configuration)", nocomment(p)):
            err("%s uses a file the public image does not carry" % os.path.basename(p))
    check_gapps(otaimg, root)


def check_publicbase(base, otaimg):
    """With the base: the bind= files of blobs_allow.txt are exactly the base's XGIMI files, and lumen_compat.rc
    is the base's xgimi_compat.rc without their three binds (everything else it does stays)."""
    allow = os.path.join(otaimg, "blobs_allow.txt")
    rows = [l.split() for l in open(allow) if l.split() and not l.startswith("#")]
    for f in XGIMI_FILES:
        h = hashlib.sha256(tarcat(base, f)).hexdigest()
        want = [r[0] for r in rows if len(r) > 1 and r[1] == f[len("system/"):]]
        if not want or h != want[0]:
            err("base %s (sha256 %s) is not the blobs_allow.txt entry ('%s')" % (f, h, want[0] if want else ""))
    rx = re.compile(r"/system/etc/xgimi/(audio_policy_configuration\.xml|libstagefright_foundation(64)?\.so) ")
    tmp = os.path.join(os.environ.get("TMPDIR", "/tmp"), "base_xgimi_compat.%d.rc" % os.getpid())
    with open(tmp, "wb") as f:
        f.write(tarcat(base, "system/etc/init/xgimi_compat.rc"))
    try:
        rc = nocomment(tmp).split("\n")
    finally:
        os.unlink(tmp)
    if sum(1 for l in rc if rx.search(l)) != 3:
        err("base xgimi_compat.rc: expected exactly the 3 binds of %s" % " ".join(XGIMI_FILES))
    if "\n".join(l for l in rc if not rx.search(l)) != nocomment(os.path.join(otaimg, "lumen_compat.rc")):
        err("lumen_compat.rc is not the base's xgimi_compat.rc without the binds of %s" % " ".join(XGIMI_FILES))
    done("public: base %s = the blobs_allow.txt bind= entries; lumen_compat.rc = base xgimi_compat.rc minus their binds"
         % " ".join(XGIMI_FILES))


# ------------------------------------------------------------------------------------------ power, init
def power_forbidden(path):
    if re.search(r"/sys/power/state|sys\.powerctl|(^| )reboot( |$)|/dev/block|setprop persist\.|IGmpf|service call", nocomment(path), re.M):
        err("%s: touches power state / reboots / block devices / persist props / the HAL (not allowed in an init power file)"
            % os.path.basename(path))


def power_rc_check(path, sh_dirs):
    power_forbidden(path)
    src = nocomment(path)
    allowed = re.compile(r"^(keypad0=1|ir0=1|bt-gpio=1|mute-gpio=1|rtc0=0|wifi-gpio=0|uart=0|voice=0|dvi[0-3]=0|lan=0|usb=0|cast=0)$")
    for m in re.finditer(r"(?m)^ *write /sys/mtk_pm/wakeup_source/([A-Za-z0-9_-]*) ([0-9]*)$", src):
        if not allowed.match("%s=%s" % (m.group(1), m.group(2))):
            err("%s: wake source %s=%s contradicts the decision (keypad0/ir0/bt-gpio/mute-gpio 1; rtc0/wifi-gpio/uart/voice/"
                "dvi0..3/lan/usb/cast 0; cec0 never: the vendor's setCecWakeUp owns it, as on stock)"
                % (os.path.basename(path), m.group(1), m.group(2)))
    if re.search(r"(?m)^ *(exec|service) ", src):
        for s in re.findall(r"/system/etc/xgimi/[A-Za-z0-9_.-]+\.sh", src):
            if os.path.basename(s) not in sh_dirs:
                err("%s runs %s, which the recipe does not install" % (os.path.basename(path), s))


def check_init(root, otaimg, work):
    p = {n: os.path.join(root, s) for n, s in SRC.items()}
    for n in RCS + SCRIPTS + ["lumen_diag.rc", "z9x-sysconfig.xml", "build_prop_v1.txt", "product_prop_v1.txt",
                              "z9x-projector-default-permissions.xml", "z9x-airplay-default-permissions.xml",
                              "z9x-home-default-permissions.xml", "privapp-permissions-z9xhome.xml",
                              "privapp-permissions-z9xsetup.xml", "bootanimation.zip", "z9x-sysconfig-nogms.xml",
                              "privapp-permissions-lumen-miracast.xml", "lumen-miracast-default-permissions.xml"]:
        need(p[n])
    need(os.path.join(root, SRC["LineageCustomizer.apk"]))
    need(os.path.join(root, "tools", "lumen", "gen_customizer.py"))
    need(os.path.join(root, FIRST))
    if os.path.exists(os.path.join(root, "devices", "g0082", "image", "v1", "z9x_features.rc")):
        err("devices/g0082/image/v1/z9x_features.rc exists (v6 kill switch, gone since v6.1)")
    for n in OTA:
        need(os.path.join(otaimg, n))
    for n in ("lumen_uires.sh", "init.lineage.atv.scaling.rc", "product_prop.txt", "test/run.sh"):
        need(os.path.join(root, UIRES, n))
    kl, idc = os.path.join(root, KEYLAYOUT), os.path.join(root, IDC_DIR)
    for k in KL:
        need(os.path.join(kl, k + ".kl"))
    need(os.path.join(kl, "Generic.kl"))
    for k in IDC:
        need(os.path.join(idc, k + ".idc"))
    n = len([f for f in os.listdir(kl) if f.endswith(".kl")])
    if n != 14:
        err("%s has %d .kl, expected 14" % (KEYLAYOUT, n))
    n = len([f for f in os.listdir(idc) if f.endswith(".idc")])
    if n != 8:
        err("%s has %d .idc, expected 8" % (IDC_DIR, n))
    uires = os.path.join(root, UIRES)
    files = [x for x in p.values() if x.endswith((".rc", ".sh", ".txt", ".xml"))]
    files += [os.path.join(kl, f) for f in os.listdir(kl) if f.endswith(".kl")]
    files += [os.path.join(idc, f) for f in os.listdir(idc) if f.endswith(".idc")]
    for d in (otaimg, uires, os.path.join(uires, "test"), os.path.join(uires, "test", "stubs")):
        files += [os.path.join(d, f) for f in sorted(os.listdir(d))] if os.path.isdir(d) else []
    for f in files:
        if os.path.isfile(f) and b"\r" in open(f, "rb").read():
            err("CRLF in %s" % f)
    if ERR:
        return
    # ---- the PM51 wake sources (lumen_power*.rc, lumen_power*.sh): the hard rules around their values
    for s in POWER_SH:
        first_line(p[s], s)
        shlint(p[s])
        if not any("/system/etc/xgimi/" + s in read(p[r]) for r in POWER_RC + ["lumen_poweroff.rc"]):
            err("%s is not used by any lumen_power*.rc" % s)
        power_forbidden(p[s])
    for r in POWER_RC:
        power_rc_check(p[r], set(SCRIPTS + POWER_SH))
    if sum(read(p[x]).count("wakeup_source") for x in POWER_RC + POWER_SH) == 0:
        err("lumen_power*: no /sys/mtk_pm/wakeup_source write (user decision 2026-10-06)")
    # ---- lumen_always_on.rc: STR allowed (no post-fs wakelock), smart_ak rule, builtins only
    base_src = nocomment(p["lumen_always_on.rc"])
    if "afbc" in base_src.lower():
        err("lumen_always_on.rc: an AFBC property is set")
    if "on post-fs" in base_src.split("\n"):
        err("lumen_always_on.rc: 'on post-fs' (the v6.5 never-STR wakelock) must be gone")
    if "z9x_no_str" in base_src:
        err("lumen_always_on.rc: the z9x_no_str wakelock belongs to lumen_power.rc now")
    if after(base_src, "on property:init.svc.smart_ak_server=restarting") != " stop smart_ak_server":
        err("lumen_always_on.rc: smart_ak_server rule missing")
    if re.search(r"(?m)^ *(exec|start|service|class_start|wait|exec_start|exec_background) ", base_src):
        err("lumen_always_on.rc: only init builtins setprop / write / stop allowed")
    # z9x_no_str only as the persist.lumen.allow_str=0 kill switch of the power init (never unconditionally)
    for n in [x for x in SRC if x.endswith(".rc") and not x.startswith("lumen_power")]:
        if "z9x_no_str" in nocomment(p[n]):
            err("%s: z9x_no_str outside lumen_power*.rc" % n)
    pw = "\n".join(nocomment(p[r]) for r in POWER_RC)
    if after(pw, "on property:persist.lumen.allow_str=0") != " write /sys/power/wake_lock z9x_no_str":
        err("lumen_power*.rc: the allow_str=0 kill switch (wake_lock z9x_no_str) is missing")
    trig = ""
    for l in pw.split("\n"):
        if l.startswith("on "):
            trig = l
        if " write /sys/power/wake_lock z9x_no_str" in l and "persist.lumen.allow_str=0" not in trig:
            err("lumen_power*.rc: z9x_no_str is locked outside the allow_str=0 triggers (STR must be allowed by default)")
    # ---- lumen_swappiness.rc: exactly the swappiness write
    if nocomment(p["lumen_swappiness.rc"]) != "on property:sys.boot_completed=1\n write /proc/sys/vm/swappiness 100":
        err("lumen_swappiness.rc: unexpected content (only vm.swappiness 100)")
    # ---- lumen_trapezoid.rc: exactly the 7 stock G0082 '##trapezoid' setprops at early-init, G0082 only
    if nocomment(p["lumen_trapezoid.rc"]) != "\n".join([
            "on early-init && property:ro.boot.xgimi.modelname=G0082", " setprop vendor.xgimi.hwc.aa true",
            " setprop vendor.mstar.trapezoid.secure.enable 1", " setprop vendor.mstar.trapezoid.4K.enable 1",
            " setprop vendor.mstar.trapezoid.dual.gop.mode 1", " setprop vendor.mstar.trapezoid.video.gop 0",
            " setprop vendor.mstar.hwc.tcvideo.format 1", " setprop vendor.mstar.trapezoid.resolution.switch 1"]):
        err("lumen_trapezoid.rc: unexpected content (only the 7 G0082 trapezoid setprops at early-init, G0082 only)")
    # ---- lumen_first_boot.rc: block 3 only empties the stock wizard's language and time zone (the one first-start setting
    # is devices/_image/first_start_prop.txt since 2026-11-13)
    su = nocomment(p["lumen_first_boot.rc"]).split("\n")
    if sum(1 for l in su if re.match(r'^ ?setprop persist\.sys\.(locale|timezone) ""$', l)) != 2:
        err('lumen_first_boot.rc: block 3 must empty persist.sys.locale and persist.sys.timezone (setprop KEY "")')
    if any(re.search(r"setprop (persist\.sys\.(locale|language|country|localevar|timezone)|ro\.product\.locale)", l)
           and not re.search(r' ""$', l) for l in su):
        err("lumen_first_boot.rc sets a language or time zone of its own (only %s may)" % FIRST)
    # ---- lumen_bootinfo
    if nocomment(p["lumen_bootinfo.rc"]) != "\n".join([
            "on boot", " start lumen_bootinfo", "service lumen_bootinfo /system/bin/sh /system/etc/xgimi/lumen_bootinfo.sh",
            " user root", " group root system", " seclabel u:r:su:s0", " oneshot", " disabled"]):
        err("lumen_bootinfo.rc: unexpected content")
    first_line(p["lumen_bootinfo.sh"], "lumen_bootinfo.sh")
    bi = code(p["lumen_bootinfo.sh"])
    if "\n".join(re.sub(" +", " ", l) for l in bi if "setprop" in l) != \
            'setprop sys.lumen.wake_name "$w"\nsetprop sys.lumen.wdt_reset_chk "$c"\nsetprop sys.lumen.boot_reason "$r"':
        err("lumen_bootinfo.sh: only the three sys.lumen setprops (boot_reason last) allowed")
    if sum(1 for l in bi if "/sys/" in l) != 3:
        err("lumen_bootinfo.sh: expected exactly 3 sysfs reads")
    if any(re.search(r"/sys/", l) and not re.search(
            r"timeout 1 cat (/sys/mtk_pm/|/sys/bus/platform/devices/1c400600\.wdt0/wdt_extend/wdt_reset_chk )", l) for l in bi):
        err("lumen_bootinfo.sh: unbounded or unexpected sysfs access")
    # ---- z9x_poweroff (the watchdog magic close at a real power-off)
    po = read(p["lumen_poweroff.rc"]).split("\n")
    if "on shutdown" not in po or not any(re.match(r"^ +exec u:r:su:s0 root root -- /system/bin/sh /system/etc/xgimi/lumen_poweroff\.sh$", l) for l in po):
        err("lumen_poweroff.rc: the 'on shutdown' exec of lumen_poweroff.sh is missing")
    first_line(p["lumen_poweroff.sh"], "lumen_poweroff.sh")
    ps = read(p["lumen_poweroff.sh"]).split("\n")
    pc = code(p["lumen_poweroff.sh"])
    if "  shutdown*) ;;" not in ps:
        err("lumen_poweroff.sh: no shutdown* gate")
    if any("setprop" in l for l in pc):
        err("lumen_poweroff.sh calls setprop")
    w = next((i for i, l in enumerate(pc) if "echo V > /dev/watchdog0" in l), None)
    m = next((i for i, l in enumerate(pc) if re.search(r"mtk_pm|/proc/driver|wdt_extend", l)), None)
    if w is None or m is None or not w < m:
        err("lumen_poweroff.sh: watchdog stop is not before the diagnostic reads")
    if "( timeout 3 /system/bin/sh -c '" not in ps:
        err("lumen_poweroff.sh: diagnostics not under timeout 3")
    # ---- lumen_nui_fifo (vendors/xgimi/image/nui_fifo.sh): its rc exactly; setprop only of sys.lumen.nui_fifo, ready and refused
    if nocomment(p["lumen_nui_fifo.rc"]) != "\n".join([
            "service lumen_nui_fifo /system/bin/sh /system/etc/xgimi/lumen_nui_fifo.sh", " class main", " user root",
            " group root system log", " seclabel u:r:su:s0", " oom_score_adjust -1000",
            "service lumen_nui_hold /system/bin/sh /system/etc/xgimi/lumen_nui_fifo.sh hold", " class main", " user root",
            " group root system log", " seclabel u:r:su:s0", " oom_score_adjust -1000",
            "on property:init.svc.lumen_nui_fifo=restarting", " setprop sys.lumen.nui_fifo down",
            "on property:init.svc.lumen_nui_fifo=stopped", " setprop sys.lumen.nui_fifo down"]):
        err("lumen_nui_fifo.rc: unexpected content")
    nui = [l.strip() for l in code(p["lumen_nui_fifo.sh"]) if "setprop" in l]
    if "setprop sys.lumen.nui_fifo ready" not in nui or not set(nui) <= {"setprop sys.lumen.nui_fifo ready", "setprop sys.lumen.nui_fifo refused"}:
        err("lumen_nui_fifo.sh: only 'setprop sys.lumen.nui_fifo ready' (and 'refused') allowed")
    # ---- lumen_diag (passive)
    first_line(p["lumen_diag.sh"], "lumen_diag.sh")
    dc, dt = code(p["lumen_diag.sh"]), read(p["lumen_diag.sh"])
    if any("setprop" in l for l in dc):
        err("lumen_diag.sh must be passive (setprop found)")
    if any("wakeup_count" in l for l in dc):
        err("lumen_diag.sh reads /sys/power/wakeup_count (blocks)")
    if "CLASS=SELF-RESET" not in dt or not re.search(r"(?m)^pwatch\(\) \{", dt):
        err("lumen_diag.sh: boot class / power watch missing")
    if 'gp persist.lumen.allow_str)" = 0 ]' not in dt:
        err("lumen_diag.sh: the vendor-suspend alarm must fire only with allow_str=0")
    if "usb_dev=$(gp persist.lumen.diag_usb)" not in dt or 'if [ ! -d "$m/z9x_diag_logs" ]; then' not in dt:
        err("lumen_diag.sh: the USB log copy must be opt-in (existing z9x_diag_logs/ folder or persist.lumen.diag_usb=1)")
    for s in SCRIPTS:
        shlint(p[s])
    # ---- the OTA and boot rescue files of release/ota/image
    ota_sh, ota_rc = os.path.join(otaimg, "lumen_ota_v1.sh"), os.path.join(otaimg, "lumen_ota_v1.rc")
    first_line(ota_sh, "lumen_ota_v1.sh")
    shlint(ota_sh)
    if not re.search(r"(?m)^service update_verifier ", read(os.path.join(otaimg, "update_verifier.rc"))):
        err("update_verifier.rc: no 'service update_verifier'")
    if "/system/etc/lumen/lumen_ota_v1.sh" not in read(ota_rc):
        err("lumen_ota_v1.rc does not run /system/etc/lumen/lumen_ota_v1.sh")
    if any(re.search(r"(dd|cat|echo|printf)[^|]*>[\s]*/dev/block|of=/dev/block|fastboot|avbtool", l) for l in code(ota_sh)):
        err("lumen_ota_v1.sh writes a block device / vbmeta (never allowed)")
    rsh, rrc = os.path.join(otaimg, "lumen_rescue.sh"), os.path.join(otaimg, "lumen_rescue.rc")
    first_line(rsh, "lumen_rescue.sh")
    shlint(rsh)
    if not re.search(r"(?m)^ +exec u:r:su:s0 root root -- /system/bin/sh /system/etc/lumen/lumen_rescue\.sh count$", read(rrc)):
        err("lumen_rescue.rc does not exec /system/etc/lumen/lumen_rescue.sh count")
    rc_ = code(rsh)
    if any(re.search(r"(dd|cat|echo|printf)[^|]*>[\s]*/dev/block|of=/dev/block|avbtool|vbmeta", l) for l in rc_):
        err("lumen_rescue.sh writes a block device / vbmeta (never allowed)")
    if "\n".join(re.sub(" +", " ", l) for l in rc_ if "sys.powerctl" in l) != " setprop sys.powerctl reboot,fastboot":
        err("lumen_rescue.sh: the only sys.powerctl use must be 'setprop sys.powerctl reboot,fastboot'")


def check_uires(root, otaimg, work, apps):
    """The UI resolution (devices/g0082/image/lumen_uires/README.md): the script chooses the mode at 'on fs', the
    replaced LineageOS rc sets the mode props once, the product snippet lifts SurfaceFlinger's cap."""
    u = os.path.join(root, UIRES)
    sh, rc, pp = os.path.join(u, "lumen_uires.sh"), os.path.join(u, "init.lineage.atv.scaling.rc"), os.path.join(u, "product_prop.txt")
    first_line(sh, "lumen_uires.sh")
    shlint(sh)
    if not re.search(r"(?m)^ +exec u:r:su:s0 root root -- /system/bin/sh /system/etc/lumen/lumen_uires\.sh fs$", read(rc)):
        err("init.lineage.atv.scaling.rc does not exec lumen_uires.sh fs")
    c = code(sh)
    if "\n".join(re.sub(" +", " ", l) for l in c if "sys.powerctl" in l) != " setprop sys.powerctl reboot,lumen-uires":
        err("lumen_uires.sh: the only sys.powerctl use must be reboot,lumen-uires")
    if any(not re.match(r"^setprop (sys\.lumen\.ui_res\.[a-z_]+|sys\.powerctl)$", m.group(0)) for l in c for m in re.finditer(r"setprop [^ ]+", l)):
        err("lumen_uires.sh: setprop only of sys.lumen.ui_res.* (and the one sys.powerctl)")
    if any(re.search(r"/dev/block|of=/dev|avbtool|vbmeta|IGmpf|service call|/data/", l) for l in c):
        err("lumen_uires.sh: block device / vbmeta / HAL / /data access (never allowed)")
    t, rows = "", []
    for l in nocomment(rc).split("\n"):
        if l.startswith("on "):
            t = l
        if re.match(r"^ setprop (vendor\.display-size|vendor\.mstar\.resize\.framebuffer|ro\.config\.)", l):
            rows.append(t + "|" + l)
    if rows != ["on fs| setprop vendor.display-size ${sys.lumen.ui_res.display_size:-1920x1080}",
                "on fs| setprop vendor.mstar.resize.framebuffer ${sys.lumen.ui_res.resize_fb:-1}",
                "on fs| setprop ro.config.size_override ${sys.lumen.ui_res.size_override:-1920,1080}"]:
        err("init.lineage.atv.scaling.rc: the three mode props must be set once, 'on fs', with the stock 1080p defaults")
    if "density_override" in nocomment(rc):
        err("init.lineage.atv.scaling.rc: the density is the image's one value (devices/_image/first_start_prop.txt)")
    f, e, s = False, None, None
    for i, l in enumerate(nocomment(rc).split("\n")):
        if l == "on fs":
            f = True
            continue
        if l.startswith("on "):
            f = False
        if f and l.startswith(" exec "):
            e = i
        if f and l.startswith(" setprop ") and s is None:
            s = i
    if not (e is not None and s is not None and e < s):
        err("init.lineage.atv.scaling.rc: the lumen_uires.sh exec must come before the setprops of 'on fs'")
    ppl = read(pp).split("\n")
    for l in ("ro.surface_flinger.max_graphics_width=3840", "ro.surface_flinger.max_graphics_height=2160"):
        if l not in ppl:
            err("lumen_uires/product_prop.txt: '%s' missing" % l)
    if sum(1 for l in ppl if re.fullmatch(r"ro\.lumen\.uires\.allow=[01]", l)) != 1:
        err("lumen_uires/product_prop.txt: exactly one 'ro.lumen.uires.allow=0|1' line needed")
    snippets = [os.path.join(root, SRC["build_prop_v1.txt"]), os.path.join(root, SRC["product_prop_v1.txt"]),
                os.path.join(otaimg, "ota_props.txt")]
    if any(re.match(r"^(ro\.config\.(size|density)_override|vendor\.display-size|vendor\.mstar\.resize\.framebuffer|"
                    r"ro\.surface_flinger\.max_graphics_(width|height))=", l)
           for x in snippets for l in read(x).split("\n") if not l.startswith("#")):
        err("a prop snippet other than lumen_uires/product_prop.txt sets a UI resolution prop")
    if any(re.match(r"^(ro\.config\.|vendor\.)", l) for l in ppl if not l.startswith("#")):
        err("lumen_uires/product_prop.txt: ro.config.* / vendor.* belong to the rc (vendor.* cannot be set from build.prop)")
    rcs = [os.path.join(root, SRC[n]) for n in SRC if n.endswith(".rc")] + \
          [os.path.join(otaimg, n) for n in sorted(os.listdir(otaimg)) if n.endswith(".rc")]
    for x in rcs:
        if re.search(r"ro\.config\.(size|density)_override|vendor\.display-size|vendor\.mstar\.resize\.framebuffer", nocomment(x)):
            err("%s sets a UI resolution prop (only lumen_uires/init.lineage.atv.scaling.rc may)" % os.path.basename(x))
    # the reviewed mode table (4K default; 1080p and 4K from the app, 2K debug only; the density is the image's one
    # value since 2026-11-30): a new value needs a device test first (lumen_uires README section 3)
    if re.findall(r"(?m)^DEFAULT=\S+", read(sh))[:1] != ["DEFAULT=2160"]:
        err("lumen_uires.sh: DEFAULT must be 2160 (4K default)")
    m = re.search(r"(?ms)^MODES='(.*?)'$", read(sh))
    if not m or m.group(1) != "1080 - 1920x1080 1 1920,1080 app\n2160 3840x2160 3840x2160 1 3840,2160 app\n" \
                              "1440 2560x1440 2560x1440 1 2560,1440 debug":
        err("lumen_uires.sh: MODES is not the reviewed table (1080p stock, 4K 1:1 from the app, 2K debug only)")
    # the 4K OSD region is a RAM copy of the panel ini in a tmpfs of the script's own, remounted read-only, then bound
    # over the vendor file: the vendor partition is never written
    um = set()
    for l in c:
        for mm in re.finditer(r'(^|[^A-Za-z0-9_.-])(u?mount +(-[^ ]*|"\$)[^;&|)]*)', l):
            um.add(re.sub(r"\s+$", "", re.sub(r" *2>/dev/null", "", mm.group(2))))
    need3 = ['mount -t tmpfs -o size=$RAM_SIZE,mode=0755 lumen_uires "$ram"', 'mount -o remount,ro "$ram"', 'mount -o bind "$copy" "$src"']
    for l in need3:
        if l not in um:
            err("lumen_uires.sh: no '%s' (its tmpfs, that tmpfs's read-only remount, the bind of the RAM copy)" % l)
    for l in sorted(um - set(need3 + ['umount "$src"', 'umount "$ram"'])):
        err("lumen_uires.sh: unexpected mount '%s'" % l)
    if not re.search(r"(?m)^RAM=/dev/lumen_uires( |$)", read(sh)):
        err("lumen_uires.sh: RAM must be /dev/lumen_uires (its own tmpfs)")
    if any(re.search(r"remount,bind|bind,ro|remount,rw|-o rw", l) for l in c):
        err("lumen_uires.sh: a bind remount, 'bind,ro' or a read-write (re)mount")
    if any(re.search(r'>[\s]*"?(\$R)?/vendor', l) for l in c):
        err("lumen_uires.sh writes into /vendor")
    if any(re.search(r'(^|[^A-Za-z0-9_$.-])(rm|mv|cp|chmod|chown|chcon|touch|dd|truncate|ln|restorecon|setfattr|tee)[\s]'
                     r'[^;&|]*("\$src"|"\$R\$PN"|"\$R\$CUST"|/vendor)', l) for l in c):
        err("lumen_uires.sh: a file operation on a /vendor path")
    for x in [os.path.join(root, SRC[n]) for n in SRC if n.endswith((".rc", ".sh"))] + \
             [os.path.join(otaimg, n) for n in sorted(os.listdir(otaimg)) if n.endswith((".rc", ".sh"))] + [rc]:
        if "tvconfig" in nocomment(x):
            err("%s touches /vendor/tvconfig (only lumen_uires.sh may)" % os.path.basename(x))
    # WindowManager's max UI width: while the image allows the 4K mode our framework RRO must set it to >= 3840
    if "ro.lumen.uires.allow=1" in [l for l in ppl if not l.startswith("#")]:
        if subprocess.run([sys.executable, os.path.join(ROOT, "tools", "lumen", "lumen_checks.py"), "maxui",
                           os.path.join(apps, "LumenFrameworkOverlay.apk"), "3840"]).returncode:
            err("LumenFrameworkOverlay.apk: config_maxUiWidth must be >= 3840 while ro.lumen.uires.allow=1")
    log = os.path.join(work, "uires_test.log")
    with open(log, "w") as f:
        r = subprocess.run(["sh", os.path.join(u, "test", "run.sh")], stdout=f, stderr=subprocess.STDOUT)
    tail = [l for l in read(log).split("\n") if l.strip()]
    if r.returncode:
        print("\n".join(tail[-30:]))
        err("lumen_uires host tests failed")
    print("lumen_uires host tests: %s" % (tail[-1] if tail else "?"))


def check_props(root, otaimg, ver, vcode, ab_ota, manifest_base):
    bp, pp = os.path.join(root, SRC["build_prop_v1.txt"]), os.path.join(root, SRC["product_prop_v1.txt"])
    up, op, first = os.path.join(root, UIRES, "product_prop.txt"), os.path.join(otaimg, "ota_props.txt"), os.path.join(root, FIRST)
    snippets = [bp, pp, up, op]
    if any("\\" in read(x) for x in snippets):
        err("backslash in a prop snippet")
    bl, pl, ol = read(bp).split("\n"), read(pp).split("\n"), read(op).split("\n")
    for l in ("ro.lumen.version=" + ver, "ro.lumen.clickcurve=1", "persist.lumen.firstrun=1"):
        if l not in bl:
            err("build_prop_v1.txt: '%s' missing" % l)
    if any(l.startswith("pm.boot.disable_package_cache") for l in bl + pl):
        err("pm.boot.disable_package_cache must stay off (parse cache on, member mtimes carry the build time)")
    if not re.search(r"(?m)^ro\.product\.locale=.", read(first)):
        err("%s: no ro.product.locale line" % FIRST)
    allp = [l for x in snippets for l in read(x).split("\n") if not l.startswith("#")]
    if any(re.match(r"^(ro\.product\.locale|persist\.sys\.(locale|language|country|localevar|timezone)|ro\.localization\.)", l) for l in allp):
        err("a prop snippet sets a language or time zone key (only %s may)" % FIRST)
    for l in ("bluetooth.device.default_name=XGIMI Z9X", "ro.lumen.version=" + ver, "ro.lmk.swap_free_low_percentage=10",
              "ro.lmk.thrashing_limit=30", "ro.lmk.psi_complete_stall_ms=700", "dalvik.vm.dex2oat-threads=4",
              "dalvik.vm.background-dex2oat-threads=2", "ro.adb.secure=1", "persist.sys.usb.config=none", "ro.lumen.report.url="):
        if l not in pl:
            err("product_prop_v1.txt: '%s' missing" % l)
    for l in ("ro.product.ab_ota_partitions=" + ab_ota, "ro.lumen.keys=release", "ro.lumen.image_family=z9x",
              "ro.lumen.build_id=lumen-%s-<DATE>" % ver, "ro.lumen.rescue=1"):
        if l not in ol:
            err("release/ota/image/ota_props.txt: '%s' missing" % l)
    m = re.fullmatch(r"([0-9]+)\.([0-9]+)\.([0-9]+)", ver)
    if not m or int(m.group(2)) >= 100 or int(m.group(3)) >= 100:
        err("VER=%s: expected major.minor.patch, minor and patch below 100 (version_code scheme)" % ver)
    if not re.search(r"(?m)^ro\.lumen\.version_code=[0-9]+$", read(op)):
        err("ota_props.txt: ro.lumen.version_code not an integer")
    # version_code follows the version (tools/build/recipe.py z9x_code: the vcode of the build) and stays above the
    # 1.0 test builds (10000), or the updater would never offer this build over the air
    if "ro.lumen.version_code=%s" % vcode not in ol:
        err("ota_props.txt: ro.lumen.version_code must be %s for %s" % (vcode, ver))
    if not vcode.isdigit() or int(vcode) <= 10000:
        err("version_code %s is not above the 1.0 test builds (10000)" % vcode)
    import lumen_checks
    if lumen_checks.VERSION_NAME != ver:
        err("version %s, but tools/lumen/lumen_checks.py VERSION_NAME is '%s': bump both together" % (ver, lumen_checks.VERSION_NAME))
    if set(ab_ota.split(",")) & {"vbmeta", "system", "vendor"}:
        err("ab_ota_partitions must not list vbmeta/system/vendor")
    if any(re.match(r"^(ro\.product\.(system\.|product\.|system_ext\.|vendor\.|odm\.)?(brand|model|manufacturer|device|name)|"
                    r"ro\.build\.(fingerprint|tags|type|id|version\.release|version\.sdk)|ro\.setupwizard\.mode|"
                    r"ro\.build\.display\.id|ro\.lineage)=", l) for l in allp):
        err("a prop snippet sets a compatibility / display prop directly (only the recipe may patch display props)")
    if any(re.match(r"^ro\.lumen\.(variant|gms)=", l) for l in allp):
        err("a prop snippet sets ro.lumen.variant / ro.lumen.gms (the recipe adds them)")
    if sum(1 for l in ol if l == "ro.lumen.ota.manifest_url=%s/update-stable.json" % manifest_base) != 1:
        err("ota_props.txt: expected one ro.lumen.ota.manifest_url=.../update-stable.json line (the recipe replaces it)")
    keys = [l.split("=", 1)[0] for x in snippets + [first] for l in read(x).split("\n") if not l.startswith("#") and "=" in l]
    dup = sorted({k for k in keys if keys.count(k) > 1})
    if dup:
        err("prop set twice across the snippets: %s" % " ".join(dup))
    v6 = read(bp) + "\n".join(nocomment(os.path.join(root, SRC[r])) for r in RCS + ["lumen_diag.rc"])
    if re.search(r"featblock|persist\.lumen\.strike|persist\.lumen\.lastfeat|persist\.lumen\.lastboot", v6):
        err("v6 kill-switch property still used")


def check_keys(root):
    kl = os.path.join(root, KEYLAYOUT)
    # STB_POWER WAKE on the power keys of every remote (Vendor_3697_Product_0001 key 116 is the vendor power HAL's
    # resume key WAKEUP since devices/_image/resume_key.py, not a user key)
    for k in ("Vendor_000d_Product_3838:113", "Vendor_000d_Product_3840:113", "Vendor_000d_Product_3841:113",
              "Vendor_000d_Product_3842:113", "Vendor_000d_Product_3843:113", "Vendor_1d5a_Product_c081:116",
              "Vendor_26e3_Product_af02:116", "Vendor_3697_Product_0001:190", "Vendor_3697_Product_0001:75",
              "Vendor_3697_Product_0002:30", "Vendor_3697_Product_0002:116", "Vendor_3697_Product_0002:260",
              "Vendor_0001_Product_0001:116", "Vendor_0001_Product_0001:183"):
        f, n = k.split(":")
        if not re.search(r"(?m)^key %s[\s]+STB_POWER WAKE([\s]|$)" % n, read(os.path.join(kl, f + ".kl"))):
            err("%s.kl: key %s is not STB_POWER WAKE" % (f, n))
    for k in ("Vendor_9999_Product_0666:4", "Vendor_9999_Product_0666:6", "Vendor_9999_Product_0777:14"):
        f, n = k.split(":")
        if not re.search(r"(?m)^key %s[\s]+POWER WAKE([\s]|$)" % n, read(os.path.join(kl, f + ".kl"))):
            err("%s.kl: key %s is not POWER WAKE (factory remote)" % (f, n))
    if not re.search(r"(?m)^key 142[\s]+STB_POWER WAKE([\s]|$)", read(os.path.join(kl, "Generic.kl"))):
        err("Generic.kl: key 142 is not STB_POWER WAKE")
    for f in sorted(os.listdir(kl)):
        if not f.endswith(".kl") or f in ("Vendor_9999_Product_0666.kl", "Vendor_9999_Product_0777.kl"):
            continue
        rx = "(SLEEP|SOFT_SLEEP|TV_POWER)" if f == "Generic.kl" else "(SLEEP|SOFT_SLEEP|POWER|TV_POWER)"
        if re.search(r"(?m)^[\s]*key[\s]+(usage[\s]+)?[0-9a-fA-Fx]+[\s]+%s([\s]|$)" % rx, read(os.path.join(kl, f))):
            err("%s: a sleeping/system power key in a user keylayout (STB_POWER only)" % f)


def check_libs(v1):
    """The libcodec2_vndk rebuild and the system library slot of YOUR LineageOS build: ELF shared objects of their
    path's class (lib64 64-bit AArch64, lib 32-bit ARM); libandroid_servers carries the lineage/patches/tvinput fix."""
    n = sum(len(fs) for _, _, fs in os.walk(os.path.join(v1, "c2vndk")))
    if n != 2:
        err("%s/c2vndk has %d files, expected 2" % (v1, n))
    for lib in VNDKLIBS:
        p = os.path.join(v1, "c2vndk", lib)
        if not need(p):
            continue
        h = open(p, "rb").read(5)
        if h[:4] != b"\x7fELF":
            err("c2vndk/%s: not an ELF file" % lib)
        elif (h[4] == 2) != lib.startswith("system/lib64/"):
            err("c2vndk/%s: not a %s ELF" % (lib, "64-bit" if lib.startswith("system/lib64/") else "32-bit"))
    for lib in SYSLIBS:
        p = os.path.join(v1, "syslib", lib)
        if not os.path.isfile(p) or os.path.getsize(p) == 0:
            err("no %s: copy the rebuilt library there (tools/selfbuild/build.sh tree)" % p)
            continue
        cls, mach, kind = (b"\x02", b"\xb7\x00", "64-bit AArch64") if lib.startswith("system/lib64/") else (b"\x01", b"\x28\x00", "32-bit ARM")
        h = open(p, "rb").read(20)
        if h[:6] != b"\x7fELF" + cls + b"\x01" or h[16:18] != b"\x03\x00" or h[18:20] != mach:
            err("syslib/%s: not a %s ELF shared object (header %s)" % (lib, kind, h.hex()))
        if SYSLIBMARK.encode() not in open(p, "rb").read():
            err("syslib/%s: no %s in it, so it is not built with lineage/patches/tvinput" % (lib, SYSLIBMARK))
    n = sum(len(fs) for _, _, fs in os.walk(os.path.join(v1, "syslib")))
    if n != len(SYSLIBS):
        err("%s/syslib has %d files, expected exactly %d: %s" % (v1, n, len(SYSLIBS), " ".join(SYSLIBS)))
    print("syslib: %d rebuilt libraries (ELF checks)" % len(SYSLIBS))


def check_xml(root, otaimg):
    p = {n: os.path.join(root, s) for n, s in SRC.items()}
    otaperm = os.path.join(otaimg, "z9x-updater-default-permissions.xml")
    for n, f in sorted(p.items()):
        if f.endswith(".xml"):
            ET.parse(f)
    ET.parse(otaperm)
    r = ET.parse(p["z9x-sysconfig.xml"]).getroot()
    st = {(e.get("package"), e.get("stopped")) for e in r.findall("initial-package-state")}
    want = {(x, "false") for x in ("org.lumen.projector", "org.lumen.tvinput", "org.lumen.airplay", "org.lumen.home",
                                   "org.lumen.setup", "org.lumen.updater", "org.lumen.miracast",
                                   "com.google.android.tv.remote.service", "com.android.vending", "com.google.android.gms",
                                   "com.google.android.gsf")}
    if st != want:
        err("z9x-sysconfig.xml: package states %s" % sorted(st))
    co = {(e.get("package"), c.get("class"), c.get("enabled")) for e in r.findall("component-override") for c in e}
    LP = "org.lineageos.lineageparts"
    if co != {("com.google.android.tungsten.setupwraith", "com.google.android.tungsten.setupwraith.MainActivity", "false"),
              ("com.google.android.tungsten.setupwraith", "com.google.android.tvsetup.app.BootCompletedReceiver", "false"),
              (LP, LP + ".lineagestats.ReportingServiceManager", "false"), (LP, LP + ".lineagestats.ReportingService", "false"),
              (LP, LP + ".lineagestats.StatsUploadJobService", "false"),
              ("com.google.android.gms", "com.google.android.gms.update.SystemUpdatePanoActivity", "false")}:
        err("z9x-sysconfig.xml: component overrides %s" % sorted(co))
    rn = ET.parse(p["z9x-sysconfig-nogms.xml"]).getroot()
    stn = {(e.get("package"), e.get("stopped")) for e in rn.findall("initial-package-state")}
    con = {(e.get("package"), c.get("class"), c.get("enabled")) for e in rn.findall("component-override") for c in e}
    if stn != {x for x in st if x[0].startswith("org.lumen.")} or len(stn) != 7:
        err("sysconfig-nogms.xml: package states %s" % sorted(stn))
    if con != {x for x in co if x[0] == LP} or len(con) != 3:
        err("sysconfig-nogms.xml: component overrides %s" % sorted(con))
    if {c.tag for c in rn} != {"initial-package-state", "component-override", "whitelisted-staged-installer"}:
        err("sysconfig-nogms.xml: elements %s" % sorted({c.tag for c in rn}))
    # Lumen Store stages Lumen Core's update (a persistent system app: a staged install only), in both editions
    for name, x in (("sysconfig-nogms.xml", rn), ("z9x-sysconfig.xml", r)):
        if [e.get("package") for e in x.findall("whitelisted-staged-installer")] != ["org.lumen.store"]:
            err("%s: the staged installer is not org.lumen.store alone" % name)
    bad = [v for e in rn.iter() for v in e.attrib.values() if "google" in v.lower() or "vending" in v]
    if bad:
        err("Google names in sysconfig-nogms.xml: %s" % bad)

    def exc(f):
        return [(e.get("package"), sorted(q.get("name") for q in e.findall("permission")))
                for e in ET.parse(f).getroot().findall("exception")]
    if exc(p["z9x-home-default-permissions.xml"]) != [("org.lumen.home", ["android.permission.READ_TV_LISTINGS", "android.permission.RECORD_AUDIO"])]:
        err("home-default-permissions.xml: %s" % exc(p["z9x-home-default-permissions.xml"]))
    if exc(p["z9x-airplay-default-permissions.xml"]) != [("org.lumen.airplay", ["android.permission.POST_NOTIFICATIONS"])]:
        err("airplay-default-permissions.xml: %s" % exc(p["z9x-airplay-default-permissions.xml"]))
    if exc(p["lumen-miracast-default-permissions.xml"]) != [("org.lumen.miracast", ["android.permission.NEARBY_WIFI_DEVICES", "android.permission.POST_NOTIFICATIONS"])]:
        err("lumen-miracast-default-permissions.xml: %s" % exc(p["lumen-miracast-default-permissions.xml"]))
    if (exc(p["z9x-projector-default-permissions.xml"])[:1] or [(None,)])[0][0] != "org.lumen.projector":
        err("projector-default-permissions.xml: not org.lumen.projector")
    if [e.get("package") for e in ET.parse(otaperm).getroot().findall("exception")] != ["org.lumen.updater"]:
        err("z9x-updater-default-permissions.xml: not org.lumen.updater")
    for f, pkg in (("privapp-permissions-z9xhome.xml", "org.lumen.home"), ("privapp-permissions-z9xsetup.xml", "org.lumen.setup"),
                   ("privapp-permissions-lumen-miracast.xml", "org.lumen.miracast")):
        if [e.get("package") for e in ET.parse(p[f]).getroot().findall("privapp-permissions")] != [pkg]:
            err("%s: not %s" % (SRC[f], pkg))
    if not ERR:
        print("xml ok: sysconfig (7 org.lumen + 4 Google packages not stopped, SetupWraith + LineageOS stats overrides; "
              "nogms: the 7 + the 3 stats), permissions")
    # the Google services add-on's sysconfig layer = exactly the Google entries of the Google edition's file (main
    # minus nogms), so the three files cannot drift apart
    rg = ET.parse(os.path.join(otaimg, "lumen-gapps-addon-sysconfig.xml")).getroot()
    stg = {(e.get("package"), e.get("stopped")) for e in rg.findall("initial-package-state")}
    cog = {(e.get("package"), c.get("class"), c.get("enabled")) for e in rg.findall("component-override") for c in e}
    if {c.tag for c in rg} != {"initial-package-state", "component-override"} or stg != st - stn or len(stg) != 4 \
            or cog != co - con or len(cog) != 3:
        err("lumen-gapps-addon-sysconfig.xml is not the Google entries of z9x-sysconfig.xml")
    else:
        print("gapps sysconfig ok: %d package states + %d overrides = the Google entries of z9x-sysconfig.xml" % (len(stg), len(cog)))


def cmd_all(root, kv):
    for k in ("VER", "VCODE", "BUILD_DATE", "SUFFIX", "EPOCH", "APPS", "OTAIMG", "V1", "RELCERTS", "TESTCERTS", "AB_OTA",
              "MANIFEST_BASE", "WORK"):
        if k not in kv:
            sys.exit("self_inputs.py all: %s= missing" % k)
    pt = os.path.join(root, "tools", "patch_tar.py")
    if "'--mkdir'" not in read(pt) or "def opt_label" not in read(pt):
        err("%s is not the patch_tar.py with --mkdir and labels" % pt)
    for f in ("lumen_checks.py", "apkinfo.py", "dexpreopt.sh"):
        need(os.path.join(root, "tools", "lumen", f))
    check_certs(kv["RELCERTS"], kv["TESTCERTS"])
    if not re.fullmatch(r"[0-9]{4}[01][0-9][0-3][0-9]", kv["BUILD_DATE"]):
        err("BUILD_DATE must be yyyymmdd (got '%s')" % kv["BUILD_DATE"])
    check_suffix(kv["SUFFIX"])
    if not kv["EPOCH"].isdigit() or int(kv["EPOCH"]) <= 1700000000:
        err("the build time %s is before 2023 (the parse cache would keep stale entries)" % kv["EPOCH"])
    check_nogms(os.path.join(root, NOGMS_LIST), os.path.join(root, STATIC_REMOVE))
    os.makedirs(kv["WORK"], exist_ok=True)
    check_init(root, kv["OTAIMG"], kv["WORK"])
    if ERR:
        sys.exit(1)
    check_public(kv["OTAIMG"], root)
    check_uires(root, kv["OTAIMG"], kv["WORK"], kv["APPS"])
    check_props(root, kv["OTAIMG"], kv["VER"], kv["VCODE"], kv["AB_OTA"], kv["MANIFEST_BASE"])
    check_keys(root)
    check_libs(kv["V1"])
    check_xml(root, kv["OTAIMG"])
    check_bootanimation(os.path.join(root, SRC["bootanimation.zip"]))
    done("inputs ok: the Z9X self-build %s, build id suffix %s" % (kv["VER"], kv["SUFFIX"]))


def main(a):
    if len(a) >= 2 and a[0] == "all":
        cmd_all(os.path.abspath(a[1]), dict(x.split("=", 1) for x in a[2:]))
    elif len(a) in (2, 3) and a[0] == "public":
        check_public(os.path.abspath(a[1]), os.path.abspath(a[2]) if len(a) == 3 else None)
        done("public ok")
    elif len(a) == 3 and a[0] == "publicbase":
        check_publicbase(a[1], a[2])
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
