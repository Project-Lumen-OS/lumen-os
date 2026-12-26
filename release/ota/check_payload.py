#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""check_payload.py: check a model's unsigned OTA payload on the build computer, before the signing computer is asked for the
signatures of its two digests (tools/release/signature.py, tools/sign). It has no key and signs nothing. One program for every
update_engine model (tools/release/README.md): the checks come from the model.

    check_payload.py DIR --image NEW_SYSTEM.img [--old-image OLD_SYSTEM.img]                the Z9X (no ota.conf)
    check_payload.py --device CODENAME [--root DIR] DIR --image NEW_SYSTEM.img [--old-image OLD_SYSTEM.img]
                                                                                   a model with the table [ota]

DIR comes from 'make_ota.py [--device CODENAME] unsigned' and must hold payload.unsigned.bin (the whole unsigned payload),
payload.hash, metadata.hash and ota.json. Nothing that they say is trusted. This script

  1. checks the image: the Z9X's --image is scanned file by file (check_release_assets.scan_image:
     dump.erofs, the list image-plan/policy/device_files.tsv) and refused when it holds MediaTek / XGIMI content,
     whatever ota.json says. A --device model's --image (and --old-image) pass its public-image check here
     (ota_conf.check_image: the scanner of devices/<codename>/ota.conf, then the OTA props), and an ota.json of
     another device is refused;
  2. parses payload.unsigned.bin itself (CrAU major 2, DeltaArchiveManifest protobuf wire format) and checks:
     exactly one partition "system", no postinstall, partial_update set, max_timestamp and the system version =
     ota.json timestamp, the dynamic partition metadata (the Z9X: one group = ota.json super_group with exactly
     system; a --device model: ota.conf's group, snapshot_enabled, vabc_enabled only with vabc=yes and then lz4, no
     compression fields with vabc=no), new_partition_info size + SHA-256 = --image (update_engine verifies the
     written partition against it, so a signed payload can only ever produce that verified image), for a delta
     old_partition_info = --old-image;
  3. recomputes both hashes exactly like delta_generator --signature_size=512 --out_hash_file /
     --out_metadata_hash_file (payload_signer.cc HashPayloadForSigning: the manifest gets signatures_offset = data
     length and signatures_size = the 523-byte Signatures blob, the header the same metadata-signature size; metadata
     hash = SHA-256(header + manifest), payload hash = SHA-256(header + manifest + data blobs)), and refuses unless
     payload.hash / metadata.hash / ota.json equal them.

Prints the recomputed digests as PAYLOAD_DIGEST and METADATA_DIGEST and ends with PAYLOAD_CHECK_OK CODENAME (z9x without
--device).
"""
import argparse
import hashlib
import json
import os
import struct
import sys

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import ota_conf  # noqa: E402
from payload_wire import (MAGIC, dynamic_metadata, enc_varint, fields, partition_info, read_manifest,  # noqa: E402
                          sha256_file, signature_blob_size, top_fields)

Z9X_SIG_SIZE = 512


def die(m):
    print("check_payload: ERROR: " + m, file=sys.stderr)
    sys.exit(1)


# ------------------------------------------------------------------ checks
def check_groups(top, info):
    """The Z9X: exactly one dynamic partition group, ota.json's super_group with exactly system."""
    sg = info.get("super_group") or {}
    groups = dynamic_metadata(top)["groups"]
    if groups != [(sg.get("name"), sg.get("size"), ["system"])]:
        die(f"dynamic partition groups {groups} != ota.json super_group {sg} with exactly system")


def check_dpi(top, conf):
    """The payload's dynamic partition metadata against ota.conf (group, snapshots, VABC on or off)."""
    dm = dynamic_metadata(top)
    want = [(conf["group"], conf["group_size"], ["system"])]
    if dm["groups"] != want:
        die(f"dynamic partition groups {dm['groups']} != ota.conf super_group {want}")
    if dm["snapshot"] != 1:
        die("payload is not a Virtual A/B payload (snapshot_enabled is not set)")
    if conf["vabc"] == "yes":
        if dm["vabc"] != 1 or dm["compression"] != "lz4":
            die(f"ota.conf vabc=yes, the payload has vabc_enabled={dm['vabc']} compression={dm['compression']!r}")
    elif dm["vabc"] or dm["compression"] is not None or dm["cow_version"] is not None or dm["feature_set"] is not None:
        die(f"ota.conf vabc=no (legacy snapshots), the payload asks for compression: vabc_enabled={dm['vabc']} "
            f"compression={dm['compression']!r} cow_version={dm['cow_version']}")
    return dm


