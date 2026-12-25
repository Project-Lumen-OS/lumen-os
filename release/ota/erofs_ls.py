#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""erofs_ls.py: what lies in an erofs image by dump.erofs --ls (read only), for image_tree.py, check_release_assets.py and
delta_proof.py."""
import re
import subprocess

KINDS = {1: "file", 2: "dir", 7: "link"}   # the file types of a directory entry of erofs, any other one is "other"


def erofs_nodes(img, dump):
    """Yield (path, kind, nid) of everything in an erofs image but its root (dump.erofs --ls, read only; works on a
    case-insensitive file system of macOS, unlike fsck.erofs --extract)."""
    todo = [("", None)]                                # root: --path=/
    while todo:
        path, nid = todo.pop()
        args = [dump, "--ls"] + (["--nid=%d" % nid] if nid is not None else ["--path=/"]) + [img]
        r = subprocess.run(args, capture_output=True, text=True, errors="surrogateescape")
        if r.returncode:
            raise RuntimeError(f"dump.erofs --ls {path or '/'}: {r.stderr[-200:]}")
        rows = r.stdout.split("NID TYPE  FILENAME", 1)
        if len(rows) != 2:
            raise RuntimeError(f"dump.erofs --ls {path or '/'}: unexpected output")
        for line in rows[1].splitlines():
            m = re.match(r"^\s*(\d+)\s+(\d+)\s+(.*)$", line)
            if not m or m.group(3) in (".", ".."):
                continue
            child, kind = path + "/" + m.group(3), KINDS.get(int(m.group(2)), "other")
            if kind == "dir":
                todo.append((child, int(m.group(1))))
            yield child.lstrip("/"), kind, int(m.group(1))


def erofs_files(img, dump):
    """Yield (path, nid) of every regular file of an erofs image."""
    return ((path, nid) for path, kind, nid in erofs_nodes(img, dump) if kind == "file")
