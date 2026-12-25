#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""catalogue.py: the lists of Lumen OS Live (tools/devices/installer_catalog.py) made of what is out now, signed and put where the app reads them.

    catalogue.py DIR HANDOVER [--cache FILE]             a dry run: everything but the upload
    catalogue.py DIR HANDOVER [--cache FILE] --really    with GH_TOKEN of an account that may write releases of the installer

  1. the lists that are out now, into DIR/live
  2. the three new ones, into DIR/new. Lists of an earlier call stay as long as they still say what the releases say, so their signature is good too
  3. their signature, asked of the computer with the keys in HANDOVER. Without it this ends with SIGNATURE_WAITS and the exit 3, and the same
     call goes on
  4. with --really: each list with its signature goes up, the one of the newest app first, and has to come back from the public address as it went

A serial never goes back, and a list without a change gets no new one: then nothing is asked for and nothing is written. While a model is between its release and its channel
file, or its stable is half done, the list cannot be made, and this stops with the reason. It ends with CATALOGUE_DRY_RUN_OK, CATALOGUE_OK,
CATALOGUE_SAME or CATALOGUE_STOPPED.
"""
import argparse
import json
import os
import shutil
import sys
import time

sys.dont_write_bytecode = True
H = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(H))
sys.path[:0] = [H, os.path.join(G, "tools", "devices")]
import github  # noqa: E402
import installer_catalog as lists  # noqa: E402
import signature  # noqa: E402
from signature import Refused, need  # noqa: E402

REPO, TAG = "Project-Lumen-OS/lumen-installer", "index"
NAMES = [lists.FILES[v] for v in sorted(lists.FILES, reverse=True)]     # the newest app first


def read(path):
    with open(path, "rb") as f:
        return f.read()


def live(hub, folder, ours):
    """The three lists as everybody gets them now, each held to its signature. One of ours may be out before its list, after a run that was stopped"""
    shutil.rmtree(folder, ignore_errors=True)
    os.makedirs(folder)
    for n in NAMES:
        for x in (n, n + ".sig"):
            data = hub.file(TAG, x)
            need(data is not None, "%s/%s is not out" % (TAG, x))
            with open(os.path.join(folder, x), "wb") as f:
                f.write(data)
        sig, own = os.path.join(folder, n + ".sig"), os.path.join(ours, n + ".sig")
        need(signature.verifies(os.path.join(folder, n), sig, signature.LIST_CERT) or os.path.isfile(own) and read(own) == read(sig), "the live %s has no right signature" % n)


def without_serial(files):
    return {n: dict(json.loads(data), serial=0) for n, data in files.items()}


def make(folder, cache, now):
    """The new lists -> whether they say something else than the live ones"""
    old = {n: read(os.path.join(folder, "live", n)) for n in NAMES}
    said = [json.loads(old[n]) for n in NAMES]
    fresh = lists.build(serial=max([now] + [c["serial"] + 1 for c in said]), net=lists.Net(cache=cache), published=lists.published_rows(*said))
    new = {}
    for v, n in lists.FILES.items():
        one = lists.for_file(fresh, v)
        lists.strict(one, v, ours=True)
        new[n] = lists.dump(one)
    if without_serial(new) == without_serial(old):
        return False
    place = os.path.join(folder, "new")
    if os.path.isdir(place):
        before = {n: read(os.path.join(place, n)) for n in NAMES if os.path.isfile(os.path.join(place, n))}
        if set(before) == set(NAMES) and without_serial(before) == without_serial(new) and all(before[n] == old[n] or json.loads(before[n])["serial"] > c["serial"] for n, c in zip(NAMES, said)):
            return True
        shutil.rmtree(place)
    os.makedirs(place)
    for n, data in new.items():
        with open(os.path.join(place, n), "wb") as f:
            f.write(data)
    return True


def run(folder, handover, cache, hub, really, now=None, say=print):
    """-> False when the lists that are out say all of it already"""
    live(hub, os.path.join(folder, "live"), os.path.join(folder, "new"))
    if not make(folder, cache, int(now or time.time())):
        return False
    place = os.path.join(folder, "new")
    for v, n in lists.FILES.items():
        lists.live_check(json.loads(read(os.path.join(place, n))), v, os.path.join(folder, "live"))
    serial = json.loads(read(os.path.join(place, NAMES[0])))["serial"]
    signature.sign("catalogue", "live", str(serial), signature.LIST_CERT, place, NAMES, handover)
    say("ok   the lists %d are signed" % serial)
    for n in NAMES:
        say("%s put %s with its signature on %s" % ("do" if really else "would", n, TAG))
        if not really:
            continue
        before = hub.file(TAG, n)
        need(before == read(os.path.join(folder, "live", n)), "somebody has changed %s meanwhile, start again" % n)
        for x in (n + ".sig", n) if before != read(os.path.join(place, n)) else ():
            hub.put(TAG, os.path.join(place, x))
        for x in (n, n + ".sig"):
            hub.comes_back(TAG, x, read(os.path.join(place, x)))
        say("ok   public %s" % n)
    return True


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("dir", type=os.path.abspath)
    ap.add_argument("handover")
    ap.add_argument("--cache", help="what was read out of the images before, by their SHA-256 (the default of installer_catalog.py)")
    ap.add_argument("--really", action="store_true")
    a = ap.parse_args(argv)
    try:
        need(not a.really or os.environ.get("GH_TOKEN"), "GH_TOKEN is not set")
        os.makedirs(a.dir, exist_ok=True)
        changed = run(a.dir, a.handover, a.cache, github.GitHub(REPO), a.really)
    except signature.Waits as e:
        print("SIGNATURE_WAITS %s" % e)
        return 3
    except (Refused, github.Failed, OSError, ValueError, KeyError, TypeError, SystemExit) as e:
        print("CATALOGUE_STOPPED: %s" % ("the reason is above" if isinstance(e, SystemExit) and not isinstance(e.code, str) else e))
        return 1
    print("CATALOGUE_SAME" if not changed else "CATALOGUE_OK" if a.really else "CATALOGUE_DRY_RUN_OK")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
