#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""make_ota.py: build a Lumen OS OTA package (partial, system-only Virtual A/B payload) for every model whose updates
go through update_engine. One program: one payload builder, one finisher, one STORED zip writer; the model is data.

    make_ota.py [--device CODENAME [--root DIR]] unsigned ...    the unsigned payload and its two hashes
    make_ota.py [--device CODENAME [--root DIR]] finish ...      insert the Mac's signatures, write the package

Which model, which rules (docs/architecture/OTA_CLIENT.md):
- no --device: the Z9X (g0082, no ota.conf; tools/devices/ota.py calls it so). Props ro.lumen.*, --super-group and
  --timestamp on the command line, the certificate by --cert, the private / clean-delta variants and the editions
  (section Z9X);
- --device CODENAME (--device and --root may also follow the subcommand: tools/devices/ota.py passes them there): a
  model with devices/<codename>/ota.conf (HB, X50 family, TITAN): wire id, super group, VABC, signature size, scanner,
  tags and channels come from the registry and ota.conf (section --device).
Runs where the OTA host tools are: delta_generator from $DELTA_GENERATOR, PATH, ~/lumen-builder-backup/otatools/bin
(LD_LIBRARY_PATH=<its folder>/../lib64 set here), ~/otatools/bin or ~/lineage/out/host/linux-x86/bin (build it once
with build_otatools.sh). It never sees a private key: the Mac signs two 32-byte hashes (sign_payload.py) and 'finish'
inserts them.

Payload (both): --partition_names=system --is_partial_update, major 2, minor 9 (this update_engine's
PAYLOAD_MINOR_VERSION; a partial payload needs >= 7 even when full), the projector's super group with exactly system
in it (libsnapshot's SnapshotMetadataUpdater resizes system_<target> to new_partition_info.size ONLY for a partition
listed in a group of the payload; without the group a bigger system image does not fit the target partition and the
install fails at verification, checked in Lineage 21 libsnapshot, 2026-10-08). --max_timestamp and
--partition_timestamps=system:<ts> = the new build's ro.build.date.utc: a partial update must carry a version for every
partition whose ro.<partition>.build.date.utc is set on the device, else update_engine fails with
kDownloadManifestParseError (delta_performer.cc CheckTimestampError); an older version is refused as a downgrade, an
equal one is accepted. No postinstall. The static XGIMI firmware partitions are NOT in the payload: update_engine on
the device copies them unchanged from the running slot (ro.product.ab_ota_partitions); vbmeta never.

Z9X
  1) make_ota.py unsigned --new system.img [--old prev_system.img] --version 1.0.1 \\
         --timestamp <ro.build.date.utc of the new image> --super-group NAME=SIZE --out DIR
        -> DIR/payload.unsigned.bin, DIR/payload.hash, DIR/metadata.hash, DIR/ota.json
  2) on the Mac: sign_payload.py DIR --image system.img [--old-image prev.img] -> DIR/payload.sig, DIR/metadata.sig
  3) make_ota.py finish --out DIR --cert ota.x509.pem [--name lumen-os-1.0.1-nogms-full-ota.zip]
        -> DIR/<name> + DIR/<name minus -ota.zip>-payload_metadata.bin, verified with the public certificate only
