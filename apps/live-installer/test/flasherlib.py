# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""flasherlib: the Python reference of the in-trial installer's formats, from the removed LumenFlasher prototype
(stdlib only, no device access; test/run.sh compares the Java LP plan with lp_plan_inactive).

Three formats the flasher must get exactly right, each checked against real stock bytes in the tests:

* bootloader_control (BCAB): the A/B slot block in misc at 0x800, as written by AOSP libboot_control and read by
  the MBOOT U-Boot android_ab code (hardware/interfaces/boot/1.1/default/boot_control/include/private/
  boot_control_definition.h). 32 bytes, CRC32 (zlib) over the first 28.
* AVB footer: the 64-byte "AVBf" footer at the end of a partition image (avbtool add_hashtree_footer) and the
  "AVB0" vbmeta header it points at. Only read here; adding a footer is avbtool's job.
* LP metadata (liblp, metadata_format.h, v10.x): geometry + per-slot metadata in the first 1 MiB of super. The
  flasher plans a new table for the INACTIVE metadata slot only; the running slot's table is never changed.
"""

import hashlib
import struct
import zlib

# --------------------------------------------------------------------------------------------- BCAB (misc 0x800)

BCAB_OFFSET = 2048
BCAB_MAGIC = 0x42414342  # "BCAB" little endian
BCAB_SIZE = 32


class BcabError(ValueError):
    pass


def bcab_decode(raw):
    """Decode the 32-byte bootloader_control. Returns a dict; raises BcabError on bad magic/CRC/size."""
    if len(raw) < BCAB_SIZE:
        raise BcabError("short bootloader_control: %d bytes" % len(raw))
    raw = bytes(raw[:BCAB_SIZE])
    suffix = raw[0:4].split(b"\0")[0].decode("ascii", "replace")
    magic, = struct.unpack_from("<I", raw, 4)
    if magic != BCAB_MAGIC:
        raise BcabError("bad magic 0x%08x" % magic)
    crc_stored, = struct.unpack_from("<I", raw, 28)
    crc_calc = zlib.crc32(raw[:28]) & 0xFFFFFFFF
    if crc_stored != crc_calc:
        raise BcabError("bad crc: stored 0x%08x, computed 0x%08x" % (crc_stored, crc_calc))
    version = raw[8]
    bits = raw[9] | (raw[10] << 8)  # nb_slot:3, recovery_tries_remaining:3, merge_status:3 (packed)
    nb_slot = bits & 0x7
    recovery_tries = (bits >> 3) & 0x7
    merge_status = (bits >> 6) & 0x7
    slots = []
    for i in range(4):
        b0, b1 = raw[12 + 2 * i], raw[13 + 2 * i]
        slots.append({
            "priority": b0 & 0xF,
            "tries_remaining": (b0 >> 4) & 0x7,
            "successful_boot": (b0 >> 7) & 0x1,
            "verity_corrupted": b1 & 0x1,
        })
    return {
        "slot_suffix": suffix, "version": version, "nb_slot": nb_slot,
        "recovery_tries_remaining": recovery_tries, "merge_status": merge_status,
        "slots": slots[:max(nb_slot, 0)], "crc": crc_stored,
    }


def bcab_encode(state, template):
    """Re-encode a decoded state over the original 32 bytes (reserved bytes kept), with a fresh CRC."""
    out = bytearray(template[:BCAB_SIZE])
    if len(out) != BCAB_SIZE:
        raise BcabError("template must be 32 bytes")
    for i, s in enumerate(state["slots"]):
        if not (0 <= s["priority"] <= 15 and 0 <= s["tries_remaining"] <= 7):
            raise BcabError("slot %d out of range" % i)
        out[12 + 2 * i] = (s["priority"] & 0xF) | ((s["tries_remaining"] & 0x7) << 4) | ((s["successful_boot"] & 1) << 7)
        out[13 + 2 * i] = (out[13 + 2 * i] & 0xFE) | (s["verity_corrupted"] & 1)
    struct.pack_into("<I", out, 28, zlib.crc32(bytes(out[:28])) & 0xFFFFFFFF)
    return bytes(out)


def bcab_after_set_active(state, slot, current_slot):
    """What AOSP BootControl::SetActiveBootSlot (libboot_control.cpp) leaves behind: the target slot gets priority
    15 and 6 tries; every other slot at 15 drops to 14; successful bits are not touched; verity_corrupted is cleared
    only when the target is not the current slot. Used to PREDICT the HAL's result for the dry run and to check the
    read-back after a real call; the flasher never writes misc itself."""
    import copy
    s = copy.deepcopy(state)
    if not 0 <= slot < s["nb_slot"]:
        raise BcabError("invalid slot %d" % slot)
    for i, info in enumerate(s["slots"]):
        if i != slot and info["priority"] >= 15:
            info["priority"] = 14
    s["slots"][slot]["priority"] = 15
    s["slots"][slot]["tries_remaining"] = 6
    if slot != current_slot:
        s["slots"][slot]["verity_corrupted"] = 0
    return s


def bcab_describe(state):
    names = "abcd"
    parts = []
    for i, s in enumerate(state["slots"]):
        parts.append("%s: priority %d, tries %d, successful %d%s" % (
            names[i], s["priority"], s["tries_remaining"], s["successful_boot"],
            ", verity_corrupted" if s["verity_corrupted"] else ""))
    return "; ".join(parts)

# --------------------------------------------------------------------------------------------- AVB footer

AVB_FOOTER_SIZE = 64


def _avb_footer_from(size, tail, reader):
    if size < AVB_FOOTER_SIZE or len(tail) < AVB_FOOTER_SIZE or tail[0:4] != b"AVBf":
        return None
    # AvbFooter (big endian): magic, version major/minor, original_image_size, vbmeta_offset, vbmeta_size
    major, minor, orig, vb_off, vb_size = struct.unpack(">4xIIQQQ", tail[:36])
    hdr = reader(vb_off, 256)
    info = {"version": "%d.%d" % (major, minor), "image_size": size, "original_image_size": orig,
            "vbmeta_offset": vb_off, "vbmeta_size": vb_size, "vbmeta_magic_ok": hdr[0:4] == b"AVB0",
            "descriptors": []}
    if not info["vbmeta_magic_ok"]:
        return info
    # AvbVBMetaImageHeader: auth block size @12, aux block size @20, algorithm @28, descriptors @96/104, flags @120
    auth_size, aux_size, algorithm = struct.unpack(">QQI", hdr[12:32])
    desc_off, desc_size = struct.unpack(">QQ", hdr[96:112])
    flags, = struct.unpack(">I", hdr[120:124])
    info.update({"auth_block_size": auth_size, "aux_block_size": aux_size, "algorithm": algorithm, "flags": flags})
    aux = reader(vb_off + 256 + auth_size, aux_size)
    pos = desc_off
    while pos + 16 <= desc_off + desc_size and pos + 16 <= len(aux):
        tag, nbf = struct.unpack(">QQ", aux[pos:pos + 16])
        body = aux[pos + 16:pos + 16 + nbf]
        if tag == 1 and len(body) >= 164:    # AvbHashtreeDescriptor: partition_name_len @88, name @164
            name_len, = struct.unpack(">I", body[88:92])
            info["descriptors"].append(("hashtree", body[164:164 + name_len].decode("ascii", "replace")))
        elif tag == 2 and len(body) >= 116:  # AvbHashDescriptor: partition_name_len @40, name @116
            name_len, = struct.unpack(">I", body[40:44])
            info["descriptors"].append(("hash", body[116:116 + name_len].decode("ascii", "replace")))
        pos += 16 + nbf
    return info


def avb_footer(path_or_bytes):
    """Parse the AVB footer at the end of an image (bytes or a path). Returns None when there is no footer."""
    if isinstance(path_or_bytes, (bytes, bytearray)):
        data = bytes(path_or_bytes)
        return _avb_footer_from(len(data), data[-AVB_FOOTER_SIZE:], lambda off, n: data[off:off + n])
    with open(path_or_bytes, "rb") as f:
        f.seek(0, 2)
        size = f.tell()
        if size < AVB_FOOTER_SIZE:
            return None
        f.seek(size - AVB_FOOTER_SIZE)
        tail = f.read(AVB_FOOTER_SIZE)

        def reader(off, n):
            f.seek(off)
            return f.read(n)
        return _avb_footer_from(size, tail, reader)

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


def lp_build_head(md, slot_count=3, max_size=65536, block_size=4096, total=1 << 20):
    """A synthetic super head (geometry + every metadata copy = md) for tests; real heads come from the unit."""
    g = bytearray(_GEOM.pack(LP_GEOMETRY_MAGIC, _GEOM.size, b"\0" * 32, max_size, slot_count, block_size))
    struct.pack_into("<32s", g, 8, hashlib.sha256(bytes(g)).digest())
    head = bytearray(total)
    head[LP_RESERVED:LP_RESERVED + len(g)] = g
    head[LP_RESERVED + LP_GEOMETRY_SIZE:LP_RESERVED + LP_GEOMETRY_SIZE + len(g)] = g
    blob = lp_serialize(md)
    geom = {"metadata_max_size": max_size, "metadata_slot_count": slot_count, "logical_block_size": block_size}
    for s in range(slot_count):
        for off in lp_slot_offsets(geom, s):
            head[off:off + len(blob)] = blob
    return bytes(head)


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
