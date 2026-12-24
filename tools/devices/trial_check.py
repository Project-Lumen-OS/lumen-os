#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""trial_check.py: does a trial run of a Lumen OS build get what an install of the same build gets?

An install puts the system image next to the partitions the installer makes from the user's own stock system:
lumen_blobs (the MediaTek / XGIMI files of the model's allow-list: codecs, the VNDK libstagefright_foundation, the audio
policy, on the X50 family the eye-protection drawer) and, after a yes to Google, lumen_gapps_addon. A trial run starts the
same image from /data on top of the stock slot and has neither partition. The image itself is the same, so the only
way a trial gets the vendor files is the image's boot reader taking them read-only from the stock slot
(release/ota/image/lumen_blobs.sh, its trial path; the model is data: blobs.conf and the allow-list the installer uses).
An image without that reader gives a trial with no vendor sound path and no secure video, on the Z9X HB also no
hardware video decoders and a frozen first HDMI frame. Google services are never in a trial.

This looks the reader up in the image (erofs path lookups, over HTTP ranges for a published build: a few hundred
kilobytes per image, nothing downloaded whole):

  trial_check.py image FILE                  one image file
  trial_check.py catalog FILE [--from DIR]   every trial build of a Lumen Installer catalog (catalog-v2.json); --from
                                             reads DIR/<tag>/<name> instead of the release URL
One line per build:  TRIAL <model> <channel> <version> vendor=stock|none|unknown google=install|none <how>
  vendor=stock    the trial reads the vendor files from the stock slot, as the install's lumen_blobs has them
  vendor=none     the image has no such reader: the trial runs without them
  vendor=unknown  the image could not be read
  google=install  an install can add Google services (the image has the add-on reader), a trial cannot
Exit 0 when every build gives its trial the vendor files, 1 when one does not or cannot be read, 2 on usage.
"""
import json
import os
import struct
import sys
from pathlib import Path

sys.path.insert(0, str(Path(os.path.abspath(__file__)).parent))
# the image paths of the stock-slot readers (STOCK_READERS) are data of installer_catalog.py, whose catalog build
# refuses a trial build without one
from installer_catalog import Erofs, Net, reader_of  # noqa: E402

GOOGLE_ADDON = "system/etc/init/lumen_gapps_addon.rc"
BLOCK = 1 << 16


def cached(read):
    """read(off, n) through 64 KiB blocks, so a lookup costs a few range requests"""
    blocks = {}

    def get(off, n):
        out = b""
        while n > 0:
            i = off // BLOCK
            if i not in blocks:
                blocks[i] = read(i * BLOCK, BLOCK)
            b = blocks[i][off - i * BLOCK:off - i * BLOCK + n]
            if not b:
                raise OSError("read past the end at %d" % off)
            out += b
            off += len(b)
            n -= len(b)
        return out
    return get


def file_reader(path):
    def read(off, n):
        with open(path, "rb") as f:
            f.seek(off)
            return f.read(n)
    return read


def url_reader(url):
    net = Net()

    def read(off, n):
        try:
            return net._range(url, off, n)
        except OSError:
            # the last block of an image is shorter than a full range
            with net._open(url, {"Range": "bytes=%d-" % off}) as r:
                return r.read(n)
    return read


def verdict(read):
    """(vendor, google, how) of the image behind read(off, n)"""
    try:
        e = Erofs(cached(read))
        how, google = reader_of(e), "install" if e.exists(GOOGLE_ADDON) else "none"
        return ("stock", google, how) if how else ("none", google, "no stock-slot reader")
    except (ValueError, OSError, struct.error) as x:
        return "unknown", "none", "unreadable: %s" % x


def line(model, channel, version, v):
    return "TRIAL %s %s %s vendor=%s google=%s %s" % (model, channel, version, v[0], v[1], v[2])


def source(url, src):
    """the image of a catalog build: its release URL, or DIR/<tag>/<name> with --from"""
    if not src:
        return url_reader(url)
    tag, name = url.rstrip("/").split("/")[-2:]
    return file_reader(os.path.join(src, tag, name))


def main(argv):
    if len(argv) == 2 and argv[0] == "image":
        rows = [("-", "-", os.path.basename(argv[1]), file_reader(argv[1]))]
    elif len(argv) in (2, 4) and argv[0] == "catalog" and (len(argv) == 2 or argv[2] == "--from"):
        src = argv[3] if len(argv) == 4 else None
        with open(argv[1]) as f:
            cat = json.load(f)
        rows = [(m["model"], b["channel"], b["version"], source(b["image"], src))
                for m in cat["models"] for b in m["builds"] if b.get("way") == "trial"]
    else:
        print("usage: trial_check.py image FILE | catalog FILE [--from DIR]", file=sys.stderr)
        return 2
    bad = 0
    for model, channel, version, read in rows:
        v = verdict(read)
        print(line(model, channel, version, v), flush=True)
        bad += v[0] != "stock"
    print("TRIAL_CHECK %s" % ("ok: %d builds" % len(rows) if not bad else
                              "%d of %d builds give a trial without the vendor files" % (bad, len(rows))))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