Dynamic partition info: virtual_ab=true, virtual_ab_compression=true, method lz4 (kCowVersionManifest default = COW
v2, what the Android 14 snapuserd in XGIMI's ramdisk reads); --super-group NAME=SIZE without slot suffix, size = the
group's maximum size from lpdump. The signature size is 512 (RSA-4096 'ota' key); --xor adds VABC XOR ops to a delta.
Proprietary-blob gate (review 2026-10-07, fails closed): every --new / --old image is extracted (fsck.erofs
--extract, read only) and scanned exactly like tools/sign/check_image.py (MTK_SHA over EVERY regular file, BLOB_PATHS
must be 0-byte placeholders, NEVER_PUBLIC paths absent). An image that carries a MediaTek / XGIMI file is the owner's
PRIVATE image: refused unless --private is given; then every output is named lumen-os-<ver>-PRIVATE-... and ota.json
carries "variant": "private", which make_manifest.py, verify_manifest.py, sign_payload.py (without --private) and
check_release_assets.py refuse. Since 1.0.1 the release builds the clean image (today tools/build/build.py self g0082).
Editions (docs/NOGMS_PLAN.md section 7): a delta between images that differ in ro.lumen.variant, ro.lumen.gms or the file
name of ro.lumen.ota.manifest_url is refused. ota.json records "edition" (gms | nogms: ro.lumen.gms=0) and
"manifest_file"; 'finish' writes lumen-edition=gms|nogms into META-INF/com/android/metadata, and a package name
contains -nogms- if and only if the edition is nogms (default name lumen-os-<ver>-nogms-<type>-ota.zip).
--clean-delta (a delta between two private images, e.g. 1.0 -> 1.0.0 for the owner's projector): "variant":
"clean-delta", metadata lumen-variant=clean-delta, no PRIVATE in the name; signed and published only after
delta_proof.py proved ON THE MAC that the payload carries no MediaTek / XGIMI byte (sign_payload.py --clean-delta,
make_manifest.py --old-image, check_release_assets.py --clean-delta); it installs only on a system byte-identical to
--old.

--device
  1) make_ota.py --device CODENAME unsigned --new system.img [--old prev_system.img [--old-published SHA256SUMS]]
         --version 1.0.8-beta1 [--timestamp N] --out DIR
  2) on the Mac: sign_payload.py --device CODENAME DIR --image system.img [--old-image prev.img]
  3) make_ota.py --device CODENAME finish --out DIR [--name NAME]
        -> DIR/lumen-os-<wire id>-<version>-nogms-full-ota.zip (or ...-nogms-from-<old version>-ota.zip) and its
           -payload_metadata.bin side-car, the payload verified with devices/<codename>/certs/ota.x509.pem
Every image (--new and --old) first passes the device's public-image check on the build host too
(ota_conf.check_image: the scanner of ota.conf, then ro.lumen.ota.device = wire_id, ro.lumen.ota.gate=1,
ro.product.ab_ota_partitions = ota.conf, the manifest URL on the manifest tag, ro.lumen.version with its O1 version
code); --old-published SHA256SUMS accepts an --old this tree's scanner refuses when that release's signed list holds
it. Only the public no-Google edition exists for these devices: no private variant, no Google edition. A delta needs
both images on the same channel; the version must be newer than --old's version code. The timestamp is the new
image's ro.build.date.utc unless --timestamp (a given one must equal it when the image has it). Dynamic partition
info from ota.conf: virtual_ab=true, the super group with exactly system, and virtual_ab_compression=false for
vabc=no (legacy snapshots, what the vendor declares) or compression lz4 for vabc=yes. The signature size is ota.conf
sig_size (512, RSA-4096). The zip's metadata says pre-device=<wire id>, lumen-edition=nogms and lumen-device=<wire
id>; ota.json carries device=<wire id> and variant=public-<wire id>, which the Z9X rules refuse.
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
import ota_conf  # noqa: E402

MINOR = 9
ZIP_TIME = (2009, 1, 1, 0, 0, 0)
# the Z9X (no ota.conf): its fixed payload parameters and wire id (devices.py check-wire reads the metadata line)
Z9X_SIG_SIZE = 512
Z9X_DPI = ("virtual_ab=true\nvirtual_ab_compression=true\nvirtual_ab_compression_method=lz4\n"
           "super_partition_groups={g}\n{g}_size={size}\n{g}_partition_list=system\n")
Z9X_METADATA = ("ota-type=AB\nota-required-cache=0\npre-device=z9x\npost-timestamp=%d\n"
                "post-build-incremental=lumen-%s\n")
DEVICE_METADATA = ("ota-type=AB\nota-required-cache=0\npre-device=%s\npost-timestamp=%d\n"
                   "post-build-incremental=lumen-%s\nlumen-edition=nogms\nlumen-device=%s\n")


def die(m):
    print("make_ota: ERROR: " + m, file=sys.stderr)
    sys.exit(1)


def tool(name):
    try:
        return ota_conf.tool(name)
    except ota_conf.OtaError as e:
        die(str(e))


def run(cmd):
    print("+ " + " ".join(cmd), flush=True)
    r = subprocess.run(cmd, env=ota_conf.tool_env(cmd[0]))
    if r.returncode:
        die(f"{os.path.basename(cmd[0])} failed ({r.returncode})")


