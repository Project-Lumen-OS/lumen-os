#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""stable.py: make a release of one model that is out its stable. That is a decision about this model and this build.

    stable.py CODENAME VERSION DIR HANDOVER                a dry run: everything but the changes
    stable.py CODENAME VERSION DIR HANDOVER --really TAG   with GH_TOKEN of an account that may write releases

VERSION is what the beta channel of the model offers now, a beta or three numbers alone. It keeps its name and its files.

  1. asks: the release is out and no draft. For a model with updates its beta channel offers exactly this version, with the signature of the
     model. The stable channel is open (ota_conf.channel_open), and what it offers now is older. DIR/live_before gets that file
  2. DIR/channel/update-<stable>.json: the file of the beta channel, in which only `channel` is another word
  3. its signature, asked of the computer with the keys in HANDOVER (signature.py). Without it this ends with SIGNATURE_WAITS and the exit 3, and
     the same call goes on
  4. with --really: the release becomes a normal one, never the one marked Latest. Then the file goes to the channel, through channel_guard.py
  5. the release marked Latest gets the same file if it has one of that name: the images of the Z9X up to 1.0.7 read it there

A model without updates over the air has the steps 1 and 4 for its release alone. The catalogue of Lumen OS Live follows (catalogue.py): it stops as long as only
one half of this is done. A second run finds what is done and does the rest. It ends with STABLE_DRY_RUN_OK, STABLE_OK or STABLE_STOPPED.
"""
import argparse
import json
import os
import sys

sys.dont_write_bytecode = True
H = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(H))
sys.path[:0] = [H, os.path.join(G, "release", "ota"), os.path.join(G, "tools", "devices")]
import channel_guard  # noqa: E402
import github  # noqa: E402
import model  # noqa: E402
import ota_conf  # noqa: E402
import signature  # noqa: E402
from signature import Refused, need  # noqa: E402


def put(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(data)
    return path


def offered(facts, version, hub, work):
    """the file of the beta channel that the updater reads, held to the model and this version"""
    channel, = [c.split(":")[0] for c in facts["CHANNEL_LIST"].split() if c.endswith(":updater")]
    name = "update-%s.json" % channel
    got = [hub.file(facts["MANIFEST_TAG"], n) for n in (name, name + ".sig")]
    need(all(got), "%s/%s is not out with its signature" % (facts["MANIFEST_TAG"], name))
    file, sig = [put(os.path.join(work, "beta", n), data) for n, data in zip((name, name + ".sig"), got)]
    need(signature.verifies(file, sig, facts["CERT"]), "the live %s has no signature of %s" % (name, facts["CODENAME"]))
    said = json.loads(got[0])
    need(said["device"] == facts["WIRE"] and said["channel"] == channel, "the live %s is one of %s, channel %s" % (name, said["device"], said["channel"]))
    need(said["version"] == version and said["version_code"] == int(facts["VCODE"]), "the beta channel offers %s, not %s" % (said["version"], version))
    return said


def is_open(facts):
    """the public channels of a model with an ota table wait for the first update that was tried on a projector"""
    if facts["OTA_CONF"] == "yes":
        try:
            ota_conf.channel_open(ota_conf.device(G, facts["CODENAME"]), facts["STABLE_CHANNEL"])
        except ota_conf.OtaError as e:
            raise Refused(str(e))


def channel_file(facts, version, hub, work):
    """step 1 and 2 -> (the new file, the live one or None)"""
    is_open(facts)
    said = offered(facts, version, hub, work)
    name = "update-%s.json" % facts["STABLE_CHANNEL"]
    new = put(os.path.join(work, "channel", name), (json.dumps(dict(said, channel=facts["STABLE_CHANNEL"]), indent=2, ensure_ascii=False) + "\n").encode())
    live = {n: hub.file(facts["MANIFEST_TAG"], n) for n in (name, name + ".sig")}
    with open(new, "rb") as f:
        ours = f.read()
    for n, data in live.items():
        if data is not None and live[name] != ours:     # after a run that was stopped our own file is out already
            put(os.path.join(work, "live_before", n), data)
    try:
        channel_guard.check([new], lambda n: live[n])
    except SystemExit as e:
        raise Refused(str(e))
    return new


def run(facts, version, work, handover, hub, really, say=print):
    """Every step that is not done yet. Waits as long as the signature is not there"""
    tag, updates = facts["TAG"], facts["KIND"] == "ota"
    release, latest = hub.release(tag), hub.latest()
    need(release and not release["draft"], "%s is not out" % tag)
    need(latest, "the release marked Latest cannot be read")
    say("ok   %s is %s" % (tag, "a pre-release" if release["prerelease"] else "a normal release already"))
    new = None
    if updates:
        new = channel_file(facts, version, hub, work)
        name = os.path.basename(new)
        signature.sign("stable", facts["CODENAME"], version, facts["CERT"], work, ["channel/" + name], handover)
        say("ok   %s offers %s, signed by the key of %s" % (name, version, facts["CODENAME"]))
    copy = [new, new + ".sig"] if new and any(a["name"] == os.path.basename(new) for a in latest["assets"]) else []
    word = "do" if really else "would"
    if release["prerelease"]:
        say("%s make %s a normal release" % (word, tag))
    if new:
        say("%s put %s on %s%s" % (word, os.path.basename(new), facts["MANIFEST_TAG"], " and on %s, the one marked Latest" % latest["tag_name"] if copy else ""))
    if not really:
        return
    if release["prerelease"]:
        hub.make_normal(release)
        need(not hub.release(tag)["prerelease"], "%s is still a pre-release" % tag)
    if new:
        pair = [new, new + ".sig"]
        try:
            channel_guard.put_all(hub.base + facts["MANIFEST_TAG"], hub.repo, facts["MANIFEST_TAG"], pair, {os.path.basename(f): hub.file(facts["MANIFEST_TAG"], os.path.basename(f)) for f in pair})
        except SystemExit as e:
            raise Refused(str(e))
        for where, files in ((facts["MANIFEST_TAG"], pair), (latest["tag_name"], copy)):
            for f in files:
                with open(f, "rb") as x:
                    data = x.read()
                if where != facts["MANIFEST_TAG"] and hub.file(where, os.path.basename(f)) != data:
                    hub.put(where, f)
                hub.comes_back(where, os.path.basename(f), data)
                say("ok   public %s/%s" % (where, os.path.basename(f)))
    need(hub.latest()["tag_name"] == latest["tag_name"], "the release marked Latest has changed")


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    for name in ("codename", "version", "dir", "handover"):
        ap.add_argument(name)
    ap.add_argument("--really", metavar="TAG")
    a = ap.parse_args(argv)
    try:
        facts = model.facts(a.codename, a.version)
        need(a.really in (None, facts["TAG"]), "--really %s, this is %s" % (a.really, facts["TAG"]))
        need(not a.really or os.environ.get("GH_TOKEN"), "GH_TOKEN is not set")
        os.makedirs(a.dir, exist_ok=True)
        run(facts, a.version, os.path.abspath(a.dir), a.handover, github.GitHub(facts["REPO"]), bool(a.really))
    except signature.Waits as e:
        print("SIGNATURE_WAITS %s" % e)
        return 3
    except (Refused, github.Failed, OSError, ValueError, KeyError, SystemExit) as e:
        print("STABLE_STOPPED: %s" % e)
        return 1
    print("%s %s" % ("STABLE_OK" if a.really else "STABLE_DRY_RUN_OK", facts["TAG"]))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
