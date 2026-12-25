#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""sign_payload.py: sign a model's OTA payload with that model's OTA key, after checking it HERE. One
program for every update_engine model (tools/release/README.md): the checks and the key come from the model.

    sign_payload.py DIR --image NEW_SYSTEM.img [--old-image OLD_SYSTEM.img] [--private | --clean-delta]
                    [--keys DIR]                                                    the Z9X (no ota.conf)
    sign_payload.py --device CODENAME [--root DIR] DIR --image NEW_SYSTEM.img [--old-image OLD_SYSTEM.img]
                    [--keys FOLDER]                                     a model with devices/<codename>/ota.conf

DIR comes from 'make_ota.py [--device CODENAME] unsigned' on the build host and must hold payload.unsigned.bin (the
whole unsigned payload, copied to the signing computer), payload.hash, metadata.hash and ota.json. Nothing the build host says is
trusted (review 2026-10-07, no signing oracle). This script

  1. checks the image: the Z9X's --image is scanned file by file (check_release_assets.scan_image:
     dump.erofs, the list image-plan/policy/device_files.tsv); --private is required if and only if that scan finds
     MediaTek / XGIMI content, and ota.json's variant must agree with the scan (a stale make_ota.py, a manual edit or
     a compromised build computer cannot turn the maintainer's PRIVATE image into a payload valid for every Lumen device);
     --clean-delta needs a private --image, --old-image and delta_proof.py's proof that the payload carries no
     MediaTek / XGIMI byte. A --device model's --image (and --old-image) pass its public-image check here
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
     the build host's payload.hash / metadata.hash / ota.json equal them;
  4. signs the RECOMPUTED digests: RSA-4096 PKCS#1 v1.5 over the SHA-256 DigestInfo (openssl pkeyutl -pkeyopt
     digest:sha256, what update_engine expects), each verified with the public certificate. Keys: the Z9X's
     <keys>/ota.pk8 (default {keys}, $KEYS_DIR); a --device model's registry keys_dir + /ota, refusing
     {keys} and {keys}/ota (the Z9X release set), another device's keys_dir, a folder inside the tree
     and a key whose certificate is not devices/<codename>/certs/ota.x509.pem.