def metadata_size(payload):
    with open(payload, "rb") as f:
        hdr = f.read(24)
    magic, ver, manifest_size, sig_size = struct.unpack("!IQQL", hdr)
    if magic != 0x43724155 or ver != 2:
        die(f"{payload}: not a v2 CrAU payload")
    return 24 + manifest_size + sig_size


def sha256(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 22), b""):
            h.update(b)
    return h.hexdigest()


# ------------------------------------------------------------------ one payload builder and package writer
def build_payload(out, new, old, dpi_text, ts, threads, sig_size, xor=False):
    """delta_generator: DIR/payload.unsigned.bin of the system image (a delta with old), then the two 32-byte hashes
    the Mac signs. -> (payload hash hex, metadata hash hex)."""
    dg = tool("delta_generator")
    os.makedirs(out, exist_ok=True)
    dpi = os.path.join(out, "dynamic_partitions_info.txt")
    open(dpi, "w").write(dpi_text)
    unsigned = os.path.join(out, "payload.unsigned.bin")
    # --is_partial_update is not optional: a non-partial payload makes libsnapshot delete every target-slot
    # partition it does not list, lumen_blobs_<target> included (public images: no sound, no secure video
    # after the update); sign_payload.py refuses a payload without it
    cmd = [dg, "--out_file=" + unsigned, "--partition_names=system", "--new_partitions=" + new,
           "--is_partial_update=true", "--dynamic_partition_info_file=" + dpi,
           "--major_version=2", f"--minor_version={MINOR}", f"--max_timestamp={ts}",
           f"--partition_timestamps=system:{ts}",
           f"--max_threads={threads}"]
    if old:
        cmd.append("--old_partitions=" + old)
        if xor:
            cmd.append("--enable_vabc_xor=true")
    run(cmd)
    run([dg, "--in_file=" + unsigned, f"--signature_size={sig_size}",
         "--out_hash_file=" + os.path.join(out, "payload.hash"),
         "--out_metadata_hash_file=" + os.path.join(out, "metadata.hash")])
    for h in ("payload.hash", "metadata.hash"):
        if os.path.getsize(os.path.join(out, h)) != 32:
            die(f"{h} is not a 32-byte SHA-256")
    return (open(os.path.join(out, "payload.hash"), "rb").read().hex(),
            open(os.path.join(out, "metadata.hash"), "rb").read().hex())


def check_sigs(d, sig_size):
    for f in ("payload.sig", "metadata.sig"):
        if os.path.getsize(os.path.join(d, f)) != sig_size:
            die(f"{f} is {os.path.getsize(os.path.join(d, f))} bytes, expected {sig_size} (RSA-4096)")


def signed_payload(d, sig_size, pub):
    """Insert the Mac's signatures (DIR/payload.bin), verify with the public key pub only, write
    payload_properties.txt and payload_metadata.bin. -> (payload, properties, metadata file, metadata size)."""
    dg = tool("delta_generator")
    unsigned = os.path.join(d, "payload.unsigned.bin")
    payload = os.path.join(d, "payload.bin")
    run([dg, "--in_file=" + unsigned, f"--signature_size={sig_size}",
         "--payload_signature_file=" + os.path.join(d, "payload.sig"),
         "--metadata_signature_file=" + os.path.join(d, "metadata.sig"),
         "--out_file=" + payload])
    run([dg, "--in_file=" + payload, "--public_key=" + pub])
    props = os.path.join(d, "payload_properties.txt")
    run([dg, "--in_file=" + payload, "--properties_file=" + props])
    ms = metadata_size(payload)
    with open(payload, "rb") as f:
        meta = f.read(ms)
    meta_file = os.path.join(d, "payload_metadata.bin")
    open(meta_file, "wb").write(meta)
    return payload, props, meta_file, ms


