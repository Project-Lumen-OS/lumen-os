#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""framework.py: the services.jar fix of a Lumen base in an image (tools/base_patch/services.py builds the files and
pins them in tools/base_patch/framework.tsv, one set per base: z9x, p6, rs30).

A device names its base with framework=BASE in build.conf. build.py stages framework.tsv and the base's pinned files
(services.jar, services.jar.prof, services.jar.bprof and oat/<isa>/services.odex, .vdex, .art from
build/base_patch/services/BASE, made on builder-llm by services.py build) flat into the build's in/, checked against
their pins. The recipe puts them over the base's own files with ONE step:

  framework BASE {sys}       a tree: each base file must be the pinned base file, it is overwritten in place (maintainer,
                             mode and SELinux label of the base file stay), then checked against its pin
  tar_framework BASE         a tar base (the Z9X): the files as tar members over the base's (mode 644)

The image check takes the paths and pins from expected(IN): build-logic/image/verify.py (replace-framework of the HB
and X50 family recipes; the RS 20 recipe is content-addressed by IN).
"""
import hashlib
import os

TABLE = "framework.tsv"


class FrameworkError(Exception):
    pass


def sha256(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def load(table):
    """{base: [(image path, base sha256, patched sha256)]} of framework.tsv"""
    out = {}
    for line in open(table, encoding="utf-8"):
        f = line.rstrip("\n").split("\t")
        if line.startswith("#") or not line.strip():
            continue
        if f[0] == "base":
            out.setdefault(f[1], [])
        elif f[0] == "file":
            if len(f) != 5 or f[4] == "PENDING":
                raise FrameworkError("%s: file row without a patched pin: %s" % (table, line.strip()))
            out[f[1]].append((f[2], f[3], f[4]))
    return out


def rows(table, base):
    b = load(table).get(base)
    if not b:
        raise FrameworkError("no base %s in %s" % (base, table))
    names = [os.path.basename(p) for p, _, _ in b]
    if len(set(names)) != len(names):
        raise FrameworkError("%s: two files of base %s share a name (they are staged flat)" % (table, base))
    return b


def staged(root, base):
    """The repo-side files build.py stages for BASE: framework.tsv, then each built file, checked against its pin."""
    table = os.path.join(root, "tools", "base_patch", TABLE)
    out = [table]
    for p, _, want in rows(table, base):
        f = os.path.join(root, "build", "base_patch", "services", base, p)
        if not os.path.isfile(f):
            raise FrameworkError("%s missing: run tools/base_patch/services.py build %s on builder-llm" % (f, base))
        if sha256(f) != want:
            raise FrameworkError("%s: sha256 %s, framework.tsv pins %s" % (f, sha256(f), want))
        out.append(f)
    return out


def plan(indir, base):
    """[(image path, staged file, base sha256, patched sha256)] of BASE, each staged file checked against its pin"""
    out = []
    for p, old, new in rows(os.path.join(indir, TABLE), base):
        src = os.path.join(indir, os.path.basename(p))
        if not os.path.isfile(src) or sha256(src) != new:
            raise FrameworkError("%s: not the pinned %s of base %s" % (src, p, base))
        out.append((p, src, old, new))
    return out


def expected(indir):
    """{image path: (staged file, patched sha256)} of the base staged in indir ({} when none is): the image checks"""
    table = os.path.join(indir, TABLE)
    if not os.path.isfile(table):
        return {}
    jar = os.path.join(indir, "services.jar")
    have = sha256(jar) if os.path.isfile(jar) else None
    for base, files in load(table).items():
        if any(p.endswith("/services.jar") and new == have for p, _, new in files):
            return {p: (src, new) for p, src, _, new in plan(indir, base)}
    raise FrameworkError("%s: the staged services.jar is the fix of no base" % indir)