Writes DIR/payload.sig and DIR/metadata.sig; only these two files go back to the build host; the key never leaves the
signing computer.
"""
import argparse
import hashlib
import json
import os
import struct
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
sys.path.insert(1, os.path.join(G, "tools", "sign"))
import ota_conf  # noqa: E402
import sign_tar  # noqa: E402  (keys-dir checks)

Z9X_SIG_SIZE = 512

# the protobuf wire reader and the image digest are payload_wire.py (re-exported here: make_manifest.py,
# tools/release/delta.py and twin/ read them through this module)
from payload_wire import (MAGIC, varint, enc_varint, fields, partition_info, sha256_file,  # noqa: E402,F401
                          signature_blob_size, read_manifest, top_fields, dynamic_metadata, ota_new_hash)


def die(m):
    print("sign_payload: ERROR: " + m, file=sys.stderr)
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


def check_hashes(d, info, ph, mh, who):
    payload = os.path.join(d, "payload.unsigned.bin")
    for name, field, mine in (("payload", "payload_hash", ph), ("metadata", "metadata_hash", mh)):
        theirs = open(os.path.join(d, name + ".hash"), "rb").read()
        if theirs != mine or info.get(field) != mine.hex():
            die(f"{name} hash from the {who} ({theirs.hex()[:16]}...) != recomputed {mine.hex()[:16]}...: not signing")
    return payload


def sign_digests(d, ph, mh, pk8, pub, sig_size, cert_name, tmp):
    """Step 4: sign OUR digests (never the build host's files) into DIR/payload.sig and DIR/metadata.sig, each
    verified with the public key pub before it is kept. tmp: the folder of the digest files."""
    for name, digest in (("payload", ph), ("metadata", mh)):
        h = os.path.join(tmp, name + ".hash")
        open(h, "wb").write(digest)
        sig = os.path.join(d, name + ".sig")
        subprocess.run(["openssl", "pkeyutl", "-sign", "-keyform", "DER", "-inkey", pk8,
                        "-pkeyopt", "digest:sha256", "-in", h, "-out", sig + ".part"], check=True)
        if os.path.getsize(sig + ".part") != sig_size:
            os.remove(sig + ".part")
            die(f"{sig}: signature is not {sig_size} bytes (is ota an RSA-4096 key?)")
        r = subprocess.run(["openssl", "pkeyutl", "-verify", "-pubin", "-inkey", pub, "-pkeyopt", "digest:sha256",
                            "-in", h, "-sigfile", sig + ".part"], capture_output=True, text=True)
        if r.returncode != 0:
            os.remove(sig + ".part")
            die(f"{sig}: verification with {cert_name} failed: {r.stdout}{r.stderr}")
        os.replace(sig + ".part", sig)
        print(f"signed {name} digest {digest.hex()[:16]}... -> {sig}")


# ------------------------------------------------------------------ the Z9X (no ota.conf)
def image_variant(image):
    """'private' when the image carries MediaTek / XGIMI content, 'public' when clean; dies when the scan
    itself fails (no dump.erofs, unreadable image): fail closed, never a guess."""
    import check_release_assets as cra                 # lazy: it imports this module too
    errs = []
    print(f"scanning {image} (MediaTek / XGIMI content decides the variant) ...", flush=True)
    clean = cra.scan_image(image, errs)
    broken = [e for e in errs if "scan failed" in e or "not found" in e]
    if broken:
        die("; ".join(broken))
    if not clean:
        for e in errs[:12]:
            print("  " + e)
    return "public" if clean else "private"


def z9x_main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("dir")
    ap.add_argument("--image", required=True, help="the new system image as verified (check_image.py)")
    ap.add_argument("--old-image", help="delta: the exact image on the devices")
    ap.add_argument("--private", action="store_true", help="sign a PRIVATE package (the maintainer's device only)")
    ap.add_argument("--clean-delta", action="store_true",
                    help="private --image and --old-image, payload proven free of MediaTek / XGIMI bytes (delta_proof.py)")
    ap.add_argument("--keys", default=os.environ.get("KEYS_DIR") or os.environ.get("LUMEN_KEYS") or os.path.expanduser("~/.lumen-keys"))
    ap.add_argument("--check-only", action="store_true",
                    help="every check, no key (the build host, before the signing computer signs): prints the recomputed digests "
                         "PAYLOAD_DIGEST / METADATA_DIGEST and ends PAYLOAD_CHECK_OK z9x")
    a = ap.parse_args(argv)
    info = json.load(open(os.path.join(a.dir, "ota.json")))
    if info.get("variant") not in ("public", "private", "clean-delta"):
        die("ota.json has no variant: rebuild with the current make_ota.py")
    scanned = image_variant(a.image)
    if a.clean_delta:
        if a.private or scanned != "private" or info["variant"] != "clean-delta" or info["type"] != "delta" \
                or not a.old_image:
            die("--clean-delta: private --image, --old-image, a delta and ota.json variant clean-delta, without --private")
        import delta_proof
        errs = []
        if not delta_proof.prove(os.path.join(a.dir, "payload.unsigned.bin"), a.image, a.old_image, errs):
            die("delta proof failed: " + "; ".join(errs[:8]))
        print("delta proof OK: no MediaTek / XGIMI byte in the payload")
        scanned = "clean-delta"
    if info["variant"] != scanned:
        die(f"ota.json says variant {info['variant']}, but --image scans as {scanned}: not signing")
    if scanned == "private" and not a.private:
        die("PRIVATE image (MediaTek / XGIMI files found in --image): sign it only with --private, never for a release")
    if scanned == "public" and a.private:
        die("--private given, but --image is clean (public): sign it without --private")
    payload = os.path.join(a.dir, "payload.unsigned.bin")
    if not os.path.isfile(payload):
        die(f"copy {payload} from the build computer first: the hashes are recomputed here, never taken on trust")
    ph, mh, nsize, nhash = recompute(payload, info, a.image, a.old_image, Z9X_SIG_SIZE,
                                     lambda top: check_groups(top, info), False)
    check_hashes(a.dir, info, ph, mh, "build computer")
    print(f"payload checked: system {nsize} bytes sha256 {nhash[:16]}... = --image; hashes recomputed and equal")
    if a.check_only:
        print("PAYLOAD_DIGEST " + ph.hex())
        print("METADATA_DIGEST " + mh.hex())
        print("PAYLOAD_CHECK_OK z9x")
        return
    sign_tar.check_keys_dir(a.keys)
    key = sign_tar.release_cert(a.keys, "ota", "openssl", need_key=True)
    pub = os.path.join(tempfile.mkdtemp(prefix="lumen-ota-"), "pub.pem")
    subprocess.run(f'openssl x509 -in "{key["pem"]}" -pubkey -noout > "{pub}"', shell=True, check=True)
    sign_digests(a.dir, ph, mh, key["pk8"], pub, Z9X_SIG_SIZE, "ota.x509.pem", tempfile.mkdtemp(prefix="lumen-ota-"))
    print(f"OK. Copy {a.dir}/payload.sig and metadata.sig back and run: make_ota.py finish --out <dir> "
          f"--cert ota.x509.pem (cert sha256 {key['sha256'][:16]}...)")


# ------------------------------------------------------------------ a model with devices/<codename>/ota.conf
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
    ap.add_argument("--keys", help="the OTA key folder (default: the registry's keys_dir/ota)")
    ap.add_argument("--check-only", action="store_true",
                    help="every check, no key (the build host, before the signing computer signs): prints the recomputed digests "
                         "PAYLOAD_DIGEST / METADATA_DIGEST and ends PAYLOAD_CHECK_OK <device>")
    a = ap.parse_args(argv)
    try:
        dev = ota_conf.device(os.path.abspath(a.root), a.device)
        if a.keys:
            ota_conf.refuse_keys(ota_conf.devices.load(dev["root"]), a.device, a.keys)
        info = json.load(open(os.path.join(a.dir, "ota.json")))
        check_info(dev, info)
        props, _ = ota_conf.check_image(dev, a.image)
        if a.old_image:
            ota_conf.check_image(dev, a.old_image)
    except (ota_conf.OtaError, OSError, ValueError) as e:
        die(str(e))
    if props.get("ro.lumen.version") != info.get("version"):
        die(f"ota.json version {info.get('version')} != --image ro.lumen.version {props.get('ro.lumen.version')}")
    payload = os.path.join(a.dir, "payload.unsigned.bin")
    if not os.path.isfile(payload):
        die(f"copy {payload} from the build host first: the hashes are recomputed here, never taken on trust")
    c = dev["ota"]
    ph, mh, nsize, nhash = recompute(payload, info, a.image, a.old_image, c["sig_size"],
                                     lambda top: check_dpi(top, c), True)
    check_hashes(a.dir, info, ph, mh, "build host")
    print(f"payload checked: system {nsize} bytes sha256 {nhash[:16]}... = --image; dynamic partition metadata = "
          f"ota.conf (vabc={c['vabc']}); hashes recomputed and equal")
    if a.check_only:
        print("PAYLOAD_DIGEST " + ph.hex())
        print("METADATA_DIGEST " + mh.hex())
        print(f"VERSION {info['version']} CODE {info.get('version_code')} NEW_SHA256 {info.get('new_sha256')}")
        print("PAYLOAD_CHECK_OK " + a.device)
        return
    try:
        key = ota_conf.signing_key(dev, a.keys)
    except ota_conf.OtaError as e:
        die(str(e))
    tmp = ota_conf.temp_dir()
    pub = ota_conf.pubkey(ota_conf.tree_cert(dev), tmp)
    sign_digests(a.dir, ph, mh, key["pk8"], pub, c["sig_size"], f"devices/{a.device}/certs/ota.x509.pem", tmp)
    print(f"OK. Copy {a.dir}/payload.sig and metadata.sig back and run: make_ota.py --device {a.device} finish "
          f"--out <dir> (cert sha256 {key['sha256'][:16]}...)")


def main(argv):
    if any(x == "--device" or x.startswith("--device=") for x in argv):
        device_main(argv)
    else:
        z9x_main(argv)


if __name__ == "__main__":
    main(sys.argv[1:])