def write_package(d, name, payload, props, meta_file, ms, md):
    """The STORED package zip (payload.bin, payload_properties.txt, payload_metadata.bin, the metadata md) and its
    -payload_metadata.bin side-car. -> zip path."""
    zpath = os.path.join(d, name)
    with zipfile.ZipFile(zpath + ".part", "w", zipfile.ZIP_STORED) as z:
        for arc, src in (("payload.bin", payload), ("payload_properties.txt", props),
                         ("payload_metadata.bin", meta_file)):
            zi = zipfile.ZipInfo(arc, ZIP_TIME)
            zi.external_attr = 0o644 << 16
            big = os.path.getsize(src) > 0x7FFF0000
            with open(src, "rb") as s, z.open(zi, "w", force_zip64=big) as o:
                shutil.copyfileobj(s, o, 1 << 22)
        zi = zipfile.ZipInfo("META-INF/com/android/metadata", ZIP_TIME)
        zi.external_attr = 0o644 << 16
        z.writestr(zi, md)
    os.replace(zpath + ".part", zpath)
    side = zpath[:-len("-ota.zip")] + "-payload_metadata.bin" if zpath.endswith("-ota.zip") else zpath + ".metadata.bin"
    shutil.copyfile(meta_file, side)
    print(f"OK {zpath} ({os.path.getsize(zpath)} bytes); metadata {side} ({ms} bytes)")
    return zpath


def need_files(d):
    for f in ("payload.unsigned.bin", "payload.sig", "metadata.sig", "ota.json"):
        if not os.path.isfile(os.path.join(d, f)):
            die(f"missing {d}/{f}")


# ------------------------------------------------------------------ the Z9X (no ota.conf)
def edition_of(props):
    """(variant, edition, manifest file name) of an image's product build.prop."""
    return (props.get("ro.lumen.variant", "private"), "nogms" if props.get("ro.lumen.gms") == "0" else "gms",
            os.path.basename(props.get("ro.lumen.ota.manifest_url", "")))


def blob_scan(img):
    """([(path, what)] of MediaTek / XGIMI files in an erofs image (check_image.py's rules), the image's
    product build.prop as a dict)."""
    sys.path.insert(0, os.path.join(G, "tools", "sign"))
    try:
        import check_image as ci
    except Exception as e:  # noqa: BLE001  fail closed
        die(f"cannot load tools/sign/check_image.py for the blob scan: {e}")
    fsck = tool("fsck.erofs")
    tmp = tempfile.mkdtemp(prefix="lumen-blobscan-")
    try:
        root = os.path.join(tmp, "system")
        print(f"+ blob scan of {img} (fsck.erofs --extract, read only)", flush=True)
        r = subprocess.run(["nice", "-n", "10", fsck, "--extract=" + root, img], capture_output=True, text=True)
        if r.returncode:
            die(f"fsck.erofs --extract {img} failed: {r.stderr[-300:]}")
        found = []
        for d, _, files in os.walk(root):
            for f in files:
                p = os.path.join(d, f)
                if os.path.islink(p) or not os.path.isfile(p):
                    continue
                rel = os.path.relpath(p, root)        # the image root holds system/ (system-as-root)
                if os.path.getsize(p) > 0:
                    h = sha256(p)
                    if h in ci.MTK_SHA:
                        found.append((rel, ci.MTK_SHA[h]))
                for rx in ci.NEVER_PUBLIC:
                    if re.match(rx, rel):
                        found.append((rel, "never-public path"))
        for n in ci.BLOB_PATHS:
            p = os.path.join(root, n)
            if os.path.isfile(p) and os.path.getsize(p) > 0 and not any(x[0] == n for x in found):
                found.append((n, "blob path with content (a public image has a 0-byte placeholder)"))
        bp = os.path.join(root, "system", "product", "etc", "build.prop")
        if not os.path.isfile(bp) or os.path.islink(bp):
            die(f"{img}: no /system/product/etc/build.prop (not a Lumen system image)")
        return sorted(set(found)), ota_conf.props_text(open(bp, "rb").read())
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def cmd_unsigned(a):
    for p in [a.new] + ([a.old] if a.old else []):
        if not os.path.isfile(p):
            die(f"no {p}")
        if os.path.getsize(p) % 4096:
            die(f"{p}: size is not a multiple of 4096")
    private = False
    editions = []
    for p in [a.new] + ([a.old] if a.old else []):
        found, props = blob_scan(p)
        editions.append(edition_of(props))
        print(f"  {os.path.basename(p)}: variant {editions[-1][0]}, edition {editions[-1][1]}, manifest {editions[-1][2]}")
        for n, what in found:
            print(f"  PROPRIETARY {n}: {what}")
        if found:
            private = True
            if not a.private and not a.clean_delta:
                die(f"{p} carries {len(found)} MediaTek / XGIMI file(s): the owner's PRIVATE image. A release "
                    "payload needs a public image (tools/build/build.py self g0082); for the owner's own device "
                    "only, pass --private (outputs are then named ...-PRIVATE-...)")
    if a.clean_delta and (a.private or not a.old):
        die("--clean-delta needs --old and excludes --private")
    if a.old and editions[0] != editions[1]:
        die(f"a delta never crosses variants or editions: --new is {editions[0]}, --old is {editions[1]} "
            "(variant, edition, manifest file); switching edition is a reinstall with a data wipe")
    if a.private and not private:
        print("note: --private given, but no proprietary file found: the package is still marked private")
    private = (private or a.private) and not a.clean_delta
    m = re.fullmatch(r"([A-Za-z0-9_]+)=(\d+)", a.super_group or "")
    if not m or re.search(r"_[ab]$", m.group(1)):
        die("--super-group NAME=SIZE: the super group of system without slot suffix and its maximum size in bytes "
            "(adb shell lpdump: 'Name: main_a ... Maximum size: N bytes' -> main=N)")
    ph, mh = build_payload(a.out, a.new, a.old, Z9X_DPI.format(g=m.group(1), size=m.group(2)), a.timestamp,
                           a.threads, Z9X_SIG_SIZE, a.xor)
    info = {
        "version": a.version, "type": "delta" if a.old else "full", "timestamp": a.timestamp,
        "new_sha256": sha256(a.new), "old_sha256": sha256(a.old) if a.old else None,
        "payload_hash": ph, "metadata_hash": mh,
        "signature_size": Z9X_SIG_SIZE, "minor_version": MINOR,
        "super_group": {"name": m.group(1), "size": int(m.group(2))},
        "variant": "clean-delta" if a.clean_delta else ("private" if private else "public"),
        "edition": editions[0][1], "manifest_file": editions[0][2],
    }
    json.dump(info, open(os.path.join(a.out, "ota.json"), "w"), indent=1)
    print(f"unsigned payload ready in {a.out} ({info['variant']}). Next: copy the WHOLE dir (payload.unsigned.bin "
          f"included) to the Mac and run sign_payload.py <dir> --image <the verified system.img>"
          + (" --private" if private else "") + (" --old-image <old> --clean-delta" if a.clean_delta else ""))


