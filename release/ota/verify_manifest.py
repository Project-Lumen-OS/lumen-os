#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""verify_manifest.py: check an update manifest exactly like the updater does (public certificate only). One program
for every update_engine model (docs/architecture/OTA_CLIENT.md, section 4).

    verify_manifest.py update-<channel>.json [--sig FILE] [--cert PEM|otacerts.zip] [--zips DIR] [--delta-only]
                                                                                         the Z9X (no ota.conf)
    verify_manifest.py --device CODENAME [--root DIR] update-<channel>.json [--sig FILE] [--cert PEM|otacerts.zip]
                       [--zips DIR]                                      a model with devices/<codename>/ota.conf

Both check the RSA-SHA256 signature with the model's OTA certificate (or --cert: a certificate, or an otacerts.zip,
whose FIRST entry is used, as the updater's Trust does), the schema fields the updater needs, the file name
update-<channel>.json, a full package, a delta with from_build_id, and with --zips every package of the manifest
present in DIR (no silent skip): its sha256 and the payload at payload_offset.
The Z9X: certificate tools/sign/release_certs/ota.x509.pem ($LUMEN_RELEASE_CERTS), device z9x. Fails on any PRIVATE
package (make_ota.py --private): by URL name, and with --zips by the lumen-variant=private marker in the zip's
META-INF/com/android/metadata. --delta-only accepts a manifest without a full package (a release of clean deltas,
make_ota.py --clean-delta). With --zips every package's lumen-edition (make_ota.py) must be the channel's edition
(nogms for a channel ending in -nogms, and for the no-Google edition's beta channel public-beta, whose package URLs
must be on the pre-release z9x-<version>, version x.y.z or x.y.z-betaN; a -betaN version only in public-beta).
A --device model: certificate devices/<codename>/certs/ota.x509.pem; device = the ota.conf wire_id, channel = a
registry channel of the device, the version code of the version (O1), every package and side-car URL https on the
device's version tag (https://github.com/<repo>/releases/download/<package_tag>/), package names
lumen-os-<wire id>-<version>-nogms-...; with --zips also the size and META-INF/com/android/metadata with
pre-device=<wire id>, lumen-edition=nogms and lumen-device=<wire id>.
As a library: check(dev, manifest, sig, cert, zips=None) -> (errors, manifest dict) for a --device model,
signature_ok(manifest, sig, cert), base_url(dev, version).
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import zipfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
import ota_conf  # noqa: E402

DEFAULT_CERT = os.path.join(os.environ.get("LUMEN_RELEASE_CERTS") or os.path.join(G, "tools", "sign", "release_certs"),
                            "ota.x509.pem")
REQUIRED = ["schema", "device", "channel", "version", "version_code", "build_id", "build_utc",
            "requires", "changelog", "packages"]
PKG = ["type", "url", "size", "sha256", "payload_offset", "payload_size", "metadata_url", "payload_properties"]


def first_cert(cert, tmp):
    """A PEM path: the certificate itself, or the first entry of an otacerts.zip."""
    if not cert.endswith(".zip"):
        return cert
    with zipfile.ZipFile(cert) as z:
        names = z.namelist()
        if not names:
            raise ota_conf.OtaError("%s is empty" % cert)
        pem = os.path.join(tmp, "c.pem")
        open(pem, "wb").write(z.read(names[0]))
    return pem


def signature_ok(manifest, sig, cert):
    tmp = ota_conf.temp_dir()   # removed when the program exits
    try:
        pub = ota_conf.pubkey(first_cert(cert, tmp), tmp)
    except (ota_conf.OtaError, OSError, zipfile.BadZipFile):
        return False
    r = subprocess.run(["openssl", "dgst", "-sha256", "-verify", pub, "-signature", sig, manifest],
                       capture_output=True, text=True)
    return r.returncode == 0


def base_url(dev, version):
    c = dev["ota"]
    return "https://github.com/%s/releases/download/%s/" % (c["repo"], c["package_tag"].replace("{version}", version))


def zip_lines(z):
    """META-INF/com/android/metadata of a package zip as lines, None when it has none."""
    try:
        with zipfile.ZipFile(z) as zz:
            return zz.read("META-INF/com/android/metadata").decode("utf-8", "replace").splitlines()
    except (KeyError, zipfile.BadZipFile):
        return None


def payload_at(z, p, errs):
    with open(z, "rb") as f:
        f.seek(int(p.get("payload_offset") or 0))
        if f.read(4) != b"CrAU":
            errs.append(f"{z}: no payload at offset {p.get('payload_offset')}")