def system_update(top):
    """The one PartitionUpdate of the payload, as {field: first value}; dies unless it is exactly system."""
    parts = top.get(13, [])
    if len(parts) != 1:
        die(f"{len(parts)} partitions in the payload, expected exactly system")
    pu = {}
    for n, _, v, _ in fields(parts[0]):
        pu.setdefault(n, v)
    name = pu.get(1, b"").decode("utf-8", "replace")
    if name != "system":
        die(f"payload updates partition {name!r}, expected system")
    if pu.get(2) or pu.get(3):
        die("payload asks for a postinstall step (never in Lumen OS)")
    return pu


def recompute(payload_path, info, image, old_image, sig_size, dpi_ok, old_in_info):
    """Step 2 and the two digests (delta_generator HashPayloadForSigning). dpi_ok(top) checks the dynamic partition
    metadata; old_in_info: a delta's ota.json old_sha256 must name --old-image too.
    -> (payload digest, metadata digest, new size, new sha256)."""
    try:
        manifest, data_start = read_manifest(payload_path)
        fl = fields(manifest)
    except ValueError as e:
        die(f"{payload_path}: {e}")
    total = os.path.getsize(payload_path)
    data_len = total - data_start
    nums = [n for n, _, _, _ in fl]
    if nums != sorted(nums):
        die("manifest fields are not in field-number order (not a C++ serialization)")
    top = top_fields(manifest)
    blob = signature_blob_size(sig_size)
    if 4 in top or 5 in top:
        # already carries the signature fields: they must be ours and cover exactly the data
        if top.get(5, [None])[0] != blob or top.get(4, [None])[0] is None:
            die(f"manifest signatures_size {top.get(5)} != {blob}")
        data_len = top[4][0]
        new_manifest = manifest
    else:
        new_manifest = b"".join(raw for n, _, _, raw in fl if n < 4) \
            + enc_varint(4 << 3) + enc_varint(data_len) + enc_varint(5 << 3) + enc_varint(blob) \
            + b"".join(raw for n, _, _, raw in fl if n > 5)
    # ---- what the payload installs
    pu = system_update(top)
    if not top.get(16, [0])[0]:
        die("payload is not a partial update (would touch every partition)")
    if top.get(14, [None])[0] != info["timestamp"]:
        die(f"max_timestamp {top.get(14)} != ota.json timestamp {info['timestamp']}")
    if pu.get(17) != str(info["timestamp"]).encode():
        die(f"system version {pu.get(17)!r} != ota.json timestamp (a partial update needs it, see make_ota.py)")
    dpi_ok(top)
    if 7 not in pu:
        die("no new_partition_info")
    nsize, nhash = partition_info(pu[7])
    isize, ihash = os.path.getsize(image), sha256_file(image)
    if (nsize, nhash) != (isize, ihash):
        die(f"payload installs system size {nsize} sha256 {nhash[:16]}..., the verified image is size {isize} "
            f"sha256 {ihash[:16]}...")
    if info["type"] == "delta" or 6 in pu:
        if not old_image:
            die("delta payload: --old-image (the exact image on the devices) is required")
        osize, ohash = partition_info(pu.get(6, b""))
        if (osize, ohash) != (os.path.getsize(old_image), sha256_file(old_image)):
            die("old_partition_info does not match --old-image")
        if old_in_info and info.get("old_sha256") != ohash:
            die("ota.json old_sha256 differs from --old-image")
    elif old_image:
        die("--old-image given for a full payload")
    if info.get("new_sha256") != ihash:
        die("ota.json new_sha256 differs from --image")
    # ---- the two digests (delta_generator HashPayloadForSigning)
    new_hdr = MAGIC + struct.pack("!QQI", 2, len(new_manifest), blob)
    meta = hashlib.sha256(new_hdr + new_manifest).digest()
    ph = hashlib.sha256(new_hdr + new_manifest)
    with open(payload_path, "rb") as f:
        f.seek(data_start)
        left = data_len
        while left > 0:
            b = f.read(min(1 << 22, left))
            if not b:
                die("payload shorter than its data length")
            ph.update(b)
            left -= len(b)
    return ph.digest(), meta, nsize, nhash


def check_hashes(d, info, ph, mh):
    for name, field, mine in (("payload", "payload_hash", ph), ("metadata", "metadata_hash", mh)):
        theirs = open(os.path.join(d, name + ".hash"), "rb").read()
        if theirs != mine or info.get(field) != mine.hex():
            die(f"{name}.hash ({theirs.hex()[:16]}...) != recomputed {mine.hex()[:16]}...")


