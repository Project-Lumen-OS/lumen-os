#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""build_info.py: BUILD_INFO.txt of a release, out of the receipt of the build and the image itself.

    python3 -B tools/release/build_info.py CODENAME VERSION IMAGE [--summary FILE] [--dump DUMP_EROFS] > KIT/BUILD_INFO.txt

The build leaves summary.tsv beside the image (image-plan/README.md). source_gate.sh wants the commit out of BUILD_INFO.txt before
anything is published, and publish.sh puts the lines that are public on the release. ota.sh kit writes it. Every line is asked twice
where both know it: a receipt of another image, version, model or commit is refused, and so is a checking build.

  tag bid build_id version version_code ota_channel codename model source_commit base_sha256 base_build_id image size sha256
  source_date_epoch uuid

size and sha256 are those of the signed image as the build packed it. The system_dsu.img of Lumen OS Live is this image with an AVB
footer behind it, so its first `size` bytes have that sha256.
"""
import argparse
import os
import re
import sys

sys.dont_write_bytecode = True
H = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(H))
sys.path[:0] = [H, os.path.join(G, "release", "ota")]
import check_finished  # noqa: E402
import image_policy  # noqa: E402
import image_tree  # noqa: E402
import model  # noqa: E402
import ota_conf  # noqa: E402


def info(codename, version, img, rec, props):
    """-> [(key, value)]; ValueError with everything that does not fit"""
    f, errs = model.facts(codename, version), []

    def same(what, said, want):
        if said != want or not want:
            errs.append("%s is %s in one place and %s in the other" % (what, said or "missing", want or "missing"))
        return want
    channel = re.search(r"/update-([a-z0-9-]+)\.json$", props.get("ro.lumen.ota.manifest_url", ""))
    out = [
        ("tag", f["TAG"]),
        ("bid", rec.one("layer-version", 1)),
        ("build_id", props.get("ro.lumen.build_id")),
        ("version", same("the version", rec.one("layer-version"), version)),
        ("version_code", same("the version code", props.get("ro.lumen.version_code"), image_policy.version_code(f["CODENAME"], version))),
        ("ota_channel", channel.group(1) if channel and f["KIND"] == "ota" else ""),
        ("codename", same("the model", (rec.one("pair") or "").rsplit("-", 1)[0], f["CODENAME"])),
        ("model", f["MODEL"]),
        ("source_commit", same("the commit", props.get("ro.lumen.source_commit"), rec.one("layer-source-commit"))),
        ("base_sha256", rec.one("base")),
        ("base_build_id", props.get("ro.lumen.base_build_id", "")),
        ("image", f["IMAGE"] if f["KIND"] != "trial" else "system.img"),
        ("size", same("the size of the image", str(os.path.getsize(img)), rec.one("image", 1))),
        ("sha256", same("the sha256 of the image", check_finished.sha256_file(img), rec.one("image"))),
        ("source_date_epoch", rec.one("epoch")),
        ("uuid", rec.one("uuid")),
    ]
    same("ro.lumen.version of the image", props.get("ro.lumen.version"), version)
    if not rec.one("release-candidate"):
        errs.append("the receipt is that of a checking build")
    errs += ["the receipt has no %s" % k for k, v in out if v is None]
    if errs:
        raise ValueError("; ".join(errs))
    return [(k, v) for k, v in out if v]


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("codename")
    ap.add_argument("version")
    ap.add_argument("image")
    ap.add_argument("--summary", help="the receipt (default: summary.tsv beside the image)")
    ap.add_argument("--dump")
    a = ap.parse_args(argv)
    try:
        rec = check_finished.Receipt(a.summary) if a.summary else check_finished.receipt_of(a.image)
        if rec is None:
            raise ValueError("no summary.tsv beside %s" % a.image)
        rows = info(a.codename, a.version, a.image, rec, image_tree.open_image(a.image, a.dump).props())
    except (OSError, RuntimeError, ValueError, ota_conf.OtaError, image_policy.PolicyError) as e:
        print("build_info: %s" % e, file=sys.stderr)
        return 1
    print("\n".join("%s=%s" % r for r in rows))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