# ------------------------------------------------------------------ the Z9X (no ota.conf)
def z9x_check(manifest, sig, cert, zips=None, delta_only=False):
    """-> (errors, manifest dict)."""
    errs = []
    if not signature_ok(manifest, sig, cert):
        errs.append("signature does not verify")
    m = json.load(open(manifest, encoding="utf-8"))
    for k in REQUIRED:
        if k not in m:
            errs.append(f"missing {k}")
    if m.get("schema") != 1 or m.get("device") != "z9x":
        errs.append("schema must be 1 and device z9x")
    if os.path.basename(manifest) != f"update-{m.get('channel')}.json":
        errs.append(f"file name {os.path.basename(manifest)} != update-{m.get('channel')}.json (channel field)")
    edition = "nogms" if str(m.get("channel", "")).endswith("-nogms") or m.get("channel") == "public-beta" else "gms"
    if "-" in str(m.get("version", "")) and m.get("channel") != "public-beta":
        errs.append(f"version {m.get('version')}: a -betaN version only in the beta channel public-beta")
    if m.get("channel") == "public-beta":
        if not re.fullmatch(r"\d+\.\d{1,2}\.\d{1,2}(-beta[1-9]\d?)?", str(m.get("version", ""))):
            errs.append(f"version {m.get('version')}: a beta is x.y.z or x.y.z-betaN")
        want = f"/releases/download/z9x-{m.get('version')}/"
        for p in m.get("packages", []):
            for k in ("url", "metadata_url"):
                if want not in str(p.get(k, "")):
                    errs.append(f"package {p.get(k)}: a beta package is on the pre-release z9x-{m.get('version')}")
    if not m.get("packages"):
        errs.append("no package")
    elif not any(p.get("type") == "full" for p in m.get("packages", [])) and not delta_only:
        errs.append("no full package (--delta-only for a release of clean deltas)")
    for p in m.get("packages", []):
        for k in PKG:
            if k not in p:
                errs.append(f"package {p.get('url')}: missing {k}")
        if p.get("type") == "delta" and not p.get("from_build_id"):
            errs.append(f"delta {p.get('url')}: no from_build_id")
        if "PRIVATE" in str(p.get("url", "")).upper() or "PRIVATE" in str(p.get("metadata_url", "")).upper():
            errs.append(f"package {p.get('url')}: PRIVATE package in a manifest (MediaTek / XGIMI files)")
        if zips:
            z = os.path.join(zips, os.path.basename(p["url"]))
            if not os.path.exists(z):
                errs.append(f"{z}: listed in the manifest but not in --zips")
            else:
                md = zip_lines(z)
                if md is None:
                    md = ["lumen-variant=unknown"]
                if "lumen-variant=private" in md or "lumen-variant=unknown" in md:
                    errs.append(f"{z}: private / unmarked package (META-INF metadata)")
                if f"lumen-edition={edition}" not in md:
                    errs.append(f"{z}: not lumen-edition={edition} (channel {m.get('channel')})")
                h = hashlib.sha256(open(z, "rb").read()).hexdigest()
                if h != p["sha256"]:
                    errs.append(f"{z}: sha256 mismatch")
                payload_at(z, {"payload_offset": p["payload_offset"]}, errs)
    return errs, m