def unsigned_payload(d):
    payload = os.path.join(d, "payload.unsigned.bin")
    if not os.path.isfile(payload):
        die(f"no {payload}: the hashes are recomputed out of it, never taken on trust")
    return payload


def passed(what, ph, mh):
    print("PAYLOAD_DIGEST " + ph.hex())
    print("METADATA_DIGEST " + mh.hex())
    print("PAYLOAD_CHECK_OK " + what)


# ------------------------------------------------------------------ the Z9X (no ota.conf)
def need_clean(image):
    """Dies when the image carries MediaTek / XGIMI content, and when the scan itself fails (no dump.erofs, an unreadable
    image): fail closed, never a guess."""
    import check_release_assets as cra                 # only the Z9X needs it
    errs = []
    print(f"scanning {image} (must hold no MediaTek / XGIMI content) ...", flush=True)
    if not cra.scan_image(image, errs):
        die("--image is not a clean public image: " + "; ".join(errs[:12]))


def z9x_main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("dir")
    ap.add_argument("--image", required=True, help="the new system image as verified (check_finished.py)")
    ap.add_argument("--old-image", help="delta: the exact image on the devices")
    a = ap.parse_args(argv)
    info = json.load(open(os.path.join(a.dir, "ota.json")))
    if info.get("variant") != "public":
        die("ota.json has no variant: rebuild with the current make_ota.py")
    need_clean(a.image)
    payload = unsigned_payload(a.dir)
    ph, mh, nsize, nhash = recompute(payload, info, a.image, a.old_image, Z9X_SIG_SIZE,
                                     lambda top: check_groups(top, info), False)
    check_hashes(a.dir, info, ph, mh)
    print(f"payload checked: system {nsize} bytes sha256 {nhash[:16]}... = --image; hashes recomputed and equal")
    passed("z9x", ph, mh)


# ------------------------------------------------------------------ a model with the table [ota]
def check_info(dev, info):
    """ota.json was made by make_ota.py --device for this device and its ota.conf."""
    c = dev["ota"]
    want = {"device": c["wire_id"], "variant": "public-" + c["wire_id"], "edition": "nogms",
            "signature_size": c["sig_size"], "vabc": c["vabc"] == "yes",
            "super_group": {"name": c["group"], "size": c["group_size"]}}
    for k, v in want.items():
        if info.get(k) != v:
            die(f"ota.json {k}={info.get(k)!r}, this device's ota.conf needs {v!r} (made for another device, or by "
                "make_ota.py without --device?)")
    if info.get("type") not in ("full", "delta"):
        die(f"ota.json type {info.get('type')!r}")


def device_main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--device", required=True)
    ap.add_argument("--root", default=ota_conf.ROOT, help="the tree whose registry is read (tests: a scratch copy)")
    ap.add_argument("dir")
    ap.add_argument("--image", required=True, help="the new system image as checked")
    ap.add_argument("--old-image", help="delta: the exact image on the devices")
    a = ap.parse_args(argv)
    try:
        dev = ota_conf.device(os.path.abspath(a.root), a.device)
        info = json.load(open(os.path.join(a.dir, "ota.json")))
        check_info(dev, info)
        props, _ = ota_conf.check_image(dev, a.image)
        if a.old_image:
            ota_conf.check_image(dev, a.old_image)
    except (ota_conf.OtaError, OSError, ValueError) as e:
        die(str(e))
    if props.get("ro.lumen.version") != info.get("version"):
        die(f"ota.json version {info.get('version')} != --image ro.lumen.version {props.get('ro.lumen.version')}")
    payload = unsigned_payload(a.dir)
    c = dev["ota"]
    ph, mh, nsize, nhash = recompute(payload, info, a.image, a.old_image, c["sig_size"],
                                     lambda top: check_dpi(top, c), True)
    check_hashes(a.dir, info, ph, mh)
    print(f"payload checked: system {nsize} bytes sha256 {nhash[:16]}... = --image; dynamic partition metadata = "
          f"ota.conf (vabc={c['vabc']}); hashes recomputed and equal")
    print(f"VERSION {info['version']} CODE {info.get('version_code')} NEW_SHA256 {info.get('new_sha256')}")
    passed(a.device, ph, mh)


def main(argv):
    if any(x == "--device" or x.startswith("--device=") for x in argv):
        device_main(argv)
    else:
        z9x_main(argv)


if __name__ == "__main__":
    main(sys.argv[1:])