def package_name(info, name=None):
    """The package file name for ota.json info (default, or a given --name checked against the variant and
    the edition: -PRIVATE- for a private package, -nogms- if and only if the edition is nogms)."""
    private, nogms = info["variant"] == "private", info.get("edition") == "nogms"
    name = name or ("lumen-os-%s-%s%s%s-ota.zip" % (info["version"], "PRIVATE-" if private else "",
                                                    "nogms-" if nogms else "", info["type"]))
    if nogms != ("-nogms-" in name):
        die(f"{name}: a package name contains -nogms- if and only if it installs the no-Google edition "
            f"(this one: {info.get('edition')})")
    if private and "-PRIVATE-" not in name:
        die(f"{name}: a private package name must contain -PRIVATE-")
    if not private and "PRIVATE" in name:
        die(f"{name}: PRIVATE in the name of a public package")
    return name


def cmd_finish(a):
    d = a.out
    need_files(d)
    check_sigs(d, Z9X_SIG_SIZE)
    tmp = tempfile.mkdtemp()
    pub = os.path.join(tmp, "ota_pub.pem")
    r = subprocess.run(["openssl", "x509", "-in", a.cert, "-pubkey", "-noout"], capture_output=True)
    if r.returncode:
        die("cannot read " + a.cert)
    open(pub, "wb").write(r.stdout)
    payload, props, meta_file, ms = signed_payload(d, Z9X_SIG_SIZE, pub)
    info = json.load(open(os.path.join(d, "ota.json")))
    if info.get("variant") not in ("private", "public", "clean-delta"):
        die("ota.json has no variant (made by an older make_ota.py): rebuild the unsigned payload")
    if info.get("edition") not in ("gms", "nogms"):
        die("ota.json has no edition (made by an older make_ota.py): rebuild the unsigned payload")
    private = info["variant"] == "private"
    md = Z9X_METADATA % (info["timestamp"], info["version"])
    name = package_name(info, a.name)
    md += "lumen-edition=%s\n" % info["edition"]
    if private:
        md += "lumen-variant=private\n"
    elif info["variant"] == "clean-delta":
        if info["type"] != "delta":
            die("ota.json: clean-delta on a full payload")
        md += "lumen-variant=clean-delta\n"
    zpath = write_package(d, name, payload, props, meta_file, ms, md)
    print(f"Next, on the Mac: make_manifest.py --zip {zpath} ...")


