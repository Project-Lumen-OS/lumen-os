#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The planner of the partition table once more, from the first prototype and without a line of the Java one: LpTest asks both for
the same table.

LP metadata (liblp, metadata_format.h, v10.x): geometry + per-slot metadata in the first 1 MiB of super. The plan is a new table for
the INACTIVE metadata slot only; the running slot's table is never changed.

    plan_reference.py HEAD IMAGE_BYTES      sha256 of the new table, first sector of the new system
    plan_reference.py tables FILE           for each table in hex: its sha256, whether it is written back the same, every field
"""

import hashlib
import struct
import sys

# --------------------------------------------------------------------------------------------- LP metadata

LP_RESERVED = 4096
LP_GEOMETRY_SIZE = 4096
LP_GEOMETRY_MAGIC = 0x616C4467
LP_HEADER_MAGIC = 0x414C5030
LP_SECTOR = 512
ATTR_READONLY = 0x1
HEADER_FLAG_VIRTUAL_AB = 0x1

_GEOM = struct.Struct("<II32sIII")                    # 52 bytes
_HDR_V10_0 = struct.Struct("<IHHI32sI32s12I")         # 128 bytes (v10.0/10.1)
_PART = struct.Struct("<36sIIII")                      # 52
_EXT = struct.Struct("<QIQI")                          # 24
_GROUP = struct.Struct("<36sIQ")                       # 48
_BDEV = struct.Struct("<QIIQ36sI")                     # 64


class LpError(ValueError):
    pass


def _cstr(b):
    return b.split(b"\0")[0].decode("ascii")


def lp_geometry(head):
    g = head[LP_RESERVED:LP_RESERVED + _GEOM.size]
    magic, struct_size, checksum, max_size, slot_count, block_size = _GEOM.unpack(g)
    if magic != LP_GEOMETRY_MAGIC:
        raise LpError("no LP geometry (magic 0x%08x)" % magic)
    zeroed = g[:8] + b"\0" * 32 + g[40:struct_size]
    if hashlib.sha256(zeroed).digest() != checksum:
        raise LpError("geometry checksum mismatch")
    return {"metadata_max_size": max_size, "metadata_slot_count": slot_count, "logical_block_size": block_size}


def lp_slot_offsets(geom, slot):
    """(primary, backup) byte offsets of metadata slot `slot` inside super."""
    base = LP_RESERVED + 2 * LP_GEOMETRY_SIZE
    m, n = geom["metadata_max_size"], geom["metadata_slot_count"]
    if not 0 <= slot < n:
        raise LpError("slot %d not in 0..%d" % (slot, n - 1))
    return base + slot * m, base + n * m + slot * m


def lp_parse(blob):
    """Parse one metadata copy (header + tables). Returns a dict with the raw header kept for re-serialization."""
    magic, major, minor, header_size = struct.unpack_from("<IHHI", blob, 0)
    if magic != LP_HEADER_MAGIC:
        raise LpError("bad metadata header magic 0x%08x" % magic)
    if major != 10:
        raise LpError("unsupported LP version %d.%d" % (major, minor))
    header = bytes(blob[:header_size])
    f = _HDR_V10_0.unpack_from(header, 0)
    hdr_checksum, tables_size, tables_checksum = f[4], f[5], f[6]
    tdesc = f[7:19]
    zeroed = header[:12] + b"\0" * 32 + header[44:]
    if hashlib.sha256(zeroed).digest() != hdr_checksum:
        raise LpError("header checksum mismatch")
    tables = bytes(blob[header_size:header_size + tables_size])
    if hashlib.sha256(tables).digest() != tables_checksum:
        raise LpError("tables checksum mismatch")
    flags = struct.unpack_from("<I", header, 128)[0] if header_size >= 132 else 0

    def table(i, st):
        off, num, esz = tdesc[3 * i], tdesc[3 * i + 1], tdesc[3 * i + 2]
        if esz != st.size:
            raise LpError("table %d entry size %d != %d" % (i, esz, st.size))
        return [st.unpack_from(tables, off + k * esz) for k in range(num)]

    parts = [{"name": _cstr(p[0]), "attributes": p[1], "first_extent": p[2], "num_extents": p[3], "group": p[4]}
             for p in table(0, _PART)]
    exts = [{"num_sectors": e[0], "target_type": e[1], "target_data": e[2], "target_source": e[3]}
            for e in table(1, _EXT)]
    groups = [{"name": _cstr(g[0]), "flags": g[1], "maximum_size": g[2]} for g in table(2, _GROUP)]
    bdevs = [{"first_logical_sector": b[0], "alignment": b[1], "alignment_offset": b[2], "size": b[3],
              "partition_name": _cstr(b[4]), "flags": b[5]} for b in table(3, _BDEV)]
    for p in parts:
        p["extents"] = exts[p["first_extent"]:p["first_extent"] + p["num_extents"]]
        p["group_name"] = groups[p["group"]]["name"]
    return {"major": major, "minor": minor, "header_size": header_size, "flags": flags, "raw_header": header,
            "partitions": parts, "groups": groups, "block_devices": bdevs,
            "blob_sha256": hashlib.sha256(header + tables).hexdigest()}


def lp_read_slot(head, slot, backup=False):
    geom = lp_geometry(head)
    off = lp_slot_offsets(geom, slot)[1 if backup else 0]
    return lp_parse(head[off:off + geom["metadata_max_size"]])


def lp_serialize(md):
    """Serialize a metadata dict (partitions with inline extents) the way liblp's SerializeMetadata does."""
    pbytes, ebytes = bytearray(), bytearray()
    group_index = {g["name"]: i for i, g in enumerate(md["groups"])}
    ecount = 0
    for p in md["partitions"]:
        name = p["name"].encode("ascii")
        if len(name) > 35:
            raise LpError("partition name too long: %s" % p["name"])
        # liblp Export(): first_extent_index = number of extents written so far (also for 0-extent partitions)
        pbytes += _PART.pack(name, p["attributes"], ecount, len(p["extents"]), group_index[p["group_name"]])
        for e in p["extents"]:
            ebytes += _EXT.pack(e["num_sectors"], e["target_type"], e["target_data"], e["target_source"])
        ecount += len(p["extents"])
    gbytes = b"".join(_GROUP.pack(g["name"].encode("ascii"), g["flags"], g["maximum_size"]) for g in md["groups"])
    bbytes = b"".join(_BDEV.pack(b["first_logical_sector"], b["alignment"], b["alignment_offset"], b["size"],
                                 b["partition_name"].encode("ascii"), b["flags"]) for b in md["block_devices"])
    tables = bytes(pbytes + ebytes + gbytes + bbytes)
    desc = [0, len(md["partitions"]), _PART.size,
            len(pbytes), ecount, _EXT.size,
            len(pbytes) + len(ebytes), len(md["groups"]), _GROUP.size,
            len(pbytes) + len(ebytes) + len(gbytes), len(md["block_devices"]), _BDEV.size]
    header = bytearray(md["raw_header"])  # keeps version, header_size, reserved bytes
    _HDR_V10_0.pack_into(header, 0, LP_HEADER_MAGIC, md["major"], md["minor"], md["header_size"], b"\0" * 32,
                         len(tables), hashlib.sha256(tables).digest(), *desc)
    if md["header_size"] >= 132:
        struct.pack_into("<I", header, 128, md["flags"])
    struct.pack_into("<32s", header, 12, hashlib.sha256(bytes(header)).digest())
    return bytes(header) + tables