# ------------------------------------------------------------------ a model with devices/<codename>/ota.conf
def check(dev, manifest, sig, cert, zips=None):
    """-> (errors, manifest dict or {})."""
    c = dev["ota"]
    errs = []
    if not os.path.isfile(sig) or not signature_ok(manifest, sig, cert):
        errs.append("signature does not verify with %s" % os.path.basename(cert))
    try:
        m = json.load(open(manifest, encoding="utf-8"))
    except (OSError, ValueError) as e:
        return errs + ["not a JSON manifest: %s" % e], {}
    if not isinstance(m, dict):
        return errs + ["not a JSON object"], {}
    for k in REQUIRED:
        if k not in m:
            errs.append(f"missing {k}")
    if m.get("schema") != 1 or m.get("device") != c["wire_id"]:
        errs.append(f"schema must be 1 and device {c['wire_id']} (this one: {m.get('device')!r})")
    ch = m.get("channel")
    if ch not in dev["channels"]:
        errs.append(f"channel {ch!r} is not one of {' '.join(dev['channels']) or 'none'} (registry)")
    if os.path.basename(manifest) != f"update-{ch}.json":
        errs.append(f"file name {os.path.basename(manifest)} != update-{ch}.json (channel field)")
    v = str(m.get("version", ""))
    try:
        if m.get("version_code") != ota_conf.version_code(v):
            errs.append(f"version_code {m.get('version_code')} != {ota_conf.version_code(v)} for {v} "
                        "(x*1000000 + y*10000 + z*100 + n)")
    except ota_conf.OtaError as e:
        errs.append(str(e))
    req = m.get("requires") or {}
    if not isinstance(req.get("min_version_code"), int) or not isinstance(req.get("vendor_incremental"), list):
        errs.append("requires needs min_version_code and vendor_incremental")
    base = base_url(dev, v)
    pk = m.get("packages") or []
    if not pk:
        errs.append("no package")
    elif not any(p.get("type") == "full" for p in pk):
        errs.append("no full package")
    pre = f"lumen-os-{c['wire_id']}-{v}-nogms-"
    for p in pk:
        for k in PKG:
            if k not in p:
                errs.append(f"package {p.get('url')}: missing {k}")
        url, murl = str(p.get("url", "")), str(p.get("metadata_url", ""))
        name = url[len(base):] if url.startswith(base) else ""
        if not name or "/" in name:
            errs.append(f"package {url}: not on {base}")
        elif not (name.startswith(pre) and name.endswith("-ota.zip")):
            errs.append(f"package {name}: not {pre}...-ota.zip")
        elif murl != base + name[:-len("-ota.zip")] + "-payload_metadata.bin":
            errs.append(f"package {name}: metadata_url {murl} is not its side-car on the same tag")
        if p.get("type") == "full" and name and name != pre + "full-ota.zip":
            errs.append(f"full package {name}: expected {pre}full-ota.zip")
        if p.get("type") == "delta":
            if not p.get("from_build_id"):
                errs.append(f"delta {url}: no from_build_id")
            if name and not re.fullmatch(re.escape(pre) + r"from-[0-9][A-Za-z0-9.-]*-ota\.zip", name):
                errs.append(f"delta {name}: expected {pre}from-<old version>-ota.zip")
        elif p.get("type") != "full":
            errs.append(f"package {url}: type {p.get('type')!r}")
        if zips and name:
            z = os.path.join(zips, name)
            if not os.path.exists(z):
                errs.append(f"{z}: listed in the manifest but not in --zips")
                continue
            md = zip_lines(z) or []
            for line in (f"pre-device={c['wire_id']}", "lumen-edition=nogms", f"lumen-device={c['wire_id']}"):
                if line not in md:
                    errs.append(f"{z}: no {line} in META-INF/com/android/metadata")
            if hashlib.sha256(open(z, "rb").read()).hexdigest() != p.get("sha256"):
                errs.append(f"{z}: sha256 mismatch")
            if os.path.getsize(z) != p.get("size"):
                errs.append(f"{z}: size mismatch")
            payload_at(z, p, errs)
    return errs, m


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    dev_mode = any(x == "--device" or x.startswith("--device=") for x in argv)
    if dev_mode:
        ap.add_argument("--device", required=True)
        ap.add_argument("--root", default=ota_conf.ROOT, help="the tree whose registry is read (tests: a scratch copy)")
    ap.add_argument("manifest")
    ap.add_argument("--sig")
    ap.add_argument("--cert", default=None if dev_mode else DEFAULT_CERT,
                    help="default devices/<codename>/certs/ota.x509.pem (--device) or tools/sign/release_certs/"
                    "ota.x509.pem; or an otacerts.zip")
    ap.add_argument("--zips")
    if not dev_mode:
        ap.add_argument("--delta-only", action="store_true", help="no full package expected (clean deltas only)")
    a = ap.parse_args(argv)
    if dev_mode:
        try:
            dev = ota_conf.device(os.path.abspath(a.root), a.device)
        except ota_conf.OtaError as e:
            print("ERROR " + str(e))
            print("FAILED")
            return 1
        errs, m = check(dev, a.manifest, a.sig or a.manifest + ".sig", a.cert or ota_conf.tree_cert(dev), a.zips)
    else:
        errs, m = z9x_check(a.manifest, a.sig or a.manifest + ".sig", a.cert, a.zips, a.delta_only)
    for e in errs:
        print("ERROR " + e)
    print("FAILED" if errs else f"OK {m.get('version')} ({m.get('build_id')}), {len(m.get('packages', []))} packages")
    return 1 if errs else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
