#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""model.py: the release facts of one model, read from the registry (devices/README.md), for the shared release kit
(tools/release/README.md). No model is named here: a new model is a new devices/<codename> and no change in this kit.

    python3 tools/release/model.py CODENAME [VERSION]          one KEY=value line each (shell: eval "$(...)")
    python3 tools/release/model.py CODENAME VERSION --json     the same as JSON

Keys: CODENAME MODEL NAME PREFIX KIND (ota: installs and OTA, trial: trial image only, also for a
version that wave.tsv gives out as Lumen OS Live alone, computer: the image and the
computer installer zip of its release, no updates: ota_engine recovery-block, the Play 6) KEYS (the model's key folder,
only on the signing computer) CERT (its public OTA certificate: the first of the Installer's certs, else devices/<codename>/certs, else for
a computer release the first of its catalog certs) SIBLING_CERT
(the OTA certificate of another model of its family: a signature that verifies with it is a wrong-key build) REPO TAG
(and TITLE, both from naming.py) ASSETS (the release assets in upload order) IMAGE (the image asset, the catalog's
image name), for KIND=ota FULL (the full package: named by the wire id with an ota table, by the image without one), for KIND=computer INSTALLER (the installer zip of the image, release/ota/pack_installer.sh) and OTA_KEY
(the key that signs SHA256SUMS), and for KIND=ota: OTA_CONF (yes: the OTA tools run with --device from the model's ota table; no: the
rules of release/ota without --device, with SUPER_GROUP from the build table) OTA_KEY (the private OTA key)
WIRE MANIFEST_TAG CHANNEL_LIST (each release channel as NAME:SHAPE, SHAPE installer = the Lumen Installer file of an
image, updater = the packages file make_manifest.py writes) CHANNELS (their files with the .sig) STABLE_CHANNEL (the
model's own stable channel on MANIFEST_TAG, the catalog's stable_manifest) STABLE_FILES (its file with the .sig) VCODE.
The channels are model data: the Installer's beta channel (catalog beta_manifest, on MANIFEST_TAG) and the updater's
staging channel (ota stage_channel). One file when both are the same channel (it then carries the packages); a model
without an ota table has the Installer's beta channel only, in the packages shape its updater reads. Every model with
updates also has its own stable channel ; a beta publish never writes it
(tools/release/README.md "Stable").
"""
import json
import os
import re
import sys

G = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
sys.path[:0] = [os.path.join(G, "tools", "devices"), os.path.join(G, "release", "ota")]
import devices  # noqa: E402
import layered  # noqa: E402
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import naming  # noqa: E402

REPO = "Project-Lumen-OS/lumen-os"
# ota_engine (devices/README.md) -> the kind of release: trial image only, updates over the air, the computer installer
KINDS = {"none": "trial", "update_engine": "ota", "recovery-block": "computer"}


def version_code(v):
    """x.y.z[-betaN] -> the O1 code of the release (1.0.10-beta12 = 1001012, the published X50 manifests' value)."""
    m = re.fullmatch(r"(\d+)\.(\d+)\.(\d+)(?:-(?:beta|rc)(\d+))?", v)
    if not m:
        raise ValueError("version %r is not x.y.z or x.y.z-betaN" % v)
    a, b, c, n = (int(x or 0) for x in m.groups())
    return a * 1000000 + b * 10000 + c * 100 + n


def facts(codename, version=None):
    codename = layered.resolve(G, codename)   # an old registry name (devices/ALIASES.tsv) means its model code
    d = devices.get(G, codename)
    bconf = layered.effective(os.path.join(G, "devices", codename, "build.conf"))
    prefix = re.sub(r"\{([A-Z][A-Z0-9_]*)\}", lambda m: bconf.get("var." + m.group(1), m.group(0)), bconf["tag"].split("-{v}")[0])
    if "{" in prefix:   # a build tag without the release line (the Play 6 composes {v}): the catalog tag's line
        prefix = layered.effective(os.path.join(G, "devices", codename, "catalog.conf"))["tag"].split("-{version}")[0]
    kind = KINDS.get(d.get("ota_engine", "none"))
    if kind is None:
        raise ValueError("%s: ota_engine %s, this kit knows %s" % (codename, d["ota_engine"], " ".join(sorted(KINDS))))
    if kind == "ota" and version and naming.live_version(codename, version):
        kind = "trial"   # a model with updates whose beta goes out as Lumen OS Live alone: the trial image, no channel file
    fam = layered.files(os.path.join(G, "devices", codename, "device.conf"))[1:]
    # the sibling: another model of the nearest family file that has an OTA certificate (a model alone in its firmware
    # line file, the RS 20 G0087, takes one of the next family up, never a model without a certificate)
    def has_cert(c):
        return os.path.isfile(os.path.join(G, "devices", c, "certs", "ota.x509.pem"))
    sib = None
    for c in sorted(devices.load(G)):
        if c != codename and fam and layered.files(os.path.join(G, "devices", c, "device.conf"))[1:2] == fam[:1] and has_cert(c):
            sib = c
            break
    for f in fam[1:]:
        if sib is not None:
            break
        for c in sorted(devices.load(G)):
            if c != codename and f in layered.files(os.path.join(G, "devices", c, "device.conf"))[1:] and has_cert(c):
                sib = c
                break
    if sib is None:   # as before: the first model of the vendor file (no certificate yet: sign.sh names it)
        for c in sorted(devices.load(G)):
            if c != codename and fam and fam[-1] in layered.files(os.path.join(G, "devices", c, "device.conf")):
                sib = c
                break
    out = {"CODENAME": codename, "MODEL": d["models"][0], "NAME": re.sub(r"^XGIMI ", "", d["name"]), "PREFIX": prefix,
           "KIND": kind, "KEYS": os.path.expanduser(d["keys_dir"]), "REPO": REPO,
           "CERT": os.path.join(G, "devices", codename, "certs", "ota.x509.pem"),
           "SIBLING_CERT": os.path.join(G, "devices", sib, "certs", "ota.x509.pem") if sib else ""}
    inst = os.path.join(G, "devices", codename, "installer.conf")
    certs = layered.effective(inst).get("certs", "").split() if layered.exists(inst) else []
    if certs:
        out["CERT"] = os.path.join(G, certs[0])
    if kind == "ota":
        out.update(ota_facts(codename, d, bconf))
    if kind == "computer":
        out.update(computer_facts(codename, d))
        if not os.path.isfile(out["CERT"]):
            out["CERT"] = out.pop("CATALOG_CERT")
        out.pop("CATALOG_CERT", None)
    if version:
        out["TAG"] = naming.tag(codename, version)
        out["TITLE"] = naming.title(codename, version)
        if kind == "ota":
            out["IMAGE"] = out.pop("IMAGE_PATTERN").replace("{version}", version)
            if out["OTA_CONF"] == "yes":
                # the file make_ota.py --device finish writes: named by the wire id, which is the image's slug only
                # for some models (the checks of make_manifest.py and verify_manifest.py take the wire id too)
                import make_ota
                out["FULL"] = make_ota.device_package_name({"device": out["WIRE"], "version": version, "type": "full"})
            else:   # without an ota table ota.sh names the package itself, after the image
                out["FULL"] = out["IMAGE"][:-len("-system.img")] + "-full-ota.zip"
            out["ASSETS"] = " ".join(("SHA256SUMS", "SHA256SUMS.sig", out["FULL"][:-len("-ota.zip")] + "-payload_metadata.bin",
                                      out["FULL"], out["IMAGE"]))
            out["VCODE"] = str(version_code(version))
        elif kind == "computer":
            out["IMAGE"] = img = out.pop("IMAGE_PATTERN").replace("{version}", version)
            out["INSTALLER"] = img[:-len("-nogms-system.img")] + "-installer.zip"
            out["ASSETS"] = " ".join(("SHA256SUMS", "SHA256SUMS.sig", out["INSTALLER"], out["IMAGE"]))
        else:
            out["IMAGE"] = "system_dsu.img"
            out["ASSETS"] = "SHA256SUMS SHA256SUMS.sig trial.sh system_dsu.img"
    out.pop("IMAGE_PATTERN", None)
    return out


def computer_facts(codename, d):
    """A model whose updates go over the USB cable (ota_engine recovery-block): its release is the image, its signed
    SHA256SUMS and the computer installer zip of that image (release/ota/pack_installer.sh), no channel file."""
    cat = layered.effective(os.path.join(G, "devices", codename, "catalog.conf"))
    img = cat.get("image", "")
    if not img.endswith("-nogms-system.img") or "{version}" not in img:
        raise ValueError("%s: catalog image %r is not lumen-os-...{version}-nogms-system.img" % (codename, img))
    certs = cat.get("certs", "").split()
    if not certs:
        raise ValueError("%s: no catalog certs (the certificate its SHA256SUMS.sig verifies with)" % codename)
    return {"IMAGE_PATTERN": img, "CATALOG_CERT": os.path.join(G, certs[0]),
            "OTA_KEY": os.path.join(os.path.expanduser(d["keys_dir"]), "ota", "ota.pk8")}


URL = re.compile(r"https://github\.com/([^/]+/[^/]+)/releases/download/([^/]+)/update-([a-z0-9-]+)\.json")


def ota_facts(codename, d, bconf):
    """The release facts of a model with update_engine updates, all from its descriptors (see the module docstring)."""
    if d["ota_engine"] != "update_engine":
        raise ValueError("%s: ota_engine %s, this kit makes update_engine releases" % (codename, d["ota_engine"]))
    cat = layered.effective(os.path.join(G, "devices", codename, "catalog.conf"))
    m = URL.fullmatch(cat.get("beta_manifest", ""))
    if not m or m.group(1) != REPO:
        raise ValueError("%s: no catalog beta_manifest on %s (the Lumen Installer's beta channel)" % (codename, REPO))
    tag, beta = m.group(2), m.group(3)
    if "-nogms-system.img" not in cat.get("image", "") or "{version}" not in cat["image"]:
        raise ValueError("%s: catalog image %r is not lumen-os-...{version}-nogms-system.img" % (codename, cat.get("image")))
    keys = os.path.expanduser(d["keys_dir"])
    out = {"IMAGE_PATTERN": cat["image"], "MANIFEST_TAG": tag}
    if devices.ota_conf(d):
        import ota_conf
        oc = ota_conf.device(G, codename)["ota"]
        stage = oc.get("stage_channel")
        if oc["manifest_tag"] != tag or not stage:
            raise ValueError("%s: catalog beta_manifest on %s, ota manifest_tag %s, stage_channel %r"
                             % (codename, tag, oc["manifest_tag"], stage))
        chans = [(stage, "updater")] if beta == stage else [(beta, "installer"), (stage, "updater")]
        out.update({"OTA_CONF": "yes", "WIRE": oc["wire_id"], "OTA_KEY": os.path.join(keys, "ota", "ota.pk8")})
    else:
        sg = bconf.get("var.SUPER_GROUP", "")
        if not re.fullmatch(r"[A-Za-z0-9_]+=\d+", sg):
            raise ValueError("%s: no ota table, so its build table needs var.SUPER_GROUP NAME=SIZE (lpdump)" % codename)
        chans = [(beta, "updater")]
        out.update({"OTA_CONF": "no", "WIRE": d["ota_wire_id"], "OTA_KEY": os.path.join(keys, "ota.pk8"),
                    "SUPER_GROUP": sg})
    out["CHANNEL_LIST"] = " ".join("%s:%s" % c for c in chans)
    out["CHANNELS"] = " ".join("update-%s.json%s" % (ch, s) for ch, _ in chans for s in ("", ".sig"))
    # the model's own stable channel (every model has one): the catalog's
    # stable_manifest on the same tag; a beta publish never writes it
    sm = URL.fullmatch(cat.get("stable_manifest", ""))
    if not sm or sm.group(1) != REPO or sm.group(2) != tag:
        raise ValueError("%s: no catalog stable_manifest on %s/%s (the model's stable channel)" % (codename, REPO, tag))
    if sm.group(3) in [ch for ch, _ in chans]:
        raise ValueError("%s: the stable channel %s is a channel a beta publish writes" % (codename, sm.group(3)))
    out["STABLE_CHANNEL"] = sm.group(3)
    out["STABLE_FILES"] = "update-%s.json update-%s.json.sig" % (sm.group(3), sm.group(3))
    return out


def main(argv):
    if not argv or argv[0].startswith("-"):
        print(__doc__, file=sys.stderr)
        return 2
    f = facts(argv[0], argv[1] if len(argv) > 1 and not argv[1].startswith("-") else None)
    if "--json" in argv:
        print(json.dumps(f, indent=1, sort_keys=True))
    else:
        for k, v in f.items():
            print("%s='%s'" % (k, v.replace("'", "'\\''")))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