def _extent_ranges(md):
    out = []
    for p in md["partitions"]:
        for e in p["extents"]:
            if e["target_type"] == 0:
                out.append((e["target_data"], e["target_data"] + e["num_sectors"], p["name"]))
    return out


def lp_plan_inactive(head, image_size, target_suffix="_b", source_suffix="_a", fresh=("system",),
                     image_name="system"):
    """Plan the LP table for the INACTIVE metadata slot.

    VAB-style layout (the shape XGIMI's own OTAs leave behind): every <name>_a partition of
    the source table becomes <name>_b in the target group. Partitions named in `fresh` get NEW extents in free space
    that no extent of ANY current metadata slot uses; all others share the _a extents (read-only erofs, never
    written by Lumen). The _a entries are left out of the target table, as in a VAB target table.

    Returns (plan_dict, blob). Raises LpError if anything does not fit or would overlap.
    """
    geom = lp_geometry(head)
    src_slot = 0 if source_suffix == "_a" else 1
    dst_slot = 1 - src_slot
    src = lp_read_slot(head, src_slot)
    if not src["flags"] & HEADER_FLAG_VIRTUAL_AB:
        raise LpError("source table is not a virtual A/B table (flags 0x%x)" % src["flags"])
    if any(p["name"].endswith("-cow") for p in src["partitions"]):
        raise LpError("source table has -cow partitions: an update or merge is pending or stale")
    if len(src["block_devices"]) != 1:
        raise LpError("expected one block device (super), found %d" % len(src["block_devices"]))
    bdev = src["block_devices"][0]
    align = max(bdev["alignment"] // LP_SECTOR, 1)
    block = geom["logical_block_size"]
    image_bytes = (image_size + block - 1) // block * block
    need = image_bytes // LP_SECTOR

    # Busy = every linear extent named by every metadata slot that parses (primary copies).
    busy = []
    tables = {}
    for s in range(geom["metadata_slot_count"]):
        try:
            t = lp_read_slot(head, s)
        except LpError:
            continue
        tables[s] = t
        busy.extend(_extent_ranges(t))
    busy.sort()
    start = bdev["first_logical_sector"]
    end = bdev["size"] // LP_SECTOR
    cursor, placed = start, None
    for b0, b1, _ in busy + [(end, end, "<end>")]:
        cand = (cursor + align - 1) // align * align
        if cand + need <= b0:
            placed = cand
            break
        cursor = max(cursor, b1)
    if placed is None or placed + need > end:
        raise LpError("no free region of %d bytes in super" % image_bytes)

    groups = [dict(g) for g in src["groups"]]
    gmax = {g["name"]: g["maximum_size"] for g in groups}
    parts, sizes = [], {}
    for p in src["partitions"]:
        if not p["name"].endswith(source_suffix):
            if p["name"].endswith(target_suffix):
                continue  # replaced below
            parts.append(dict(p))
            continue
        base = p["name"][:-len(source_suffix)]
        gname = p["group_name"]
        if gname.endswith(source_suffix):
            gname = gname[:-len(source_suffix)] + target_suffix
        if gname not in gmax:
            raise LpError("target group %s missing" % gname)
        if base in fresh:
            extents = [{"num_sectors": need, "target_type": 0, "target_data": placed,
                        "target_source": 0}]
        else:
            extents = [dict(e) for e in p["extents"]]
        q = {"name": base + target_suffix, "attributes": p["attributes"], "extents": extents, "group_name": gname}
        parts.append(q)
        sizes[gname] = sizes.get(gname, 0) + sum(e["num_sectors"] for e in extents) * LP_SECTOR
    for g, used in sizes.items():
        if gmax[g] and used > gmax[g]:
            raise LpError("group %s would hold %d bytes > maximum %d" % (g, used, gmax[g]))
    if image_name not in fresh:
        raise LpError("the image partition must be planned fresh")
    md = {"major": src["major"], "minor": src["minor"], "header_size": src["header_size"], "flags": src["flags"],
          "raw_header": src["raw_header"], "partitions": parts, "groups": groups,
          "block_devices": [dict(b) for b in src["block_devices"]]}
    blob = lp_serialize(md)
    if len(blob) > geom["metadata_max_size"]:
        raise LpError("new table %d bytes > metadata_max_size" % len(blob))
    check = lp_parse(blob)  # round trip
    new_range = (placed, placed + need)
    for b0, b1, who in busy:
        if b0 < new_range[1] and new_range[0] < b1:
            raise LpError("planned extent overlaps %s" % who)
    prim, back = lp_slot_offsets(geom, dst_slot)
    plan = {
        "source_slot": src_slot, "target_slot": dst_slot,
        "source_table_sha256": src["blob_sha256"],
        "current_target_table_sha256": tables.get(dst_slot, {}).get("blob_sha256", "unparseable"),
        "new_table_sha256": check["blob_sha256"], "new_table_size": len(blob),
        "primary_offset": prim, "backup_offset": back, "metadata_max_size": geom["metadata_max_size"],
        "image_partition": image_name + target_suffix, "image_bytes": image_bytes,
        "image_start_sector": placed, "image_num_sectors": need,
        "shared": sorted(p["name"] for p in parts if p["name"].endswith(target_suffix)
                         and p["name"][:-len(target_suffix)] not in fresh),
        "partitions": [(p["name"], p["group_name"], [(e["target_data"], e["num_sectors"]) for e in p["extents"]])
                       for p in parts],
    }
    return plan, blob


def described(md):
    """every field of a table, as LpTest writes it down"""
    out = ["%d.%d %d %d" % (md["major"], md["minor"], md["header_size"], md["flags"])]
    for p in md["partitions"]:
        ext = " ".join("%d:%d:%d:%d" % (e["num_sectors"], e["target_type"], e["target_data"], e["target_source"]) for e in p["extents"])
        out.append("partition %s %s %d [%s]" % (p["name"], p["group_name"], p["attributes"], ext))
    out += ["group %s %d %d" % (g["name"], g["flags"], g["maximum_size"]) for g in md["groups"]]
    out += ["device %s %d %d %d %d %d" % (b["partition_name"], b["first_logical_sector"], b["alignment"], b["alignment_offset"], b["size"], b["flags"])
            for b in md["block_devices"]]
    return "; ".join(out)


if __name__ == "__main__":
    if sys.argv[1] == "tables":
        for line in open(sys.argv[2], encoding="ascii"):
            blob = bytes.fromhex(line.strip())
            table = lp_parse(blob)
            print("%s %s %s" % (table["blob_sha256"], lp_serialize(table) == blob, described(table)))
    else:
        with open(sys.argv[1], "rb") as f:
            made, _ = lp_plan_inactive(f.read(), int(sys.argv[2]))
        print(made["new_table_sha256"], made["image_start_sector"])
