#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""installer_index.py: what the registry says about each model for the app Lumen OS Live. A library: installer_catalog.py makes the
signed catalog of the app and takes the stock rows of each model and its certificates from here, tools/release/notes.py the firmware
versions of a release, and tools/release/ota.sh whether the first channel file of a model offers an install.

  inputs   devices/<codename>/model.toml       with its families (tools/devices/layered.py):
             [device]     name, models, hardware (board), vendor_firmware, product
             [installer]  status, the certificates, texts (keys below)
             [release]    install: which (model, stock version) may take the install from the trial (live), the trial
                          and a dry run only (dry), nothing (refuse). The installer in the trial has the same lines
                          (InstallModels.java, written by the task modelTables)
  rules    stock[].install = the live lines, stock[].trial = the live and dry lines, no other version; refused[] = the
           refuse lines of a model that has allowed ones (each needs its text here); a model with refuse lines only
           is not_yet; certificates byte-equal to the files named here.

Keys of [installer]:
  status            supported | not_yet | computer_only
  profile           the name of the model in the installer of the trial (Profile.java), supported only
  config_check      yes: the stock has a folder of settings for each model code, and the app asks for that of the unit
  logical, super_reserve, restore_md5   what the installer for a computer has to know beside, computer_only alone. The
                                     task modelTables writes installer/lib/projector.conf of them
  layout, blobs_set the rules for its partitions and the set of codec files that its image carries, for that installer
  certs             files (from the root of the tree) of the certificates that sign the releases of the model
  refused_<MODEL>_<version>_en / _ru           the text for a refused exact stock version of a supported model
"""
import os
import re
import sys
from pathlib import Path

G = Path(os.path.abspath(__file__)).parents[2]
sys.path.insert(0, str(G / "tools" / "devices"))
import devices as registry  # noqa: E402

CONF_KEYS = {"status", "profile", "layout", "blobs_set", "certs", "config_check", "logical", "super_reserve", "restore_md5"}
# an XGIMI model code: a capital letter and four digits (G0111 at home, H0062 overseas)
REFUSED_KEY = re.compile(r"^refused_([A-Z][0-9]{4})_(v[0-9.]+)_(en|ru)$")


def die(msg):
    print("installer_index: " + msg, file=sys.stderr)
    sys.exit(2)


def read_conf(path):
    """the table [installer] of a model"""
    try:
        out = registry.layered.effective(str(path))
    except registry.layered.LayerError as e:
        die(str(e))
    for k, v in out.items():
        if k not in CONF_KEYS and not REFUSED_KEY.match(k):
            die("%s: unknown key %s" % (path, k))
        if "\u2014" in v or "\u2013" in v or ";" in v and k.startswith("refused"):
            die("%s: %s: no long dashes and no semicolons in a text" % (path, k))
    return out


def config_check(d):
    """whether the app asks a unit of the registry entry d for the settings of its model code"""
    path = G / "devices" / d["codename"] / "installer.conf"
    said = read_conf(path).get("config_check") if registry.layered.exists(str(path)) else None
    if said not in (None, "yes"):
        die("%s: config_check is yes or nothing, not %s" % (path, said))
    return said == "yes"


def table(d):
    """[(live, dry or refuse, model code, stock version)]: the decisions about a registry entry, in their order"""
    try:
        rows = [(verdict, m, v) for m, v, verdict in registry.layered.installs(str(G), d["codename"])]
    except registry.layered.LayerError as e:
        die(str(e))
    for verdict, m, v in rows:
        if verdict not in ("live", "dry", "refuse") or m not in d["models"] or v not in d["vendor_firmware"]:
            die("%s: [release] install: %s %s %s" % (d["codename"], m, v, verdict))
    return rows


def pem(rel):
    p = G / rel
    if not p.is_file():
        die("certificate %s not found" % rel)
    t = p.read_text(encoding="ascii")
    if not t.startswith("-----BEGIN CERTIFICATE-----"):
        die("%s is not a PEM certificate" % rel)
    return t


def text(c, prefix, what):
    en, ru = c.get(prefix + "_en"), c.get(prefix + "_ru")
    if (en is None) != (ru is None):
        die("%s: %s needs both _en and _ru" % (what, prefix))
    return None if en is None else {"en": en, "ru": ru}


def entries():
    """what the app is told about each model code: the entries of the supported models have product, stock, refused and certs"""
    # the order of the published list: the registry folders by their old names (devices/ALIASES.tsv)
    devs = [d for _, d in sorted(registry.load(str(G)).items(), key=lambda e: registry.layered.old_name(str(G), e[0]))]
    models = []
    for d in devs:
        cpath = G / "devices" / d["codename"] / "installer.conf"
        if not registry.layered.exists(str(cpath)):
            continue
        c = read_conf(cpath)
        st = c.get("status")
        if st not in ("supported", "not_yet", "computer_only"):
            die("%s: status %r" % (cpath, st))
        names = d["models"]
        if st != "supported":
            for m in names:
                models.append({"model": m, "name": registry.model_name(d, m), "status": st, "board": d["hardware"]})
            continue
        if not c.get("profile"):
            die("%s: profile missing" % cpath)
        rows = table(d) or die("%s: [release] has no line in install" % d["codename"])
        certs = [pem(x) for x in c.get("certs", "").split()]
        if not certs:
            die("%s: certs missing" % cpath)
        for m in names:
            name = registry.model_name(d, m)
            mrows = [r for r in rows if r[1] == m]
            allowed = [r for r in mrows if r[0] in ("live", "dry")]
            if not allowed:
                models.append({"model": m, "name": name, "status": "not_yet", "board": d["hardware"]})
                continue
            stock = [{"version": v, "trial": True, "install": verdict == "live"} for verdict, _, v in allowed]
            refused = []
            for verdict, _, v in mrows:
                if verdict == "refuse":
                    t = text(c, "refused_%s_%s" % (m, v), d["codename"])
                    if not t:
                        die("%s: the refused %s %s needs refused_%s_%s_en and _ru" % (cpath, m, v, m, v))
                    refused.append({"version": v, "message": t})
            product = registry.product(d, m) or die("%s: no product name of the stock of %s" % (d["codename"], m))
            e = {"model": m, "board": d["hardware"], "name": name, "status": "supported", "product": product,
                 "config_check": config_check(d), "stock": stock}
            if refused:
                e["refused"] = refused
            e["certs"] = certs
            models.append(e)
    codes = [e["model"] for e in models]
    if len(codes) != len(set(codes)):
        die("a model code twice: %s" % codes)
    return models