def z9x_parser():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sp = ap.add_subparsers(dest="cmd", required=True)
    u = sp.add_parser("unsigned")
    u.add_argument("--new", required=True, help="new system.img (signed release image, erofs)")
    u.add_argument("--old", help="previous release system.img, byte-identical to the devices' system (delta)")
    u.add_argument("--version", required=True)
    u.add_argument("--timestamp", required=True, type=int, help="ro.build.date.utc of the new image")
    u.add_argument("--super-group", required=True, help="NAME=SIZE: system's super group (no slot suffix) and its "
                   "maximum size, from lpdump on the projector")
    u.add_argument("--out", required=True)
    u.add_argument("--threads", type=int, default=2, help="delta_generator threads (keep the laptop cool)")
    u.add_argument("--xor", action="store_true", help="VABC XOR ops for a delta (device supports it)")
    u.add_argument("--private", action="store_true",
                   help="allow an image with MediaTek / XGIMI files (the owner's own device only; outputs named PRIVATE)")
    u.add_argument("--clean-delta", action="store_true",
                   help="delta between two private images, publishable after delta_proof.py on the Mac")
    f = sp.add_parser("finish")
    f.add_argument("--out", required=True)
    f.add_argument("--cert", required=True, help="ota.x509.pem (public certificate)")
    f.add_argument("--name")
    return ap


# ------------------------------------------------------------------ a model with devices/<codename>/ota.conf
def device(a, publish=False):
    try:
        return ota_conf.device(os.path.abspath(a.root), a.device, publish)
    except ota_conf.OtaError as e:
        die(str(e))


def device_unsigned(a):
    dev = device(a)
    c = dev["ota"]
    try:
        new_props, new_ch = ota_conf.check_image(dev, a.new)
        old_props = old_ch = None
        if a.old:
            try:
                old_props, old_ch = ota_conf.check_image(dev, a.old)
            except ota_conf.OtaError as e:
                if not a.old_published:
                    raise
                # a release built from an older tree: this tree's scanner may refuse its files, its signed
                # SHA256SUMS proves it is the image that release published (tools/release/delta.py source)
                ota_conf.published(dev, a.old, a.old_published)
                print(f"--old: this tree's public-image check refused it ({str(e)[:160]}...); it is the published image "
                      f"of {a.old_published} (signature verified)", flush=True)
                old_props, old_ch = ota_conf.check_image(dev, a.old, scan=False)
    except ota_conf.OtaError as e:
        die(str(e))
    if new_props["ro.lumen.version"] != a.version:
        die(f"--version {a.version}, the image says ro.lumen.version={new_props['ro.lumen.version']}")
    img_ts = new_props.get("ro.build.date.utc")
    ts = a.timestamp if a.timestamp is not None else (int(img_ts) if img_ts and img_ts.isdigit() else None)
    if ts is None:
        die("the image has no ro.build.date.utc: give --timestamp")
    if img_ts and str(ts) != img_ts:
        die(f"--timestamp {ts} != the image's ro.build.date.utc {img_ts}")
    if a.old:
        if old_ch != new_ch:
            die(f"a delta never crosses channels: --new reads {new_ch}, --old reads {old_ch}")
        if int(old_props["ro.lumen.version_code"]) >= int(new_props["ro.lumen.version_code"]):
            die(f"--old {old_props['ro.lumen.version']} is not older than --new {a.version}")
        if sha256(a.old) == sha256(a.new):
            die("--old and --new are the same image")
    ph, mh = build_payload(a.out, a.new, a.old, ota_conf.dpi(c), ts, a.threads, c["sig_size"])
    info = {
        "device": c["wire_id"], "version": a.version, "version_code": int(new_props["ro.lumen.version_code"]),
        "build_id": new_props["ro.lumen.build_id"], "type": "delta" if a.old else "full", "timestamp": ts,
        "new_sha256": sha256(a.new), "old_sha256": sha256(a.old) if a.old else None,
        "old_version": old_props["ro.lumen.version"] if a.old else None,
        "old_build_id": old_props["ro.lumen.build_id"] if a.old else None,
        "payload_hash": ph, "metadata_hash": mh,
        "signature_size": c["sig_size"], "minor_version": MINOR,
        "super_group": {"name": c["group"], "size": c["group_size"]}, "vabc": c["vabc"] == "yes",
        "variant": "public-" + c["wire_id"], "edition": "nogms", "channel": new_ch,
    }
    json.dump(info, open(os.path.join(a.out, "ota.json"), "w"), indent=1)
    print(f"unsigned payload ready in {a.out} ({info['type']}, vabc={c['vabc']}). Next: copy the WHOLE dir "
          f"(payload.unsigned.bin included) to the Mac and run sign_payload.py --device {a.device} "
          f"<dir> --image <the checked system.img>" + (" --old-image <old>" if a.old else ""))


