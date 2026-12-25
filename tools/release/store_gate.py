#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""store_gate.py CODENAME [--live-base URL | --v3 FILE --v4 FILE] [--cert PEM] [--table TSV]

The Store side of a release of a bare image (2026-12-16: Lumen AirPlay, Lumen Play and the network API app left
every image; users install them from Lumen Store). Such a release goes out only while Lumen Store serves each app of
devices/_image/bare_apps.tsv for the model, at least its min_version_code:
  - store/v3 (format 3, the Stores of the images that still carry the apps in /system), when v3 names the model at
    all: a preinstalled app with a build for the model, so those units take a Store copy first (an update in /data
    survives the image that drops the system copy; a system copy never updated goes with its data);
  - store/v4 (format 4, the Store of the bare image): an app the Store installs (not preinstalled) with a build for
    the model.
Each catalog must be signed as the Store checks it (catalog.json.sig: RSA PKCS#1 v1.5 over SHA-256 of the file, the
Lumen module key; openssl dgst -verify against --cert, default keys/public/lumen-module.x509.pem).
--live-base URL reads URL/v3/catalog.json and URL/v4/catalog.json (+ .sig; default https://api.lumen-os.net/store);
--v3 FILE --v4 FILE read files (FILE.sig beside each). Prints STORE_GATE_OK, or one STORE_GATE: line per missing piece
and exits 1. publish.sh runs it in its preflight (tools/release/README.md).
"""
import json
import os
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
TABLE = os.path.join(ROOT, "devices", "_image", "bare_apps.tsv")
CERT = os.path.join(ROOT, "keys", "public", "lumen-module.x509.pem")
LIVE = "https://api.lumen-os.net/store"
FORMATS = {"v3": 3, "v4": 4}


def table(path):
    """[(id, package, min_version_code)] of bare_apps.tsv."""
    rows = []
    for n, line in enumerate(open(path, encoding="utf-8"), 1):
        if not line.strip() or line.startswith("#"):
            continue
        f = line.rstrip("\n").split("\t")
        if len(f) < 3 or not f[2].isdigit():
            raise SystemExit("%s:%d: id, package, min_version_code, what" % (path, n))
        rows.append((f[0], f[1], int(f[2])))
    return rows


def signed(data, sig, cert):
    """True when sig is an RSA SHA-256 signature of data by the key of the PEM certificate cert (openssl)."""
    with tempfile.TemporaryDirectory() as t:
        d, s, pub = (os.path.join(t, n) for n in ("data", "sig", "pub.pem"))
        open(d, "wb").write(data)
        open(s, "wb").write(sig)
        k = subprocess.run(["openssl", "x509", "-in", cert, "-pubkey", "-noout"], capture_output=True)
        if k.returncode != 0:
            raise SystemExit("store_gate: cannot read the certificate %s" % cert)
        open(pub, "wb").write(k.stdout)
        r = subprocess.run(["openssl", "dgst", "-sha256", "-verify", pub, "-signature", s, d], capture_output=True)
        return r.returncode == 0


def fetch(url, tries=4):
    """The bytes at url, or None for a 404. Any other answer says nothing about the catalog: it is asked again, and then named.
    Paced, the api vhost limits a client (STORE_GATE_PAUSE: seconds of a step, 1.2 by default; a test sets 0)."""
    why = None
    for n in range(tries):
        time.sleep(float(os.environ.get("STORE_GATE_PAUSE", "1.2")) * (n + 1))
        try:
            with urllib.request.urlopen(url + "?t=%d" % time.time(), timeout=60) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            why = e
        except OSError as e:   # no network, no name, a timeout, a certificate that this computer does not trust
            why = e
    raise SystemExit("store_gate: %s cannot be read, so nothing is known about the Store: %s" % (url, why))


def builds_for(entry, code):
    return [b for b in entry.get("builds", []) if "*" in b.get("models", []) or code in b.get("models", [])]


def names_model(catalog, code):
    """True when a build of the catalog names the model itself (not only "*"): units of it read this catalog."""
    return any(code in b.get("models", []) for m in catalog.get("modules", []) for b in m.get("builds", []))


def check(code, catalogs, rows):
    """The missing pieces for model code (empty = the release may go); catalogs: {"v3": dict|None, "v4": dict|None}
    (None = absent or not signed)."""
    out = []
    for where in ("v3", "v4"):
        c = catalogs.get(where)
        if c is None:
            out.append("store/%s: no catalog signed by the module key" % where)
            continue
        if c.get("format") != FORMATS[where]:
            out.append("store/%s: format %s, not %d" % (where, c.get("format"), FORMATS[where]))
            continue
        if where == "v3" and not names_model(c, code):
            continue                           # no unit of this model reads v3: nothing to carry over
        for app_id, pkg, least in rows:
            m = [e for e in c.get("modules", []) if e.get("package") == pkg]
            pre = where == "v3"
            what = "a preinstalled app" if pre else "an app the Store installs"
            if not m or m[0].get("kind") != "app" or bool(m[0].get("preinstalled", False)) != pre:
                out.append("store/%s: %s (%s) is not %s" % (where, app_id, pkg, what))
                continue
            got = [b.get("version_code", 0) for b in builds_for(m[0], code)]
            if not got:
                out.append("store/%s: %s has no build for %s" % (where, app_id, code))
            elif max(got) < least:
                out.append("store/%s: %s for %s is %d, needs %d or newer (bare_apps.tsv)" % (where, app_id, code,
                                                                                         max(got), least))
    return out


def load(path_or_url, cert, remote):
    data = fetch(path_or_url) if remote else (open(path_or_url, "rb").read() if os.path.isfile(path_or_url) else None)
    sig = fetch(path_or_url + ".sig") if remote else (
        open(path_or_url + ".sig", "rb").read() if os.path.isfile(path_or_url + ".sig") else None)
    if data is None or sig is None or not signed(data, sig, cert):
        return None
    try:
        return json.loads(data.decode("utf-8"))
    except ValueError:
        return None


def main(argv):
    if not argv or argv[0].startswith("-"):
        raise SystemExit(__doc__.strip().splitlines()[0])
    code, opts = argv[0], {}
    i = 1
    while i < len(argv):
        if argv[i] not in ("--live-base", "--v3", "--v4", "--cert", "--table") or i + 1 >= len(argv):
            raise SystemExit("store_gate: unknown or empty option %s" % argv[i])
        opts[argv[i]] = argv[i + 1]
        i += 2
    cert = opts.get("--cert", CERT)
    rows = table(opts.get("--table", TABLE))
    if "--v3" in opts or "--v4" in opts:
        cats = {w: load(opts["--" + w], cert, False) if ("--" + w) in opts else None for w in ("v3", "v4")}
    else:
        base = opts.get("--live-base", LIVE).rstrip("/")
        cats = {w: load("%s/%s/catalog.json" % (base, w), cert, True) for w in ("v3", "v4")}
    bad = check(code, cats, rows)
    for b in bad:
        print("STORE_GATE: %s" % b)
    if bad:
        print("STORE_GATE_RED %s: a bare image goes out only after Lumen Store serves %s (devices/_image/bare_apps.tsv)"
              % (code, ", ".join(r[0] for r in rows)))
        return 1
    print("STORE_GATE_OK %s: %s in store/v3 (where it names %s) and store/v4" % (code, ", ".join(r[0] for r in rows), code))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
