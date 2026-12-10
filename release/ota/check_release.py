#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""check_release.py: the publish audit of a device of release/ota, run after EVERY publish (read only;
docs/architecture/OTA_CLIENT.md, section 4).

    check_release.py --device CODENAME [--root DIR]

Uses the GitHub CLI ($GH, else gh on PATH; logged in) on the repo of devices/<codename>/ota.conf. Exit 1 on any
of these:
  - the release marked Latest is a pre-release or a draft. Which model's release it is does not matter (owner
    2026-12-10: every model has its own stable channel, none is special, and nothing new reads the flag; no tool
    moves it: publish.sh and kt promote send make_latest=false). Its one reader left is the Z9X images up to 1.0.7,
    which read releases/latest/download/update-public-nogms.json: when the Latest release carries that file (and
    its .sig), they must verify with installer/certs/ota.x509.pem and be the Z9X's (device z9x, channel
    public-nogms); a Latest release without it is a note (those old images are then offered nothing);
  - the Z9X update channel (images from 1.0.8 on read it): the tag z9x missing while Latest is a z9x-<x.y.z>
    release; z9x not a pre-release, or a draft; on z9x an asset other than update-public-nogms.json,
    update-public-beta.json and their .sig, a manifest without its .sig, one that does not verify with
    installer/certs/ota.x509.pem, is not device z9x of its channel (public-nogms, public-beta), has a version other
    than x.y.z or x.y.z-betaN (a beta the owner promoted to stable keeps its version), or lists a package or
    side-car that is not an asset of z9x-<version> with the manifest's size; the update-public-nogms.json on Latest
    (when it carries one) not byte-identical to the stable one on z9x (images up to 1.0.7 and from 1.0.8 must be
    offered the same: kt promote refreshes that copy); a z9x-<x.y.z> release that is a draft;
  - the Z9X beta channel (the updater's Beta updates switch reads both manifests on z9x and offers the higher
    version): a z9x-<x.y.z>-betaN release that is a draft (a normal release is a beta promoted to stable);
  - a release of the device (the manifest tag, or <package_tag> of any version) that is a draft, the manifest tag
    when it is not a pre-release (a version release is a normal release once it is the device's stable: HB 1.0.8,
    2026-11-05, and every beta kt promote turned into a stable), or one that carries an asset named update-stable*,
    update-public* (the Z9X manifests);
  - on the manifest tag: an asset other than update-<channel>.json and .sig of a registry channel, a manifest
    without its .sig, one that fails verify_manifest.check with devices/<codename>/certs/ota.x509.pem (device and
    channel = the tag's device and the file's channel, O1 version code, package URLs https on the version's tag),
    or a package or side-car that is not an asset of that version's release with the manifest's size;
  - on the manifest tag: a manifest (or its .sig) of an updater channel other than stage_channel while
    devices/<codename>/install/OTA_RESULTS.tsv does not record T7 as passed (T5 / T6 are not required): a real OTA
    a to b must have passed on the model before units take updates from a public channel;
  - the manifest tag is missing while a version release exists.
A fixed tag shared by a model family (the X50 Ultra and Ultra Max on x50): the files of a sibling device (its registry
channels, same repo and manifest_tag) are left to that device's own audit, any other name stays an error. The Lumen
Installer's file (installer.conf beta_channel when it is not an updater channel: the updater reads only
update-<id>-nogms.json and update-<id>-test.json, apps/core/lumen-updater ChannelRule) is a signed pointer to a
system image that the user installs on purpose, never an OTA package, so the T7 gate does not apply to it; it must
verify with a certificate of installer.conf, be the device, channel and a model of the registry, list no package, and
name an image that is an asset of <package_tag> of its version with the manifest's size.
Nothing is uploaded, edited or deleted.
"""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import ota_conf  # noqa: E402
import verify_manifest as vm  # noqa: E402

# the Z9X update channel: a fixed pre-release holding only the signed manifest (tools/lumen_v1.sh MANIFEST_BASE)
Z9X_CHANNEL_TAG = "z9x"
Z9X_PKG_TAG = re.compile(r"z9x-(\d+\.\d+\.\d+)")
# the Z9X beta channel (release/ota/make_manifest.py public-beta): its manifest beside the stable one on the tag z9x,
# packages on the pre-release z9x-<version>, where a beta version may carry -betaN (z9x-1.0.10-beta1)
Z9X_BETA_MANIFEST = "update-public-beta.json"
Z9X_BETA_PKG_TAG = re.compile(r"z9x-(\d+\.\d+\.\d+-beta\d+)")
Z9X_VERSION = re.compile(r"\d+\.\d{1,2}\.\d{1,2}")
Z9X_BETA_VERSION = re.compile(r"\d+\.\d{1,2}\.\d{1,2}-beta[1-9]\d?")
Z9X_MANIFEST = "update-public-nogms.json"
Z9X_CERT = "installer/certs/ota.x509.pem"
Z9X_NAMES = re.compile(r"update-(stable|public)")
# the two files the shared updater reads (apps/core/lumen-updater ChannelRule: update-<id>-nogms.json stable,
# update-<id>-test.json beta); any other channel of a device is not read by units for updates
UPDATER_CHANNELS = ("nogms", "test")
INSTALLER_VERSION = re.compile(r"\d+\.\d{1,2}\.\d{1,2}(-(beta|rc)[1-9]\d?)?")


class Gh:
    def __init__(self, repo):
        self.repo = repo
        self.gh = os.environ.get("GH") or shutil.which("gh")
        if not self.gh:
            raise ota_conf.OtaError("gh not found (GitHub CLI)")

    def run(self, *args):
        r = subprocess.run([self.gh, *args], capture_output=True, text=True)
        if r.returncode:
            raise ota_conf.OtaError("gh %s: %s" % (" ".join(args[:2]), (r.stderr or r.stdout).strip()[-300:]))
        return r.stdout

    def latest(self):
        return json.loads(self.run("api", "repos/%s/releases/latest" % self.repo))

    def releases(self):
        out = self.run("api", "--paginate", "repos/%s/releases?per_page=100" % self.repo, "--jq",
                       ".[] | {tag_name, prerelease, draft, assets: [.assets[] | {name, size}]}")
        return [json.loads(x) for x in out.splitlines() if x.strip()]

    def download(self, tag, names, d):
        args = ["release", "download", tag, "--repo", self.repo, "--dir", d, "--clobber"]
        for n in names:
            args += ["--pattern", n]
        self.run(*args)


def audit(dev, gh, errs, notes):
    c = dev["ota"]
    tmp = tempfile.mkdtemp(prefix="lumen-release-")
    try:
        lt = gh.latest()
        tag = lt.get("tag_name", "")
        if lt.get("prerelease") or lt.get("draft"):
            errs.append("releases/latest is %r (prerelease %s, draft %s): Latest is always a published normal release"
                        % (tag, lt.get("prerelease"), lt.get("draft")))
        else:
            notes.append("releases/latest = %s" % tag)
            names = [x.get("name") for x in lt.get("assets", [])]
            if Z9X_MANIFEST not in names and Z9X_MANIFEST + ".sig" not in names:
                notes.append("releases/latest %s carries no %s: the Z9X images up to 1.0.7, the only reader of the "
                             "Latest flag, are offered nothing" % (tag, Z9X_MANIFEST))
            elif Z9X_MANIFEST not in names or Z9X_MANIFEST + ".sig" not in names:
                errs.append("releases/latest %s has %s without its pair" % (tag, Z9X_MANIFEST))
            else:
                d = os.path.join(tmp, "latest")
                os.makedirs(d)
                gh.download(tag, [Z9X_MANIFEST, Z9X_MANIFEST + ".sig"], d)
                mf = os.path.join(d, Z9X_MANIFEST)
                if not vm.signature_ok(mf, mf + ".sig", os.path.join(dev["root"], Z9X_CERT)):
                    errs.append("releases/latest/%s does not verify with %s" % (Z9X_MANIFEST, Z9X_CERT))
                else:
                    m = json.load(open(mf, encoding="utf-8"))
                    if m.get("device") != "z9x" or m.get("channel") != "public-nogms":
                        errs.append("releases/latest/%s is device %r channel %r, not the Z9X's"
                                    % (Z9X_MANIFEST, m.get("device"), m.get("channel")))
                    else:
                        notes.append("releases/latest/%s verifies with %s (Z9X %s)" % (Z9X_MANIFEST, Z9X_CERT, m.get("version")))
        rels = {r["tag_name"]: r for r in gh.releases()}
        z9x_channel(dev, gh, rels, tag, tmp, errs, notes)
        ptag = re.compile(re.escape(c["package_tag"]).replace(re.escape("{version}"), r"(.+)"))
        mine = {t: r for t, r in rels.items() if t == c["manifest_tag"] or ptag.fullmatch(t)}
        for t, r in sorted(mine.items()):
            # the manifest tag is always a published pre-release; a version release (package_tag) is a normal
            # release once it is the device's stable (HB 1.0.8, 2026-11-05; kt promote), never a draft
            if r.get("draft") or (t == c["manifest_tag"] and not r.get("prerelease")):
                errs.append("%s: prerelease %s, draft %s (%s)" % (t, r.get("prerelease"), r.get("draft"),
                            "the manifest tag of %s is always a published pre-release" % dev["name"]
                            if t == c["manifest_tag"] else "a release of %s is never a draft" % dev["name"]))
            for a in r.get("assets", []):
                if Z9X_NAMES.match(a["name"]):
                    errs.append("%s: asset %s is a Z9X manifest name" % (t, a["name"]))
        notes.append("%d release(s) of %s: %s" % (len(mine), dev["name"], " ".join(sorted(mine)) or "none"))
        mt = mine.get(c["manifest_tag"])
        if mt is None:
            if len(mine):
                errs.append("no %s release, but version releases exist" % c["manifest_tag"])
            return
        allowed = {"update-%s.json%s" % (ch, s) for ch in dev["channels"] for s in ("", ".sig")}
        names = {a["name"]: a for a in mt.get("assets", [])}
        sib = siblings(dev)
        inst = installer_channel(dev)
        for n in sorted(names):
            if n not in allowed:
                o = sib.get(channel_of(n))
                if o:
                    notes.append("%s: %s belongs to %s (check_release.py --device %s audits it)"
                                 % (c["manifest_tag"], n, o[1], o[0]))
                    continue
                errs.append("%s: asset %s is not update-<channel>.json(.sig) of %s" % (c["manifest_tag"], n,
                                                                                       " ".join(dev["channels"])))
        for ch in sorted({channel_of(n) for n in names if n in allowed}):
            if ch == inst:
                continue   # the installer's file: no update reads it (installer_manifest below)
            try:
                ota_conf.channel_open(dev, ch)
            except ota_conf.OtaError as e:
                errs.append("%s: update-%s.json (or its .sig) is on the tag: %s" % (c["manifest_tag"], ch, e))
        for n in sorted(x for x in names if x.endswith(".json") and x in allowed):
            if n + ".sig" not in names:
                errs.append("%s: %s has no .sig" % (c["manifest_tag"], n))
                continue
            d = os.path.join(tmp, "m-" + n)
            os.makedirs(d)
            gh.download(c["manifest_tag"], [n, n + ".sig"], d)
            mf = os.path.join(d, n)
            if channel_of(n) == inst:
                installer_manifest(dev, mine, mf, errs, notes)
                continue
            e2, m = vm.check(dev, mf, mf + ".sig", ota_conf.tree_cert(dev))
            errs += ["%s/%s: %s" % (c["manifest_tag"], n, e) for e in e2]
            if e2:
                continue
            vt = c["package_tag"].replace("{version}", m["version"])
            vr = mine.get(vt)
            if vr is None:
                errs.append("%s/%s: version %s has no release %s" % (c["manifest_tag"], n, m["version"], vt))
                continue
            assets = {a["name"]: a for a in vr.get("assets", [])}
            for p in m["packages"]:
                for url, size in ((p["url"], p["size"]), (p["metadata_url"], p.get("metadata_size"))):
                    an = url.rsplit("/", 1)[1]
                    if an not in assets:
                        errs.append("%s/%s: %s is not an asset of %s" % (c["manifest_tag"], n, an, vt))
                    elif size is not None and assets[an].get("size") != size:
                        errs.append("%s/%s: %s is %s bytes on %s, the manifest says %s"
                                    % (c["manifest_tag"], n, an, assets[an].get("size"), vt, size))
            notes.append("%s/%s: %s %s (%s), %d package(s) on %s" % (c["manifest_tag"], n, m["channel"], m["version"],
                                                                     m["version_code"], len(m["packages"]), vt))
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def channel_of(name):
    """update-<channel>.json(.sig) -> channel"""
    return name[len("update-"):].split(".json")[0] if name.startswith("update-") else ""


def siblings(dev):
    """{channel: (codename, name)} of the other registry devices whose ota.conf names the same repo and manifest tag
    (a model family on one fixed tag)."""
    root, c, out = dev["root"], dev["ota"], {}
    for code, o in sorted(ota_conf.devices.load(root).items()):
        conf = os.path.join(root, "devices", code, "ota.conf")
        if code == dev["codename"] or not ota_conf.devices.layered.exists(conf):
            continue
        oc = ota_conf.parse(conf)
        if oc["manifest_tag"] == c["manifest_tag"] and oc["repo"] == c["repo"]:
            for ch in o["channel"]:
                if ch != "none":
                    out[ch] = (code, o["name"])
    return out


def installer_conf(dev):
    path = os.path.join(dev["root"], "devices", dev["codename"], "installer.conf")
    out = {}
    if ota_conf.devices.layered.exists(path):
        for raw in ota_conf.devices.layered.read_text(path).splitlines():
            if "=" in raw and not raw.lstrip().startswith("#"):
                k, v = raw.rstrip("\n").split("=", 1)
                out[k.strip()] = v.strip()
    return out


def installer_channel(dev):
    """The Lumen Installer's own channel of the device (installer.conf beta_channel) when no updater reads it, else
    None (the HB's installer reads hb-test, the updater's stage channel, which keeps every OTA check)."""
    ch = installer_conf(dev).get("beta_channel")
    wid = dev["ota"]["wire_id"]
    if not ch or ch not in dev["channels"] or ch in ["%s-%s" % (wid, x) for x in UPDATER_CHANNELS]:
        return None
    return ch


def installer_manifest(dev, mine, mf, errs, notes):
    """The installer's file on the manifest tag: signed with a certificate of installer.conf (the device's OTA key or
    the next one), device, channel and model of the registry, an x.y.z(-betaN) version, no OTA package, and an image
    that is an asset of the version's release (package_tag) with the manifest's size, under installer.conf beta_image."""
    c, ic = dev["ota"], installer_conf(dev)
    tag, n = c["manifest_tag"], os.path.basename(mf)
    certs = ic.get("certs", "").split() or [os.path.relpath(ota_conf.tree_cert(dev), dev["root"])]
    if not any(vm.signature_ok(mf, mf + ".sig", os.path.join(dev["root"], x)) for x in certs):
        errs.append("%s/%s does not verify with %s" % (tag, n, " or ".join(certs)))
        return
    try:
        m = json.load(open(mf, encoding="utf-8"))
    except ValueError as e:
        errs.append("%s/%s is not JSON: %s" % (tag, n, e))
        return
    ch, ver, img = channel_of(n), str(m.get("version", "")), m.get("image")
    bad = []
    if m.get("device") != c["wire_id"] or m.get("channel") != ch:
        bad.append("device %r channel %r, not %s %s" % (m.get("device"), m.get("channel"), c["wire_id"], ch))
    if m.get("model") not in dev["models"]:
        bad.append("model %r is not one of %s" % (m.get("model"), " ".join(dev["models"])))
    if not INSTALLER_VERSION.fullmatch(ver):
        bad.append("version %r is not x.y.z or x.y.z-betaN" % ver)
    if m.get("packages"):
        bad.append("lists %d OTA package(s): the installer's file points at an image only" % len(m["packages"]))
    if not isinstance(img, dict) or not re.fullmatch(r"[0-9a-f]{64}", str(img.get("sha256", ""))) \
            or not isinstance(img.get("size"), int):
        bad.append("image %r has no name, size and sha256" % (img,))
    if bad:
        errs += ["%s/%s: %s" % (tag, n, b) for b in bad]
        return
    vt = c["package_tag"].replace("{version}", ver)
    want = ic.get("beta_image", "").replace("{version}", ver)
    url = "https://github.com/%s/releases/download/%s/%s" % (c["repo"], vt, img.get("name"))
    assets = {a["name"]: a for a in mine.get(vt, {}).get("assets", [])}
    if vt not in mine:
        errs.append("%s/%s: version %s has no release %s" % (tag, n, ver, vt))
    elif want and img.get("name") != want:
        errs.append("%s/%s: image %s is not %s (installer.conf beta_image)" % (tag, n, img.get("name"), want))
    elif img.get("url") != url:
        errs.append("%s/%s: image url %s is not %s" % (tag, n, img.get("url"), url))
    elif img["name"] not in assets:
        errs.append("%s/%s: %s is not an asset of %s" % (tag, n, img["name"], vt))
    elif assets[img["name"]].get("size") != img["size"]:
        errs.append("%s/%s: %s is %s bytes on %s, the manifest says %s"
                    % (tag, n, img["name"], assets[img["name"]].get("size"), vt, img["size"]))
    else:
        notes.append("%s/%s: the installer's %s %s (%s) %s, image %s on %s (no updater reads it: no T7 gate)"
                     % (tag, n, ch, ver, m.get("version_code"), m.get("model"), img["name"], vt))


def z9x_channel(dev, gh, rels, latest, tmp, errs, notes):
    """The Z9X update channel z9x: a published pre-release with update-public-nogms.json and its .sig, and the beta
    channel's update-public-beta.json and its .sig when a beta is published; each manifest's packages are assets of
    z9x-<version> (a beta's version may carry -betaN: a pre-release, or a normal release once kt promote made it
    the Z9X's stable); a Latest release that carries update-public-nogms.json carries the stable manifest bytes."""
    for t, r in sorted(rels.items()):
        if (Z9X_PKG_TAG.fullmatch(t) or Z9X_BETA_PKG_TAG.fullmatch(t)) and r.get("draft"):
            errs.append("%s: a draft (a Z9X release is never a draft)" % t)
        if Z9X_BETA_PKG_TAG.fullmatch(t) and not r.get("prerelease"):
            notes.append("%s: a normal release (a beta promoted to stable)" % t)
    zc = rels.get(Z9X_CHANNEL_TAG)
    if zc is None:
        if Z9X_PKG_TAG.fullmatch(latest):
            errs.append("no %s release, but Latest is %s (images from 1.0.8 on read the tag %s)"
                        % (Z9X_CHANNEL_TAG, latest, Z9X_CHANNEL_TAG))
        else:
            notes.append("Z9X channel: not published (no tag %s)" % Z9X_CHANNEL_TAG)
        return
    if not zc.get("prerelease") or zc.get("draft"):
        errs.append("%s: prerelease %s, draft %s (the Z9X channel is always a published pre-release)"
                    % (Z9X_CHANNEL_TAG, zc.get("prerelease"), zc.get("draft")))
    names = {a["name"]: a for a in zc.get("assets", [])}
    allowed = (Z9X_MANIFEST, Z9X_MANIFEST + ".sig", Z9X_BETA_MANIFEST, Z9X_BETA_MANIFEST + ".sig")
    for n in sorted(names):
        if n not in allowed:
            errs.append("%s: asset %s is not %s, %s or their .sig" % (Z9X_CHANNEL_TAG, n, Z9X_MANIFEST,
                                                                       Z9X_BETA_MANIFEST))
    bpair = (Z9X_BETA_MANIFEST, Z9X_BETA_MANIFEST + ".sig")
    bhave = [n for n in bpair if n in names]
    if len(bhave) == 1:
        errs.append("%s: %s without %s" % (Z9X_CHANNEL_TAG, bhave[0], [n for n in bpair if n not in names][0]))
    elif bhave:
        z9x_manifest(dev, gh, rels, tmp, errs, notes, Z9X_BETA_MANIFEST, "public-beta")
    else:
        notes.append("Z9X beta channel: not published (no %s on %s)" % (Z9X_BETA_MANIFEST, Z9X_CHANNEL_TAG))
    pair = (Z9X_MANIFEST, Z9X_MANIFEST + ".sig")
    have = [n for n in pair if n in names]
    if len(have) != 2:
        errs.append("%s: %s" % (Z9X_CHANNEL_TAG, "%s without %s" % (have[0], [n for n in pair if n not in names][0])
                                if have else "no %s and .sig" % Z9X_MANIFEST))
        return
    mf = z9x_manifest(dev, gh, rels, tmp, errs, notes, Z9X_MANIFEST, "public-nogms")
    if mf is None:
        return
    if latest and latest != Z9X_CHANNEL_TAG and Z9X_MANIFEST in {a.get("name") for a in rels.get(latest, {}).get("assets", [])}:
        ld = os.path.join(tmp, "latest")
        lm = os.path.join(ld, Z9X_MANIFEST)
        if not os.path.isfile(lm):
            os.makedirs(ld, exist_ok=True)
            gh.download(latest, [Z9X_MANIFEST], ld)
        if open(lm, "rb").read() != open(mf, "rb").read():
            errs.append("releases/latest %s/%s differs from %s/%s (images up to 1.0.7 and from 1.0.8 would be offered "
                        "different updates)" % (latest, Z9X_MANIFEST, Z9X_CHANNEL_TAG, Z9X_MANIFEST))
        else:
            notes.append("Z9X channel: releases/latest %s carries the same %s" % (latest, Z9X_MANIFEST))


def z9x_manifest(dev, gh, rels, tmp, errs, notes, name, channel):
    """One manifest on the tag z9x: it verifies with the Z9X certificate, is device z9x of this channel, and its
    packages and side-cars are assets of z9x-<version> with the manifest's sizes (a -betaN version only in the
    beta channel, on a pre-release). The downloaded file, or None after an error."""
    beta = channel == "public-beta"
    what = "Z9X beta channel" if beta else "Z9X channel"
    d = os.path.join(tmp, "z9x-" + channel)
    os.makedirs(d)
    gh.download(Z9X_CHANNEL_TAG, [name, name + ".sig"], d)
    mf = os.path.join(d, name)
    if not vm.signature_ok(mf, mf + ".sig", os.path.join(dev["root"], Z9X_CERT)):
        errs.append("%s/%s does not verify with %s" % (Z9X_CHANNEL_TAG, name, Z9X_CERT))
        return None
    m = json.load(open(mf, encoding="utf-8"))
    if m.get("device") != "z9x" or m.get("channel") != channel:
        errs.append("%s/%s is device %r channel %r, not the %s's (z9x, %s)"
                    % (Z9X_CHANNEL_TAG, name, m.get("device"), m.get("channel"), "Z9X beta" if beta else "Z9X", channel))
        return None
    ver = str(m.get("version", ""))
    if not (Z9X_VERSION.fullmatch(ver) or Z9X_BETA_VERSION.fullmatch(ver)):
        errs.append("%s/%s: version %r is not x.y.z or x.y.z-betaN" % (Z9X_CHANNEL_TAG, name, ver))
        return None
    vt = "z9x-%s" % ver
    vr = rels.get(vt)
    if vr is None:
        errs.append("%s/%s: version %s has no release %s" % (Z9X_CHANNEL_TAG, name, ver, vt))
        return None
    assets = {a["name"]: a for a in vr.get("assets", [])}
    want = "https://github.com/%s/releases/download/%s/" % (dev["ota"]["repo"], vt)
    for p in m.get("packages", []):
        for url, size in ((p.get("url", ""), p.get("size")), (p.get("metadata_url", ""), p.get("metadata_size"))):
            an = url.rsplit("/", 1)[-1]
            if not url.startswith(want):
                errs.append("%s/%s: %s is not on %s" % (Z9X_CHANNEL_TAG, name, url, want))
            elif an not in assets:
                errs.append("%s/%s: %s is not an asset of %s" % (Z9X_CHANNEL_TAG, name, an, vt))
            elif size is not None and assets[an].get("size") != size:
                errs.append("%s/%s: %s is %s bytes on %s, the manifest says %s"
                            % (Z9X_CHANNEL_TAG, name, an, assets[an].get("size"), vt, size))
    notes.append("%s: %s/%s verifies with %s (Z9X %s, %s), %d package(s) on %s"
                 % (what, Z9X_CHANNEL_TAG, name, Z9X_CERT, ver, m.get("version_code"), len(m.get("packages", [])), vt))
    return mf


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--device", required=True)
    ap.add_argument("--root", default=ota_conf.ROOT, help="the tree whose registry is read (tests: a scratch copy)")
    a = ap.parse_args()
    errs, notes = [], []
    try:
        dev = ota_conf.device(os.path.abspath(a.root), a.device, publish=True)
        audit(dev, Gh(dev["ota"]["repo"]), errs, notes)
    except (ota_conf.OtaError, ValueError, KeyError, OSError) as e:
        errs.append(str(e))
    for n in notes:
        print("check_release: " + n)
    for e in errs:
        print("check_release: ERROR " + e)
    print("check_release: " + ("FAILED" if errs else "OK"))
    return 1 if errs else 0


if __name__ == "__main__":
    sys.exit(main())