def device_package_name(info, name=None):
    """The package file name: lumen-os-<wire id>-<version>-nogms-full-ota.zip or ...-nogms-from-<old>-ota.zip."""
    want = "lumen-os-%s-%s-nogms-%s-ota.zip" % (info["device"], info["version"],
                                                "full" if info["type"] == "full" else "from-" + info["old_version"])
    if name and name != want:
        die(f"--name {name}: this package is named {want}")
    return want


def device_finish(a):
    dev = device(a)
    c = dev["ota"]
    d = a.out
    need_files(d)
    info = json.load(open(os.path.join(d, "ota.json")))
    for k, v in (("device", c["wire_id"]), ("variant", "public-" + c["wire_id"]), ("edition", "nogms"),
                 ("signature_size", c["sig_size"]), ("vabc", c["vabc"] == "yes")):
        if info.get(k) != v:
            die(f"ota.json {k}={info.get(k)!r}, ota.conf of {a.device} needs {v!r}")
    check_sigs(d, c["sig_size"])
    # verify with the device's PUBLIC certificate only
    try:
        pub = ota_conf.pubkey(ota_conf.tree_cert(dev), ota_conf.temp_dir())
    except ota_conf.OtaError as e:
        die(str(e))
    payload, props, meta_file, ms = signed_payload(d, c["sig_size"], pub)
    md = DEVICE_METADATA % (c["wire_id"], info["timestamp"], info["version"], c["wire_id"])
    zpath = write_package(d, device_package_name(info, a.name), payload, props, meta_file, ms, md)
    print(f"Next, on the Mac: make_manifest.py --device {a.device} --image <system.img> --full|--delta {zpath} ...")


def device_parser():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--device")
    ap.add_argument("--root", default=ota_conf.ROOT, help="the tree whose registry is read (tests: a scratch copy)")
    sp = ap.add_subparsers(dest="cmd", required=True)
    u = sp.add_parser("unsigned")
    u.add_argument("--new", required=True, help="new system.img (the public release image, erofs)")
    u.add_argument("--old", help="previous release system.img, byte-identical to the devices' system (delta)")
    u.add_argument("--old-published", help="the SHA256SUMS (+ .sig) of --old's release: --old may then be an image this "
                   "tree's scanner refuses (built from an older tree)")
    u.add_argument("--version", required=True)
    u.add_argument("--timestamp", type=int, help="ro.build.date.utc of the new image (default: read from it)")
    u.add_argument("--out", required=True)
    u.add_argument("--threads", type=int, default=2, help="delta_generator threads")
    f = sp.add_parser("finish")
    f.add_argument("--out", required=True)
    f.add_argument("--name", help="the package name (only the one it must have)")
    for p in (u, f):
        p.add_argument("--device", default=argparse.SUPPRESS)
        p.add_argument("--root", default=argparse.SUPPRESS)
    return ap


def main(argv):
    if any(x == "--device" or x.startswith("--device=") for x in argv):
        a = device_parser().parse_args(argv)
        if not a.device:
            die("--device CODENAME is required (devices.py list)")
        {"unsigned": device_unsigned, "finish": device_finish}[a.cmd](a)
    else:
        a = z9x_parser().parse_args(argv)
        {"unsigned": cmd_unsigned, "finish": cmd_finish}[a.cmd](a)


if __name__ == "__main__":
    main(sys.argv[1:])
