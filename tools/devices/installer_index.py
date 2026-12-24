#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""installer_index.py: what the registry says about each model for the app Lumen OS Live (formerly Lumen Installer).

The app (https://github.com/Project-Lumen-OS/lumen-installer) knows no model. installer_catalog.py makes the signed
catalog for it and takes the stock rows of each model and its certificates from here. The versions 1.0 to 1.0.2 of the
app read devices.json, the older list that this tool builds and signs itself. It says the same as the installers that
write:

  inputs   devices/<codename>/device.conf      name, models, hardware (board), vendor_firmware, ota_wire_id, channel
           devices/<codename>/installer.conf   status, the release channels, the certificates, texts (this tool's own
                                               file: key=value, '#' comments, data only; keys below)
           apps/live-installer/.../Revisions.java   (via tools/devices/test/dsu_revisions.py) which (model, stock
                                               version) may take the install from the trial (LIVE), the trial and a dry
                                               run only (DRY), nothing (REFUSE); the stock product name of each row
           installer/lib/devices.conf           MODEL_CONFIG (the per-model config folder check), MODELS_NOT_YET
  rules    stock[].install = the LIVE rows, stock[].trial = the LIVE and DRY rows, no other version; refused[] = the
           exact REFUSE rows of a model that has allowed rows (each needs its text here); a model with REFUSE rows only
           (or in MODELS_NOT_YET) is not_yet; product = the rows' product; a profile without rows in the table gets
           every stock version of the registry with install false (the installer in the trial has no table for it);
           every stock version is in the registry's vendor_firmware; device = ota_wire_id; channel in the registry's
           channel list; certificates byte-equal to the files named here.

    installer_index.py build [--serial N] [--out FILE] [--conf CODENAME=FILE ...]
    installer_index.py check FILE [--conf ...]        FILE says the same as a fresh build (the serial aside)
    installer_index.py sign FILE --key PK8            FILE.sig (openssl, RSA PKCS#1 v1.5 SHA-256)
    installer_index.py verify FILE SIG CERT           the signature and the strict format
    installer_index.py start-models PROFILE [FILE]    the models whose trial may start AND whose install is open
    installer_index.py trial-only PROFILE [FILE]      the models whose trial starts, install closed everywhere
installer.conf keys:
  status            supported | not_yet | computer_only
  profile           the profile of the in-trial installer's table (Revisions.java), supported only
  stable_manifest, stable_channel, stable_release, stable_image     the stable channel
  stable_device, beta_device         the manifest's device value, only for a device whose registry entry has no
                                     ota_wire_id yet (else the registry's)
  beta_manifest, beta_channel, beta_release, beta_image             the beta channel (a supported device needs one
                                                                    of the two; with a beta only, the app reads it
                                                                    only when the user chose Beta)
  certs             files (from the root of the tree) of the certificates that sign this device's manifests and SHA256SUMS
  message_en, message_ru                       optional: the text for a not_yet / computer_only device
  refused_<MODEL>_<version>_en / _ru           the text for a refused exact stock version of a supported model
"""
import json
import os
import re
import subprocess
import sys
import time
from pathlib import Path

G = Path(os.path.abspath(__file__)).parents[2]
sys.path.insert(0, str(G / "tools" / "devices"))
sys.path.insert(0, str(G / "tools" / "devices" / "test"))
import devices as registry  # noqa: E402

KIND = "lumen-installer-devices"
CONF_KEYS = {"status", "profile", "stable_manifest", "stable_channel", "stable_release", "stable_image", "stable_device",
             "beta_manifest", "beta_channel", "beta_release", "beta_image", "beta_device", "certs", "message_en",
             "message_ru"}
# an XGIMI model code: a capital letter and four digits (G0111 at home, H0062 overseas)
REFUSED_KEY = re.compile(r"^refused_([A-Z][0-9]{4})_(v[0-9.]+)_(en|ru)$")


def die(msg):
    print("installer_index: " + msg, file=sys.stderr)
    sys.exit(2)


def read_conf(path):
    out = {}
    for n, line in enumerate(registry.layered.read_text(str(path)).splitlines(), 1):
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if "=" not in line:
            die("%s:%d: no '='" % (path, n))
        k, v = line.split("=", 1)
        k, v = k.strip(), v.strip()
        if k not in CONF_KEYS and not REFUSED_KEY.match(k):
            die("%s:%d: unknown key %s" % (path, n, k))
        if k in out:
            die("%s:%d: %s twice" % (path, n, k))
        if "\u2014" in v or "\u2013" in v or ";" in v and k.startswith(("message", "refused")):
            die("%s:%d: no long dashes and no semicolons in a text" % (path, n))
        out[k] = v
    return out


def installer_conf():
    """installer/lib/devices.conf as {id: {KEY: value}}"""
    out = {}
    for line in (G / "installer" / "lib" / "devices.conf").read_text(encoding="utf-8").splitlines():
        m = re.match(r"^([a-z0-9]+)\.([A-Z_0-9]+)=(.*)$", line)
        if m:
            out.setdefault(m.group(1), {})[m.group(2)] = m.group(3)
    return out


def table(profile):
    """the in-trial installer's rows of a profile: [(verdict, model, version or None, product)], [] = no table"""
    rev = G / "apps" / "live-installer" / "src" / "org" / "lumen" / "dsuinstall" / "Revisions.java"
    if not rev.exists():
        die("no %s" % rev)
    import dsu_revisions
    src = rev.read_text(encoding="utf-8")
    if not re.search(r'row\("%s", ' % re.escape(profile), src):
        return []
    rows = dsu_revisions.rows(profile)
    # the product of each row, in the same order (dsu_revisions reads verdicts only)
    prods = re.findall(r'row\("([a-z0-9]+)", "([A-Z][0-9]{4})", [^,]+, (?:ANY|"[0-9.]+"), (?:[^,]+), (null|"[^"]*"),', src)
    prods = [p for p in prods if p[0] == profile]
    if len(prods) != len(rows):
        die("cannot read the products of profile %s (%d rows, %d products)" % (profile, len(rows), len(prods)))
    return [(v, m, ver, None if p[2] == "null" else p[2].strip('"')) for (v, m, ver), p in zip(rows, prods)]


def pem(rel):
    p = G / rel
    if not p.is_file():
        die("certificate %s not found" % rel)
    t = p.read_text(encoding="ascii")
    if not t.startswith("-----BEGIN CERTIFICATE-----"):
        die("%s is not a PEM certificate" % rel)
    return t


def channel(c, which, dev):
    keys = ["%s_%s" % (which, k) for k in ("manifest", "channel", "release", "image")]
    if not any(k in c for k in keys):
        return None
    for k in keys:
        if not c.get(k):
            die("%s: %s missing" % (dev["codename"], k))
    # the registry's channels and OTA wire id; a device whose updater has none yet (a trial-only beta: the registry
    # says channel=none / ota_wire_id=none) names them here (<which>_device), never against a registry value
    regch = [x for x in (dev["channel"] if isinstance(dev["channel"], list) else str(dev["channel"]).split()) if x != "none"]
    wire = dev["ota_wire_id"] if dev["ota_wire_id"] not in ("", "none") else None
    own = c.get(which + "_device")
    # the registry's channel is the update channels, or the release tag prefix (devices.py): one of them must match
    tag = c[which + "_release"].rstrip("/").rsplit("/", 1)[-1]
    if regch and c[which + "_channel"] not in regch and not any(tag.startswith(p + "-") for p in regch):
        die("%s: %s_channel %s (release tag %s) is not in the registry's channel %s" % (dev["codename"], which, c[which + "_channel"], tag, dev["channel"]))
    if wire and own and own != wire:
        die("%s: %s_device %s, the registry's ota_wire_id %s" % (dev["codename"], which, own, wire))
    if not wire and not own:
        die("%s: a release channel needs the registry's ota_wire_id (or %s_device)" % (dev["codename"], which))
    return {"manifest": c[which + "_manifest"], "device": wire or own, "channel": c[which + "_channel"],
            "release": c[which + "_release"], "image": c[which + "_image"]}


def text(c, prefix, what):
    en, ru = c.get(prefix + "_en"), c.get(prefix + "_ru")
    if (en is None) != (ru is None):
        die("%s: %s needs both _en and _ru" % (what, prefix))
    return None if en is None else {"en": en, "ru": ru}


def shown(d, m):
    """the name users see for model code m of registry entry d (devices.py model_name); a code the in-trial table or
    MODELS_NOT_YET names that is no registry model yet: the entry's name with the code"""
    return registry.model_name(d, m) if m in d["models"] else "%s (%s)" % (d["name"], m)


def build(overrides=None, serial=None):
    overrides = overrides or {}
    # the order of the published list: the registry folders by their old names (devices/ALIASES.tsv)
    devs = [d for _, d in sorted(registry.load(str(G)).items(), key=lambda e: registry.layered.old_name(str(G), e[0]))]
    iconf = installer_conf()
    models = []
    for d in devs:
        cpath = overrides.get(d["codename"], G / "devices" / d["codename"] / "installer.conf")
        if not registry.layered.exists(str(cpath)):
            continue
        c = read_conf(cpath)
        st = c.get("status")
        if st not in ("supported", "not_yet", "computer_only"):
            die("%s: status %r" % (cpath, st))
        names = d["models"]
        if st != "supported":
            for m in names:
                e = {"model": m, "name": shown(d, m), "status": st,
                     "board": d["hardware"]}
                t = text(c, "message", d["codename"])
                if t:
                    e["message"] = t
                models.append(e)
            continue
        profile = c.get("profile") or die("%s: profile missing" % cpath)
        rows = table(profile)
        ic = iconf.get(d["installer_id"], {})
        stable = channel(c, "stable", d)
        beta = channel(c, "beta", d)
        if not stable and not beta:
            die("%s: no release channel" % cpath)
        certs = [pem(x) for x in c.get("certs", "").split()]
        if not certs:
            die("%s: certs missing" % cpath)
        table_models = list(dict.fromkeys(m for _, m, _, _ in rows))
        not_yet = ic.get("MODELS_NOT_YET", "").split()
        order = list(dict.fromkeys(list(names) + table_models + not_yet))
        for m in order:
            name = shown(d, m)
            mrows = [r for r in rows if r[1] == m]
            allowed = [r for r in mrows if r[0] in ("live", "dry") and r[2]]
            if rows and (not allowed or m in not_yet):
                if allowed:
                    die("%s: %s has allowed rows in the in-trial table but is in MODELS_NOT_YET" % (d["codename"], m))
                models.append({"model": m, "name": name, "status": "not_yet", "board": d["hardware"]})
                continue
            if m not in names:
                die("%s: %s has allowed rows in the in-trial table but is not a registry model" % (d["codename"], m))
            if rows:
                stock = [{"version": v, "trial": True, "install": verdict == "live"} for verdict, _, v, _ in allowed]
                refused = []
                for verdict, _, v, _ in mrows:
                    if verdict == "refuse" and v:
                        t = text(c, "refused_%s_%s" % (m, v), d["codename"])
                        if not t:
                            die("%s: the refused %s %s needs refused_%s_%s_en and _ru" % (cpath, m, v, m, v))
                        refused.append({"version": v, "message": t})
                prods = {p for _, _, v, p in allowed}
                if len(prods) != 1:
                    die("%s: %s rows give several products %s" % (d["codename"], m, sorted(map(str, prods))))
                product = prods.pop()
            else:
                stock = [{"version": v, "trial": True, "install": False} for v in d["vendor_firmware"]]
                refused, product = [], None
            for s in stock:
                if s["version"] not in d["vendor_firmware"]:
                    die("%s: %s %s is not in the registry's vendor_firmware %s" % (d["codename"], m, s["version"], d["vendor_firmware"]))
            e = {"model": m, "board": d["hardware"], "name": name, "status": "supported", "product": product,
                 "config_check": bool(ic.get("MODEL_CONFIG")), "stock": stock}
            if refused:
                e["refused"] = refused
            e["channels"] = {}
            if stable:
                e["channels"]["stable"] = stable
            if beta:
                e["channels"]["beta"] = beta
            e["certs"] = certs
            models.append(e)
    codes = [e["model"] for e in models]
    if len(codes) != len(set(codes)):
        die("a model code twice: %s" % codes)
    return {"schema": 1, "kind": KIND, "serial": int(serial if serial is not None else time.time()), "models": models}


def dump(ix):
    return (json.dumps(ix, ensure_ascii=False, indent=1) + "\n").encode("utf-8")


def overrides_of(args):
    out = {}
    for i, a in enumerate(args):
        if a == "--conf":
            k, v = args[i + 1].split("=", 1)
            out[k] = v
    return out


def load(path):
    return json.loads(Path(path).read_text(encoding="utf-8"))


def openssl(*a):
    r = subprocess.run(["openssl"] + list(a), capture_output=True)
    return r.returncode, r.stdout + r.stderr


def models_of(ix, profile, want):
    """start-models: trial and install somewhere; trial-only: trial somewhere, install nowhere (of this profile)"""
    devs = [d for _, d in sorted(registry.load(str(G)).items())]
    prof_models = set()
    for d in devs:
        cp = G / "devices" / d["codename"] / "installer.conf"
        if registry.layered.exists(str(cp)) and read_conf(cp).get("profile") == profile:
            prof_models |= set(d["models"]) | {m for _, m, _, _ in table(profile)}
    out = []
    for e in ix["models"]:
        if e["model"] not in prof_models or e["status"] != "supported":
            continue
        trial = any(s["trial"] for s in e["stock"])
        inst = any(s["install"] for s in e["stock"])
        if (want == "start" and trial and inst) or (want == "trial-only" and trial and not inst):
            out.append(e["model"])
    return out


def main(argv):
    if len(argv) < 2:
        sys.exit(__doc__)
    cmd, args = argv[1], argv[2:]
    if cmd == "build":
        serial = int(args[args.index("--serial") + 1]) if "--serial" in args else None
        data = dump(build(overrides_of(args), serial))
        if "--out" in args:
            Path(args[args.index("--out") + 1]).write_bytes(data)
        else:
            sys.stdout.buffer.write(data)
        return 0
    if cmd == "check":
        got = load(args[0])
        want = build(overrides_of(args), got.get("serial", 1))
        if got != want:
            a, b = dump(got).decode().splitlines(), dump(want).decode().splitlines()
            import difflib
            print("\n".join(list(difflib.unified_diff(b, a, "fresh build from the registry", args[0], lineterm=""))[:80]))
            print("installer_index: %s does NOT say what the registry and the in-trial installer say" % args[0])
            return 1
        print("installer_index: %s = the registry + the in-trial installer's table (%d models, serial %s)"
              % (args[0], len(got["models"]), got["serial"]))
        return 0
    if cmd == "sign":
        f, key = args[0], args[args.index("--key") + 1]
        rc, out = openssl("dgst", "-sha256", "-sign", key, "-keyform", "DER", "-out", f + ".sig", f)
        if rc:
            die("openssl sign failed: " + out.decode(errors="replace")[-300:])
        print("installer_index: %s.sig" % f)
        return 0
    if cmd == "verify":
        f, sig, cert = args[0], args[1], args[2]
        rc, pub = openssl("x509", "-in", cert, "-pubkey", "-noout")
        if rc:
            die("cannot read %s" % cert)
        tmp = Path(sig + ".pub.tmp")
        tmp.write_bytes(pub)
        try:
            rc, out = openssl("dgst", "-sha256", "-verify", str(tmp), "-signature", sig, f)
        finally:
            tmp.unlink()
        ix = load(f)
        ok = rc == 0 and ix.get("schema") == 1 and ix.get("kind") == KIND and isinstance(ix.get("serial"), int)
        print("installer_index: %s %s (serial %s, %d models)" % (f, "VERIFIED" if ok else "NOT VERIFIED", ix.get("serial"),
                                                                 len(ix.get("models", []))))
        return 0 if ok else 1
    if cmd in ("start-models", "trial-only"):
        ix = load(args[1]) if len(args) > 1 else build(serial=1)
        print(" ".join(models_of(ix, args[0], "start" if cmd == "start-models" else "trial-only")))
        return 0
    sys.exit(__doc__)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
