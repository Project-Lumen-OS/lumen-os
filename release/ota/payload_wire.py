#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""payload_wire.py: the protobuf wire format of an update payload manifest read without a schema (fields, varints,
PartitionInfo, the dynamic partition metadata), and the image digest it is checked against. One reader for the OTA
tools (sign_payload.py, make_manifest.py, delta_proof.py, check_release_assets.py, twin/) and tools/release/delta.py."""
import hashlib
import struct

MAGIC = b"CrAU"


def varint(buf, i):
    v = s = 0
    while True:
        if i >= len(buf):
            raise ValueError("truncated varint")
        b = buf[i]
        i += 1
        v |= (b & 0x7F) << s
        if not b & 0x80:
            return v, i
        s += 7
        if s > 63:
            raise ValueError("varint too long")


def enc_varint(v):
    out = bytearray()
    while True:
        b = v & 0x7F
        v >>= 7
        if v:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def fields(buf):
    """[(field number, wire type, value, raw bytes of the whole field)] in file order."""
    out, i = [], 0
    while i < len(buf):
        start = i
        tag, i = varint(buf, i)
        num, wt = tag >> 3, tag & 7
        if wt == 0:
            val, i = varint(buf, i)
        elif wt == 1:
            val, i = buf[i:i + 8], i + 8
        elif wt == 2:
            n, i = varint(buf, i)
            val, i = buf[i:i + n], i + n
        elif wt == 5:
            val, i = buf[i:i + 4], i + 4
        else:
            raise ValueError(f"wire type {wt} not supported")
        if i > len(buf):
            raise ValueError("truncated field")
        out.append((num, wt, val, buf[start:i]))
    return out


def partition_info(raw):
    d = {n: v for n, _, v, _ in fields(raw)}
    return d.get(1), (d.get(2) or b"").hex()


def sha256_file(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 22), b""):
            h.update(b)
    return h.hexdigest()


def signature_blob_size(sig_size):
    """len(Signatures{signatures: [Signature{data: sig_size bytes, unpadded_signature_size: fixed32}]})."""
    inner = 1 + len(enc_varint(sig_size)) + sig_size + 1 + 4
    return 1 + len(enc_varint(inner)) + inner


def read_manifest(payload_path):
    """(manifest bytes, offset of the data blobs) of a CrAU v2 payload file."""
    with open(payload_path, "rb") as f:
        hdr = f.read(24)
        if len(hdr) != 24:
            raise ValueError("not a CrAU payload")
        magic, major, msize, msig = struct.unpack("!4sQQI", hdr)
        if magic != MAGIC or major != 2:
            raise ValueError("not a CrAU major-2 payload")
        manifest = f.read(msize)
    return manifest, 24 + msize + msig


def top_fields(manifest):
    top = {}
    for n, _, v, _ in fields(manifest):
        top.setdefault(n, []).append(v)
    return top


def dynamic_metadata(top):
    """{groups: [(name, size, [partitions])], snapshot, vabc, compression, cow_version, feature_set} of field 15."""
    out = {"groups": [], "snapshot": None, "vabc": None, "compression": None, "cow_version": None,
           "feature_set": None}
    for n, _, v, _ in fields(top.get(15, [b""])[0]):
        if n == 1:
            g = {}
            for gn, _, gv, _ in fields(v):
                g.setdefault(gn, []).append(gv)
            out["groups"].append((g.get(1, [b""])[0].decode(), g.get(2, [0])[0], [x.decode() for x in g.get(3, [])]))
        elif n == 2:
            out["snapshot"] = v
        elif n == 3:
            out["vabc"] = v
        elif n == 4:
            out["compression"] = v.decode("utf-8", "replace")
        elif n == 5:
            out["cow_version"] = v
        elif n == 6:
            out["feature_set"] = v
    return out


def ota_new_hash(payload_manifest):
    """new_partition_info SHA-256 of a payload manifest updating exactly system, or None."""
    try:
        top = top_fields(payload_manifest)
        parts = top.get(13, [])
        if len(parts) != 1:
            return None
        pu = {n: v for n, _, v, _ in fields(parts[0])}
        if pu.get(1) != b"system" or 7 not in pu:
            return None
        return partition_info(pu[7])[1]
    except ValueError:
        return None
